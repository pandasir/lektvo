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
import com.lektvo.reader.domain.assistant.AssistantProviderKind
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.memory.TextRange
import com.lektvo.reader.domain.memory.chapterFingerprint
import com.lektvo.reader.domain.memory.memoryKey
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReadingAssistantEvidenceTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: LektvoDatabase
    private lateinit var files: BookFiles
    private lateinit var books: BookRepository
    private lateinit var cache: ChapterCache
    private lateinit var memory: ReadingMemoryRepository
    private lateinit var settings: SettingsStore
    private lateinit var server: MockWebServer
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
        server = MockWebServer().also { it.start() }

        val client = CompositeAssistantClient(
            remote = OpenAiCompatibleAssistantClient(OkHttpClient()),
        )
        assistant = ReadingAssistantRepository(
            db = db,
            books = books,
            memory = memory,
            settings = settings,
            secrets = InMemoryAssistantSecretStore("sk-test-secret"),
            client = client,
        )
        settings.updateAssistantConfig {
            it.copy(
                providerKind = AssistantProviderKind.OPENAI_COMPATIBLE,
                endpoint = server.url("/v1").toString(),
                modelName = "test-model",
                timeoutSeconds = 10,
            )
        }
        settings.confirmAndEnableAssistant()
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
        cache.clear("book-spoiler")
    }

    @Test
    fun mockServerReceivesOnlyReadRangesAndNeverSkippedHalfChapterOrPersonalNotes() = runTest {
        val ch1Text = "第一章已读内容：陈平安在小镇渡口收下了一枚残缺玉佩，老人叮嘱他妥善保管。"
        val ch2SkippedText = "第二章被跳过的内容：这里隐藏着幕后黑手燕王的真正身份，绝不能剧透。"
        val ch3Prefix = "第三百零一章前半段：" + "陈平安沿着官道前行，天色渐晚，远处山门灯火微明。".repeat(25)
        assertTrue("prefix should be >= 582 chars", ch3Prefix.length >= 582)
        val readBoundary = 582
        val ch3SpoilerTail = "后半章剧透真相：原来老者早已在北境陨落，玉佩藏着开启秘境的钥匙。"
        val ch3FullText = ch3Prefix.substring(0, readBoundary) + ch3SpoilerTail

        val chapters = listOf(
            Chapter("book-spoiler", 0, "第一章 渡口", -1, -1, ch1Text.length, "https://example.com/c1"),
            Chapter("book-spoiler", 1, "第二章 暗潮", -1, -1, ch2SkippedText.length, "https://example.com/c2"),
            Chapter("book-spoiler", 2, "第三百零一章 山门", -1, -1, ch3FullText.length, "https://example.com/c3"),
        )
        books.insertRemoteBook(
            book = Book(
                id = "book-spoiler",
                title = "青山旧事",
                author = "佚名",
                sourceFileName = "",
                encoding = TextEncoding.UTF8,
                totalChars = ch1Text.length + ch2SkippedText.length + ch3FullText.length,
                chapterCount = 3,
                createdAt = 1L,
                lastOpenedAt = 10L,
                sourceId = "src1",
                sourceBookUrl = "https://example.com/b1",
            ),
            chapters = chapters,
            chapterIndex = 2,
            charOffset = readBoundary,
        )
        cache.write("book-spoiler", "https://example.com/c1", ch1Text)
        cache.write("book-spoiler", "https://example.com/c2", ch2SkippedText)
        cache.write("book-spoiler", "https://example.com/c3", ch3FullText)

        // 只记录第 1 章全章与第 3 章前 582 字；第 2 章完全跳过
        memory.recordVisible(chapters[0], chapterFingerprint(ch1Text), TextRange(0, ch1Text.length))
        memory.recordVisible(chapters[2], chapterFingerprint(ch3FullText), TextRange(0, readBoundary))

        // 保存私人留意（含猜想）和私人眉批，均不得发送给模型
        val anchor = TextAnchor(
            chapterKey = chapters[0].memoryKey(),
            chapterTitle = chapters[0].title,
            chapterOrdinal = 0,
            fingerprint = chapterFingerprint(ch1Text),
            start = 18,
            endExclusive = 22,
            excerpt = "残缺玉佩",
            before = "收下了一枚",
            after = "，老人叮嘱",
        )
        memory.save(
            ReadingMemoryEntity(
                id = "clue-1",
                bookId = "book-spoiler",
                round = 1,
                anchor = anchor,
                kind = "CLUE",
                keywords = "陈平安, 平安",
                category = "人物",
                note = "私人猜想：这枚玉佩肯定和皇室血脉有关",
                reminders = true,
                interval = 10,
                archivedAt = null,
                createdAt = 2L,
                updatedAt = 2L,
            ),
            editing = false,
        )
        memory.save(
            ReadingMemoryEntity(
                id = "note-1",
                bookId = "book-spoiler",
                round = 1,
                anchor = anchor,
                kind = "ANNOTATION",
                keywords = "",
                category = "其他",
                note = "私人眉批：作者这里埋了大伏笔",
                reminders = false,
                interval = 1,
                archivedAt = null,
                createdAt = 3L,
                updatedAt = 3L,
            ),
            editing = false,
        )

        val mockAnswer = """{"choices":[{"message":{"content":"{\"answer\":\"已读内容中暂未找到依据\",\"citations\":[]}"}}]}"""
        server.enqueue(MockResponse().setResponseCode(200).setBody(mockAnswer))

        assistant.askQuestion("book-spoiler", "老者后来去了哪里？")

        val recorded = server.takeRequest()
        val body = recorded.body.readUtf8()

        // 应包含：第 1 章已读正文、第 3 章前 582 字、本次问题、以及已确认的人物别名关键词
        assertTrue(body.contains("陈平安在小镇渡口收下了一枚残缺玉佩"))
        assertTrue(body.contains("第三百零一章前半段"))
        assertTrue(body.contains("老者后来去了哪里？"))
        assertTrue(body.contains("平安"))

        // 绝不能包含：跳过章节、第 3 章 582 字之后的剧透后文、私人猜想、私人眉批
        assertFalse(body.contains("幕后黑手燕王"))
        assertFalse(body.contains("老者早已在北境陨落"))
        assertFalse(body.contains("开启秘境的钥匙"))
        assertFalse(body.contains("皇室血脉有关"))
        assertFalse(body.contains("作者这里埋了大伏笔"))
    }
}
