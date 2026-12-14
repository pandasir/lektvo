package com.lektvo.reader.data.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** 抓取请求。POST 用 [body] 区分，`null` 即 GET。 */
data class FetchRequest(
    val url: String,
    val method: String = "GET",
    val body: String? = null,
    val headers: Map<String, String> = emptyMap(),
)

data class FetchResponse(
    val code: Int,
    val body: String,
    val url: String,
)

/** 抓取失败的分类：UI 上要能区分「网络不可达 / 站点错误 / 被拦」 */
sealed class FetchFailure(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Timeout(url: String) : FetchFailure("请求超时：$url")

    class Http(val code: Int, url: String) : FetchFailure("站点返回 $code：$url")

    class Network(url: String, cause: Throwable) : FetchFailure("网络不可达：$url", cause)
}

/**
 * 抓取器（任务 3.3，design.md D5）。
 *
 * 三条硬性行为：
 * 1. 超时 10s；
 * 2. 只对「网络异常与 5xx」重试一次，4xx 不重试（重试 403 只会更快被封）；
 * 3. Cookie 按域共享（47.1% 的源依赖会话 Cookie 才能在目录页之后继续取正文）。
 */
class HttpFetcher(
    /** 进程内共享的 OkHttp 客户端；封面下载等旁路也复用它，避免多一份连接池与线程 */
    val client: OkHttpClient,
    private val limiter: RequestLimiter = RequestLimiter(),
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val retries: Int = 1,
) {

    suspend fun fetch(request: FetchRequest): FetchResponse {
        val host = request.url.toHttpUrlOrNull()?.host ?: request.url
        return limiter.withSlot(host) { executeWithRetry(request) }
    }

    private suspend fun executeWithRetry(request: FetchRequest): FetchResponse {
        var lastError: FetchFailure? = null
        var attempt = 0
        while (attempt <= retries) {
            try {
                return execute(request)
            } catch (failure: FetchFailure) {
                lastError = failure
                val retryable = failure is FetchFailure.Timeout ||
                    failure is FetchFailure.Network ||
                    (failure is FetchFailure.Http && failure.code >= 500)
                if (!retryable || attempt == retries) throw failure
                attempt++
            }
        }
        throw lastError ?: FetchFailure.Network(request.url, IOException("unknown"))
    }

    private suspend fun execute(request: FetchRequest): FetchResponse = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(request.url)
        request.headers.forEach { (key, value) -> builder.header(key, value) }
        val body = request.body
        val okRequest = if (request.method.equals("POST", ignoreCase = true) || body != null) {
            builder.post((body ?: "").toRequestBody()).build()
        } else {
            builder.get().build()
        }

        val call = client.newCall(okRequest)
        try {
            call.execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw FetchFailure.Http(response.code, request.url)
                FetchResponse(
                    code = response.code,
                    body = text,
                    url = response.request.url.toString(),
                )
            }
        } catch (timeout: SocketTimeoutException) {
            throw FetchFailure.Timeout(request.url)
        } catch (failure: FetchFailure) {
            throw failure
        } catch (io: IOException) {
            throw FetchFailure.Network(request.url, io)
        }
    }

    /** 大文件下载（源包）：流式写盘，不把 20MB 读成 String。 */
    suspend fun download(url: String, target: java.io.File) = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).get().build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw FetchFailure.Http(response.code, url)
                val body = response.body ?: throw FetchFailure.Network(url, IOException("empty body"))
                target.outputStream().use { out -> body.byteStream().copyTo(out) }
            }
        } catch (timeout: SocketTimeoutException) {
            throw FetchFailure.Timeout(url)
        } catch (failure: FetchFailure) {
            throw failure
        } catch (io: IOException) {
            throw FetchFailure.Network(url, io)
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 10_000L

        /** 共享 CookieJar：按域隔离，进程内有效（不做跨启动持久化，避免把登录态写盘）。 */
        fun cookieJar(): CookieJar = object : CookieJar {
            private val store = ConcurrentHashMap<String, ConcurrentHashMap<String, Cookie>>()

            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                val hostMap = store.getOrPut(url.host) { ConcurrentHashMap() }
                cookies.forEach { cookie ->
                    hostMap[cookie.name] = cookie
                }
            }

            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                val now = System.currentTimeMillis()
                return store[url.host]?.values?.filter { it.expiresAt > now }.orEmpty()
            }
        }

        /** 进程内单例：重复调用不会建出第二个连接池 / 调度器 / CookieJar。 */
        fun defaultClient(): OkHttpClient = sharedClient

        private val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(DEFAULT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(DEFAULT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .writeTimeout(DEFAULT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .followRedirects(true)
                .cookieJar(cookieJar())
                .build()
        }
    }
}
