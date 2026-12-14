package com.lektvo.reader.ui.bookshelf

import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.ReadingProgress
import com.lektvo.reader.domain.model.ShelfItem
import org.junit.Assert.assertEquals
import org.junit.Test

class ShelfProjectionTest {

    private fun book(
        id: String,
        title: String,
        totalChars: Int = 1000,
        chapters: Int = 10,
        createdAt: Long = 0,
        lastOpenedAt: Long? = null,
    ) = Book(
        id = id,
        title = title,
        author = null,
        sourceFileName = "$title.txt",
        encoding = TextEncoding.UTF8,
        totalChars = totalChars,
        chapterCount = chapters,
        createdAt = createdAt,
        lastOpenedAt = lastOpenedAt,
    )

    private fun progress(book: Book, ordinal: Int, offset: Int, absolute: Int) = ReadingProgress(
        bookId = book.id,
        chapterOrdinal = ordinal,
        charOffset = offset,
        absoluteChars = absolute,
        updatedAt = 0,
    )

    @Test
    fun unstartedShowsUnreadLabel() {
        val item = ShelfItem(book("a", "A"), null)
        val card = ShelfProjection.project(listOf(item), ShelfFilter.ALL, ShelfSort.TITLE).single()
        assertEquals("未读", card.chapterLabel)
        assertEquals(0f, card.percent, 0.001f)
        assertEquals(false, card.started)
    }

    @Test
    fun finishedOnlyWhenLastChapterAndLastChar() {
        val finished = book("a", "A", totalChars = 1000, chapters = 10)
        val nearEnd = book("b", "B", totalChars = 1000, chapters = 10)
        val items = listOf(
            ShelfItem(finished, progress(finished, 9, 500, 1000)),
            ShelfItem(nearEnd, progress(nearEnd, 9, 100, 600)),
        )
        val cards = ShelfProjection.project(items, ShelfFilter.ALL, ShelfSort.TITLE).associateBy { it.id }
        assertEquals(true, cards["a"]!!.finished)
        assertEquals(false, cards["b"]!!.finished)
        assertEquals("已读完", cards["a"]!!.chapterLabel)
        assertEquals("第 10 章", cards["b"]!!.chapterLabel)
    }

    @Test
    fun filtersByReadingState() {
        val reading = book("a", "在读")
        val finished = book("b", "读完")
        val unread = book("c", "未读")
        val items = listOf(
            ShelfItem(reading, progress(reading, 3, 10, 300)),
            ShelfItem(finished, progress(finished, 9, 10, 1000)),
            ShelfItem(unread, null),
        )

        assertEquals(
            listOf("a"),
            ShelfProjection.project(items, ShelfFilter.READING, ShelfSort.TITLE).map { it.id },
        )
        assertEquals(
            listOf("b"),
            ShelfProjection.project(items, ShelfFilter.FINISHED, ShelfSort.TITLE).map { it.id },
        )
        assertEquals(
            listOf("c"),
            ShelfProjection.project(items, ShelfFilter.UNSTARTED, ShelfSort.TITLE).map { it.id },
        )
        assertEquals(3, ShelfProjection.project(items, ShelfFilter.ALL, ShelfSort.TITLE).size)
    }

    @Test
    fun sortsByRecentOpeningWithUnreadLast() {
        val recent = book("a", "A", lastOpenedAt = 200, createdAt = 1)
        val older = book("b", "B", lastOpenedAt = 100, createdAt = 2)
        val never = book("c", "C", lastOpenedAt = null, createdAt = 3)
        val items = listOf(never, older, recent).map { ShelfItem(it, null) }

        assertEquals(
            listOf("a", "b", "c"),
            ShelfProjection.project(items, ShelfFilter.ALL, ShelfSort.RECENT).map { it.id },
        )
    }

    @Test
    fun sortsByImportTimeDescending() {
        val first = book("a", "A", createdAt = 100)
        val second = book("b", "B", createdAt = 300)
        val items = listOf(first, second).map { ShelfItem(it, null) }

        assertEquals(
            listOf("b", "a"),
            ShelfProjection.project(items, ShelfFilter.ALL, ShelfSort.IMPORTED).map { it.id },
        )
    }

    @Test
    fun browsingReadingCarouselNeverChangesProgress() {
        val items = (1..3).map { n ->
            val book = book("$n", "样书$n", lastOpenedAt = n.toLong())
            ShelfItem(book, progress(book, 9, 100, if (n == 3) 1000 else 800))
        }
        val state = BookshelfUiState(reading = ShelfProjection.reading(items))
        assertEquals(listOf("2", "1"), state.reading.map { it.id })
        val selected = state.copy(focusedId = "1").continueCard!!
        assertEquals("1", selected.id)
        assertEquals(800, items.first().progress!!.absoluteChars)
        assertEquals("第 10 章", ShelfProjection.chapterName(selected, null))
        assertEquals(false, state.copy(filter = ShelfFilter.READING).showContinueCard)
        assertEquals(false, state.copy(searchActive = true).showContinueCard)
    }
}
