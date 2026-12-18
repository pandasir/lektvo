package com.lektvo.reader

import android.content.Context
import androidx.room.Room
import com.lektvo.reader.data.BookFiles
import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.data.LocalTxtSource
import com.lektvo.reader.data.SettingsStore
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.importer.TxtImporter
import com.lektvo.reader.data.source.BookContentSource
import com.lektvo.reader.data.source.BookSourceEngine
import com.lektvo.reader.data.source.CachedChapterSource
import com.lektvo.reader.data.source.ChapterCache
import com.lektvo.reader.data.source.HttpFetcher
import com.lektvo.reader.data.source.NetChapterSource
import com.lektvo.reader.data.source.RequestLimiter
import com.lektvo.reader.data.source.RssRepository
import com.lektvo.reader.data.source.SourceImporter
import com.lektvo.reader.data.source.SourceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArraySet

/**
 * 手写依赖容器（见 design.md D1）。单模块 + 15 个对象左右，不值得为它引入 Hilt。
 */
class AppContainer(val appContext: Context) {

    /** 生命周期长于单个 ViewModel 的作用域：退出界面时的最后一次落库用它。 */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val files: BookFiles by lazy { BookFiles(appContext).also { it.ensureRoots() } }

    val database: LektvoDatabase by lazy {
        Room.databaseBuilder(appContext, LektvoDatabase::class.java, LektvoDatabase.NAME).build()
    }

    @Volatile
    private var assistantRef: com.lektvo.reader.data.ReadingAssistantRepository? = null

    val books: BookRepository by lazy {
        BookRepository(database, files, onBeforeDelete = { bookId -> assistantRef?.onBookDeleted(bookId) })
    }

    val importer: TxtImporter by lazy { TxtImporter(files, books) }

    val settings: SettingsStore by lazy { SettingsStore(appContext) }

    val assistantSecrets: com.lektvo.reader.data.assistant.AssistantSecretStore by lazy {
        com.lektvo.reader.data.assistant.AndroidKeystoreSecretStore(appContext)
    }

    val assistantLogger: com.lektvo.reader.data.assistant.AssistantSafeLogger by lazy {
        com.lektvo.reader.data.assistant.AssistantSafeLogger()
    }

    val assistantClient: com.lektvo.reader.data.assistant.AssistantClient by lazy {
        com.lektvo.reader.data.assistant.CompositeAssistantClient(
            onDevice = com.lektvo.reader.data.assistant.OnDeviceAssistantClient(),
            remote = com.lektvo.reader.data.assistant.OpenAiCompatibleAssistantClient(
                baseClient = fetcher.client,
                logger = assistantLogger,
            ),
        )
    }


    // ---------------------------------------------------------------- 书源

    val requestLimiter: RequestLimiter by lazy { RequestLimiter() }

    val fetcher: HttpFetcher by lazy { HttpFetcher(HttpFetcher.defaultClient(), requestLimiter) }

    val sourceImporter: SourceImporter by lazy { SourceImporter(database.sourceDao()) }

    val sources: SourceRepository by lazy { SourceRepository(database, sourceImporter, fetcher) }

    val bookEngine: BookSourceEngine by lazy { BookSourceEngine(fetcher) }

    @Volatile
    private var coversRef: com.lektvo.reader.data.CoverStore? = null
    private val memoryTrimmers = CopyOnWriteArraySet<() -> Unit>()

    val covers: com.lektvo.reader.data.CoverStore by lazy {
        com.lektvo.reader.data.CoverStore(
            files = files,
            books = books,
            sources = sources,
            engine = bookEngine,
            // 复用同一个 OkHttp 客户端（连接池/调度器共享），不再建第二个
            client = fetcher.client,
            bitmapBudgetKb = com.lektvo.reader.data.CoverStore.bitmapBudgetKb(appContext),
        ).also { coversRef = it }
    }

    /** 系统内存紧张时调用：只释放可重建的缓存，不动数据库与阅读状态。 */
    fun trimMemory() {
        coversRef?.trimMemory()
        memoryTrimmers.forEach { it() }
    }

    fun addMemoryTrimmer(trimmer: () -> Unit) {
        memoryTrimmers.add(trimmer)
    }

    fun removeMemoryTrimmer(trimmer: () -> Unit) {
        memoryTrimmers.remove(trimmer)
    }

    val rss: RssRepository by lazy { RssRepository(database, fetcher) }

    val search: com.lektvo.reader.data.source.SourceSearchService by lazy {
        com.lektvo.reader.data.source.SourceSearchService(books, sources, bookEngine)
    }

    val chapterCache: ChapterCache by lazy { ChapterCache(files) }

    val cacheManager: com.lektvo.reader.data.source.BookCacheManager by lazy {
        com.lektvo.reader.data.source.BookCacheManager(
            books = books,
            sources = sources,
            cache = chapterCache,
            remote = netChapters,
            engine = bookEngine,
            nurture = serialNurture,
        )
    }

    val netChapters: NetChapterSource by lazy { NetChapterSource(books, sources, bookEngine) }

    private val localSource: LocalTxtSource by lazy { LocalTxtSource(files, books) }

    val readingKeepsake by lazy {
        com.lektvo.reader.data.ReadingKeepsakeRepository(database, books)
    }

    val keepsakeExporter by lazy {
        com.lektvo.reader.data.keepsake.KeepsakeImageExporter(appContext)
    }

    val readingMemory by lazy {
        com.lektvo.reader.data.ReadingMemoryRepository(
            db = database,
            books = books,
            local = localSource,
            cache = chapterCache,
            onRangesChanged = { bookId ->
                serialNurture.recalculate(bookId)
                assistantRef?.invalidateStale(bookId)
            },
            onChapterRangeChanged = { bookId, chapterKey ->
                serialNurture.recalculate(bookId)
                assistantRef?.invalidateStale(bookId, chapterKey)
            },
            onReunion = { bookId, round, record, chapterTitle, occurredAt ->
                readingKeepsake.onReunion(bookId, round, record.id, record.keywords, chapterTitle, occurredAt)
            },
            onSessionRecorded = { bookId, round, chapterTitle, occurredAt, previousEndedAt ->
                readingKeepsake.onSessionRecorded(bookId, round, chapterTitle, occurredAt, previousEndedAt)
            },
        )
    }

    val readingAssistant: com.lektvo.reader.data.ReadingAssistantRepository by lazy {
        com.lektvo.reader.data.ReadingAssistantRepository(
            db = database,
            books = books,
            memory = readingMemory,
            settings = settings,
            secrets = assistantSecrets,
            client = assistantClient,
        ).also { assistantRef = it }
    }

    val serialNurture by lazy {
        com.lektvo.reader.data.SerialNurtureRepository(database, books)
    }

    val nurtureCoordinator by lazy {
        com.lektvo.reader.data.nurture.NurtureCheckCoordinator(
            books = books,
            sources = sources,
            cacheManager = cacheManager,
            nurture = serialNurture,
            notifier = com.lektvo.reader.data.nurture.AndroidNurtureNotifier(appContext),
            scheduler = com.lektvo.reader.data.nurture.AndroidNurtureScheduler(appContext),
        )
    }

    /** 阅读器唯一入口：本地书走文件，网络书走缓存优先（design.md D4）。 */
    val contentSource: BookContentSource by lazy {
        BookContentSource(
            local = localSource,
            cached = CachedChapterSource(
                cache = chapterCache,
                remote = netChapters,
                onCached = { chapter, chars -> books.recordChapterCached(chapter.bookId, chapter.ordinal, chars) },
            ),
            onForgetBook = { id -> localSource.forgetBook(id) },
        )
    }

    /**
     * 来自 `legado://import/...` 的待处理链接。Activity 侧只负责塞进来，
     * 具体导航由 NavHost 消费后清空——避免把 Intent 逻辑散到每个界面。
     */
    private val pendingLegadoLink = MutableStateFlow<String?>(null)

    val legadoLink: StateFlow<String?> = pendingLegadoLink.asStateFlow()

    fun offerLegadoLink(link: String) {
        pendingLegadoLink.value = link
    }

    fun consumeLegadoLink() {
        pendingLegadoLink.value = null
    }

    /** 来自养书达标通知等站内跳转的待打开书籍 ID。 */
    private val pendingOpenBookId = MutableStateFlow<String?>(null)

    val openBookId: StateFlow<String?> = pendingOpenBookId.asStateFlow()

    fun offerOpenBook(bookId: String) {
        pendingOpenBookId.value = bookId
    }

    fun consumeOpenBook() {
        pendingOpenBookId.value = null
    }

    fun cleanupStaging() {
        files.clearStaging()
    }
}
