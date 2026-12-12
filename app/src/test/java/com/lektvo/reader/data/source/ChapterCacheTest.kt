package com.lektvo.reader.data.source

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.BookFiles
import com.lektvo.reader.domain.model.Chapter
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 任务 6.1 / 6.2：章节缓存与「命中即不联网」。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ChapterCacheTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var files: BookFiles
    private lateinit var cache: ChapterCache

    @Before
    fun setUp() {
        files = BookFiles(context).also { it.ensureRoots() }
        cache = ChapterCache(files)
    }

    @After
    fun tearDown() {
        files.chaptersDir(BOOK).deleteRecursively()
    }

    private fun chapter(url: String, ordinal: Int = 0) = Chapter(
        bookId = BOOK,
        ordinal = ordinal,
        title = "第${ordinal + 1}章",
        byteStart = -1,
        byteLength = -1,
        charCount = 0,
        remoteUrl = url,
    )

    @Test
    fun keyIsStableAndIndependentOfOrdinal() {
        assertEquals(cache.key("https://x/1.html"), cache.key("https://x/1.html"))
        assertFalse(cache.key("https://x/1.html") == cache.key("https://x/2.html"))
        // 文件名是哈希，不含序号 → 目录刷新不会错位
        assertFalse(cache.file(BOOK, "https://x/1.html").name.startsWith("0"))
    }

    @Test
    fun writeThenReadRoundTrip() {
        assertNull(cache.read(BOOK, "https://x/1.html"))
        assertTrue(cache.write(BOOK, "https://x/1.html", "正文"))
        assertEquals("正文", cache.read(BOOK, "https://x/1.html"))
        assertEquals(1, cache.count(BOOK))
    }

    @Test
    fun leftoverTempFileIsNotReadable() {
        val target = cache.file(BOOK, "https://x/1.html")
        target.parentFile!!.mkdirs()
        File(target.parentFile, "${target.name}.tmp").writeText("半截内容")
        assertNull("临时文件不能被当成有效缓存", cache.read(BOOK, "https://x/1.html"))
    }

    @Test
    fun clearRemovesEverything() {
        cache.write(BOOK, "https://x/1.html", "正文")
        cache.clear(BOOK)
        assertFalse(files.chaptersDir(BOOK).exists())
        assertEquals(0, cache.count(BOOK))
    }

    // ---------------------------------------------------------------- 6.2

    @Test
    fun secondReadDoesNotHitNetwork() = runTest {
        val remote = CountingRemote()
        val recorded = mutableListOf<Int>()
        val source = CachedChapterSource(cache, remote) { _, chars -> recorded += chars }
        val subject = chapter("https://x/1.html")

        assertEquals("正文", source.load(subject))
        assertEquals("正文", source.load(subject))
        assertEquals("命中缓存后不应再请求", 1, remote.calls)
        assertEquals(listOf(2), recorded)
    }

    @Test
    fun writeFailureStillReturnsContent() = runTest {
        val brokenCache = object : ChapterCache(files) {
            override fun write(bookId: String, url: String, text: String): Boolean = false
        }
        val source = CachedChapterSource(brokenCache, CountingRemote())
        assertEquals("正文", source.load(chapter("https://x/2.html")))
        assertEquals(0, brokenCache.count(BOOK))
    }

    private inner class CountingRemote : RemoteChapterSource {
        var calls = 0
        override suspend fun load(chapter: Chapter): String {
            calls++
            return "正文"
        }
    }

    private companion object {
        const val BOOK = "b-cache"
    }
}
