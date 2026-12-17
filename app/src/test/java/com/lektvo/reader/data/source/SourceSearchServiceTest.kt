package com.lektvo.reader.data.source

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.BookFiles
import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.data.db.LektvoDatabase
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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
import java.io.ByteArrayInputStream
import java.io.File

/** 任务 10.1 / 10.3：多源搜索的失败隔离与加入书架去重。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SourceSearchServiceTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: LektvoDatabase
    private lateinit var books: BookRepository
    private lateinit var sources: SourceRepository
    private lateinit var service: SourceSearchService
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        books = BookRepository(db, BookFiles(context))
        server = MockWebServer().apply { start() }
        val fetcher = HttpFetcher(HttpFetcher.defaultClient(), RequestLimiter(defaultIntervalMs = 0))
        sources = SourceRepository(db, SourceImporter(db.sourceDao()), fetcher)
        service = SourceSearchService(books, sources, BookSourceEngine(fetcher))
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

    private fun route() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/searchGood") -> MockResponse().setBody(sample("search.html"))
                    path.startsWith("/searchBad") -> MockResponse().setResponseCode(500)
                    path == "/book/1/toc" -> MockResponse().setBody(sample("toc.html"))
                    path.startsWith("/book/1/") && path.endsWith(".html") -> MockResponse().setBody(sample("content.html"))
                    path.startsWith("/book/") -> MockResponse().setBody(sample("book.html"))
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }

    private fun sourceJson(name: String, searchPath: String): String = """
        {
          "bookSourceUrl": "${server.url("/")}$name",
          "bookSourceName": "$name",
          "enabled": true,
          "searchUrl": "$searchPath?q={{key}}",
          "ruleSearch": {"bookList": "div.result-list > div", "name": "h3 a@text", "author": "span.author@text", "bookUrl": "h3 a@href"},
          "ruleBookInfo": {"name": "h1@text", "tocUrl": "a.toc@href"},
          "ruleToc": {"chapterList": "#list dd", "chapterName": "a@text", "chapterUrl": "a@href"},
          "ruleContent": {"content": "#content@html"}
        }
    """.trimIndent()

    private suspend fun import(vararg json: String) {
        SourceImporter(db.sourceDao()).import(
            ByteArrayInputStream("[${json.joinToString(",")}]".toByteArray()),
            defaultEnabled = true,
        )
    }

    @Test
    fun oneBadSourceDoesNotBlockOthers() = runTest {
        route()
        import(sourceJson("good", "/searchGood"), sourceJson("bad", "/searchBad"))

        val outcome = service.search("斗破")

        assertEquals(2, outcome.usedSources)
        assertTrue("好源应返回结果", outcome.hits.isNotEmpty())
        assertEquals(1, outcome.failures.size)
        assertEquals("bad", outcome.failures.first().sourceName)
        assertTrue(outcome.hits.first().sourceName == "good")
    }

    @Test
    fun allSourcesFailingIsReportedNotSilent() = runTest {
        route()
        import(sourceJson("bad", "/searchBad"))

        val outcome = service.search("斗破")
        assertTrue(outcome.hits.isEmpty())
        assertEquals(1, outcome.failures.size)
        assertTrue(outcome.failures.first().reason.contains("500"))
    }

    @Test
    fun searchUsesOnlyEnabledSources() = runTest {
        route()
        import(sourceJson("good", "/searchGood"))
        sources.setEnabled(server.url("/").toString() + "good", false)

        val outcome = service.search("斗破")
        assertEquals(0, outcome.usedSources)
        assertTrue(outcome.hits.isEmpty())
        assertFalse(outcome.truncated)
    }

    @Test
    fun addToShelfIsIdempotent() = runTest {
        route()
        import(sourceJson("good", "/searchGood"))
        val outcome = service.search("斗破")
        val hit = outcome.hits.first()

        val firstId = service.addToShelf(hit)
        val secondId = service.addToShelf(hit)

        assertEquals("同一本书重复加入必须返回同一个 id", firstId, secondId)
        assertEquals(1, books.count())
        assertEquals(3, books.chapters(firstId).size)
        val book = books.find(firstId)!!
        assertTrue(book.isRemote)
        assertEquals("斗破苍穹", book.title)
        assertEquals(hit.sourceId, book.sourceId)
    }

    @Test
    fun previewReadsChaptersWithoutAddingBookOrProgress() = runTest {
        route()
        import(sourceJson("good", "/searchGood"))
        val hit = service.search("斗破").hits.first()

        val preview = service.loadPreview(hit.book)
        assertEquals(3, preview.chapters.size)
        assertTrue(preview.loadChapter(preview.chapters.first()).isNotBlank())
        assertTrue(preview.loadChapter(preview.chapters[1]).isNotBlank())
        assertEquals(0, books.count())
        assertTrue(books.chapters(preview.book.id).isEmpty())
        assertNull(books.progress(preview.book.id))
    }

    @Test
    fun savingPreviewReusesTocAndKeepsInitialProgressOnDuplicateSave() = runTest {
        route()
        import(sourceJson("good", "/searchGood"))
        val hit = service.search("斗破").hits.first()
        val preview = service.loadPreview(hit.book)
        val charOffset = preview.loadChapter(preview.chapters[1]).length / 2
        val requestsBeforeSave = server.requestCount

        val first = async { service.addToShelf(preview, chapterIndex = 1, charOffset = charOffset) }
        val second = async { service.addToShelf(preview, chapterIndex = 1, charOffset = charOffset) }
        val id = first.await()
        assertEquals(id, second.await())
        assertEquals(id, service.addToShelf(preview, chapterIndex = 0, charOffset = 0))
        assertEquals(1, books.count())
        assertEquals(preview.chapters, books.chapters(id))
        val progress = requireNotNull(books.progress(id))
        assertEquals(1, progress.chapterOrdinal)
        assertEquals(charOffset, progress.charOffset)
        assertEquals(preview.chapters[1].remoteUrl, progress.chapterUrl)
        assertEquals(requestsBeforeSave, server.requestCount)
    }

    @Test
    fun searchOutcomeMarksTruncation() {
        val outcome = SearchOutcome(emptyList(), emptyList(), usedSources = 30, enabledSources = 120)
        assertTrue(outcome.truncated)
        assertEquals(30, SourceSearchService.MAX_SOURCES)
        assertFalse(SearchOutcome(emptyList(), emptyList(), 30, 30).truncated)
    }

    @Test
    fun emptyKeywordDoesNothing() = runTest {
        route()
        import(sourceJson("good", "/searchGood"))
        val outcome = service.search("   ")
        assertEquals(0, outcome.usedSources)
        assertEquals(0, server.requestCount)
    }

    @Test fun rapidSourcePublishesBeforeSlowSourceAndCancellationStopsDelivery() = runTest {
        val release = java.util.concurrent.CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path.orEmpty().startsWith("/slow")) release.await(3, java.util.concurrent.TimeUnit.SECONDS)
                return MockResponse().setBody(sample("search.html"))
            }
        }
        import(sourceJson("fast", "/fast"), sourceJson("slow", "/slow"))
        val batches = mutableListOf<SearchBatch>()
        val job = launch {
            service.search("斗破", onBatch = {
                batches.add(it)
                coroutineContext[kotlinx.coroutines.Job]!!.cancel()
                release.countDown()
            })
        }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals("fast", batches.single().hits.first().sourceName)
    }

    @Test fun limitAndTimeoutAreReported() = runTest {
        route()
        import(*(1..31).map { sourceJson("s$it", "/searchBad") }.toTypedArray())
        val outcome = service.search("三国")
        assertTrue(outcome.truncated)
        assertEquals(30, outcome.usedSources)
        assertEquals(30, outcome.failures.size)
        assertTrue(FailureMessages.describe(java.net.SocketTimeoutException()).isNotBlank())
    }

    @Test fun groupByKnownTitleAndAuthorOnly() {
        fun hit(source: String, page: String, author: String?) = SearchHit(
            com.lektvo.reader.domain.source.SourceBook(source, " 三国 ", author, page), source, source, false,
        )
        val first = hit("甲", "1", "罗")
        val groups = com.lektvo.reader.ui.source.groupedHits(listOf(first, first,
            hit("乙", "1", " 罗"), hit("甲", "2", "罗"), hit("乙", "2", "陈"),
            hit("甲", "3", null), hit("乙", "3", null)), "三国", true)
        assertEquals(listOf(3, 1, 1, 1), groups.map { it.size })
    }

    @Test fun normalizeAuthorPrefixAndMergeUniqueTitleAuthor() {
        fun hit(source: String, page: String, author: String?) = SearchHit(
            com.lektvo.reader.domain.source.SourceBook(source, "原来我是仙道天骄", author, page), source, source, false,
        )
        val groups = com.lektvo.reader.ui.source.groupedHits(
            listOf(
                hit("甲", "1", "醋六香"),
                hit("乙", "1", "作者：醋六香"),
                hit("丙", "1", "作者: 醋六香"),
                hit("丁", "1", null),
                hit("戊", "1", "  "),
            ),
            "原来我是仙道天骄",
            true,
        )
        assertEquals(listOf(5), groups.map { it.size })
    }
}
