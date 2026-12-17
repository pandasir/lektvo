package com.lektvo.reader.data.nurture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.BookFiles
import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.data.LocalTxtSource
import com.lektvo.reader.data.ReadingMemoryRepository
import com.lektvo.reader.data.SerialNurtureRepository
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.db.ReadRangeEntity
import com.lektvo.reader.data.db.ReadingSessionChapterEntity
import com.lektvo.reader.data.db.ReadingSessionEntity
import com.lektvo.reader.data.db.SourceEntity
import com.lektvo.reader.data.source.BookCacheManager
import com.lektvo.reader.data.source.BookSourceEngine
import com.lektvo.reader.data.source.ChapterCache
import com.lektvo.reader.data.source.HttpFetcher
import com.lektvo.reader.data.source.NetChapterSource
import com.lektvo.reader.data.source.RequestLimiter
import com.lektvo.reader.data.source.SourceImporter
import com.lektvo.reader.data.source.SourceRepository
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.memory.FIRST_READING_ROUND
import com.lektvo.reader.domain.memory.chapterFingerprint
import com.lektvo.reader.domain.memory.memoryKey
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.nurture.NurturePlanStatus
import com.lektvo.reader.domain.nurture.NurtureTargetKind
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V3NurtureAcceptanceTest {

    private class RecordingNotifier : NurtureNotifier {
        val events = mutableListOf<String>()
        override fun canNotify(): Boolean = true
        override fun notifyReached(bookId: String, bookTitle: String, planRound: Int, accumulatedChapters: Int): Boolean {
            events += "round=$planRound,chapters=$accumulatedChapters"
            return true
        }
        override fun cancelForBook(bookId: String) = Unit
    }

    private class NoOpScheduler : NurtureScheduler {
        override fun schedulePeriodicCheck(intervalHours: Long) = Unit
        override fun cancelPeriodicCheck() = Unit
        override fun isScheduled(): Boolean = false
    }

    private lateinit var server: MockWebServer
    private lateinit var db: LektvoDatabase
    private lateinit var books: BookRepository
    private lateinit var cache: ChapterCache
    private lateinit var memory: ReadingMemoryRepository
    private lateinit var nurture: SerialNurtureRepository
    private lateinit var notifier: RecordingNotifier
    private lateinit var coordinator: NurtureCheckCoordinator
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val files = BookFiles(context)
        books = BookRepository(db, files)
        cache = ChapterCache(files)
        nurture = SerialNurtureRepository(db, books)
        memory = ReadingMemoryRepository(
            db = db,
            books = books,
            local = LocalTxtSource(files, books),
            cache = cache,
            onRangesChanged = { nurture.recalculate(it) },
        )
        val fetcher = HttpFetcher(HttpFetcher.defaultClient(), RequestLimiter(defaultIntervalMs = 0))
        val sources = SourceRepository(db, SourceImporter(db.sourceDao()), fetcher)
        val engine = BookSourceEngine(fetcher)
        val cacheManager = BookCacheManager(books, sources, cache, NetChapterSource(books, sources, engine), engine, nurture)
        notifier = RecordingNotifier()
        coordinator = NurtureCheckCoordinator(books, sources, cacheManager, nurture, notifier, NoOpScheduler())
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
    }

    @Test
    fun fullFiftyChapterRecapReadAndSecondRoundJourney() = runTest {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val ruleJson = """{"bookSourceUrl":"$baseUrl","bookSourceName":"源","enabled":true,"ruleToc":{"chapterList":"#toc li a","chapterName":"text","chapterUrl":"href"}}"""
        db.sourceDao().upsert(SourceEntity(baseUrl, "BOOK", "源", null, true, false, ruleJson, 1L))

        val initialChapters = (0 until 24).map { idx ->
            Chapter("book50", idx, "第${idx + 1}章", -1, -1, 1000, "$baseUrl/c$idx")
        }
        books.insertRemoteBook(
            Book("book50", "归舟", "作者", "remote", TextEncoding.UTF8, 24_000, 24, 1L, 1L, baseUrl, "$baseUrl/book", 1),
            initialChapters,
        )
        val ch0Text = "船行江上，雾色渐浓。".repeat(100)
        cache.write("book50", "$baseUrl/c0", ch0Text)
        books.recordChapterCached("book50", 0, ch0Text.length)
        books.saveProgress("book50", 0, 100, "$baseUrl/c0")

        // 记录有效阅读会话以便前情回顾可用
        db.readingSessionDao().save(ReadingSessionEntity("s1", "book50", FIRST_READING_ROUND, 300_000L, 1000L, 5000L, 1, 300_000L))
        db.readingSessionDao().saveChapter(
            ReadingSessionChapterEntity("s1", initialChapters[0].memoryKey(), chapterFingerprint(ch0Text), 0, ch0Text.length, 1),
        )

        // 第一轮：设目标 50 章，当前已有 23 章未读
        val round1Start = nurture.startOrEditPlan("book50", NurtureTargetKind.CHAPTERS, 50L, reminderEnabled = true, now = 10_000L)
        assertEquals(23, round1Start.accumulatedChapters)
        assertEquals(27, round1Start.remainingChapters())

        // 目录更新到 51 章（第 1 章之后恰好 50 章）
        var totalRemoteChapters = 51
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val items = (0 until totalRemoteChapters).joinToString("") { idx ->
                    """<li><a href="$baseUrl/c$idx">第${idx + 1}章</a></li>"""
                }
                return MockResponse().setBody("<html><body><ul id=\"toc\">$items</ul></body></html>")
            }
        }

        // 达标并提醒一次
        assertEquals(CheckOutcome.REACHED_NOTIFIED, coordinator.checkBook("book50", now = 20_000L))
        // 再次刷新不重复提醒
        assertEquals(CheckOutcome.REACHED_SILENT, coordinator.checkBook("book50", now = 30_000L))
        assertEquals(listOf("round=1,chapters=50"), notifier.events)

        // 前情回顾可用
        val recap = memory.recap("book50", now = 40_000L)
        assertNotNull(recap)
        assertEquals(1, recap!!.segments.size)

        // 读完这 50 章
        val currentChapters = books.chapters("book50")
        for (idx in 1..50) {
            if (currentChapters[idx].charCount == 0) {
                books.recordChapterCached("book50", idx, 1000)
            }
            db.readingMemoryDao().insertRange(
                ReadRangeEntity("book50", FIRST_READING_ROUND, currentChapters[idx].memoryKey(), "fp$idx", false, 0, 1000),
            )
        }
        books.saveProgress("book50", 50, 1000, currentChapters[50].remoteUrl)
        val afterReading = nurture.recalculate("book50", now = 50_000L)!!
        assertEquals(0, afterReading.accumulatedChapters)

        // 开启第二轮：目标 10 章
        val round2 = nurture.startNewRound("book50", NurtureTargetKind.CHAPTERS, 10L, reminderEnabled = true, now = 60_000L)
        assertEquals(2, round2.planRound)
        assertEquals(50, round2.startOrdinal)
        assertEquals(NurturePlanStatus.ACTIVE, round2.status)

        // 新增 10 章（总 61 章），第二轮达标并提醒一次
        totalRemoteChapters = 61
        assertEquals(CheckOutcome.REACHED_NOTIFIED, coordinator.checkBook("book50", now = 70_000L))

        val allRounds = nurture.plansForBook("book50")
        assertEquals(2, allRounds.size)
        // 第 1 轮：目标 50 章，提醒 1 次
        assertEquals(1, allRounds[0].planRound)
        assertEquals(50L, allRounds[0].targetValue)
        assertEquals(1, allRounds[0].notifyCount)
        // 第 2 轮：目标 10 章，提醒 1 次
        assertEquals(2, allRounds[1].planRound)
        assertEquals(10L, allRounds[1].targetValue)
        assertEquals(1, allRounds[1].notifyCount)
        assertEquals(listOf("round=1,chapters=50", "round=2,chapters=10"), notifier.events)
    }
}
