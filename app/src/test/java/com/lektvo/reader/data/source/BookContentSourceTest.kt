package com.lektvo.reader.data.source

import com.lektvo.reader.domain.ChapterContentSource
import com.lektvo.reader.domain.model.Chapter
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** 任务 6.3：本地书与网络书分流，且阅读器侧无需感知差别。 */
class BookContentSourceTest {

    private class Fake(private val prefix: String) : ChapterContentSource {
        val loaded = mutableListOf<String>()
        override suspend fun load(chapter: Chapter): String {
            loaded += chapter.bookId
            return prefix
        }
    }

    private fun chapter(remote: String?) =
        Chapter("b", 0, "章", 0, 0, 0, remoteUrl = remote)

    @Test
    fun routesByChapterUrl() = runTest {
        val local = Fake("local")
        val cached = Fake("network")
        val source = BookContentSource(local, cached)

        assertEquals("local", source.load(chapter(null)))
        assertEquals("network", source.load(chapter("https://x/1.html")))
        assertEquals(1, local.loaded.size)
        assertEquals(1, cached.loaded.size)
    }

    @Test
    fun forgetBookDelegatesToLocal() {
        var forgotten: String? = null
        val source = BookContentSource(Fake("l"), Fake("n")) { forgotten = it }
        source.forgetBook("b42")
        assertEquals("b42", forgotten)
    }
}
