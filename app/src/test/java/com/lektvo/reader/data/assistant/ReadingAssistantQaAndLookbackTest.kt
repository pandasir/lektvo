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
import com.lektvo.reader.data.db.TextAnchor
import com.lektvo.reader.data.settingsDataStore
import com.lektvo.reader.data.source.ChapterCache
import com.lektvo.reader.domain.assistant.AssistantAvailability
import com.lektvo.reader.domain.assistant.AssistantConfig
import com.lektvo.reader.domain.assistant.AssistantProviderKind
import com.lektvo.reader.domain.assistant.EvidenceChunk
import com.lektvo.reader.domain.assistant.NO_EVIDENCE_MESSAGE
import com.lektvo.reader.domain.assistant.RawCitation
import com.lektvo.reader.domain.assistant.RawQaResponse
import com.lektvo.reader.domain.assistant.RawSummaryResponse
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.memory.TextRange
import com.lektvo.reader.domain.memory.chapterFingerprint
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReadingAssistantQaAndLookbackTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: LektvoDatabase
    private lateinit var files: BookFiles
    private lateinit var books: BookRepository
    private lateinit var cache: ChapterCache
    private lateinit var memory: ReadingMemoryRepository
    private lateinit var settings: SettingsStore
    private lateinit var stubClient: StubQaAssistantClient
    private lateinit var assistant: ReadingAssistantRepository

    private val bookId = "book-qa"
    private val ch1Text = "第三十六章：他从怀中取出一枚残缺的玉佩，放在少年手中，叮嘱他务必保管好。"
    private val ch2Prefix = "第三百零一章前文：少年沿着石阶走入山门，回头望了一眼远方的云海。"
    private val ch2UnreadTail = "第三百零一章未读后文：掌门宣布那枚玉佩乃是东海龙宫遗物，老者早已前往北境。"
    private val ch2FullText = ch2Prefix + ch2UnreadTail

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
        stubClient = StubQaAssistantClient()
        assistant = ReadingAssistantRepository(
            db = db,
            books = books,
            memory = memory,
            settings = settings,
            secrets = InMemoryAssistantSecretStore(),
            client = stubClient,
        )
        settings.updateAssistantConfig { it.copy(providerKind = AssistantProviderKind.ON_DEVICE) }
        settings.confirmAndEnableAssistant()

        val chapters = listOf(
            Chapter(bookId, 0, "第三十六章 故人", -1, -1, ch1Text.length, "https://example.com/36"),
            Chapter(bookId, 1, "第三百零一章 山门", -1, -1, ch2FullText.length, "https://example.com/301"),
        )
        books.insertRemoteBook(
            book = Book(
                id = bookId,
                title = "青山旧事",
                author = "佚名",
                sourceFileName = "",
                encoding = TextEncoding.UTF8,
                totalChars = ch1Text.length + ch2FullText.length,
                chapterCount = 2,
                createdAt = 1L,
                lastOpenedAt = 10L,
                sourceId = "s1",
                sourceBookUrl = "https://example.com/b",
            ),
            chapters = chapters,
            chapterIndex = 1,
            charOffset = ch2Prefix.length,
        )
        cache.write(bookId, "https://example.com/36", ch1Text)
        cache.write(bookId, "https://example.com/301", ch2FullText)
        memory.recordVisible(chapters[0], chapterFingerprint(ch1Text), TextRange(0, ch1Text.length))
        memory.recordVisible(chapters[1], chapterFingerprint(ch2FullText), TextRange(0, ch2Prefix.length))
    }

    @After
    fun tearDown() {
        db.close()
        cache.clear(bookId)
    }

    @Test
    fun interceptsUnsupportedClaimsFabricatedQuotesAndOutOfBoundsQuotes() = runTest {
        // 1. 无依据结论（citations 为空）
        stubClient.nextQa = RawQaResponse(
            answer = "老者其实已经去了北境。",
            citations = emptyList(),
        )
        val unsupported = assistant.askQuestion(bookId, "老者去哪了？")
        assertFalse(unsupported.grounded)
        assertEquals(NO_EVIDENCE_MESSAGE, unsupported.answer)
        assertTrue(unsupported.citations.isEmpty())

        // 2. 伪造引文（引文不在片段中）
        stubClient.nextQa = RawQaResponse(
            answer = "玉佩来自东海龙宫。",
            citations = listOf(RawCitation("E1", "玉佩乃是东海龙宫遗物")),
        )
        val fabricated = assistant.askQuestion(bookId, "玉佩是什么来历？")
        assertFalse(fabricated.grounded)
        assertEquals(NO_EVIDENCE_MESSAGE, fabricated.answer)
        assertTrue(fabricated.citations.isEmpty())

        // 3. 跨界片段（引用未读后半章内容或不存在的 evidenceId）
        stubClient.nextQa = RawQaResponse(
            answer = "掌门宣布老者早已前往北境。",
            citations = listOf(
                RawCitation("E2", "老者早已前往北境"),
                RawCitation("E99", "残缺的玉佩"),
            ),
        )
        val outOfBounds = assistant.askQuestion(bookId, "掌门宣布了什么？")
        assertFalse(outOfBounds.grounded)
        assertEquals(NO_EVIDENCE_MESSAGE, outOfBounds.answer)
        assertTrue(outOfBounds.citations.isEmpty())
    }

    @Test
    fun downgradesHallucinatedInlineQuoteToVerifiedQuotesOnly() = runTest {
        stubClient.nextQa = RawQaResponse(
            answer = "文中提到「老者留下了一封密信」并把玉佩交给了少年。",
            citations = listOf(RawCitation("E1", "取出一枚残缺的玉佩，放在少年手中")),
        )
        val result = assistant.askQuestion(bookId, "玉佩给了谁？")
        assertTrue(result.grounded)
        assertTrue(result.fallbackQuotesOnly)
        assertFalse(result.answer.contains("密信"))
        assertTrue(result.answer.contains("取出一枚残缺的玉佩，放在少年手中"))
        assertEquals(1, result.citations.size)
    }

    @Test
    fun verifiedCitationOpensTemporaryLookbackWithoutAlteringFormalProgress() = runTest {
        stubClient.nextQa = RawQaResponse(
            answer = "第三十六章中，他从怀中取出一枚残缺的玉佩放在少年手中。",
            citations = listOf(RawCitation("E1", "取出一枚残缺的玉佩，放在少年手中")),
        )
        val answer = assistant.askQuestion(bookId, "玉佩上一次出现在哪里？")
        assertTrue(answer.grounded)
        assertFalse(answer.fallbackQuotesOnly)
        assertEquals(1, answer.citations.size)

        val citation = answer.citations.single()
        val target = assistant.resolveCitationForLookback(bookId, citation)
        assertNotNull(target)
        assertEquals(0, target!!.first)
        assertEquals(ch1Text.indexOf("取出一枚残缺的玉佩"), target.second)

        // 通过 ReadingMemoryRepository.passage 回看原文
        val anchor = TextAnchor(
            chapterKey = citation.chapterKey,
            chapterTitle = citation.chapterTitle,
            chapterOrdinal = citation.chapterOrdinal,
            fingerprint = citation.fingerprint,
            start = citation.start,
            endExclusive = citation.endExclusive,
            excerpt = citation.quote,
            before = "",
            after = "",
        )
        val passage = memory.passage(bookId, anchor)
        assertNotNull(passage)
        assertEquals("第三十六章 故人", passage!!.chapter.title)

        // 回看结束后，正式阅读进度仍停留在第 301 章原位，未被改写
        val progress = books.progress(bookId)
        assertEquals(1, progress?.chapterOrdinal)
        assertEquals(ch2Prefix.length, progress?.charOffset)
    }

    private class StubQaAssistantClient : AssistantClient {
        var nextQa = RawQaResponse("", emptyList())
        override suspend fun checkAvailability(config: AssistantConfig, apiKey: String?) = AssistantAvailability.Available("ok")
        override suspend fun generateChapterSummary(
            config: AssistantConfig,
            apiKey: String?,
            chapterTitle: String,
            evidence: List<EvidenceChunk>,
            knownAliases: Map<String, List<String>>,
        ) = RawSummaryResponse("", emptyList())

        override suspend fun answerQuestion(
            config: AssistantConfig,
            apiKey: String?,
            question: String,
            evidence: List<EvidenceChunk>,
            knownAliases: Map<String, List<String>>,
        ) = nextQa
    }
}
