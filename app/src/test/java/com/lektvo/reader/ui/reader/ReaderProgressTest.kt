package com.lektvo.reader.ui.reader

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.BookFiles
import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.reader.DisplayText
import com.lektvo.reader.domain.reader.PageBreaker
import com.lektvo.reader.domain.reader.ReaderSettings
import com.lektvo.reader.ui.bookshelf.ShelfFilter
import com.lektvo.reader.ui.bookshelf.ShelfProjection
import com.lektvo.reader.ui.bookshelf.ShelfSort
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 任务 8.3 / 8.5 / 8.6：进度按字数加权、重扫后重置、章内偏移往返。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReaderProgressTest {

    private lateinit var db: LektvoDatabase
    private lateinit var repo: BookRepository
    private lateinit var files: BookFiles

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java).allowMainThreadQueries().build()
        files = BookFiles(context)
        repo = BookRepository(db, files)
    }

    @After
    fun tearDown() {
        db.close()
        files.booksRoot.deleteRecursively()
    }

    /** 前三章各 20 万字，后面 20 章各 3 万字：章节长度与章节序号严重不成比例。 */
    private suspend fun insertUnevenBook(): Book {
        val chapterCounts = listOf(200_000, 200_000, 200_000) + List(20) { 30_000 }
        val book = Book(
            id = "uneven",
            title = "不均匀",
            author = null,
            sourceFileName = "uneven.txt",
            encoding = TextEncoding.UTF8,
            totalChars = chapterCounts.sum(),
            chapterCount = chapterCounts.size,
            createdAt = 0,
            lastOpenedAt = null,
        )
        var offset = 0L
        val chapters = chapterCounts.mapIndexed { index, chars ->
            val chapter = Chapter(
                bookId = book.id,
                ordinal = index,
                title = "第${index + 1}章",
                byteStart = offset,
                byteLength = chars.toLong() * 3,
                charCount = chars,
            )
            offset += chars * 3L
            chapter
        }
        repo.insertBook(book, chapters)
        return book
    }

    @Test
    fun progressPercentIsWeightedByCharsNotChapters() = runTest {
        val book = insertUnevenBook()
        repo.saveProgress(book.id, chapterOrdinal = 3, charOffset = 0)

        val progress = repo.progress(book.id)!!
        val percent = progress.percent(book.totalChars)

        // 按章号算会得到 3/23 ≈ 13%，按字数算应为 600k/1200k = 50%
        assertTrue("按字数加权应接近一半，实际 $percent", percent > 0.48f && percent < 0.52f)
    }

    @Test
    fun progressSurvivesSaveAndReload() = runTest {
        val book = insertUnevenBook()
        repo.saveProgress(book.id, chapterOrdinal = 2, charOffset = 1234)

        val reloaded = repo.progress(book.id)!!
        assertEquals(2, reloaded.chapterOrdinal)
        assertEquals(1234, reloaded.charOffset)
        assertEquals(200_000 * 2 + 1234, reloaded.absoluteChars)
    }

    @Test
    fun finishedOnlyAtLastChapterLastChar() = runTest {
        val book = insertUnevenBook()
        repo.saveProgress(book.id, chapterOrdinal = book.chapterCount - 1, charOffset = 29_999)
        val item = ShelfProjection
            .project(listOf(com.lektvo.reader.domain.model.ShelfItem(book, repo.progress(book.id))), ShelfFilter.ALL, ShelfSort.TITLE)
            .single()
        assertEquals(true, item.finished)

        repo.saveProgress(book.id, chapterOrdinal = book.chapterCount - 1, charOffset = 100)
        val notFinished = ShelfProjection
            .project(listOf(com.lektvo.reader.domain.model.ShelfItem(book, repo.progress(book.id))), ShelfFilter.ALL, ShelfSort.TITLE)
            .single()
        assertEquals(false, notFinished.finished)
    }

    @Test
    fun rescanningChaptersResetsProgress() = runTest {
        val book = insertUnevenBook()
        repo.saveProgress(book.id, chapterOrdinal = 5, charOffset = 200)

        repo.replaceChapters(
            bookId = book.id,
            chapters = listOf(
                Chapter(book.id, 0, "第1节", 0, 100, 3000),
                Chapter(book.id, 1, "第2节", 100, 100, 3000),
            ),
            totalChars = 6000,
        )

        assertNull("重扫后进度应被清空", repo.progress(book.id))
        assertEquals(2, repo.chapters(book.id).size)
    }

    @Test
    fun sourceOffsetSurvivesLayoutChange() {
        val chapterText = "　　第一段正文内容。\n\n　　第二段正文内容。"
        val displayA = DisplayText.from(chapterText, indentChars = 2)
        val displayB = DisplayText.from(chapterText, indentChars = 0)

        // 同一处原章位置，在两种缩进下的呈现下标不同，但反查必须回到同一个原章位置
        val sourceOffset = chapterText.indexOf("第二段")
        val indexA = displayA.displayOf(sourceOffset)
        val indexB = displayB.displayOf(sourceOffset)

        assertTrue(indexA > 0 && indexB > 0)
        assertEquals(sourceOffset, displayA.sourceOf(indexA))
        assertEquals(sourceOffset, displayB.sourceOf(indexB))
    }

    @Test
    fun pageOfMapsSourceOffsetThroughDisplayText() {
        val text = (1..30).joinToString("\n") { "　　第${it}段测试文本，用来占据若干行以形成多页。" }
        val display = DisplayText.from(text, indentChars = 2)
        val lines = (0 until display.text.length / 10).map { i ->
            com.lektvo.reader.domain.reader.LineMetrics(
                top = i * 20f,
                bottom = (i + 1) * 20f,
                start = i * 10,
                end = minOf((i + 1) * 10, display.text.length),
            )
        }
        val pages = PageBreaker.pack(lines, pageHeight = 100f, textLength = display.text.length)
        val pageIndex = PageBreaker.pageOf(pages, display.displayOf(text.indexOf("第20段")))
        assertTrue(pageIndex > 0)
        assertTrue(ReaderSettings().configHash() != ReaderSettings(fontSizeSp = 22f).configHash())
    }

    @Test fun fontAndViewportChangesKeepTheSameSourceCharacter() {
        val raw = "长夜有风。".repeat(800)
        val engine = com.lektvo.reader.domain.reader.PaginationEngine()
        val anchor = 1830
        for (font in List(4) { com.lektvo.reader.domain.reader.ReaderFont.entries[it % 2] }) {
            val settings = com.lektvo.reader.domain.reader.ReaderSettings(font = font)
            val sans = font == com.lektvo.reader.domain.reader.ReaderFont.SANS
            val layout = engine.layout(raw, settings, if (sans) 1200 else 800, if (sans) 800 else 1200,
                2f, 2f, if (sans) android.graphics.Typeface.SANS_SERIF else android.graphics.Typeface.SERIF, title = "第一回")
            val pages = engine.pack(layout)
            val index = com.lektvo.reader.domain.reader.PageBreaker.pageOf(pages, layout.displayText.displayOf(anchor))
            assertTrue(anchor in pages[index].startSource..pages[index].endSource)
        }
    }
}
