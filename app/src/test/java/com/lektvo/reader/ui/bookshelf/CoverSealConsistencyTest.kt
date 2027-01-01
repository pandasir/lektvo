package com.lektvo.reader.ui.bookshelf

import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.keepsake.BookSeal
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.ReadingProgress
import com.lektvo.reader.domain.model.ShelfItem
import com.lektvo.reader.ui.bookshelf.ShelfProjection.toCard
import com.lektvo.reader.ui.common.EditionStyle
import com.lektvo.reader.ui.common.firstDisplayableGrapheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoverSealConsistencyTest {

    private fun book(
        id: String,
        coverMode: String?,
        coverUrl: String?,
        manualSeal: String? = null,
        hideCoverSeal: Boolean = false,
    ) = Book(
        id = id,
        title = "测试书-$id",
        author = "作者",
        sourceFileName = if (coverUrl == null) "$id.txt" else "",
        encoding = TextEncoding.UTF8,
        totalChars = 10_000,
        chapterCount = 10,
        createdAt = 100L,
        lastOpenedAt = 200L,
        sourceId = if (coverUrl != null) "src" else null,
        sourceBookUrl = if (coverUrl != null) "https://src/$id" else null,
        cachedChapters = 10,
        coverUrl = coverUrl,
        coverMode = coverMode,
        manualSeal = manualSeal,
        hideCoverSeal = hideCoverSeal,
    )

    @Test
    fun generatedRealAndCustomCoversShareIdenticalSealAcrossShelfAndDetails() {
        val generated = ShelfItem(book("gen", coverMode = "generated", coverUrl = null, manualSeal = BookSeal.TREASURED.name), ReadingProgress("gen", 2, 10, 2000, 300L))
        val remote = ShelfItem(book("img", coverMode = null, coverUrl = "https://img/cover.jpg", manualSeal = BookSeal.TREASURED.name), ReadingProgress("img", 2, 10, 2000, 300L))
        val custom = ShelfItem(book("cus", coverMode = "custom", coverUrl = null, manualSeal = BookSeal.TREASURED.name), ReadingProgress("cus", 2, 10, 2000, 300L))

        val items = listOf(generated, remote, custom)
        val rounds = mapOf("gen" to 1, "img" to 2, "cus" to 3)

        val shelfCards = ShelfProjection.project(items, ShelfFilter.ALL, ShelfSort.RECENT, setOf("src"), emptyMap(), rounds)
        val readingCards = ShelfProjection.reading(items, setOf("src"), rounds)

        items.forEach { item ->
            val detailCard = item.toCard(setOf("src"), rounds[item.book.id] ?: 0)
            val shelfCard = shelfCards.first { it.id == item.book.id }
            val continueCard = readingCards.first { it.id == item.book.id }
            assertEquals(BookSeal.TREASURED, detailCard.coverSeal)
            assertEquals(detailCard.coverSeal, shelfCard.coverSeal)
            assertEquals(detailCard.coverSeal, continueCard.coverSeal)
        }
    }

    @Test
    fun hidingCoverSealHidesStampOnGeneratedRealAndCustomCovers() {
        val items = listOf(
            ShelfItem(book("gen", coverMode = "generated", coverUrl = null, manualSeal = BookSeal.TREASURED.name, hideCoverSeal = true), null),
            ShelfItem(book("img", coverMode = null, coverUrl = "https://img/cover.jpg", manualSeal = null, hideCoverSeal = true), null),
            ShelfItem(book("cus", coverMode = "custom", coverUrl = null, manualSeal = BookSeal.FOLLOWING.name, hideCoverSeal = true), null),
        )
        val rounds = mapOf("gen" to 1, "img" to 2, "cus" to 3)

        val cards = ShelfProjection.project(items, ShelfFilter.ALL, ShelfSort.RECENT, setOf("src"), emptyMap(), rounds)
        cards.forEach { card ->
            assertNull("封面隐藏开关打开后 ${card.id} 不应显示印记", card.coverSeal)
        }
    }

    @Test
    fun editionStyleAndGraphemeAreStableAcrossSpecialTitles() {
        val longChinese = "《长安十二时辰·增补校注全本》"
        val extCjk = "𠀀山海异闻录"
        val english = "The Count of Monte Cristo"
        val punctOnly = "……——！？"

        assertEquals(EditionStyle.forTitle(longChinese), EditionStyle.forTitle(longChinese))
        assertEquals(EditionStyle.POPPY, EditionStyle.forTitle(english, EditionStyle.POPPY.name))
        assertEquals("长", firstDisplayableGrapheme(longChinese))
        assertEquals("𠀀", firstDisplayableGrapheme(extCjk))
        assertEquals("T", firstDisplayableGrapheme(english))
        assertNull(firstDisplayableGrapheme(punctOnly))
    }
}
