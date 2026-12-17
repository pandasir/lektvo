package com.lektvo.reader.ui.bookshelf

import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.ReadingProgress
import com.lektvo.reader.domain.model.ShelfItem
import com.lektvo.reader.domain.nurture.BookNurturePlan
import com.lektvo.reader.domain.nurture.NurturePlanStatus
import com.lektvo.reader.domain.nurture.NurtureTargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfNurtureProjectionTest {

    private fun remoteItem(id: String, title: String, started: Boolean = true): ShelfItem {
        val book = Book(
            id = id,
            title = title,
            author = "作者",
            sourceFileName = "remote",
            encoding = TextEncoding.UTF8,
            totalChars = 50_000,
            chapterCount = 50,
            createdAt = 100L,
            lastOpenedAt = 200L,
            sourceId = "https://example.com",
            sourceBookUrl = "https://example.com/$id",
            cachedChapters = 50,
        )
        val progress = if (started) ReadingProgress(id, 5, 10, 5010, 200L) else null
        return ShelfItem(book, progress)
    }

    @Test
    fun nurturingFilterIsIndependentOfReadingFilter() {
        val item1 = remoteItem("b1", "夜行记", started = true)
        val item2 = remoteItem("b2", "归舟", started = true)
        val plan = BookNurturePlan(
            bookId = "b1",
            planRound = 1,
            status = NurturePlanStatus.REACHED,
            targetKind = NurtureTargetKind.CHAPTERS,
            targetValue = 50,
            accumulatedChapters = 50,
            createdAt = 100L,
            updatedAt = 200L,
        )
        val plans = mapOf("b1" to plan)

        val reading = ShelfProjection.project(listOf(item1, item2), ShelfFilter.READING, ShelfSort.RECENT, setOf("https://example.com"), plans)
        val nurturing = ShelfProjection.project(listOf(item1, item2), ShelfFilter.NURTURING, ShelfSort.RECENT, setOf("https://example.com"), plans)

        assertEquals(listOf("b1", "b2"), reading.map { it.id })
        assertEquals(listOf("b1"), nurturing.map { it.id })
        assertEquals(20, plan.copy(accumulatedChapters = 20).accumulatedChapters)
    }

    @Test
    fun noNurturePlansProducesZeroCountAndCollapsesSummary() {
        val localItem = ShelfItem(
            book = Book("l1", "本地书", null, "a.txt", TextEncoding.UTF8, 1000, 1, 100L, 200L),
            progress = ReadingProgress("l1", 0, 10, 10, 200L),
        )
        val counts = ShelfProjection.counts(listOf(localItem), emptyMap())
        assertEquals(0, counts[ShelfFilter.NURTURING])
        assertEquals(1, counts[ShelfFilter.ALL])
        assertEquals(1, counts[ShelfFilter.READING])
        assertTrue(ShelfProjection.project(listOf(localItem), ShelfFilter.NURTURING, ShelfSort.RECENT, emptySet(), emptyMap()).isEmpty())
    }
}
