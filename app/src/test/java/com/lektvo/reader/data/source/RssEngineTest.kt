package com.lektvo.reader.data.source

import com.lektvo.reader.domain.source.RssSource
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** 任务 8.1 / 8.2 / 8.4：分类解析、列表抓取、正文抽取。 */
class RssEngineTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() = server.shutdown()

    private fun sample(name: String): String =
        listOf(File("src/test/resources/html/$name"), File("app/src/test/resources/html/$name"))
            .first { it.exists() }
            .readText()

    private fun source(
        sortUrl: String? = null,
        contentRule: String? = null,
    ) = RssSource(
        url = server.url("/").toString(),
        name = "测试订阅",
        icon = null,
        group = null,
        enabled = true,
        sortUrl = sortUrl,
        singleUrl = true,
        articleStyle = 0,
        ruleArticles = "id.content@h3",
        ruleTitle = "a@textNodes",
        ruleLink = "a@href",
        ruleNextPage = "a.next@href",
        ruleContent = contentRule,
    )

    private fun route(article: Boolean = false) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/" || path.startsWith("/page") -> MockResponse().setBody(sample("rss_list.html"))
                    path.startsWith("/post/") && article -> MockResponse().setBody(sample("rss_article.html"))
                    path.startsWith("/post/") -> MockResponse().setBody("<html><body>文章页</body></html>")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }

    private fun engine() = RssEngine(HttpFetcher(HttpFetcher.defaultClient(), RequestLimiter(defaultIntervalMs = 0)))

    // ---------------------------------------------------------------- 8.1

    @Test
    fun singleUrlSourceHasOneCategory() {
        val categories = engine().categories(source(sortUrl = null))
        assertEquals(1, categories.size)
        assertEquals("测试订阅", categories[0].name)
        assertEquals(server.url("/").toString(), categories[0].url)
    }

    @Test
    fun multiCategorySortUrlIsParsed() {
        val sortUrl = "首页::/\n书源::https://other.example/docs"
        val categories = engine().categories(source(sortUrl = sortUrl))
        assertEquals(2, categories.size)
        assertEquals("首页", categories[0].name)
        assertEquals(server.url("/").toString(), categories[0].url)
        assertEquals("书源", categories[1].name)
        assertEquals("https://other.example/docs", categories[1].url)
    }

    @Test
    fun malformedSortUrlFallsBackToSingleCategory() {
        val categories = engine().categories(source(sortUrl = "没有分隔符的一行"))
        assertEquals(1, categories.size)
        assertEquals("测试订阅", categories[0].name)
    }

    // ---------------------------------------------------------------- 8.2

    @Test
    fun listExtractsArticlesAndNextPage() = runTest {
        route()
        val page = engine().articles(source(), server.url("/").toString())

        assertEquals(3, page.articles.size)
        assertEquals("书源更新：全量同步完成", page.articles[0].title)
        assertTrue("链接应补全为绝对地址", page.articles[0].url.startsWith("http"))
        assertNull("未配置摘要规则时应为 null", page.articles[0].summary)
        assertNull("未配置图片规则时应为 null", page.articles[0].imageUrl)
        assertEquals(server.url("/page/2").toString(), page.nextUrl)
    }

    @Test
    fun emptyRuleYieldsNoArticles() = runTest {
        route()
        val noRule = source().copy(ruleArticles = null)
        assertEquals(emptyList<Any>(), engine().articles(noRule, server.url("/").toString()).articles)
    }

    @Test
    fun dateParsingToleratesFormats() {
        val engine = engine()
        assertEquals(1_700_000_000_000L, engine.parseDate("1700000000"))
        assertTrue((engine.parseDate("2024-03-05 10:20:30") ?: 0) > 0)
        assertTrue((engine.parseDate("2024年03月05日") ?: 0) > 0)
        assertNull(engine.parseDate(""))
        assertNull(engine.parseDate("昨天"))
    }

    // ---------------------------------------------------------------- 8.4

    @Test
    fun contentIsExtractedWhenRuleDeclared() = runTest {
        route(article = true)
        val text = engine().content(source(contentRule = "#post@html"), server.url("/post/1").toString())
        assertTrue(text!!.contains("第一段正文"))
        assertTrue(text.contains("第二段"))
        assertTrue("广告行应被清洗", !text.contains("www.example.com"))
    }

    @Test
    fun contentIsNullWhenRuleMissing() = runTest {
        route(article = true)
        assertNull("没有正文规则时调用方应用内置网页打开", engine().content(source(contentRule = null), server.url("/post/1").toString()))
    }

    @Test
    fun emptyNextPageRuleResultReturnsNullInsteadOfSelfLoop() = runTest {
        route()
        val lastPageSource = source().copy(ruleNextPage = "a.no-such-next@href")
        val page = engine().articles(lastPageSource, server.url("/").toString())
        assertEquals(3, page.articles.size)
        assertNull("末页找不到下一页链接时 nextUrl 必须为 null", page.nextUrl)
    }
}
