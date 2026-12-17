package com.lektvo.reader.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.db.ReadingMemoryEntity
import com.lektvo.reader.data.db.TextAnchor
import com.lektvo.reader.data.source.ChapterCache
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.keepsake.BookSeal
import com.lektvo.reader.domain.keepsake.LastPageDisposition
import com.lektvo.reader.domain.keepsake.MilestoneEventType
import com.lektvo.reader.domain.memory.ReadingCheckpoint
import com.lektvo.reader.domain.memory.ReadingViewport
import com.lektvo.reader.domain.memory.TextRange
import com.lektvo.reader.domain.memory.chapterFingerprint
import com.lektvo.reader.domain.memory.memoryKey
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.model.ShelfItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReadingKeepsakeRepositoryTest {

    private lateinit var context: Context
    private lateinit var db: LektvoDatabase
    private lateinit var files: BookFiles
    private lateinit var books: BookRepository
    private lateinit var cache: ChapterCache
    private lateinit var keepsakes: ReadingKeepsakeRepository
    private lateinit var memory: ReadingMemoryRepository
    private var now = 1_700_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        files = BookFiles(context)
        books = BookRepository(db, files)
        cache = ChapterCache(files)
        keepsakes = ReadingKeepsakeRepository(db, books, clock = { now })
        memory = ReadingMemoryRepository(
            db = db,
            books = books,
            local = LocalTxtSource(files, books),
            cache = cache,
            onReunion = { bookId, round, record, title, at ->
                keepsakes.onReunion(bookId, round, record.id, record.keywords, title, at)
            },
            onSessionRecorded = { bookId, round, title, at, prev ->
                keepsakes.onSessionRecorded(bookId, round, title, at, prev)
            },
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun serialLastPageIsCaughtUpAndDoesNotAutoCreateKeepsake() = runTest {
        seedRemoteBook("serial-1", listOf("第一章" to "https://s/1", "第二章" to "https://s/2"))
        books.saveProgress("serial-1", 1, 100, "https://s/2")

        val disposition = keepsakes.evaluateBookLastPage("serial-1", atLastPage = true)
        assertEquals(LastPageDisposition.CAUGHT_UP, disposition)
        assertTrue(keepsakes.listKeepsakes("serial-1").isEmpty())

        // 次日目录更新新增一章，可正常续读
        books.applyToc(
            "serial-1",
            listOf(
                Chapter("serial-1", 0, "第一章", -1, -1, 100, "https://s/1"),
                Chapter("serial-1", 1, "第二章", -1, -1, 100, "https://s/2"),
                Chapter("serial-1", 2, "第三章", -1, -1, 100, "https://s/3"),
            ),
            cachedChapters = 2,
            characterHint = null,
        )
        val item = ShelfItem(books.find("serial-1")!!, books.progress("serial-1"))
        assertFalse(item.finished)
        assertEquals(3, item.book.chapterCount)
    }

    @Test
    fun repeatedLastPageDeduplicatesKeepsakeAndRereadIsolatesRounds() = runTest {
        seedRemoteBook("book-1", listOf("第一章" to "https://b/1", "第二章" to "https://b/2"))
        val ch1 = books.chapter("book-1", 0)!!
        val text1 = "青云山上有玉佩。"
        cache.write("book-1", "https://b/1", text1)

        // 第一轮阅读会话与拾遗
        now = 1_700_000_000_000L
        memory.recordReading(
            ReadingCheckpoint(
                sessionId = "s1",
                round = 1,
                step = 1,
                viewport = ReadingViewport(ch1, chapterFingerprint(text1), TextRange(0, text1.length)),
                durationMs = 120_000L,
                endedAt = now,
            ),
        )
        memory.save(
            ReadingMemoryEntity(
                id = "m1",
                bookId = "book-1",
                round = 1,
                anchor = TextAnchor(ch1.memoryKey(), ch1.title, 0, chapterFingerprint(text1), 5, 7, "玉佩", "青云山上有", "。"),
                kind = "note",
                keywords = "",
                category = "",
                note = "初读眉批",
                reminders = false,
                interval = 1,
                archivedAt = null,
                createdAt = now,
                updatedAt = now,
            ),
            editing = false,
        )

        // 首次确认读毕
        now += 2 * 86_400_000L
        val first = keepsakes.confirmFinished("book-1", reflection = "初读感动", finishedAt = now, zone = ZoneOffset.UTC)
        assertNotNull(first)
        assertEquals(1, first!!.round)
        assertEquals(BookSeal.FINISHED, first.seal)
        assertEquals("初读感动", first.reflection)
        assertEquals(3, first.companionDays)
        assertEquals(120_000L, first.readingDurationMs)
        assertEquals(1, first.chaptersRead)
        assertEquals(1, first.annotationCount)

        // 重复到达末页或重复确认：不会生成第二份纪念
        assertEquals(LastPageDisposition.ALREADY_FINISHED, keepsakes.evaluateBookLastPage("book-1", atLastPage = true))
        val dup = keepsakes.confirmFinished("book-1", reflection = "不应覆盖", finishedAt = now + 1000L, zone = ZoneOffset.UTC)
        assertEquals("初读感动", dup?.reflection)
        assertEquals(1, keepsakes.listKeepsakes("book-1").size)

        // 明确开始第二轮重读：旧轮次隔离保留，新轮次独立记录
        now += 86_400_000L
        val nextRound = keepsakes.startReread("book-1", startedAt = now)
        assertEquals(2, nextRound)
        assertEquals(2, books.find("book-1")?.currentRound)
        assertEquals(0, books.progress("book-1")?.chapterOrdinal)

        // 第一轮书笺与拾遗完整保留，但第二轮当前观察到的拾遗为空
        assertEquals("初读感动", keepsakes.findKeepsake("book-1", 1)?.reflection)
        assertTrue(memory.observe("book-1").first().isEmpty())
        assertEquals(1, memory.observeRound("book-1", 1).first().size)

        // 第二轮读毕
        now += 86_400_000L
        val second = keepsakes.confirmFinished("book-1", reflection = "二读新得", finishedAt = now, zone = ZoneOffset.UTC)
        assertEquals(2, second?.round)
        assertEquals(BookSeal.REVISITED, second?.seal)
        assertEquals(2, keepsakes.listKeepsakes("book-1").size)
        assertEquals("初读感动", keepsakes.findKeepsake("book-1", 1)?.reflection)
        assertEquals("二读新得", keepsakes.findKeepsake("book-1", 2)?.reflection)
    }

    @Test
    fun newChaptersAfterCompletionKeepExistingKeepsakeIntact() = runTest {
        seedRemoteBook("book-2", listOf("第一章" to "https://b2/1", "第二章" to "https://b2/2"))
        books.saveProgress("book-2", 1, 100, "https://b2/2")

        val round1 = keepsakes.confirmFinished("book-2", reflection = "完结撒花", finishedAt = now, zone = ZoneOffset.UTC)
        assertNotNull(round1)

        // 后续有番外/新章节到来
        books.applyToc(
            "book-2",
            listOf(
                Chapter("book-2", 0, "第一章", -1, -1, 100, "https://b2/1"),
                Chapter("book-2", 1, "第二章", -1, -1, 100, "https://b2/2"),
                Chapter("book-2", 2, "番外一", -1, -1, 100, "https://b2/3"),
            ),
            cachedChapters = 2,
            characterHint = null,
        )

        // 原轮次书笺仍保留，书架进度按现有规则变为未读完
        val preserved = keepsakes.findKeepsake("book-2", 1)
        assertNotNull(preserved)
        assertEquals("完结撒花", preserved!!.reflection)
        val shelf = ShelfItem(books.find("book-2")!!, books.progress("book-2"))
        assertFalse(shelf.finished)
    }

    @Test
    fun oldBookWithoutHistoryCollapsesMissingKeepsakeFields() = runTest {
        seedRemoteBook("old-1", listOf("第一章" to "https://old/1"))
        val keepsake = keepsakes.confirmFinished("old-1", reflection = "", finishedAt = now, zone = ZoneOffset.UTC)!!
        assertNull(keepsake.startedAt)
        assertNull(keepsake.companionDays)
        assertNull(keepsake.readingDurationMs)
        assertNull(keepsake.chaptersRead)
        assertEquals(0, keepsake.annotationCount)
        assertEquals(0, keepsake.clueCount)
    }

    @Test
    fun timelineOrdersAllFiveEventTypesByMonthAndRecency() = runTest {
        seedRemoteBook("t-1", listOf("第一章" to "https://t/1", "第二章" to "https://t/2"))
        val t1 = 1_704_067_200_000L // 2024-01-01T00:00:00Z
        val t2 = t1 + 10 * 86_400_000L // 2024-01-11
        val t3 = t1 + 40 * 86_400_000L // 2024-02-10
        val t4 = t1 + 45 * 86_400_000L // 2024-02-15
        val t5 = t1 + 50 * 86_400_000L // 2024-02-20

        keepsakes.onSessionRecorded("t-1", 1, "第一章", t1, null)
        keepsakes.onReunion("t-1", 1, "mem-1", "玉佩", "第二章", t2)
        keepsakes.onSessionRecorded("t-1", 1, "第二章", t3, t2) // 30 天后久别续读
        keepsakes.confirmFinished("t-1", "好书", finishedAt = t4, zone = ZoneOffset.UTC)
        keepsakes.startReread("t-1", startedAt = t5)

        val groups = keepsakes.observeTimeline(ZoneOffset.UTC).first()
        assertEquals(2, groups.size)
        assertEquals("2024年2月", groups[0].label)
        assertEquals("2024年1月", groups[1].label)
        assertEquals(
            listOf(MilestoneEventType.REREAD, MilestoneEventType.FINISHED, MilestoneEventType.LONG_AWAY_RESUME),
            groups[0].events.map { it.type },
        )
        assertEquals(
            listOf(MilestoneEventType.REUNION, MilestoneEventType.FIRST_READ),
            groups[1].events.map { it.type },
        )
    }

    private suspend fun seedRemoteBook(id: String, chapters: List<Pair<String, String>>) {
        val book = Book(
            id = id,
            title = "测试书-$id",
            author = "作者",
            sourceFileName = "",
            encoding = TextEncoding.UTF8,
            totalChars = chapters.size * 100,
            chapterCount = chapters.size,
            createdAt = now - 10_000L,
            lastOpenedAt = now - 5_000L,
            sourceId = "https://source",
            sourceBookUrl = "https://source/$id",
            cachedChapters = chapters.size,
        )
        val chapterModels = chapters.mapIndexed { idx, (title, url) ->
            Chapter(id, idx, title, -1, -1, 100, url)
        }
        books.insertBook(book, chapterModels)
    }
}
