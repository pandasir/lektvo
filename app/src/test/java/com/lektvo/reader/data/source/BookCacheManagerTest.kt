package com.lektvo.reader.data.source

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.BookFiles
import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File

/** 任务 7.1 / 7.3 / 7.4：批量缓存、目录更新、缓存清理。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BookCacheManagerTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: LektvoDatabase
    private lateinit var files: BookFiles
    private lateinit var books: BookRepository
    private lateinit var sources: SourceRepository
    private lateinit var cache: ChapterCache
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        files = BookFiles(context).also { it.ensureRoots() }
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        books = BookRepository(db, files)
        val fetcher = HttpFetcher(HttpFetcher.defaultClient(), RequestLimiter(defaultIntervalMs = 0))
        sources = SourceRepository(db, SourceImporter(db.sourceDao()), fetcher)
        cache = ChapterCache(files)
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
    }

    private fun sample(name: String): String =
        listOf(File("src/test/resources/html/$name"), File("app/src/test/resources/html/$name"))
            .first { it.exists() }
            .readText()

    private fun book(
        id: String = "nb",
        chapters: Int = 4,
        sourceId: String = "https://s.example",
        bookUrl: String = "https://s.example/book/1",
    ) = Book(
        id = id,
        title = "网络书",
        author = null,
        sourceFileName = "",
        encoding = TextEncoding.UTF8,
        totalChars = 0,
        chapterCount = chapters,
        createdAt = 1L,
        lastOpenedAt = null,
        sourceId = sourceId,
        sourceBookUrl = bookUrl,
    )

    private fun chapters(bookId: String, count: Int): List<Chapter> = (0 until count).map { index ->
        Chapter(
            bookId = bookId,
            ordinal = index,
            title = "第${index + 1}章",
            byteStart = -1,
            byteLength = -1,
            charCount = 0,
            remoteUrl = "https://s.example/book/1/$index",
        )
    }

    private class FakeRemote(private val failAt: Int = -1) : RemoteChapterSource {
        var calls = 0
        override suspend fun load(chapter: Chapter): String {
            if (failAt >= 0 && chapter.ordinal == failAt) throw IllegalStateException("boom")
            calls++
            return "第${chapter.ordinal}章的正文内容，用来测试缓存。"
        }
    }

    private fun manager(remote: RemoteChapterSource = FakeRemote()) = BookCacheManager(
        books = books,
        sources = sources,
        cache = cache,
        remote = remote,
        engine = BookSourceEngine(HttpFetcher(HttpFetcher.defaultClient(), RequestLimiter(defaultIntervalMs = 0))),
    )

    // ---------------------------------------------------------------- 7.1

    @Test
    fun bulkCacheSkipsAlreadyCached() = runTest {
        books.insertRemoteBook(book(), chapters("nb", 4))
        cache.write("nb", "https://s.example/book/1/0", "已有内容")
        val remote = FakeRemote()

        val result = manager(remote).cacheAll("nb")

        assertEquals(4, result.total)
        assertEquals(3, result.cached)
        assertEquals(1, result.skipped)
        assertEquals(0, result.failed)
        assertEquals("已缓存的章不应再请求", 3, remote.calls)
        assertEquals(4, cache.count("nb"))
        assertEquals(4, books.find("nb")!!.cachedChapters)
    }

    @Test
    fun singleChapterFailureDoesNotAbortBulk() = runTest {
        books.insertRemoteBook(book(), chapters("nb", 4))
        val failures = mutableListOf<String>()

        val result = manager(FakeRemote(failAt = 2)).cacheAll("nb")

        assertEquals(4, result.total)
        assertEquals(3, result.cached)
        assertEquals(1, result.failed)
        assertEquals(3, cache.count("nb"))
        assertTrue(result.failed == 1)
    }

    @Test
    fun cancellationKeepsWhatWasCached() = runTest {
        books.insertRemoteBook(book(), chapters("nb", 4))
        val failure = runCatching {
            manager().cacheAll("nb", onProgress = { done, _ ->
                if (done == 2) throw kotlinx.coroutines.CancellationException("stop")
            })
        }
        assertTrue(failure.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertEquals("取消时已缓存的章必须保留", 2, cache.count("nb"))
    }

    // ---------------------------------------------------------------- 7.3

    @Test
    fun refreshTocAppendsNewChaptersAndKeepsProgress() = runTest {
        // 源与书都指向同一个 mock 站点，目录页由 toc.html 提供（3 章）
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/book/1/" -> MockResponse().setBody(sample("book.html"))
                request.path == "/book/1/toc" -> MockResponse().setBody(sample("toc.html"))
                else -> MockResponse().setResponseCode(404)
            }
        }
        val sourceUrl = "https://s.example"
        importSource(sourceUrl, server.url("/").toString())

        val bookId = "nb"
        val oldToc = listOf("/book/1/1.html", "/book/1/2.html")
        books.insertRemoteBook(
            book(id = bookId, chapters = 2, bookUrl = server.url("/book/1/").toString()),
            oldToc.mapIndexed { index, path ->
                Chapter(bookId, index, "第${index + 1}章", -1, -1, 10, server.url(path).toString())
            },
        )
        // 先把第 2 章缓存起来，验证更新目录不破坏缓存
        val secondUrl = server.url("/book/1/2.html").toString()
        cache.write(bookId, secondUrl, "缓存正文")
        books.saveProgress(bookId, 1, 3, secondUrl)

        val update = manager().refreshToc(bookId)

        assertEquals(3, update.total)
        assertEquals(1, update.added)
        assertEquals(0, update.removed)
        assertEquals(3, books.chapters(bookId).size)
        assertEquals("缓存内容不能被目录更新清掉", "缓存正文", cache.read(bookId, secondUrl))

        val progress = books.progress(bookId)!!
        assertTrue(books.chapters(bookId)[progress.chapterOrdinal].title.startsWith("第二章"))
        assertEquals(3, progress.charOffset)
        assertEquals(secondUrl, progress.chapterUrl)
    }

    @Test
    fun refreshTocHandlesRemovedChapter() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/book/1/" -> MockResponse().setBody(sample("book.html"))
                request.path == "/book/1/toc" -> MockResponse().setBody(sample("toc.html"))
                else -> MockResponse().setResponseCode(404)
            }
        }
        val sourceUrl = "https://s.example"
        importSource(sourceUrl, server.url("/").toString())

        val bookId = "nb2"
        val urls = (1..4).map { server.url("/book/1/$it.html").toString() }
        books.insertRemoteBook(
            book(id = bookId, chapters = 4, bookUrl = server.url("/book/1/").toString()),
            urls.mapIndexed { index, url -> Chapter(bookId, index, "第${index + 1}章", -1, -1, 10, url) },
        )
        books.saveProgress(bookId, 3, 1, urls[3])

        val update = manager().refreshToc(bookId)

        assertEquals("目录从 4 章变回 3 章", 1, update.removed)
        assertEquals(3, books.chapters(bookId).size)
        val progress = books.progress(bookId)!!
        assertTrue("位置应夹取到新目录范围内", progress.chapterOrdinal in 0..2)
    }

    // ---------------------------------------------------------------- 7.4

    @Test
    fun clearSourceRemovesCacheOfAllItsBooks() = runTest {
        books.insertRemoteBook(book(id = "nb1"), chapters("nb1", 2))
        books.insertRemoteBook(book(id = "nb2"), chapters("nb2", 2))
        cache.write("nb1", "https://s.example/book/1/0", "a")
        cache.write("nb2", "https://s.example/book/1/1", "b")

        val affected = manager().clearSource("https://s.example")

        assertEquals(2, affected)
        assertFalse(files.chaptersDir("nb1").exists())
        assertFalse(files.chaptersDir("nb2").exists())
        assertEquals(2, books.chapters("nb1").size)
    }

    @Test
    fun estimateRemainingBytesUsesKnownAverage() = runTest {
        val book = book(chapters = 100)
        books.insertRemoteBook(book, chapters("nb", 100))
        books.recordChapterCached("nb", 0, 500)
        val estimate = manager().estimateRemainingBytes(books.find("nb")!!, books.chapters("nb"))
        // 剩 99 章 × 500 字 × 3 字节 = 148,500
        assertEquals(148_500L, estimate)
    }

    private suspend fun importSource(sourceUrl: String, base: String) {
        val json = """
            [{
              "bookSourceUrl": "$sourceUrl",
              "bookSourceName": "测试源",
              "searchUrl": "/s?q={{key}}",
              "ruleSearch": {"bookList": "div.result-list > div", "name": "h3 a@text", "bookUrl": "h3 a@href"},
              "ruleBookInfo": {"name": "h1@text", "tocUrl": "a.toc@href"},
              "ruleToc": {"chapterList": "#list dd", "chapterName": "a@text", "chapterUrl": "a@href"},
              "ruleContent": {"content": "#content@html"}
            }]
        """.trimIndent()
        SourceImporter(db.sourceDao()).import(ByteArrayInputStream(json.toByteArray()), defaultEnabled = true)
        assertTrue(sources.count(com.lektvo.reader.domain.source.SourceKind.BOOK) == 1)
    }
}
