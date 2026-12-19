package com.lektvo.reader.data.source

import com.lektvo.reader.domain.encoding.EncodingDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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

    class Network(
        url: String,
        cause: Throwable,
        val retryable: Boolean = true,
    ) : FetchFailure("网络不可达：$url", cause)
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
    private val maxBodyBytes: Int = DEFAULT_MAX_BODY_BYTES,
    private val maxDownloadBytes: Long = DEFAULT_MAX_DOWNLOAD_BYTES,
) {

    private val effectiveClient: OkHttpClient = if (
        client.connectTimeoutMillis.toLong() == timeoutMs &&
        client.readTimeoutMillis.toLong() == timeoutMs &&
        client.writeTimeoutMillis.toLong() == timeoutMs
    ) {
        client
    } else {
        client.newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()
    }

    suspend fun fetch(request: FetchRequest): FetchResponse {
        val host = request.url.toHttpUrlOrNull()?.host ?: request.url
        return limiter.withSlot(host) { executeWithRetry(request) }
    }

    private suspend fun executeWithRetry(request: FetchRequest): FetchResponse {
        var lastError: FetchFailure? = null
        var attempt = 0
        while (attempt <= retries) {
            currentCoroutineContext().ensureActive()
            try {
                return execute(request)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: FetchFailure) {
                lastError = failure
                val retryable = failure is FetchFailure.Timeout ||
                    (failure is FetchFailure.Network && failure.retryable) ||
                    (failure is FetchFailure.Http && failure.code >= 500)
                if (!retryable || attempt == retries) throw failure
                attempt++
            }
        }
        throw lastError ?: FetchFailure.Network(request.url, IOException("unknown"))
    }

    private suspend fun execute(request: FetchRequest): FetchResponse {
        val builder = Request.Builder().url(request.url)
        var explicitContentType: String? = null
        request.headers.forEach { (key, value) ->
            builder.header(key, value)
            if (key.equals("Content-Type", ignoreCase = true)) {
                explicitContentType = value
            }
        }
        val body = request.body
        val okRequest = if (request.method.equals("POST", ignoreCase = true) || body != null) {
            val payload = body ?: ""
            val mediaType = explicitContentType?.toMediaTypeOrNull() ?: inferPostMediaType(payload)
            builder.post(payload.toRequestBody(mediaType)).build()
        } else {
            builder.get().build()
        }

        val (call, response) = enqueueCancellable(okRequest, request.url)
        return withContext(Dispatchers.IO) {
            val cancelledByCoroutine = AtomicBoolean(false)
            val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    cancelledByCoroutine.set(true)
                    call.cancel()
                    runCatching { response.close() }
                }
            }
            try {
                response.use { res ->
                    currentCoroutineContext().ensureActive()
                    if (!res.isSuccessful) throw FetchFailure.Http(res.code, request.url)
                    val bodyObj = res.body
                    val rawBytes = if (bodyObj == null) {
                        ByteArray(0)
                    } else {
                        readBoundedBody(bodyObj, request.url, maxBodyBytes)
                    }
                    currentCoroutineContext().ensureActive()
                    val headerCharset = bodyObj?.contentType()?.charset()
                    val text = decodeResponseBody(rawBytes, headerCharset)
                    FetchResponse(
                        code = res.code,
                        body = text,
                        url = res.request.url.toString(),
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (timeout: SocketTimeoutException) {
                throw FetchFailure.Timeout(request.url)
            } catch (interrupted: InterruptedIOException) {
                if (cancelledByCoroutine.get()) throw CancellationException("HTTP request cancelled")
                throw FetchFailure.Timeout(request.url)
            } catch (failure: FetchFailure) {
                throw failure
            } catch (io: IOException) {
                if (cancelledByCoroutine.get()) throw CancellationException("HTTP request cancelled")
                throw FetchFailure.Network(request.url, io)
            } finally {
                cancelHandle?.dispose()
            }
        }
    }

    /** 大文件下载（源包）：流式写盘，不把 20MB 读成 String，并响应协程取消。 */
    suspend fun download(url: String, target: java.io.File) {
        val request = Request.Builder().url(url).get().build()
        val (call, response) = enqueueCancellable(request, url)
        withContext(Dispatchers.IO) {
            val cancelledByCoroutine = AtomicBoolean(false)
            val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    cancelledByCoroutine.set(true)
                    call.cancel()
                    runCatching { response.close() }
                }
            }
            try {
                response.use { res ->
                    if (!res.isSuccessful) throw FetchFailure.Http(res.code, url)
                    val body = res.body ?: throw FetchFailure.Network(url, IOException("empty body"))
                    val declaredLen = body.contentLength()
                    if (declaredLen > maxDownloadBytes) {
                        throw FetchFailure.Network(
                            url,
                            IOException("下载文件体积超过上限（$declaredLen > $maxDownloadBytes bytes）"),
                            retryable = false,
                        )
                    }
                    var total = 0L
                    target.outputStream().use { out ->
                        val buffer = ByteArray(16 * 1024)
                        val input = body.byteStream()
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            if (total > maxDownloadBytes) {
                                throw FetchFailure.Network(
                                    url,
                                    IOException("下载文件体积超过上限（>$maxDownloadBytes bytes）"),
                                    retryable = false,
                                )
                            }
                            out.write(buffer, 0, n)
                        }
                    }
                }
            } catch (cancel: CancellationException) {
                runCatching { target.delete() }
                throw cancel
            } catch (timeout: SocketTimeoutException) {
                runCatching { target.delete() }
                throw FetchFailure.Timeout(url)
            } catch (interrupted: InterruptedIOException) {
                runCatching { target.delete() }
                if (cancelledByCoroutine.get()) throw CancellationException("HTTP download cancelled")
                throw FetchFailure.Timeout(url)
            } catch (failure: FetchFailure) {
                runCatching { target.delete() }
                throw failure
            } catch (io: IOException) {
                runCatching { target.delete() }
                if (cancelledByCoroutine.get()) throw CancellationException("HTTP download cancelled")
                throw FetchFailure.Network(url, io)
            } finally {
                cancelHandle?.dispose()
            }
        }
    }

    private suspend fun enqueueCancellable(request: Request, displayUrl: String): Pair<Call, Response> =
        suspendCancellableCoroutine { cont ->
            val call = effectiveClient.newCall(request)
            val cancelledByCoroutine = AtomicBoolean(false)
            cont.invokeOnCancellation {
                cancelledByCoroutine.set(true)
                call.cancel()
            }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isCancelled) return
                        val failure = when {
                            cancelledByCoroutine.get() -> CancellationException("HTTP request cancelled")
                            e is SocketTimeoutException || e is InterruptedIOException -> FetchFailure.Timeout(displayUrl)
                            else -> FetchFailure.Network(displayUrl, e)
                        }
                        cont.resumeWithException(failure)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (cont.isCancelled) {
                            response.close()
                            return
                        }
                        cont.resume(call to response)
                    }
                },
            )
        }

    private suspend fun readBoundedBody(
        body: okhttp3.ResponseBody,
        url: String,
        maxBytes: Int,
    ): ByteArray {
        val declaredLen = body.contentLength()
        if (declaredLen > maxBytes.toLong()) {
            throw FetchFailure.Network(
                url,
                IOException("响应体积超过上限（$declaredLen > $maxBytes bytes）"),
                retryable = false,
            )
        }
        val initialCap = if (declaredLen in 1..maxBytes.toLong()) declaredLen.toInt().coerceAtMost(64 * 1024) else 8 * 1024
        val out = java.io.ByteArrayOutputStream(initialCap)
        val buffer = ByteArray(8 * 1024)
        val input = body.byteStream()
        var total = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            if (n == 0) continue
            total += n
            if (total > maxBytes) {
                throw FetchFailure.Network(
                    url,
                    IOException("响应体积超过上限（>$maxBytes bytes）"),
                    retryable = false,
                )
            }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun inferPostMediaType(body: String) =
        if (body.trimStart().let { it.startsWith("{") || it.startsWith("[") }) {
            "application/json; charset=utf-8".toMediaType()
        } else {
            "application/x-www-form-urlencoded; charset=utf-8".toMediaType()
        }

    private fun decodeResponseBody(bytes: ByteArray, headerCharset: Charset?): String {
        if (bytes.isEmpty()) return ""
        val resolved = headerCharset ?: sniffHtmlCharset(bytes) ?: sniffFallbackCharset(bytes)
        return String(bytes, resolved)
    }

    private fun sniffHtmlCharset(bytes: ByteArray): Charset? {
        val headLen = minOf(bytes.size, 4096)
        val headAscii = String(bytes, 0, headLen, Charsets.ISO_8859_1)
        val match = META_CHARSET_REGEX.find(headAscii) ?: return null
        val raw = match.groupValues[1].trim().lowercase()
        val normalized = when (raw) {
            "gb2312", "gbk", "gb_2312", "gb_2312-80", "csgb2312" -> "GB18030"
            "utf8" -> "UTF-8"
            else -> raw
        }
        return runCatching { Charset.forName(normalized) }.getOrNull()
    }

    private fun sniffFallbackCharset(bytes: ByteArray): Charset {
        if (bytes.all { it >= 0 }) return Charsets.UTF_8
        val sample = if (bytes.size <= 8192) bytes else bytes.copyOf(8192)
        val detected = EncodingDetector.detect(sample, limit = sample.size)
        return runCatching { Charset.forName(detected.best.charsetName) }.getOrDefault(Charsets.UTF_8)
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 10_000L
        const val DEFAULT_MAX_BODY_BYTES = 10 * 1024 * 1024 // 10 MiB
        const val DEFAULT_MAX_DOWNLOAD_BYTES = 64L * 1024 * 1024 // 64 MiB
        private const val MAX_COOKIE_DOMAINS = 512
        private val META_CHARSET_REGEX = Regex("""(?i)<meta[^>]+charset\s*=\s*["']?\s*([a-z0-9_-]+)""")

        private data class CookieKey(
            val domain: String,
            val path: String,
            val name: String,
        )

        /** 共享 CookieJar：按 RFC 6265 校验 domain/path/secure 并清理过期项，进程内有效（不写盘）。 */
        fun cookieJar(): CookieJar = object : CookieJar {
            private val store = ConcurrentHashMap<String, ConcurrentHashMap<CookieKey, Cookie>>()

            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                if (cookies.isEmpty()) return
                val now = System.currentTimeMillis()
                if (store.size >= MAX_COOKIE_DOMAINS) {
                    pruneExpired(now)
                    if (store.size >= MAX_COOKIE_DOMAINS) store.clear()
                }
                cookies.forEach { cookie ->
                    val key = CookieKey(cookie.domain, cookie.path, cookie.name)
                    if (cookie.expiresAt <= now) {
                        store[cookie.domain]?.remove(key)
                    } else {
                        val domainMap = store.computeIfAbsent(cookie.domain) { ConcurrentHashMap() }
                        domainMap[key] = cookie
                    }
                }
            }

            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                val now = System.currentTimeMillis()
                val matched = ArrayList<Cookie>()
                var domain = url.host
                while (true) {
                    val domainMap = store[domain]
                    if (domainMap != null) {
                        val iter = domainMap.entries.iterator()
                        while (iter.hasNext()) {
                            val cookie = iter.next().value
                            if (cookie.expiresAt <= now) {
                                iter.remove()
                            } else if (cookie.matches(url)) {
                                matched.add(cookie)
                            }
                        }
                    }
                    val dot = domain.indexOf('.')
                    if (dot < 0 || dot == domain.lastIndex) break
                    domain = domain.substring(dot + 1)
                }
                return matched
            }

            private fun pruneExpired(now: Long) {
                val domainIter = store.entries.iterator()
                while (domainIter.hasNext()) {
                    val map = domainIter.next().value
                    map.entries.removeIf { it.value.expiresAt <= now }
                    if (map.isEmpty()) domainIter.remove()
                }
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
