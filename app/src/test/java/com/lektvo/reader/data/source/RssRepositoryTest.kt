package com.lektvo.reader.data.source

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.source.RssSource
import kotlinx.coroutines.flow.first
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
import java.io.File

/** 任务 8.2 / 8.3 / 8.5：刷新去重、已读保留、与书架进度互不影响。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RssRepositoryTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: LektvoDatabase
    private lateinit var repo: RssRepository
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer().apply { start() }
        repo = RssRepository(db, HttpFetcher(HttpFetcher.defaultClient(), RequestLimiter(defaultIntervalMs = 0)))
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

    private fun route(page: String = "rss_list.html") {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setBody(sample(page))
        }
    }

    private suspend fun seedSourceRow(url: String) {
        db.sourceDao().upsert(
            com.lektvo.reader.data.db.SourceEntity(
                url = url,
                kind = "RSS",
                name = "测试订阅",
                groupName = null,
                enabled = true,
                needsScript = false,
                ruleJson = "{}",
                lastImportedAt = 1L,
            ),
        )
    }

    private fun source() = RssSource(
        url = server.url("/").toString(),
        name = "测试订阅",
        icon = null,
        group = null,
        enabled = true,
        sortUrl = null,
        singleUrl = true,
        articleStyle = 0,
        ruleArticles = "id.content@h3",
        ruleTitle = "a@textNodes",
        ruleLink = "a@href",
    )

    @Test
    fun refreshWritesArticlesAndDeduplicates() = runTest {
        route()
        val source = source()
        seedSourceRow(source.url)

        repo.refresh(source, server.url("/").toString())
        val first = repo.observe(source.url).first()
        assertEquals(3, first.size)

        repo.refresh(source, server.url("/").toString())
        assertEquals("重复刷新不能产生重复条目", 3, repo.observe(source.url).first().size)
    }

    @Test
    fun refreshKeepsReadState() = runTest {
        route()
        val source = source()
        seedSourceRow(source.url)
        repo.refresh(source, server.url("/").toString())
        val article = repo.observe(source.url).first().first()

        repo.markRead(source.url, article.url)
        repo.refresh(source, server.url("/").toString())

        val after = repo.observe(source.url).first().first { it.url == article.url }
        assertTrue("刷新不能把已读改回未读", after.read)
        assertNotNull(after.readAt)
    }

    @Test
    fun readingArticleDoesNotTouchShelfProgress() = runTest {
        route()
        val source = source()
        seedSourceRow(source.url)
        repo.refresh(source, server.url("/").toString())
        val article = repo.observe(source.url).first().first()

        // 造一本「书」，验证文章已读与阅读进度完全无关
        val books = com.lektvo.reader.data.BookRepository(db, com.lektvo.reader.data.BookFiles(context))
        books.insertBook(
            Book("bx", "书", null, "a.txt", TextEncoding.UTF8, 100, 1, 1L, null),
            listOf(Chapter("bx", 0, "第一章", 0, 10, 10)),
        )
        books.saveProgress("bx", 0, 5)

        repo.markRead(source.url, article.url)

        val progress = books.progress("bx")!!
        assertEquals(0, progress.chapterOrdinal)
        assertEquals(5, progress.charOffset)
    }

    @Test
    fun failedRefreshKeepsPreviousArticles() = runTest {
        route()
        val source = source()
        seedSourceRow(source.url)
        repo.refresh(source, server.url("/").toString())
        assertEquals(3, repo.observe(source.url).first().size)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(500)
        }

        val failure = runCatching { repo.refresh(source, server.url("/").toString()) }
        assertTrue(failure.isFailure)
        assertEquals("刷新失败必须保留上次内容", 3, repo.observe(source.url).first().size)
    }

    @Test
    fun categoryParseForSingleUrlSource() {
        val categories = repo.categories(source())
        assertEquals(1, categories.size)
        assertFalse(categories[0].name.isBlank())
    }

    @Test
    fun clearRemovesArticlesButKeepsSource() = runTest {
        route()
        val source = source()
        seedSourceRow(source.url)
        repo.refresh(source, server.url("/").toString())
        repo.clear(source.url)
        assertTrue(repo.observe(source.url).first().isEmpty())
        assertNotNull("清空文章不应删除源本身", db.sourceDao().find(source.url))
    }

    @Test
    fun reimportingSourcePreservesArticlesAndReadState() = runTest {
        route()
        val source = source()
        seedSourceRow(source.url)
        repo.refresh(source, server.url("/").toString())
        val article = repo.observe(source.url).first().first()
        repo.markRead(source.url, article.url)

        // 重新导入同地址订阅源，不能触发外键级联删除已抓取文章和已读状态
        db.sourceDao().upsertPreservingUserState(
            listOf(
                com.lektvo.reader.data.db.SourceEntity(
                    url = source.url,
                    kind = "RSS",
                    name = "更新后的名称",
                    groupName = "新分组",
                    enabled = false,
                    needsScript = false,
                    ruleJson = "{\"updated\":true}",
                    lastImportedAt = 2L,
                ),
            ),
        )

        val articles = repo.observe(source.url).first()
        assertEquals(3, articles.size)
        val after = articles.first { it.url == article.url }
        assertTrue("重导源不能清空已读状态", after.read)
        assertNotNull(after.readAt)
        val updatedSource = db.sourceDao().find(source.url)!!
        assertEquals("更新后的名称", updatedSource.name)
        assertTrue("重导源应保留原启用状态", updatedSource.enabled)
    }
}
