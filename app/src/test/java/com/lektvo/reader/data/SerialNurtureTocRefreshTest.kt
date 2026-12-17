package com.lektvo.reader.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.source.BookCacheManager
import com.lektvo.reader.data.source.BookSourceEngine
import com.lektvo.reader.data.source.ChapterCache
import com.lektvo.reader.data.source.HttpFetcher
import com.lektvo.reader.data.source.NetChapterSource
import com.lektvo.reader.data.source.RequestLimiter
import com.lektvo.reader.data.source.SourceImporter
import com.lektvo.reader.data.source.SourceRepository
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.nurture.NurturePlanStatus
import com.lektvo.reader.domain.nurture.NurtureTargetKind
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SerialNurtureTocRefreshTest {

    private lateinit var server: MockWebServer
    private lateinit var db: LektvoDatabase
    private lateinit var books: BookRepository
    private lateinit var nurture: SerialNurtureRepository
    private lateinit var cacheManager: BookCacheManager
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val files = BookFiles(context)
        books = BookRepository(db, files)
        nurture = SerialNurtureRepository(db, books)
        val fetcher = HttpFetcher(HttpFetcher.defaultClient(), RequestLimiter(defaultIntervalMs = 0))
        val sources = SourceRepository(db, SourceImporter(db.sourceDao()), fetcher)
        val engine = BookSourceEngine(fetcher)
        val cache = ChapterCache(files)
        cacheManager = BookCacheManager(
            books = books,
            sources = sources,
            cache = cache,
            remote = NetChapterSource(books, sources, engine),
            engine = engine,
            nurture = nurture,
        )
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
    }

    private suspend fun seedBookWithSource(bookId: String = "b1"): String {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val ruleJson = """
            {
              "bookSourceUrl": "$baseUrl",
              "bookSourceName": "测试源",
              "enabled": true,
              "ruleToc": {
                "chapterList": "#toc li a",
                "chapterName": "text",
                "chapterUrl": "href"
              }
            }
        """.trimIndent()
        db.sourceDao().upsert(
            com.lektvo.reader.data.db.SourceEntity(
                url = baseUrl,
                kind = "BOOK",
                name = "测试源",
                groupName = null,
                enabled = true,
                needsScript = false,
                ruleJson = ruleJson,
                lastImportedAt = 1L,
            ),
        )
        val initialChapters = listOf(
            Chapter(bookId, 0, "第1章", -1, -1, 1000, "$baseUrl/c1"),
            Chapter(bookId, 1, "第2章", -1, -1, 1000, "$baseUrl/c2"),
            Chapter(bookId, 2, "第3章", -1, -1, 1000, "$baseUrl/c3"),
        )
        books.insertRemoteBook(
            Book(
                id = bookId,
                title = "连载测试",
                author = "作者",
                sourceFileName = "remote",
                encoding = TextEncoding.UTF8,
                totalChars = 3000,
                chapterCount = 3,
                createdAt = 1L,
                lastOpenedAt = 1L,
                sourceId = baseUrl,
                sourceBookUrl = "$baseUrl/book",
                cachedChapters = 0,
            ),
            initialChapters,
        )
        books.saveProgress(bookId, 0, 100, "$baseUrl/c1")
        return baseUrl
    }

    @Test
    fun insertBeforeStartReorderVolumeAndDuplicateOnlyCountTrueNewChapters() = runTest {
        val baseUrl = seedBookWithSource("b1")
        nurture.startOrEditPlan("b1", NurtureTargetKind.CHAPTERS, 10L, now = 1000L)

        // 目录变化：
        // - 起点前补入 3 章 (p1, p2, p3)
        // - 卷标题 (第一卷 风起)
        // - 原第2章和第3章重排，且重复出现 c2
        // - 末尾新增 2 章 (c4, c5)
        val html = """
            <html><body><ul id="toc">
                <li><a href="$baseUrl/p1">序章一</a></li>
                <li><a href="$baseUrl/p2">序章二</a></li>
                <li><a href="$baseUrl/p3">序章三</a></li>
                <li><a href="$baseUrl/c1">第1章</a></li>
                <li><a href="$baseUrl/vol1">第一卷 风起</a></li>
                <li><a href="$baseUrl/c3">第3章</a></li>
                <li><a href="$baseUrl/c2">第2章</a></li>
                <li><a href="$baseUrl/c2">第2章(重复)</a></li>
                <li><a href="$baseUrl/c4">第4章</a></li>
                <li><a href="$baseUrl/c5">第5章</a></li>
            </ul></body></html>
        """.trimIndent()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody(html)
        }

        cacheManager.refreshToc("b1")
        cacheManager.refreshToc("b1")

        val plan = nurture.latestPlan("b1")!!
        // c2, c3, c4, c5 = 4 章（不含 p1~p3、不含 c1、不含卷标题、不含重复 c2）
        assertEquals(4, plan.accumulatedChapters)
        assertFalse(plan.startLost)
        assertNotNull(plan.lastSuccessAt)
        assertNull(plan.lastError)

        val history = nurture.updateHistorySince("b1", 0L)
        assertEquals(2, history.size)
        // 第一次刷新新增 c4, c5（以及 p1~p3 共 5 个正文章url），第二次刷新新增 0
        assertEquals(0, history.first().addedChapters)
        assertEquals(5, history.last().addedChapters)
    }

    @Test
    fun startLostPausesCalculationAndRelocateRestores() = runTest {
        val baseUrl = seedBookWithSource("b2")
        nurture.startOrEditPlan("b2", NurtureTargetKind.CHAPTERS, 5L, now = 1000L)

        // 刷新后原起点 c1 消失
        val html = """
            <html><body><ul id="toc">
                <li><a href="$baseUrl/c2">第2章</a></li>
                <li><a href="$baseUrl/c3">第3章</a></li>
                <li><a href="$baseUrl/c4">第4章</a></li>
            </ul></body></html>
        """.trimIndent()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody(html)
        }
        cacheManager.refreshToc("b2")

        val lost = nurture.latestPlan("b2")!!
        assertTrue(lost.startLost)
        assertEquals(0, lost.accumulatedChapters)
        assertEquals(NurturePlanStatus.ACTIVE, lost.status)

        // 重新定位到第2章（ordinal = 0）
        val relocated = nurture.relocateStart("b2", 0, now = 2000L)!!
        assertFalse(relocated.startLost)
        assertEquals(2, relocated.accumulatedChapters)
    }

    @Test
    fun concurrentRefreshIsSerializedAndFailurePreservesLastSuccess() = runTest {
        val baseUrl = seedBookWithSource("b3")
        nurture.startOrEditPlan("b3", NurtureTargetKind.CHAPTERS, 5L, now = 1000L)

        val html1 = """<html><body><ul id="toc">
            <li><a href="$baseUrl/c1">第1章</a></li>
            <li><a href="$baseUrl/c2">第2章</a></li>
            <li><a href="$baseUrl/c3">第3章</a></li>
            <li><a href="$baseUrl/c4">第4章</a></li>
        </ul></body></html>"""
        val html2 = """<html><body><ul id="toc">
            <li><a href="$baseUrl/c1">第1章</a></li>
            <li><a href="$baseUrl/c2">第2章</a></li>
            <li><a href="$baseUrl/c3">第3章</a></li>
            <li><a href="$baseUrl/c4">第4章</a></li>
            <li><a href="$baseUrl/c5">第5章</a></li>
        </ul></body></html>"""
        var mode = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (mode) {
                0 -> MockResponse().setBody(html1)
                1 -> MockResponse().setResponseCode(500)
                else -> MockResponse().setBody(html2)
            }
        }

        listOf(
            async { cacheManager.refreshToc("b3") },
            async { cacheManager.refreshToc("b3") },
        ).awaitAll()

        val afterConcurrent = nurture.latestPlan("b3")!!
        val lastSuccess = afterConcurrent.lastSuccessAt!!
        assertTrue(afterConcurrent.accumulatedChapters >= 2)

        // 断网 / 服务端 500 失败
        mode = 1
        val failed = runCatching { cacheManager.refreshToc("b3") }
        assertTrue(failed.isFailure)

        val afterFail = nurture.latestPlan("b3")!!
        assertNotNull(afterFail.lastError)
        assertEquals(lastSuccess, afterFail.lastSuccessAt)
        // 失败不记入 updateHistory
        assertEquals(2, nurture.updateHistorySince("b3", 0L).size)

        // 重试成功清除错误
        mode = 2
        cacheManager.refreshToc("b3")
        val afterRetry = nurture.latestPlan("b3")!!
        assertNull(afterRetry.lastError)
    }
}
