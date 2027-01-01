package com.lektvo.reader.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.db.ReadingMemoryEntity
import com.lektvo.reader.data.source.ChapterCache
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.memory.TextRange
import com.lektvo.reader.domain.memory.chapterFingerprint
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReadingMemoryRepositoryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java).build()
    private val files = BookFiles(context).also { it.ensureRoots() }
    private val books = BookRepository(db, files)
    private val cache = ChapterCache(files)
    private val memory = ReadingMemoryRepository(db, books, LocalTxtSource(files, books), cache)

    @After fun closeDb() = db.close()

    @Test
    fun searchStopsAtSelectionAndSkipsUnconfirmedAndMissingText() = runTest {
        val texts = listOf("玉佩缺失", "玉佩未读", "玉佩旧事", "玉佩与玉佩随后玉佩")
        val chapters = seed("remote", texts, remote = true)
        mark(chapters[0], texts[0])
        mark(chapters[2], texts[2])
        mark(chapters[3], texts[3])
        cache.remove("remote", chapters[0].remoteUrl!!)
        val batches = memory.search(chapters[3], 3, "玉佩").toList()
        assertTrue(batches.any { it.incomplete })
        val matches = batches.flatMap { it.matches }
        assertEquals(listOf(3, 2), matches.map { it.chapter.ordinal })
        assertEquals("玉佩与", matches[0].snippet)
        val origin = chapters[3]
        val boundary = ReadingMemoryRepository.SearchBoundary(origin, 3)
        assertEquals("玉佩与", memory.passage(origin.bookId, matches[0].anchor, boundary)?.text)
        val older = memory.passage(origin.bookId, matches[1].anchor, boundary)!!
        val next = memory.adjacent(older, true)!!
        assertEquals("玉佩与", next.text)
        assertNull(memory.adjacent(next, true))
        assertEquals(1, memory.search(chapters[3], 3, "玉佩").first { it.matches.isNotEmpty() }.matches.size)
    }

    @Test
    fun searchNeverJoinsReadRangesAcrossAGap() = runTest {
        val texts = listOf("玉佩甲玉佩乙玉佩", "终章")
        val chapters = seed("ranges", texts)
        for (range in listOf(TextRange(0, 4), TextRange(5, 8))) mark(chapters[0], texts[0], range)
        val hits = memory.search(chapters[1], 0, "玉佩").toList().flatMap { it.matches }
        assertEquals(listOf(6, 0), hits.map { it.anchor.start })
        assertEquals(listOf("乙玉佩", "玉佩甲玉"), hits.map { it.snippet })
        val changedQuery = memory.search(chapters[1], 0, "甲").toList().flatMap { it.matches }
        assertEquals(listOf(2), changedQuery.map { it.anchor.start })
    }

    @Test
    fun deletingDuringSearchDiscardsRemainingBatches() = runTest {
        val texts = List(4) { "玉佩" }
        val chapters = seed("deleted", texts)
        for (chapter in chapters) mark(chapter, texts[chapter.ordinal])
        val received = mutableListOf<Int>()
        memory.search(chapters.last(), 0, "玉佩").collect { batch ->
            received.addAll(batch.matches.map { it.chapter.ordinal })
            books.delete("deleted")
        }
        assertEquals(listOf(2), received)
        assertTrue(db.readingMemoryDao().ranges("deleted", 1).isEmpty())
    }

    @Test
    fun missingCachedChapterDoesNotRequestTheSource() = runTest {
        MockWebServer().use { server ->
            val texts = listOf("旧有玉佩。", "另有玉佩。", "眼前的玉佩。")
            val chapters = seed("offline", texts, remote = true, baseUrl = server.url("/chapters/").toString())
            mark(chapters[0], texts[0])
            mark(chapters[1], texts[1])
            cache.remove("offline", chapters[1].remoteUrl!!)
            val batches = memory.search(chapters[2], 0, "玉佩").toList()
            assertEquals(0, server.requestCount)
            assertTrue(batches.any { it.incomplete })
            assertEquals(0, batches.flatMap { it.matches }.single().chapter.ordinal)
        }
    }

    @Test
    fun withdrawKeepsOverlappingAutomaticHistoryAndDoesNotFillGaps() = runTest {
        val texts = listOf("前有玉佩后有玉佩", "跳过玉佩", "又见玉佩")
        val chapters = seed("local", texts)
        mark(chapters[0], texts[0], TextRange(0, 4))
        assertEquals(1, memory.supplement("local", 0, 0))
        suspend fun hits() = memory.search(chapters[2], 0, "玉佩").toList().flatMap { it.matches }
        assertEquals(listOf(0, 0), hits().map { it.chapter.ordinal })
        memory.withdraw("local")
        assertEquals(listOf(2), hits().map { it.anchor.start })
    }

    @Test
    fun progressChangesOnlyForVerifiedExplicitResume() = runTest {
        val texts = listOf("玉佩在此。", "空缺", "再看玉佩。", "此处正式阅读。")
        val chapters = seed("progress", texts, remote = true)
        mark(chapters[0], texts[0])
        mark(chapters[2], texts[2])
        val anchor = memory.makeAnchor(chapters[2], chapterFingerprint(texts[2]), texts[2], TextRange(2, 4))
        books.saveProgress("progress", 3, 4, chapters[3].remoteUrl)
        val passage = memory.passage("progress", anchor)!!
        assertNull(memory.adjacent(passage, forward = false))
        assertEquals(4, books.progress("progress")!!.charOffset)
        assertEquals(3, books.progress("progress")!!.chapterOrdinal)
        memory.commitPosition("progress", passage, 2)
        assertEquals(2, books.progress("progress")!!.chapterOrdinal)
        assertEquals(2, books.progress("progress")!!.charOffset)
        cache.remove("progress", chapters[2].remoteUrl!!)
        assertTrue(runCatching { memory.commitPosition("progress", passage, 3) }.isFailure)
        assertEquals(2, books.progress("progress")!!.charOffset)
    }

    @Test
    fun nestedReviewLeavesTheExactFormalOffsetAndStopsAtUnreadChapter() = runTest {
        val text = "山间旧事，留下玉佩。"
        val chapters = seed("nested", List(826) { text })
        val origin = chapters[825]
        mark(chapters[124], text)
        mark(chapters[125], text)
        books.saveProgress(origin.bookId, origin.ordinal, 6)
        val anchor = memory.makeAnchor(chapters[125], chapterFingerprint(text), text, TextRange(7, 9))
        val review = memory.passage(origin.bookId, anchor)!!
        assertEquals(125, review.chapter.ordinal)
        val previous = memory.adjacent(review, forward = false)!!
        assertEquals(124, previous.chapter.ordinal)
        assertNull(memory.adjacent(previous, forward = false))
        assertEquals(825, books.progress(origin.bookId)!!.chapterOrdinal)
        assertEquals(6, books.progress(origin.bookId)!!.charOffset)
    }

    @Test
    fun chapterIdentitySurvivesReorderAndAmbiguousRevisionKeepsOriginalExcerpt() = runTest {
        val texts = listOf("独一段玉佩留在这里。", "另有正文。")
        val chapters = seed("edition", texts, remote = true)
        val anchor = memory.makeAnchor(chapters[0], chapterFingerprint(texts[0]), texts[0], TextRange(3, 5))
        val note = record("edition", anchor)
        memory.save(note, editing = false)
        books.applyToc("edition", listOf(chapters[1].copy(ordinal = 0), chapters[0].copy(ordinal = 1)), 2, null)
        assertEquals(1, memory.passage("edition", anchor)!!.chapter.ordinal)
        val revised = "玉佩，玉佩。"
        cache.write("edition", chapters[0].remoteUrl!!, revised)
        mark(chapters[0].copy(ordinal = 1), revised)
        assertNull(memory.passage("edition", anchor))
        assertEquals("玉佩", db.readingMemoryDao().record(note.id)!!.anchor.excerpt)
        val replacement = memory.makeAnchor(chapters[0].copy(ordinal = 1), chapterFingerprint(revised), revised, TextRange(3, 5))
        memory.relink(note, replacement)
        assertEquals(3, memory.passage("edition", db.readingMemoryDao().record(note.id)!!.anchor)!!.offset)
    }

    @Test
    fun txtRescanKeepsRecordWhenNewChapterBoundariesMakeQuoteAmbiguous() = runTest {
        val texts = listOf("卷首", "玉佩", "玉佩")
        val chapters = seed("rescan", texts)
        val anchor = memory.makeAnchor(chapters[1], chapterFingerprint("玉佩"), "玉佩", TextRange(0, 2))
        val note = record("rescan", anchor)
        memory.save(note, editing = false)
        val rescanned = chapters.first().copy(byteLength = chapters.sumOf { it.byteLength }, charCount = 6)
        books.replaceChapters("rescan", listOf(rescanned), 6)
        mark(rescanned, texts.joinToString(""))
        assertNull(memory.passage("rescan", anchor))
        assertEquals("玉佩", memory.find("rescan", note.id)?.anchor?.excerpt)
        val replacement = memory.makeAnchor(rescanned, chapterFingerprint("卷首玉佩玉佩"), "卷首玉佩玉佩", TextRange(4, 6))
        memory.relink(note, replacement)
        assertEquals(4, memory.passage("rescan", memory.find("rescan", note.id)!!.anchor)?.offset)
    }

    @Test
    fun savesIndependentlyDeduplicatesReunionsAndCleansUpByBookVersion() = runTest {
        val texts = listOf("玉佩", "玉佩与玉佩", "玉佩")
        val chapters = seed("first", texts, remote = true)
        val other = seed("second", texts, remote = true)
        val anchor = memory.makeAnchor(chapters[0], chapterFingerprint(texts[0]), texts[0], TextRange(0, 2))
        val note = record("first", anchor)
        val clue = note.copy(id = "clue", kind = "clue", keywords = "玉佩\n玉", reminders = true, interval = 2)
        memory.save(note, editing = false)
        memory.save(note, editing = false)
        memory.save(clue, editing = false)
        memory.save(record("second", memory.makeAnchor(other[0], chapterFingerprint(texts[0]), texts[0], TextRange(0, 2))), editing = false)
        suspend fun reunions(index: Int, repo: ReadingMemoryRepository = memory) =
            repo.reunions(chapters[index], chapterFingerprint(texts[index]), texts[index], TextRange(0, texts[index].length))
        assertTrue(reunions(1).isEmpty())
        assertEquals(clue.id, reunions(2).single().id)
        val recreated = ReadingMemoryRepository(db, books, LocalTxtSource(files, books), cache)
        assertEquals(clue.id, reunions(2, recreated).single().id)
        assertEquals(1, db.readingMemoryDao().occurrences(clue.id).size)
        memory.save(clue.copy(reminders = false), editing = true)
        assertTrue(reunions(2).isEmpty())
        memory.save(note.copy(note = "改写眉批"), editing = true)
        memory.archive(clue)
        assertTrue(reunions(2).isEmpty())
        memory.delete(clue)
        assertTrue(db.readingMemoryDao().occurrences(clue.id).isEmpty())
        assertEquals(note.id, db.readingMemoryDao().records("first", 1).single().id)
        assertEquals("改写眉批", db.readingMemoryDao().record(note.id)?.note)
        books.clearChapterCache("first")
        assertNotNull(db.readingMemoryDao().record(note.id))
        books.delete("first")
        mark(chapters[2], texts[2])
        assertTrue(db.readingMemoryDao().ranges("first", 1).isEmpty())
        assertTrue(db.readingMemoryDao().records("first", 1).isEmpty())
        assertEquals(1, db.readingMemoryDao().records("second", 1).size)
    }

    @Test
    fun sessionChapterMergesContiguousViewportsAndConfirmedAliasMatchesLowercaseClue() = runTest {
        val text = "前半页留下玉佩伏笔。中间一段过渡正文。后半页到达山门。"
        val chapters = seed("session-merge", listOf(text))
        val fp = chapterFingerprint(text)
        val anchor = memory.makeAnchor(chapters[0], fp, text, TextRange(5, 7))
        val clue = record("session-merge", anchor).copy(
            id = "clue-char",
            kind = "clue",
            category = "人物",
            keywords = "萧炎\n炎帝",
        )
        memory.save(clue, editing = false)

        assertEquals(listOf("萧炎\n炎帝"), memory.confirmedCharacterAliasGroups("session-merge"))

        val firstEnd = 10
        val secondStart = 10
        memory.recordReading(
            com.lektvo.reader.domain.memory.ReadingCheckpoint(
                sessionId = "s-merge",
                round = 1,
                step = 1,
                durationMs = 5_000L,
                endedAt = 10_000L,
                viewport = com.lektvo.reader.domain.memory.ReadingViewport(chapters[0], fp, TextRange(0, firstEnd)),
            ),
        )
        memory.recordReading(
            com.lektvo.reader.domain.memory.ReadingCheckpoint(
                sessionId = "s-merge",
                round = 1,
                step = 2,
                durationMs = 10_000L,
                endedAt = 20_000L,
                viewport = com.lektvo.reader.domain.memory.ReadingViewport(chapters[0], fp, TextRange(secondStart, text.length)),
            ),
        )

        val recap = memory.recap("session-merge", now = 30_000L)
        assertNotNull(recap)
        assertEquals(text, recap!!.segments.single().text)
        assertEquals(fp, recap.segments.single().fingerprint)
        assertEquals(1, recap.round)
        assertEquals(listOf("clue-char"), recap.memories.map { it.id })
        // Recap segment can open temporary lookback directly via toAnchor()
        val opened = memory.passage("session-merge", recap.segments.single().toAnchor(), round = recap.round)
        assertNotNull(opened)
        assertEquals(1, opened!!.round)
    }

    @Test
    fun oldRoundLookbackIsolatesAdjacentAndRejectsCommitPosition() = runTest {
        val texts = listOf("第一章旧轮内容。", "第二章仅在二轮读过。")
        val chapters = seed("multi-round", texts)
        // Round 1 only read chapter 0
        mark(chapters[0], texts[0])
        val anchorR1 = memory.makeAnchor(chapters[0], chapterFingerprint(texts[0]), texts[0], TextRange(0, 3))

        // Start Round 2 and read both chapter 0 & chapter 1
        db.bookDao().updateCurrentRound("multi-round", 2)
        mark(chapters[0], texts[0])
        mark(chapters[1], texts[1])

        // Opening Round 1 anchor preserves round = 1
        val passageR1 = memory.passage("multi-round", anchorR1, round = 1)
        assertNotNull(passageR1)
        assertEquals(1, passageR1!!.round)
        // Adjacent forward from Round 1 MUST NOT cross into Round 2's chapter 1!
        assertNull(memory.adjacent(passageR1, forward = true))

        // commitPosition from Round 1 MUST fail when active round is 2
        var failed = false
        try {
            memory.commitPosition("multi-round", passageR1, 0)
        } catch (_: IllegalStateException) {
            failed = true
        }
        assertTrue("旧轮回看不得覆盖第二轮进度", failed)
    }

    private suspend fun mark(chapter: Chapter, text: String, range: TextRange = TextRange(0, text.length)) {
        memory.recordVisible(chapter, chapterFingerprint(text), range)
    }

    private fun record(bookId: String, anchor: com.lektvo.reader.data.db.TextAnchor) =
        ReadingMemoryEntity("note-" + bookId, bookId, 1, anchor, "note", "", "", "猜想", false, 1, null, 1, 1)

    private suspend fun seed(id: String, texts: List<String>, remote: Boolean = false,
                             baseUrl: String = "https://example.invalid/"): List<Chapter> {
        val book = Book(id, "同名书", null, "test.txt", TextEncoding.UTF8, texts.sumOf(String::length), texts.size, 1, null,
            sourceId = "source".takeIf { remote }, sourceBookUrl = "book".takeIf { remote })
        var start = 0L
        val chapters = texts.mapIndexed { ordinal, text ->
            val length = text.toByteArray().size.toLong()
            Chapter(id, ordinal, "第 " + (ordinal + 1) + " 章", start, length, text.length,
                (baseUrl + ordinal).takeIf { remote }).also { start += length }
        }
        books.insertBook(book, chapters)
        if (remote) {
            chapters.zip(texts).forEach { (chapter, text) -> assertTrue(cache.write(id, chapter.remoteUrl!!, text)) }
        } else {
            files.sourceFile(id).apply { parentFile?.mkdirs(); writeText(texts.joinToString("")) }
        }
        return chapters
    }
}
