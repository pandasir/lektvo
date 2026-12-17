package com.lektvo.reader.data.assistant

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.BookFiles
import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.data.LocalTxtSource
import com.lektvo.reader.data.ReadingAssistantRepository
import com.lektvo.reader.data.ReadingMemoryRepository
import com.lektvo.reader.data.SettingsStore
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.settingsDataStore
import com.lektvo.reader.data.source.ChapterCache
import com.lektvo.reader.domain.assistant.AssistantAvailability
import com.lektvo.reader.domain.assistant.AssistantConfig
import com.lektvo.reader.domain.assistant.AssistantProviderKind
import com.lektvo.reader.domain.assistant.EvidenceChunk
import com.lektvo.reader.domain.assistant.RawCitation
import com.lektvo.reader.domain.assistant.RawQaResponse
import com.lektvo.reader.domain.assistant.RawSummaryResponse
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.memory.TextRange
import com.lektvo.reader.domain.memory.chapterFingerprint
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReadingAssistantRaceAndLifecycleTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: LektvoDatabase
    private lateinit var files: BookFiles
    private lateinit var books: BookRepository
    private lateinit var cache: ChapterCache
    private lateinit var memory: ReadingMemoryRepository
    private lateinit var settings: SettingsStore
    private lateinit var gateClient: GatedAssistantClient
    private lateinit var assistant: ReadingAssistantRepository

    private val bookId = "book-race"
    private val ch1Text = "第一章：少年在渡口收到一枚残缺玉佩，启程北上。"
    private val ch2Text = "第二章：行至青石镇，听闻北境风雪骤起。"

    @Before
    fun setUp() = kotlinx.coroutines.runBlocking {
        context.settingsDataStore.edit { it.clear() }
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        files = BookFiles(context).also { it.ensureRoots() }
        lateinit var assistantRef: ReadingAssistantRepository
        books = BookRepository(db, files, onBeforeDelete = { id -> assistantRef.onBookDeleted(id) })
        cache = ChapterCache(files)
        memory = ReadingMemoryRepository(
            db = db,
            books = books,
            local = LocalTxtSource(files, books),
            cache = cache,
            onRangesChanged = { id -> assistantRef.invalidateStale(id) },
        )
        settings = SettingsStore(context)
        gateClient = GatedAssistantClient()
        assistant = ReadingAssistantRepository(
            db = db,
            books = books,
            memory = memory,
            settings = settings,
            secrets = InMemoryAssistantSecretStore(),
            client = gateClient,
        )
        assistantRef = assistant

        settings.updateAssistantConfig { it.copy(providerKind = AssistantProviderKind.ON_DEVICE) }
        settings.confirmAndEnableAssistant()
        seedBook()
    }

    @After
    fun tearDown() {
        db.close()
        cache.clear(bookId)
    }

    private suspend fun seedBook() {
        val chapters = listOf(
            Chapter(bookId, 0, "第一章 渡口", -1, -1, ch1Text.length, "https://example.com/1"),
            Chapter(bookId, 1, "第二章 青石镇", -1, -1, ch2Text.length, "https://example.com/2"),
        )
        books.insertRemoteBook(
            book = Book(
                id = bookId,
                title = "青山旧事",
                author = "佚名",
                sourceFileName = "",
                encoding = TextEncoding.UTF8,
                totalChars = ch1Text.length + ch2Text.length,
                chapterCount = 2,
                createdAt = 1L,
                lastOpenedAt = 10L,
                sourceId = "s1",
                sourceBookUrl = "https://example.com/b",
            ),
            chapters = chapters,
            chapterIndex = 1,
            charOffset = ch2Text.length,
        )
        cache.write(bookId, "https://example.com/1", ch1Text)
        cache.write(bookId, "https://example.com/2", ch2Text)
        memory.recordVisible(chapters[0], chapterFingerprint(ch1Text), TextRange(0, ch1Text.length))
    }

    @Test
    fun withdrawingSupplementInvalidatesOnlySupplementedChapterSummary() = runTest {
        gateClient.gate = null // 立即放行
        // 第 2 章仅通过手动补录进入已读范围
        assertEquals(1, memory.supplement(bookId, 1, 1))
        val both = assistant.generateIncrementalOverview(bookId)
        assertEquals(2, both.summaries.size)

        // 撤回补录后，第 2 章摘要立即失效，第 1 章真实已读摘要保持有效
        memory.withdraw(bookId)
        val remaining = assistant.loadValidOverview(bookId)
        assertEquals(1, remaining.summaries.size)
        assertEquals("第一章 渡口", remaining.summaries.single().chapterTitle)
    }

    @Test
    fun clearBookWhileRequestInFlightPreventsLateWriteBack() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        gateClient.onEnter = entered
        gateClient.gate = release

        val job = async {
            runCatching { assistant.generateIncrementalOverview(bookId) }
        }
        entered.await()

        // 在模型请求尚未返回前清理本书记录
        assistant.clearBook(bookId)
        release.complete(Unit)
        job.await()

        // 迟到结果绝不能恢复已清理内容
        assertTrue(db.readingAssistantDao().listByBook(bookId, 1).isEmpty())
    }

    @Test
    fun disablingAssistantMidFlightCancelsAndRejectsLateWriteBack() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        gateClient.onEnter = entered
        gateClient.gate = release

        val job = async {
            runCatching { assistant.generateIncrementalOverview(bookId) }
        }
        entered.await()

        assistant.cancelAllActive()
        settings.disableAssistant()
        release.complete(Unit)
        job.await()

        assertTrue(db.readingAssistantDao().listByBook(bookId, 1).isEmpty())
    }

    @Test
    fun deletingBookWhileRequestInFlightPreventsLateWriteBack() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        gateClient.onEnter = entered
        gateClient.gate = release

        val job = async {
            runCatching { assistant.generateIncrementalOverview(bookId) }
        }
        entered.await()

        // 删书同时取消在途请求
        books.delete(bookId)
        release.complete(Unit)
        job.await()

        assertTrue(db.readingAssistantDao().listByBook(bookId, 1).isEmpty())
    }

    private class GatedAssistantClient : AssistantClient {
        var onEnter: CompletableDeferred<Unit>? = null
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun checkAvailability(config: AssistantConfig, apiKey: String?) =
            AssistantAvailability.Available("ok")

        override suspend fun generateChapterSummary(
            config: AssistantConfig,
            apiKey: String?,
            chapterTitle: String,
            evidence: List<EvidenceChunk>,
            knownAliases: Map<String, List<String>>,
        ): RawSummaryResponse {
            onEnter?.complete(Unit)
            // 故意忽略取消异常以模拟“网络库未及时中断导致的迟到结果”
            try {
                gate?.await()
            } catch (_: Throwable) {
                // 模拟迟到响应仍尝试返回
            }
            val chunk = evidence.first()
            return RawSummaryResponse(
                summary = "摘要：${chunk.chapterTitle}",
                citations = listOf(RawCitation(chunk.id, chunk.text.take(8))),
            )
        }

        override suspend fun answerQuestion(
            config: AssistantConfig,
            apiKey: String?,
            question: String,
            evidence: List<EvidenceChunk>,
            knownAliases: Map<String, List<String>>,
        ) = RawQaResponse("", emptyList())
    }
}
