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
import com.lektvo.reader.data.db.ReadingMemoryEntity
import com.lektvo.reader.data.db.TextAnchor
import com.lektvo.reader.data.settingsDataStore
import com.lektvo.reader.data.source.ChapterCache
import com.lektvo.reader.domain.assistant.AssistantAvailability
import com.lektvo.reader.domain.assistant.AssistantConfig
import com.lektvo.reader.domain.assistant.AssistantProviderKind
import com.lektvo.reader.domain.assistant.EvidenceChunk
import com.lektvo.reader.domain.assistant.RawCharacterEntry
import com.lektvo.reader.domain.assistant.RawCitation
import com.lektvo.reader.domain.assistant.RawQaResponse
import com.lektvo.reader.domain.assistant.RawStatement
import com.lektvo.reader.domain.assistant.RawSummaryResponse
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.memory.TextRange
import com.lektvo.reader.domain.memory.chapterFingerprint
import com.lektvo.reader.domain.memory.memoryKey
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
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
class ReadingAssistantIncrementalSummaryTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: LektvoDatabase
    private lateinit var files: BookFiles
    private lateinit var books: BookRepository
    private lateinit var cache: ChapterCache
    private lateinit var memory: ReadingMemoryRepository
    private lateinit var settings: SettingsStore
    private lateinit var fakeClient: FakeCountingAssistantClient
    private lateinit var assistant: ReadingAssistantRepository

    @Before
    fun setUp() = kotlinx.coroutines.runBlocking {
        context.settingsDataStore.edit { it.clear() }
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        files = BookFiles(context).also { it.ensureRoots() }
        books = BookRepository(db, files)
        cache = ChapterCache(files)
        memory = ReadingMemoryRepository(db, books, LocalTxtSource(files, books), cache)
        settings = SettingsStore(context)
        fakeClient = FakeCountingAssistantClient()
        assistant = ReadingAssistantRepository(
            db = db,
            books = books,
            memory = memory,
            settings = settings,
            secrets = InMemoryAssistantSecretStore(),
            client = fakeClient,
        )
        settings.updateAssistantConfig { it.copy(providerKind = AssistantProviderKind.ON_DEVICE) }
        settings.confirmAndEnableAssistant()
    }

    @After
    fun tearDown() {
        db.close()
        cache.clear("book-inc")
    }

    @Test
    fun incrementalSummaryReusesCachedResultsAndOnlyInvalidatesRevisedChapter() = runTest {
        val ch1Text = "第一章：陈平安在渡口告别先生，背起竹箱踏上北行之路，临行前得到一枚残缺玉佩。"
        val ch2Text = "第二章：途中遇到剑客宁姚，两人约定前往倒悬山寻找失踪的师兄。"
        val ch2Revised = "第二章（修订版）：途中遇到剑客宁姚，她告知陈平安必须先去剑气长城报信。"

        val chapters = listOf(
            Chapter("book-inc", 0, "第一章 离乡", -1, -1, ch1Text.length, "https://example.com/1"),
            Chapter("book-inc", 1, "第二章 同行", -1, -1, ch2Text.length, "https://example.com/2"),
        )
        books.insertRemoteBook(
            book = Book(
                id = "book-inc",
                title = "剑来",
                author = "烽火",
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
        cache.write("book-inc", "https://example.com/1", ch1Text)
        cache.write("book-inc", "https://example.com/2", ch2Text)
        memory.recordVisible(chapters[0], chapterFingerprint(ch1Text), TextRange(0, ch1Text.length))
        memory.recordVisible(chapters[1], chapterFingerprint(ch2Text), TextRange(0, ch2Text.length))

        // 首次生成：两章各调用一次模型
        val first = assistant.generateIncrementalOverview("book-inc")
        assertEquals(2, first.summaries.size)
        assertEquals(listOf("第一章 离乡", "第二章 同行"), fakeClient.summarizedTitles)
        assertTrue(first.characters.any { it.name == "陈平安" })
        assertTrue(first.goals.any { it.text.contains("倒悬山") })
        assertTrue(first.openThreads.any { it.text.contains("玉佩") })

        // 重复打开：复用有效结果，模型调用次数为 0
        fakeClient.summarizedTitles.clear()
        val second = assistant.generateIncrementalOverview("book-inc")
        assertEquals(2, second.summaries.size)
        assertTrue(fakeClient.summarizedTitles.isEmpty())

        // 修订第 2 章正文并重新阅读该章
        cache.write("book-inc", "https://example.com/2", ch2Revised)
        memory.recordVisible(chapters[1], chapterFingerprint(ch2Revised), TextRange(0, ch2Revised.length))
        assistant.invalidateStale("book-inc")

        // 第 1 章摘要仍有效保留，第 2 章已失效
        val afterInvalidate = assistant.loadValidOverview("book-inc")
        assertEquals(1, afterInvalidate.summaries.size)
        assertEquals("第一章 离乡", afterInvalidate.summaries.single().chapterTitle)

        // 再次增量生成：仅重新生成第 2 章，不重算第 1 章
        val third = assistant.generateIncrementalOverview("book-inc")
        assertEquals(2, third.summaries.size)
        assertEquals(listOf("第二章 同行"), fakeClient.summarizedTitles)
        assertTrue(third.goals.any { it.text.contains("剑气长城") })
    }

    @Test
    fun clearBookAndRegenerateSingleChapterPreservesPersonalRecords() = runTest {
        val ch1Text = "第一章：少年收下残缺玉佩，启程寻师。"
        val ch2Text = "第二章：在渡口遇见老船夫。"
        val chapters = listOf(
            Chapter("book-inc", 0, "第一章", -1, -1, ch1Text.length, "https://example.com/1"),
            Chapter("book-inc", 1, "第二章", -1, -1, ch2Text.length, "https://example.com/2"),
        )
        books.insertRemoteBook(
            book = Book(
                id = "book-inc",
                title = "青山旧事",
                author = null,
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
        )
        cache.write("book-inc", "https://example.com/1", ch1Text)
        cache.write("book-inc", "https://example.com/2", ch2Text)
        memory.recordVisible(chapters[0], chapterFingerprint(ch1Text), TextRange(0, ch1Text.length))
        memory.recordVisible(chapters[1], chapterFingerprint(ch2Text), TextRange(0, ch2Text.length))
        memory.save(
            ReadingMemoryEntity(
                id = "m-keep",
                bookId = "book-inc",
                round = 1,
                anchor = TextAnchor(
                    chapters[0].memoryKey(), chapters[0].title, 0, chapterFingerprint(ch1Text),
                    7, 11, "残缺玉佩", "少年收下", "，启程寻师",
                ),
                kind = "CLUE",
                keywords = "玉佩",
                category = "物品",
                note = "我的私人猜想",
                reminders = true,
                interval = 1,
                archivedAt = null,
                createdAt = 1L,
                updatedAt = 1L,
            ),
            editing = false,
        )

        assistant.generateIncrementalOverview("book-inc")
        assistant.clearBook("book-inc")

        // 清理后书童记录为空，但私人留意仍在
        assertTrue(assistant.loadValidOverview("book-inc").summaries.isEmpty())
        assertEquals(1, db.readingMemoryDao().records("book-inc", 1).size)

        // 仅重新生成第 1 章
        fakeClient.summarizedTitles.clear()
        val regenerated = assistant.generateIncrementalOverview("book-inc", targetChapterKey = chapters[0].memoryKey())
        assertEquals(1, regenerated.summaries.size)
        assertEquals(listOf("第一章"), fakeClient.summarizedTitles)
        assertEquals(1, db.readingMemoryDao().records("book-inc", 1).size)
    }

    private class FakeCountingAssistantClient : AssistantClient {
        val summarizedTitles = mutableListOf<String>()

        override suspend fun checkAvailability(config: AssistantConfig, apiKey: String?) =
            AssistantAvailability.Available("ok")

        override suspend fun generateChapterSummary(
            config: AssistantConfig,
            apiKey: String?,
            chapterTitle: String,
            evidence: List<EvidenceChunk>,
            knownAliases: Map<String, List<String>>,
        ): RawSummaryResponse {
            summarizedTitles += chapterTitle
            val chunk = evidence.first()
            return when {
                chunk.text.contains("残缺玉佩") -> RawSummaryResponse(
                    summary = "陈平安离乡北行并得到残缺玉佩。",
                    citations = listOf(RawCitation(chunk.id, "得到一枚残缺玉佩").takeIf { chunk.text.contains("得到一枚残缺玉佩") }
                        ?: RawCitation(chunk.id, "残缺玉佩")),
                    characters = listOf(
                        RawCharacterEntry(
                            name = "陈平安",
                            status = "背起竹箱踏上北行之路",
                            citations = listOf(RawCitation(chunk.id, chunk.text.take(10))),
                        ),
                    ),
                    openThreads = listOf(
                        RawStatement("残缺玉佩的来历尚未揭晓", listOf(RawCitation(chunk.id, "残缺玉佩"))),
                    ),
                )
                chunk.text.contains("剑气长城") -> RawSummaryResponse(
                    summary = "宁姚告知需前往剑气长城报信。",
                    citations = listOf(RawCitation(chunk.id, "先去剑气长城报信")),
                    goals = listOf(
                        RawStatement("先去剑气长城报信", listOf(RawCitation(chunk.id, "先去剑气长城报信"))),
                    ),
                )
                else -> RawSummaryResponse(
                    summary = "途中与宁姚同行前往倒悬山。",
                    citations = listOf(RawCitation(chunk.id, "前往倒悬山寻找失踪的师兄")),
                    goals = listOf(
                        RawStatement("前往倒悬山寻找失踪的师兄", listOf(RawCitation(chunk.id, "前往倒悬山寻找失踪的师兄"))),
                    ),
                )
            }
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
