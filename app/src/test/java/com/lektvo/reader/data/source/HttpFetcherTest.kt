package com.lektvo.reader.data.source

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.TimeUnit

/**
 * 任务 3.3 / 3.4：超时、重试、请求头、Cookie 与节流。
 *
 * 用 MockWebServer 而不是打真实站点：这些是「抓取器自己的行为」，必须可离线复现。
 */
class HttpFetcherTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun fetcher(timeoutMs: Long = 2_000, retries: Int = 1): HttpFetcher =
        HttpFetcher(
            client = HttpFetcher.defaultClient().newBuilder()
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build(),
            limiter = RequestLimiter(globalConcurrency = 6, defaultIntervalMs = 0),
            timeoutMs = timeoutMs,
            retries = retries,
        )

    @Test
    fun successReturnsBody() = runTest {
        server.enqueue(MockResponse().setBody("<html>ok</html>"))
        val response = fetcher().fetch(FetchRequest(server.url("/a").toString()))
        assertEquals(200, response.code)
        assertEquals("<html>ok</html>", response.body)
    }

    @Test
    fun serverErrorIsRetriedOnce() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setBody("recovered"))

        val response = fetcher().fetch(FetchRequest(server.url("/b").toString()))
        assertEquals("recovered", response.body)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun clientErrorIsNotRetried() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))

        try {
            fetcher().fetch(FetchRequest(server.url("/c").toString()))
            fail("404 必须抛错")
        } catch (failure: FetchFailure.Http) {
            assertEquals(404, failure.code)
        }
        assertEquals("4xx 不重试", 1, server.requestCount)
    }

    @Test
    fun customHeadersAreSent() = runTest {
        server.enqueue(MockResponse().setBody("ok"))
        fetcher().fetch(
            FetchRequest(
                url = server.url("/d").toString(),
                headers = mapOf("User-Agent" to "Lektvo/1.0", "Referer" to "https://example.com"),
            ),
        )
        val recorded = server.takeRequest()
        assertEquals("Lektvo/1.0", recorded.getHeader("User-Agent"))
        assertEquals("https://example.com", recorded.getHeader("Referer"))
    }

    @Test
    fun postBodyIsSent() = runTest {
        server.enqueue(MockResponse().setBody("ok"))
        fetcher().fetch(
            FetchRequest(
                url = server.url("/e").toString(),
                method = "POST",
                body = "kw=斗破",
                headers = mapOf("Content-Type" to "application/x-www-form-urlencoded"),
            ),
        )
        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("kw=斗破", recorded.body.readUtf8())
    }

    @Test
    fun cookiesAreSharedAcrossRequests() = runTest {
        server.enqueue(MockResponse().setHeader("Set-Cookie", "sid=abc; Path=/").setBody("first"))
        server.enqueue(MockResponse().setBody("second"))

        val fetcher = fetcher()
        fetcher.fetch(FetchRequest(server.url("/f1").toString()))
        fetcher.fetch(FetchRequest(server.url("/f2").toString()))

        server.takeRequest()
        val second = server.takeRequest()
        assertEquals("sid=abc", second.getHeader("Cookie"))
    }

    @Test
    fun timeoutBecomesFetchFailure() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        try {
            fetcher(timeoutMs = 200, retries = 0)
                .fetch(FetchRequest(server.url("/g").toString()))
            fail("必须超时")
        } catch (failure: FetchFailure) {
            assertTrue("超时应归类为 Timeout，实际 $failure", failure is FetchFailure.Timeout)
        }
    }

    @Test
    fun unreachableHostBecomesNetworkFailure() = runTest {
        val port = server.port
        server.shutdown()
        try {
            fetcher(retries = 0).fetch(FetchRequest("http://127.0.0.1:$port/x"))
            fail("必须失败")
        } catch (failure: FetchFailure) {
            assertTrue(failure is FetchFailure.Network)
        }
    }

    // ---------------------------------------------------------------- 3.4 节流

    @Test
    fun sameHostRequestsAreSpaced() = runTest {
        val delays = mutableListOf<Long>()
        var now = 0L
        val limiter = RequestLimiter(
            globalConcurrency = 6,
            defaultIntervalMs = 300,
            now = { now },
            sleep = { millis ->
                delays += millis
                now += millis
            },
        )

        limiter.withSlot("example.com") { }
        limiter.withSlot("example.com") { }
        limiter.withSlot("example.com") { }

        assertEquals(listOf(300L, 300L), delays)
    }

    @Test
    fun differentHostsDoNotWaitForEachOther() = runTest {
        val delays = mutableListOf<Long>()
        var now = 0L
        val limiter = RequestLimiter(
            defaultIntervalMs = 300,
            now = { now },
            sleep = { millis ->
                delays += millis
                now += millis
            },
        )

        limiter.withSlot("a.com") { }
        limiter.withSlot("b.com") { }
        assertTrue("不同源之间不应互相排队：$delays", delays.isEmpty())
    }

    @Test
    fun globalConcurrencyIsCapped() = runTest {
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val limiter = RequestLimiter(globalConcurrency = 3, defaultIntervalMs = 0)

        val jobs = (1..12).map {
            async {
                limiter.withSlot("host$it") {
                    val current = active.incrementAndGet()
                    peak.updateAndGet { maxOf(it, current) }
                    delay(10)
                    active.decrementAndGet()
                }
            }
        }
        jobs.awaitAll()

        assertTrue("并发峰值 $peak 超过上限 3", peak.get() <= 3)
    }

    @Test
    fun gbkHtmlWithoutCharsetHeaderDecodesAndPostInfersContentType() = runTest {
        val html = "<html><head><meta charset=\"gbk\"></head><body>斗破苍穹</body></html>"
        val gbkBytes = okio.Buffer().write(html.toByteArray(java.nio.charset.Charset.forName("GBK")))
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody(gbkBytes))

        val res = fetcher().fetch(FetchRequest(server.url("/gbk").toString()))
        assertTrue("GBK 页面应正确解码，实际：${res.body}", res.body.contains("斗破苍穹"))

        server.enqueue(MockResponse().setBody("ok"))
        fetcher().fetch(FetchRequest(server.url("/post").toString(), method = "POST", body = "kw=斗破"))
        server.takeRequest()
        val postReq = server.takeRequest()
        assertTrue(
            "POST 缺省应带 form Content-Type，实际：${postReq.getHeader("Content-Type")}",
            postReq.getHeader("Content-Type")?.startsWith("application/x-www-form-urlencoded") == true,
        )
    }

    @Test
    fun oversizedResponseIsRejectedWithoutRetrying() = runTest {
        val bigPayload = "x".repeat(4096)
        server.enqueue(MockResponse().setBody(bigPayload))
        server.enqueue(MockResponse().setBody("should-not-retry"))

        val cappedFetcher = HttpFetcher(
            client = HttpFetcher.defaultClient(),
            limiter = RequestLimiter(globalConcurrency = 6, defaultIntervalMs = 0),
            timeoutMs = 2_000,
            retries = 1,
            maxBodyBytes = 1024,
        )

        try {
            cappedFetcher.fetch(FetchRequest(server.url("/huge").toString()))
            fail("超过体积上限的响应必须抛错")
        } catch (failure: FetchFailure.Network) {
            assertEquals(false, failure.retryable)
        }
        assertEquals("体积超限不应重试第二次下载", 1, server.requestCount)
    }

    @Test
    fun cookieJarHonorsPathSecureDomainAndExpiry() {
        val jar = HttpFetcher.cookieJar()
        val loginUrl = okhttp3.HttpUrl.Builder()
            .scheme("https")
            .host("www.example.com")
            .addPathSegment("login")
            .build()
        val cookies = listOf(
            okhttp3.Cookie.parse(loginUrl, "shared=1; Domain=example.com; Path=/")!!,
            okhttp3.Cookie.parse(loginUrl, "sec=top; Domain=example.com; Path=/; Secure")!!,
            okhttp3.Cookie.parse(loginUrl, "scoped=adm; Path=/admin")!!,
        )
        jar.saveFromResponse(loginUrl, cookies)

        val httpsSub = okhttp3.HttpUrl.Builder()
            .scheme("https")
            .host("api.example.com")
            .addPathSegment("books")
            .build()
        assertEquals(
            setOf("shared", "sec"),
            jar.loadForRequest(httpsSub).map { it.name }.toSet(),
        )

        val httpSub = okhttp3.HttpUrl.Builder()
            .scheme("http")
            .host("api.example.com")
            .addPathSegment("books")
            .build()
        assertEquals(
            setOf("shared"),
            jar.loadForRequest(httpSub).map { it.name }.toSet(),
        )

        val adminUrl = okhttp3.HttpUrl.Builder()
            .scheme("https")
            .host("www.example.com")
            .addPathSegments("admin/panel")
            .build()
        assertEquals(
            setOf("shared", "sec", "scoped"),
            jar.loadForRequest(adminUrl).map { it.name }.toSet(),
        )

        // Max-Age=0 应立即清理对应 Cookie
        val deleteShared = okhttp3.Cookie.parse(loginUrl, "shared=; Domain=example.com; Path=/; Max-Age=0")!!
        jar.saveFromResponse(loginUrl, listOf(deleteShared))
        assertEquals(
            emptySet<String>(),
            jar.loadForRequest(httpSub).map { it.name }.toSet(),
        )
    }
}
