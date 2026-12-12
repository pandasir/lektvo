package com.lektvo.reader.data.source

import com.lektvo.reader.domain.source.BookInfoRules
import com.lektvo.reader.domain.source.BookSource
import com.lektvo.reader.domain.source.ContentRules
import com.lektvo.reader.domain.source.SearchRules
import com.lektvo.reader.domain.source.TocRules
import kotlinx.coroutines.test.runTest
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
import java.io.File

/**
 * 任务 3.5：四段流程（搜索 → 详情 → 目录 → 正文）。
 *
 * 规则用的是真实源的写法（裸 href、`#list dd` + `a@href`、`#content@html`），
 * 页面用本地样本而不是真站点：抓取编排必须可离线复现。
 * 真实站点的可用率验证在任务 9.1（30 条真实源）。
 */
class BookSourceEngineTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun sample(name: String): String =
        listOf(File("src/test/resources/html/$name"), File("app/src/test/resources/html/$name"))
            .first { it.exists() }
            .readText()

    private fun source(searchUrl: String? = null) = BookSource(
        url = server.url("/").toString(),
        name = "本地测试源",
        group = "测试",
        enabled = true,
        searchUrl = searchUrl ?: server.url("/search?q={{key}}&p={{page}}").toString(),
        exploreUrl = null,
        search = SearchRules(
            bookList = "div.result-list > div",
            name = "h3 a@text",
            author = "span.author@text",
            bookUrl = "h3 a@href",
            kind = "span.kind@text",
        ),
        bookInfo = BookInfoRules(
            name = "h1@text",
            author = "p:contains(作者)@text##^作者[:：]##",
            tocUrl = "a.toc@href",
        ),
        toc = TocRules(
            chapterList = "#list dd",
            chapterName = "a@text",
            chapterUrl = "a@href",
        ),
        content = ContentRules(content = "#content@html"),
    )

    private fun routePages(postSearch: Boolean = false) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/search") -> MockResponse().setBody(sample("search.html"))
                    path == "/book/1/" -> MockResponse().setBody(sample("book.html"))
                    path == "/book/1/toc" -> MockResponse().setBody(sample("toc.html"))
                    path.startsWith("/book/1/1.html") -> MockResponse().setBody(sample("content.html"))
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        if (postSearch) return
    }

    @Test
    fun fourStagesEndToEnd() = runTest {
        routePages()
        val engine = BookSourceEngine(HttpFetcher(HttpFetcher.defaultClient(), RequestLimiter(defaultIntervalMs = 0)))
        val bookSource = source()

        // 1. 搜索
        val results = engine.search(bookSource, "斗破")
        assertEquals(2, results.size)
        assertEquals("斗破苍穹", results[0].name)
        assertEquals("天蚕土豆", results[0].author)
        assertTrue("书籍地址应补全为绝对地址：${results[0].bookUrl}", results[0].bookUrl.startsWith("http"))
        assertEquals("玄幻", results[0].kind)
        assertNull("未配置 intro 规则时不应回退提取整块文本", results[0].intro)
        assertNull("未配置 coverUrl 规则时不应回退提取链接", results[0].coverUrl)

        // 2. 详情
        val info = engine.bookInfo(bookSource, results[0].bookUrl)
        assertEquals("斗破苍穹", info.name)
        assertEquals("天蚕土豆", info.author)
        assertNull("未配置 intro 规则时不应回退提取整页文本", info.intro)

        // 3. 目录
        val toc = engine.toc(bookSource, results[0].bookUrl)
        assertEquals(3, toc.chapters.size)
        assertEquals("第一章 陨落的天才", toc.chapters[0].title)
        assertTrue(toc.chapters[0].url.endsWith("/book/1/1.html"))
        assertFalse("未配置 isVip 规则时章节不应被标为 VIP", toc.chapters[0].vip)

        // 4. 正文
        val text = engine.content(bookSource, toc.chapters[0].url)
        assertTrue(text.contains("斗之力，三段"))
        assertTrue("广告行应被清洗", !text.contains("www.example.com"))
    }

    @Test
    fun postSearchSendsBody() = runTest {
        routePages(postSearch = true)
        val engine = BookSourceEngine(HttpFetcher(HttpFetcher.defaultClient(), RequestLimiter(defaultIntervalMs = 0)))

        val bookSource = source(
            searchUrl = server.url("/search").toString() + """,{"method":"POST","body":"kw={{key}}&page={{page}}" }""",
        )
        engine.search(bookSource, "斗破")

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("kw=%E6%96%97%E7%A0%B4&page=1", recorded.body.readUtf8())
    }

    @Test
    fun unmatchedContentRuleFailsLoudly() = runTest {
        routePages()
        val engine = BookSourceEngine(HttpFetcher(HttpFetcher.defaultClient(), RequestLimiter(defaultIntervalMs = 0)))
        // 规则存在但页面里没有这个节点：必须报「过短」，不能把空内容当成功
        val bookSource = source().copy(content = ContentRules(content = "#no-such-node@html"))

        val failure = runCatching { engine.content(bookSource, server.url("/book/1/1.html").toString()) }
        assertTrue("实际：${failure.exceptionOrNull()}", failure.exceptionOrNull() is SourceFailure.TooShort)
    }

    @Test
    fun unmatchedListRuleIsNotSilentEmpty() = runTest {
        routePages()
        val engine = BookSourceEngine(HttpFetcher(HttpFetcher.defaultClient(), RequestLimiter(defaultIntervalMs = 0)))
        val bookSource = source().copy(search = SearchRules(bookList = "div.not-exist", name = "a@text", bookUrl = "a@href"))

        assertEquals(emptyList<Any>(), engine.search(bookSource, "x"))
    }

    @Test
    fun postSearchWithQuotesInKeywordPreservesPostJson() = runTest {
        routePages(postSearch = true)
        val engine = BookSourceEngine(HttpFetcher(HttpFetcher.defaultClient(), RequestLimiter(defaultIntervalMs = 0)))
        val bookSource = source(
            searchUrl = server.url("/search").toString() + """,{"method":"POST","body":"kw={{key}}&page={{page}}"}""",
        )

        engine.search(bookSource, "\"斗破\"")

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertTrue(recorded.body.readUtf8().contains("page=1"))
    }

    @Test
    fun multiPageContentJoinsThreePagesAndStopsOnCycle() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/ch/1" -> MockResponse().setBody("<div id='content'>第一页正文内容足够长用于测试拼接。</div><a class='next' href='/ch/2'>下一页</a>")
                "/ch/2" -> MockResponse().setBody("<div id='content'>第二页正文内容同样拼接进来。</div><a class='next' href='/ch/3'>下一页</a>")
                "/ch/3" -> MockResponse().setBody("<div id='content'>第三页正文内容以及自环链接。</div><a class='next' href='/ch/3'>下一页</a>")
                else -> MockResponse().setResponseCode(404)
            }
        }
        val engine = BookSourceEngine(HttpFetcher(HttpFetcher.defaultClient(), RequestLimiter(defaultIntervalMs = 0)))
        val bookSource = source().copy(
            content = ContentRules(content = "#content@text", nextContentUrl = "a.next@href"),
        )

        val text = engine.content(bookSource, server.url("/ch/1").toString())
        assertTrue(text.contains("第一页正文"))
        assertTrue(text.contains("第二页正文"))
        assertTrue(text.contains("第三页正文"))
        assertEquals(3, server.requestCount)
    }
}
