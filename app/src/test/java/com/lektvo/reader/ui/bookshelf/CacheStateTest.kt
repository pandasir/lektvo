package com.lektvo.reader.ui.bookshelf

import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.BookCacheState
import org.junit.Assert.assertEquals
import org.junit.Test

/** 任务 6.4：书架上的五种缓存状态。 */
class CacheStateTest {

    private val projection = ShelfProjection

    private fun book(
        sourceId: String? = "https://s.example",
        chapterCount: Int = 10,
        cached: Int = 0,
    ) = Book(
        id = "b",
        title = "书",
        author = null,
        sourceFileName = "",
        encoding = TextEncoding.UTF8,
        totalChars = 1000,
        chapterCount = chapterCount,
        createdAt = 0,
        lastOpenedAt = null,
        sourceId = sourceId,
        cachedChapters = cached,
    )

    @Test
    fun localBookHasNoBadge() {
        assertEquals(BookCacheState.LOCAL, projection.cacheStateOf(book(sourceId = null), emptySet()))
    }

    @Test
    fun networkBookStates() {
        val sources = setOf("https://s.example")
        assertEquals(BookCacheState.NO_CACHE, projection.cacheStateOf(book(cached = 0), sources))
        assertEquals(BookCacheState.PARTIAL, projection.cacheStateOf(book(cached = 4), sources))
        assertEquals(BookCacheState.FULL, projection.cacheStateOf(book(cached = 10), sources))
        assertEquals(BookCacheState.SOURCE_MISSING, projection.cacheStateOf(book(cached = 4), emptySet()))
    }

    @Test
    fun disabledOrDeletedSourceMarksBooks() {
        assertEquals(
            "源被停用（不在可用集合里）时必须显示失效",
            BookCacheState.SOURCE_MISSING,
            projection.cacheStateOf(book(cached = 10), setOf("https://other.example")),
        )
    }
}
