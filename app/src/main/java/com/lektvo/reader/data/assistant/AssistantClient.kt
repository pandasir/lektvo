package com.lektvo.reader.data.assistant

import com.lektvo.reader.domain.assistant.AssistantAvailability
import com.lektvo.reader.domain.assistant.AssistantConfig
import com.lektvo.reader.domain.assistant.AssistantException
import com.lektvo.reader.domain.assistant.AssistantProviderKind
import com.lektvo.reader.domain.assistant.EvidenceChunk
import com.lektvo.reader.domain.assistant.RawCharacterEntry
import com.lektvo.reader.domain.assistant.RawCitation
import com.lektvo.reader.domain.assistant.RawQaResponse
import com.lektvo.reader.domain.assistant.RawStatement
import com.lektvo.reader.domain.assistant.RawSummaryResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface AssistantClient {
    suspend fun checkAvailability(config: AssistantConfig, apiKey: String?): AssistantAvailability

    suspend fun fetchModels(config: AssistantConfig, apiKey: String?): List<String> = emptyList()

    suspend fun generateChapterSummary(
        config: AssistantConfig,
        apiKey: String?,
        chapterTitle: String,
        evidence: List<EvidenceChunk>,
        knownAliases: Map<String, List<String>>,
    ): RawSummaryResponse

    suspend fun answerQuestion(
        config: AssistantConfig,
        apiKey: String?,
        question: String,
        evidence: List<EvidenceChunk>,
        knownAliases: Map<String, List<String>>,
    ): RawQaResponse
}

interface OnDeviceModelRuntime {
    fun checkSupport(): AssistantAvailability

    suspend fun summarize(
        chapterTitle: String,
        evidence: List<EvidenceChunk>,
        knownAliases: Map<String, List<String>>,
    ): RawSummaryResponse

    suspend fun answer(
        question: String,
        evidence: List<EvidenceChunk>,
        knownAliases: Map<String, List<String>>,
    ): RawQaResponse
}

class DefaultOnDeviceModelRuntime : OnDeviceModelRuntime {
    override fun checkSupport(): AssistantAvailability =
        AssistantAvailability.Unsupported("当前设备暂不支持端侧模型，可切换局域网/兼容接口，或继续使用离线回顾")

    override suspend fun summarize(
        chapterTitle: String,
        evidence: List<EvidenceChunk>,
        knownAliases: Map<String, List<String>>,
    ): RawSummaryResponse {
        throw AssistantException(
            AssistantException.Kind.UNSUPPORTED_DEVICE,
            "当前设备暂不支持端侧模型，已保留离线回顾",
        )
    }

    override suspend fun answer(
        question: String,
        evidence: List<EvidenceChunk>,
        knownAliases: Map<String, List<String>>,
    ): RawQaResponse {
        throw AssistantException(
            AssistantException.Kind.UNSUPPORTED_DEVICE,
            "当前设备暂不支持端侧模型，已保留离线回顾",
        )
    }
}

class OnDeviceAssistantClient(
    private val runtime: OnDeviceModelRuntime = DefaultOnDeviceModelRuntime(),
) : AssistantClient {

    override suspend fun checkAvailability(config: AssistantConfig, apiKey: String?): AssistantAvailability =
        runtime.checkSupport()

    override suspend fun fetchModels(config: AssistantConfig, apiKey: String?): List<String> {
        throw AssistantException(
            AssistantException.Kind.UNSUPPORTED_DEVICE,
            "设备端模式暂不支持获取远端模型列表",
        )
    }

    override suspend fun generateChapterSummary(
        config: AssistantConfig,
        apiKey: String?,
        chapterTitle: String,
        evidence: List<EvidenceChunk>,
        knownAliases: Map<String, List<String>>,
    ): RawSummaryResponse {
        val support = runtime.checkSupport()
        if (support !is AssistantAvailability.Available) {
            val reason = when (support) {
                is AssistantAvailability.Unsupported -> support.reason
                is AssistantAvailability.Unavailable -> support.reason
                is AssistantAvailability.Available -> ""
            }
            throw AssistantException(AssistantException.Kind.UNSUPPORTED_DEVICE, reason)
        }
        return runtime.summarize(chapterTitle, evidence, knownAliases)
    }

    override suspend fun answerQuestion(
        config: AssistantConfig,
        apiKey: String?,
        question: String,
        evidence: List<EvidenceChunk>,
        knownAliases: Map<String, List<String>>,
    ): RawQaResponse {
        val support = runtime.checkSupport()
        if (support !is AssistantAvailability.Available) {
            val reason = when (support) {
                is AssistantAvailability.Unsupported -> support.reason
                is AssistantAvailability.Unavailable -> support.reason
                is AssistantAvailability.Available -> ""
            }
            throw AssistantException(AssistantException.Kind.UNSUPPORTED_DEVICE, reason)
        }
        return runtime.answer(question, evidence, knownAliases)
    }
}

class OpenAiCompatibleAssistantClient(
    private val baseClient: OkHttpClient,
    private val logger: AssistantSafeLogger = AssistantSafeLogger(),
) : AssistantClient {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override suspend fun checkAvailability(config: AssistantConfig, apiKey: String?): AssistantAvailability {
        return try {
            val (code, body) = executeModelsGet(config, apiKey, logTag = "check")
            val models = parseModelIds(body)
            val detail = if (models.isNotEmpty()) {
                "服务可用（HTTP $code，获取到 ${models.size} 个模型）"
            } else {
                "服务可用（HTTP $code）"
            }
            AssistantAvailability.Available(detail = detail, models = models)
        } catch (e: AssistantException) {
            AssistantAvailability.Unavailable(e.message ?: "服务不可用")
        }
    }

    override suspend fun fetchModels(config: AssistantConfig, apiKey: String?): List<String> {
        val (_, body) = executeModelsGet(config, apiKey, logTag = "models", notFoundAsUnsupported = true)
        return parseModelIds(body)
    }

    private suspend fun executeModelsGet(
        config: AssistantConfig,
        apiKey: String?,
        logTag: String,
        notFoundAsUnsupported: Boolean = false,
    ): Pair<Int, String> {
        val modelsUrl = resolveModelsUrl(config)
        val client = clientFor(config)
        val reqBuilder = Request.Builder().url(modelsUrl).get()
        if (!apiKey.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
        }
        val (call, response) = executeCancellable(client, reqBuilder.build())
        return response.use { res ->
            logger.info("assistant $logTag provider=${config.providerKind} status=${res.code}")
            when {
                res.isSuccessful -> {
                    val body = readBoundedBody(call, res, MAX_RESPONSE_BYTES, AtomicBoolean(false))
                    res.code to body
                }
                res.code in 300..399 -> throw AssistantException(
                    AssistantException.Kind.SERVER,
                    "服务返回重定向（HTTP ${res.code}），请填写最终接口地址",
                )
                res.code == 401 || res.code == 403 -> throw AssistantException(
                    AssistantException.Kind.AUTH,
                    "认证失败（HTTP ${res.code}），请检查 API 密钥",
                )
                res.code == 404 && notFoundAsUnsupported -> throw AssistantException(
                    AssistantException.Kind.SERVER,
                    "该服务未提供模型列表接口（HTTP 404），请手动输入模型名称",
                )
                else -> throw AssistantException(
                    AssistantException.Kind.SERVER,
                    "服务返回异常状态（HTTP ${res.code}）",
                )
            }
        }
    }

    private fun resolveModelsUrl(config: AssistantConfig): HttpUrl {
        val endpoint = config.endpoint.trim().trimEnd('/')
        if (endpoint.isEmpty() || (!endpoint.startsWith("http://") && !endpoint.startsWith("https://"))) {
            throw AssistantException(AssistantException.Kind.INVALID_CONFIG, "请先填写以 http:// 或 https:// 开头的服务地址")
        }
        val parsedEndpoint = parseValidEndpoint(endpoint)
            ?: throw AssistantException(AssistantException.Kind.INVALID_CONFIG, "服务地址格式无效，请检查后重试")
        if (config.providerKind == AssistantProviderKind.LAN && !isLikelyLanEndpoint(endpoint)) {
            throw AssistantException(AssistantException.Kind.INVALID_CONFIG, "局域网模式仅允许本机或局域网地址，公网地址请切换到兼容接口")
        }
        if (parsedEndpoint.scheme == "http" && !isLikelyLanEndpoint(endpoint)) {
            throw AssistantException(AssistantException.Kind.INVALID_CONFIG, "公网接口仅允许 https:// 加密连接，请更换地址或切换到局域网模式")
        }
        return buildEndpointUrl(parsedEndpoint, replaceChatSuffixWith = "/models", appendPath = "/models")
            ?: throw AssistantException(AssistantException.Kind.INVALID_CONFIG, "服务地址格式无效，请检查后重试")
    }

    private fun parseModelIds(body: String): List<String> {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
        val array = when (root) {
            is JsonObject -> (root["data"] as? JsonArray) ?: (root["models"] as? JsonArray)
            is JsonArray -> root
            else -> null
        } ?: return emptyList()
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<String>()
        for (el in array) {
            val id = when (el) {
                is JsonPrimitive -> if (el.isString) el.contentOrNull?.trim() else null
                is JsonObject -> {
                    val raw = (el["id"] as? JsonPrimitive)?.contentOrNull
                        ?: (el["name"] as? JsonPrimitive)?.contentOrNull
                    raw?.trim()
                }
                else -> null
            }
            if (!id.isNullOrEmpty() && seen.add(id)) {
                result += id
            }
        }
        result.sortWith(compareBy<String>({ it.lowercase() }, { it }))
        return result
    }

    override suspend fun generateChapterSummary(
        config: AssistantConfig,
        apiKey: String?,
        chapterTitle: String,
        evidence: List<EvidenceChunk>,
        knownAliases: Map<String, List<String>>,
    ): RawSummaryResponse {
        val systemPrompt = buildString {
            appendLine("你是严格遵循原文的中文小说书童。只能依据用户提供的已读正文片段作答，严禁使用外部知识或推测未读剧情。")
            appendLine("每一条摘要、人物处境、当前目标、事件、未解线索都必须给出 citations，包含来自片段的 evidenceId 与原文逐字引文 quote。")
            appendLine("仅输出 JSON 对象，格式如下：")
            appendLine("""{"summary":"...","citations":[{"evidenceId":"E1","quote":"..."}],"characters":[{"name":"...","aliases":[],"status":"...","citations":[{"evidenceId":"E1","quote":"..."}]}],"goals":[{"text":"...","citations":[{"evidenceId":"E1","quote":"..."}]}],"events":[{"text":"...","citations":[{"evidenceId":"E1","quote":"..."}]}],"openThreads":[{"text":"...","citations":[{"evidenceId":"E1","quote":"..."}]}]}""")
        }
        val userPrompt = buildString {
            appendLine("章节：$chapterTitle")
            if (knownAliases.isNotEmpty()) {
                appendLine("读者已确认的人物别名：")
                knownAliases.forEach { (name, aliases) ->
                    appendLine("- $name：${aliases.joinToString("、")}")
                }
            }
            appendLine("已读正文片段：")
            evidence.forEach { chunk ->
                appendLine("[${chunk.id}] ${chunk.chapterTitle}")
                appendLine(chunk.text)
            }
        }
        val content = callChatCompletions(
            config = config,
            apiKey = apiKey,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            sensitiveTexts = evidence.map { it.text },
        )
        return parseSummaryResponse(content)
    }

    override suspend fun answerQuestion(
        config: AssistantConfig,
        apiKey: String?,
        question: String,
        evidence: List<EvidenceChunk>,
        knownAliases: Map<String, List<String>>,
    ): RawQaResponse {
        val systemPrompt = buildString {
            appendLine("你是严格遵循原文的中文小说书童。只能依据用户提供的已读正文片段回答问题，严禁剧透或根据外部记忆推测。")
            appendLine("如果已读片段中找不到依据，请将 answer 设为 \"已读内容中暂未找到依据\" 且 citations 设为 []。")
            appendLine("仅输出 JSON 对象，格式：{\"answer\":\"...\",\"citations\":[{\"evidenceId\":\"E1\",\"quote\":\"...\"}]}")
        }
        val userPrompt = buildString {
            appendLine("问题：$question")
            if (knownAliases.isNotEmpty()) {
                appendLine("读者已确认的人物别名：")
                knownAliases.forEach { (name, aliases) ->
                    appendLine("- $name：${aliases.joinToString("、")}")
                }
            }
            appendLine("已读正文片段：")
            evidence.forEach { chunk ->
                appendLine("[${chunk.id}] ${chunk.chapterTitle}")
                appendLine(chunk.text)
            }
        }
        val content = callChatCompletions(
            config = config,
            apiKey = apiKey,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            sensitiveTexts = evidence.map { it.text } + question,
        )
        return parseQaResponse(content)
    }

    private suspend fun callChatCompletions(
        config: AssistantConfig,
        apiKey: String?,
        systemPrompt: String,
        userPrompt: String,
        sensitiveTexts: List<String>,
    ): String {
        val endpoint = config.endpoint.trim().trimEnd('/')
        if (endpoint.isEmpty() || (!endpoint.startsWith("http://") && !endpoint.startsWith("https://"))) {
            throw AssistantException(AssistantException.Kind.INVALID_CONFIG, "服务地址无效")
        }
        val parsedEndpoint = parseValidEndpoint(endpoint)
            ?: throw AssistantException(AssistantException.Kind.INVALID_CONFIG, "服务地址格式无效")
        if (config.providerKind == AssistantProviderKind.LAN && !isLikelyLanEndpoint(endpoint)) {
            throw AssistantException(AssistantException.Kind.INVALID_CONFIG, "局域网模式仅允许本机或局域网地址")
        }
        if (parsedEndpoint.scheme == "http" && !isLikelyLanEndpoint(endpoint)) {
            throw AssistantException(AssistantException.Kind.INVALID_CONFIG, "公网接口仅允许 https:// 加密连接")
        }
        val completionsUrl = buildEndpointUrl(
            parsedEndpoint,
            replaceChatSuffixWith = "/chat/completions",
            appendPath = "/chat/completions",
        ) ?: throw AssistantException(AssistantException.Kind.INVALID_CONFIG, "服务地址格式无效")
        val payload = buildJsonObject {
            put("model", config.modelName.trim().ifEmpty { "default" })
            put("temperature", 0.1)
            put(
                "messages",
                buildJsonArray {
                    add(buildJsonObject { put("role", "system"); put("content", systemPrompt) })
                    add(buildJsonObject { put("role", "user"); put("content", userPrompt) })
                },
            )
        }.toString()

        val reqBuilder = Request.Builder()
            .url(completionsUrl)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (!apiKey.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
        }
        val secrets = listOfNotNull(apiKey?.takeIf { it.isNotBlank() })
        val startedAt = System.currentTimeMillis()
        val (call, response) = try {
            executeCancellable(clientFor(config), reqBuilder.build())
        } catch (e: AssistantException) {
            logger.warn(
                "assistant request failed provider=${config.providerKind} kind=${e.kind} elapsedMs=${System.currentTimeMillis() - startedAt}",
                secrets = secrets,
                sensitiveTexts = sensitiveTexts,
            )
            throw e
        }
        return response.use { res ->
            val elapsed = System.currentTimeMillis() - startedAt
            logger.info("assistant request provider=${config.providerKind} status=${res.code} elapsedMs=$elapsed")
            if (res.code == 401 || res.code == 403) {
                throw AssistantException(AssistantException.Kind.AUTH, "接口认证失败（HTTP ${res.code}）")
            }
            if (res.code in 300..399) {
                throw AssistantException(AssistantException.Kind.INVALID_CONFIG, "接口不支持重定向（HTTP ${res.code}），请使用最终地址")
            }
            if (!res.isSuccessful) {
                throw AssistantException(AssistantException.Kind.SERVER, "服务响应异常（HTTP ${res.code}）")
            }
            val cancelledByCoroutine = AtomicBoolean(false)
            val body = try {
                readBoundedBody(call, res, MAX_RESPONSE_BYTES, cancelledByCoroutine)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AssistantException) {
                logger.warn(
                    "assistant body read failed provider=${config.providerKind} kind=${e.kind} elapsedMs=${System.currentTimeMillis() - startedAt}",
                    secrets = secrets,
                    sensitiveTexts = sensitiveTexts,
                )
                throw e
            } catch (e: IOException) {
                val mapped = when {
                    cancelledByCoroutine.get() -> AssistantException(AssistantException.Kind.CANCELLED, "请求已取消", e)
                    e is SocketTimeoutException || e is InterruptedIOException ->
                        AssistantException(AssistantException.Kind.TIMEOUT, "读取响应超时，可手动重试或继续使用离线回顾", e)
                    else -> AssistantException(AssistantException.Kind.NETWORK, "读取响应失败，可手动重试或继续使用离线回顾", e)
                }
                logger.warn(
                    "assistant body read failed provider=${config.providerKind} kind=${mapped.kind} elapsedMs=${System.currentTimeMillis() - startedAt}",
                    secrets = secrets,
                    sensitiveTexts = sensitiveTexts,
                )
                throw mapped
            }
            extractAssistantContent(body)
        }
    }

    private fun extractAssistantContent(body: String): String {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw AssistantException(AssistantException.Kind.SERVER, "服务返回格式无法解析")
        val content = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
            ?: throw AssistantException(AssistantException.Kind.SERVER, "服务未返回有效内容")
        return stripCodeFence(content)
    }

    private fun parseSummaryResponse(content: String): RawSummaryResponse {
        val obj = runCatching { json.parseToJsonElement(content).jsonObject }.getOrNull()
            ?: return RawSummaryResponse(summary = content.trim(), citations = emptyList())
        return RawSummaryResponse(
            summary = obj["summary"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
            citations = parseCitations(obj["citations"] as? JsonArray),
            characters = parseCharacters(obj["characters"] as? JsonArray),
            goals = parseStatements(obj["goals"] as? JsonArray),
            events = parseStatements(obj["events"] as? JsonArray),
            openThreads = parseStatements(obj["openThreads"] as? JsonArray),
        )
    }

    private fun parseQaResponse(content: String): RawQaResponse {
        val obj = runCatching { json.parseToJsonElement(content).jsonObject }.getOrNull()
            ?: return RawQaResponse(answer = content.trim(), citations = emptyList())
        return RawQaResponse(
            answer = obj["answer"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
            citations = parseCitations(obj["citations"] as? JsonArray),
        )
    }

    private fun parseCitations(array: JsonArray?): List<RawCitation> =
        array.orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o["evidenceId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val quote = o["quote"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (id.isEmpty() || quote.isEmpty()) null else RawCitation(id, quote)
        }

    private fun parseStatements(array: JsonArray?): List<RawStatement> =
        array.orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val text = o["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (text.isEmpty()) null else RawStatement(text, parseCitations(o["citations"] as? JsonArray))
        }

    private fun parseCharacters(array: JsonArray?): List<RawCharacterEntry> =
        array.orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val name = o["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val status = o["status"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (name.isEmpty() || status.isEmpty()) return@mapNotNull null
            val aliases = (o["aliases"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
            RawCharacterEntry(
                name = name,
                aliases = aliases,
                status = status,
                citations = parseCitations(o["citations"] as? JsonArray),
            )
        }

    private fun stripCodeFence(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        val withoutStart = if (firstNewline >= 0) trimmed.substring(firstNewline + 1) else trimmed.removePrefix("```")
        return withoutStart.removeSuffix("```").trim()
    }

    private fun clientFor(config: AssistantConfig): OkHttpClient {
        val seconds = config.timeoutSeconds.coerceIn(1, 180).toLong()
        return baseClient.newBuilder()
            .connectTimeout(seconds, TimeUnit.SECONDS)
            .readTimeout(seconds, TimeUnit.SECONDS)
            .writeTimeout(seconds, TimeUnit.SECONDS)
            .callTimeout(seconds, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private suspend fun executeCancellable(client: OkHttpClient, request: Request): Pair<Call, Response> =
        withContext(Dispatchers.IO) {
            suspendCancellableCoroutine { cont ->
                val call = client.newCall(request)
                val cancelledByCoroutine = AtomicBoolean(false)
                cont.invokeOnCancellation {
                    cancelledByCoroutine.set(true)
                    call.cancel()
                }
                call.enqueue(
                    object : Callback {
                        override fun onFailure(call: Call, e: IOException) {
                            if (cont.isCancelled) return
                            val mapped = when {
                                cancelledByCoroutine.get() -> AssistantException(AssistantException.Kind.CANCELLED, "请求已取消", e)
                                e is SocketTimeoutException || e is InterruptedIOException ->
                                    AssistantException(AssistantException.Kind.TIMEOUT, "请求超时，可手动重试或继续使用离线回顾", e)
                                else -> AssistantException(AssistantException.Kind.NETWORK, "网络连接失败，可手动重试或继续使用离线回顾", e)
                            }
                            cont.resumeWithException(mapped)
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
        }

    private suspend fun readBoundedBody(
        call: Call,
        response: Response,
        maxBytes: Long,
        cancelledByCoroutine: AtomicBoolean,
    ): String =
        withContext(Dispatchers.IO) {
            val body = response.body ?: return@withContext ""
            val contentLength = body.contentLength()
            if (contentLength > maxBytes) {
                call.cancel()
                throw AssistantException(AssistantException.Kind.SERVER, "服务返回内容过大，已中止读取")
            }
            val handle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    cancelledByCoroutine.set(true)
                    call.cancel()
                    runCatching { response.close() }
                }
            }
            try {
                val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
                val source = body.source()
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8 * 1024)
                var total = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = source.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) {
                        call.cancel()
                        throw AssistantException(AssistantException.Kind.SERVER, "服务返回内容过大，已中止读取")
                    }
                    out.write(buf, 0, n)
                }
                out.toString(charset.name())
            } finally {
                handle?.dispose()
            }
        }

    companion object {
        internal const val MAX_RESPONSE_BYTES = 2L * 1024 * 1024
        internal fun parseValidEndpoint(endpoint: String): HttpUrl? {
            val url = endpoint.toHttpUrlOrNull() ?: return null
            if (url.scheme != "http" && url.scheme != "https") return null
            if (url.host.isBlank()) return null
            return url
        }

        private fun buildEndpointUrl(
            parsedEndpoint: HttpUrl,
            replaceChatSuffixWith: String,
            appendPath: String,
        ): HttpUrl? {
            val raw = parsedEndpoint.toString().trimEnd('/')
            val target = if (raw.endsWith("/chat/completions")) {
                raw.removeSuffix("/chat/completions") + replaceChatSuffixWith
            } else {
                raw + appendPath
            }
            return target.toHttpUrlOrNull()
        }

        fun isLikelyLanEndpoint(url: String): Boolean {
            val host = url.toHttpUrlOrNull()?.host?.lowercase() ?: return false
            if (host == "localhost" || host == "::1" || host == "[::1]" || host.endsWith(".local")) {
                return true
            }
            val octets = host.split('.')
            if (octets.size != 4) return false
            val nums = octets.map { it.toIntOrNull() ?: return false }
            if (nums.any { it !in 0..255 }) return false
            return when {
                nums[0] == 127 -> true
                nums[0] == 10 -> true
                nums[0] == 192 && nums[1] == 168 -> true
                nums[0] == 172 && nums[1] in 16..31 -> true
                else -> false
            }
        }
    }
}

class CompositeAssistantClient(
    private val onDevice: AssistantClient = OnDeviceAssistantClient(),
    private val remote: AssistantClient,
) : AssistantClient {

    override suspend fun checkAvailability(config: AssistantConfig, apiKey: String?): AssistantAvailability =
        when (config.providerKind) {
            AssistantProviderKind.ON_DEVICE -> onDevice.checkAvailability(config, null)
            AssistantProviderKind.LAN, AssistantProviderKind.OPENAI_COMPATIBLE -> remote.checkAvailability(config, apiKey)
        }

    override suspend fun fetchModels(config: AssistantConfig, apiKey: String?): List<String> =
        when (config.providerKind) {
            AssistantProviderKind.ON_DEVICE -> onDevice.fetchModels(config, null)
            AssistantProviderKind.LAN, AssistantProviderKind.OPENAI_COMPATIBLE -> remote.fetchModels(config, apiKey)
        }

    override suspend fun generateChapterSummary(
        config: AssistantConfig,
        apiKey: String?,
        chapterTitle: String,
        evidence: List<EvidenceChunk>,
        knownAliases: Map<String, List<String>>,
    ): RawSummaryResponse {
        if (!config.isReadyForRequests()) {
            throw AssistantException(AssistantException.Kind.DISABLED, "书童未启用或未确认")
        }
        return when (config.providerKind) {
            AssistantProviderKind.ON_DEVICE -> onDevice.generateChapterSummary(config, null, chapterTitle, evidence, knownAliases)
            AssistantProviderKind.LAN, AssistantProviderKind.OPENAI_COMPATIBLE ->
                remote.generateChapterSummary(config, apiKey, chapterTitle, evidence, knownAliases)
        }
    }

    override suspend fun answerQuestion(
        config: AssistantConfig,
        apiKey: String?,
        question: String,
        evidence: List<EvidenceChunk>,
        knownAliases: Map<String, List<String>>,
    ): RawQaResponse {
        if (!config.isReadyForRequests()) {
            throw AssistantException(AssistantException.Kind.DISABLED, "书童未启用或未确认")
        }
        return when (config.providerKind) {
            AssistantProviderKind.ON_DEVICE -> onDevice.answerQuestion(config, null, question, evidence, knownAliases)
            AssistantProviderKind.LAN, AssistantProviderKind.OPENAI_COMPATIBLE ->
                remote.answerQuestion(config, apiKey, question, evidence, knownAliases)
        }
    }
}
