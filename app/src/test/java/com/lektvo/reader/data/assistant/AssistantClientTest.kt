package com.lektvo.reader.data.assistant

import com.lektvo.reader.domain.assistant.AssistantAvailability
import com.lektvo.reader.domain.assistant.AssistantConfig
import com.lektvo.reader.domain.assistant.AssistantException
import com.lektvo.reader.domain.assistant.AssistantProviderKind
import com.lektvo.reader.domain.assistant.EvidenceChunk
import com.lektvo.reader.domain.assistant.RawCitation
import com.lektvo.reader.domain.assistant.RawQaResponse
import com.lektvo.reader.domain.assistant.RawSummaryResponse
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class AssistantClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: CompositeAssistantClient
    private val logs = mutableListOf<String>()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val logger = AssistantSafeLogger { _, _, msg -> logs += msg }
        client = CompositeAssistantClient(
            onDevice = OnDeviceAssistantClient(DefaultOnDeviceModelRuntime()),
            remote = OpenAiCompatibleAssistantClient(OkHttpClient(), logger),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun onDeviceUnsupportedReportsGracefullyWithoutNetwork() = runTest {
        val config = AssistantConfig(
            enabled = true,
            confirmed = true,
            providerKind = AssistantProviderKind.ON_DEVICE,
        )
        val availability = client.checkAvailability(config, null)
        assertTrue(availability is AssistantAvailability.Unsupported)
        assertEquals(0, server.requestCount)

        try {
            client.generateChapterSummary(config, null, "第一章", sampleEvidence(), emptyMap())
            fail("Expected UNSUPPORTED_DEVICE")
        } catch (e: AssistantException) {
            assertEquals(AssistantException.Kind.UNSUPPORTED_DEVICE, e.kind)
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun onDeviceSupportedRuntimeWorksOffline() = runTest {
        val supportedClient = CompositeAssistantClient(
            onDevice = OnDeviceAssistantClient(
                object : OnDeviceModelRuntime {
                    override fun checkSupport() = AssistantAvailability.Available("端侧模型就绪")
                    override suspend fun summarize(chapterTitle: String, evidence: List<EvidenceChunk>, knownAliases: Map<String, List<String>>) =
                        RawSummaryResponse(
                            summary = "少年收到玉佩。",
                            citations = listOf(RawCitation("E1", "取出一枚残缺的玉佩")),
                        )
                    override suspend fun answer(question: String, evidence: List<EvidenceChunk>, knownAliases: Map<String, List<String>>) =
                        RawQaResponse(
                            answer = "少年收下了玉佩。",
                            citations = listOf(RawCitation("E1", "放在少年手中")),
                        )
                },
            ),
            remote = OpenAiCompatibleAssistantClient(OkHttpClient()),
        )
        val config = AssistantConfig(enabled = true, confirmed = true, providerKind = AssistantProviderKind.ON_DEVICE)
        assertTrue(supportedClient.checkAvailability(config, null) is AssistantAvailability.Available)
        val summary = supportedClient.generateChapterSummary(config, null, "第三十六章", sampleEvidence(), emptyMap())
        assertEquals("少年收到玉佩。", summary.summary)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun lanAndCompatibleProvidersCheckAvailabilityAndGenerateSummary() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[{"id":"qwen"}]}"""))
        val lanConfig = AssistantConfig(
            enabled = true,
            confirmed = true,
            providerKind = AssistantProviderKind.LAN,
            endpoint = server.url("/v1").toString(),
            modelName = "qwen",
            timeoutSeconds = 5,
        )
        val lanAvail = client.checkAvailability(lanConfig, null)
        assertTrue(lanAvail is AssistantAvailability.Available)

        // 局域网模式拒绝公网地址
        val publicAsLan = lanConfig.copy(endpoint = "https://api.openai.com/v1")
        assertTrue(client.checkAvailability(publicAsLan, null) is AssistantAvailability.Unavailable)

        // 兼容接口发送 Bearer 密钥并解析 JSON 摘要，且日志不含密钥与正文
        val apiKey = "sk-secret-token-123456"
        val jsonBody = """{"choices":[{"message":{"content":"{\"summary\":\"老者交出玉佩。\",\"citations\":[{\"evidenceId\":\"E1\",\"quote\":\"取出一枚残缺的玉佩\"}]}"}}]}"""
        server.enqueue(MockResponse().setResponseCode(200).setBody(jsonBody))
        val compatConfig = AssistantConfig(
            enabled = true,
            confirmed = true,
            providerKind = AssistantProviderKind.OPENAI_COMPATIBLE,
            endpoint = server.url("/v1").toString(),
            modelName = "gpt-4o-mini",
            timeoutSeconds = 5,
        )
        val result = client.generateChapterSummary(compatConfig, apiKey, "第三十六章", sampleEvidence(), emptyMap())
        assertEquals("老者交出玉佩。", result.summary)
        assertEquals(1, result.citations.size)

        server.takeRequest() // models check
        val req = server.takeRequest()
        assertEquals("Bearer $apiKey", req.getHeader("Authorization"))
        assertTrue(logs.none { it.contains(apiKey) || it.contains("残缺的玉佩") })
    }

    @Test
    fun timeoutMapsToTimeoutExceptionAndDisabledSendsZeroRequests() = runTest {
        val disabledConfig = AssistantConfig(
            enabled = false,
            confirmed = false,
            providerKind = AssistantProviderKind.OPENAI_COMPATIBLE,
            endpoint = server.url("/v1").toString(),
            modelName = "gpt-4o-mini",
        )
        try {
            client.answerQuestion(disabledConfig, "sk-12345678", "玉佩在哪？", sampleEvidence(), emptyMap())
            fail("Expected DISABLED")
        } catch (e: AssistantException) {
            assertEquals(AssistantException.Kind.DISABLED, e.kind)
        }
        assertEquals(0, server.requestCount)

        // 超时测试
        server.enqueue(MockResponse().setResponseCode(200).setBodyDelay(3, TimeUnit.SECONDS).setBody("{}"))
        val timeoutConfig = disabledConfig.copy(enabled = true, confirmed = true, timeoutSeconds = 1)
        try {
            client.answerQuestion(timeoutConfig, "sk-12345678", "玉佩在哪？", sampleEvidence(), emptyMap())
            fail("Expected TIMEOUT")
        } catch (e: AssistantException) {
            assertEquals(AssistantException.Kind.TIMEOUT, e.kind)
        }
        assertFalse(logs.any { it.contains("sk-12345678") || it.contains("玉佩在哪") })
    }

    @Test
    fun malformedEndpointsAndSpoofedLanHostsNeverCrash() = runTest {
        for (badUrl in listOf("http://", "https://", "https://bad host/v1", "http://:11434/v1")) {
            val badConfig = AssistantConfig(
                enabled = true,
                confirmed = true,
                providerKind = AssistantProviderKind.OPENAI_COMPATIBLE,
                endpoint = badUrl,
                modelName = "gpt-4o-mini",
            )
            assertTrue(
                "Malformed URL '$badUrl' should return Unavailable",
                client.checkAvailability(badConfig, null) is AssistantAvailability.Unavailable,
            )
            try {
                client.generateChapterSummary(badConfig, null, "第一章", sampleEvidence(), emptyMap())
                fail("Expected INVALID_CONFIG for '$badUrl'")
            } catch (e: AssistantException) {
                assertEquals(AssistantException.Kind.INVALID_CONFIG, e.kind)
            }
        }
        assertFalse(OpenAiCompatibleAssistantClient.isLikelyLanEndpoint("http://10.attacker.com/v1"))
        assertFalse(OpenAiCompatibleAssistantClient.isLikelyLanEndpoint("http://192.168.evil.com/v1"))
        assertTrue(OpenAiCompatibleAssistantClient.isLikelyLanEndpoint("http://192.168.1.10:11434/v1"))
        assertTrue(OpenAiCompatibleAssistantClient.isLikelyLanEndpoint("http://10.0.0.5:8080/v1"))
        assertTrue(OpenAiCompatibleAssistantClient.isLikelyLanEndpoint("http://172.16.0.2/v1"))
        assertFalse(OpenAiCompatibleAssistantClient.isLikelyLanEndpoint("http://172.32.0.2/v1"))
    }

    @Test
    fun rejectsCleartextPublicHttpRedirectsAndKeepsEarlyHighScoringEvidence() = runTest {
        val cleartextPublic = AssistantConfig(
            enabled = true,
            confirmed = true,
            providerKind = AssistantProviderKind.OPENAI_COMPATIBLE,
            endpoint = "http://api.openai.com/v1",
            modelName = "gpt-4o-mini",
        )
        assertTrue(client.checkAvailability(cleartextPublic, "sk-test") is AssistantAvailability.Unavailable)
        try {
            client.generateChapterSummary(cleartextPublic, "sk-test", "第一章", sampleEvidence(), emptyMap())
            fail("Expected INVALID_CONFIG for cleartext public http")
        } catch (e: AssistantException) {
            assertEquals(AssistantException.Kind.INVALID_CONFIG, e.kind)
        }

        // 不跟随重定向（防止泄露 Authorization 或绕过局域网边界）
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "https://evil.example.com/v1/models"))
        val redirectConfig = AssistantConfig(
            enabled = true,
            confirmed = true,
            providerKind = AssistantProviderKind.OPENAI_COMPATIBLE,
            endpoint = server.url("/v1").toString(),
            modelName = "gpt-4o-mini",
        )
        assertTrue(client.checkAvailability(redirectConfig, "sk-test") is AssistantAvailability.Unavailable)

        // 问答证据筛选：早期高分片段不应被 takeLast(maxChunks) 截断
        val chunks = (1..20).map { i ->
            EvidenceChunk(
                id = "E$i",
                chapterKey = "txt:$i",
                chapterTitle = "第${i}章",
                chapterOrdinal = i,
                fingerprint = "fp$i",
                start = 0,
                endExclusive = 20,
                text = if (i == 1) "药老在纳戒中苏醒并传授焚诀。" else "普通日常赶路描写片段第${i}段。",
            )
        }
        val selected = com.lektvo.reader.domain.assistant.selectEvidenceForQuestion("焚诀和药老在哪里出现？", chunks, maxChunks = 6)
        assertEquals(6, selected.size)
        assertTrue("早期高分片段 E1 必须保留，实际：${selected.map { it.id }}", selected.any { it.id == "E1" })
        assertTrue("最新片段 E20 也应保留", selected.any { it.id == "E20" })
    }

    @Test
    fun fetchModelsParsesOpenAiAndFallbackFormatsAndRespectsSecurity() = runTest {
        // 1. 设备端不发网络请求
        val onDeviceConfig = AssistantConfig(providerKind = AssistantProviderKind.ON_DEVICE)
        try {
            client.fetchModels(onDeviceConfig, null)
            fail("Expected UNSUPPORTED_DEVICE")
        } catch (e: AssistantException) {
            assertEquals(AssistantException.Kind.UNSUPPORTED_DEVICE, e.kind)
        }
        assertEquals(0, server.requestCount)

        // 2. 标准 OpenAI data[].id 格式 + Bearer 鉴权 + 日志脱敏 + /chat/completions 自动替换
        val apiKey = "sk-fetch-secret-987654"
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":[{"id":"qwen2.5:14b"},{"id":"deepseek-chat"},{"id":"qwen2.5:14b"},{"id":"  "}]}""",
            ),
        )
        val compatConfig = AssistantConfig(
            providerKind = AssistantProviderKind.OPENAI_COMPATIBLE,
            endpoint = server.url("/v1/chat/completions").toString(),
            timeoutSeconds = 5,
        )
        val models = client.fetchModels(compatConfig, apiKey)
        assertEquals(listOf("deepseek-chat", "qwen2.5:14b"), models)
        val req = server.takeRequest()
        assertEquals("/v1/models", req.path)
        assertEquals("Bearer $apiKey", req.getHeader("Authorization"))
        assertTrue("日志不得包含密钥", logs.none { it.contains(apiKey) })

        // 3. 兼容 models[].name / models[].id 格式，以及 checkAvailability 顺带返回模型列表
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"models":[{"name":"llama3.2"},{"id":"mistral"}]}""",
            ),
        )
        val lanConfig = AssistantConfig(
            providerKind = AssistantProviderKind.LAN,
            endpoint = server.url("/v1").toString(),
            timeoutSeconds = 5,
        )
        val avail = client.checkAvailability(lanConfig, null) as AssistantAvailability.Available
        assertEquals(listOf("llama3.2", "mistral"), avail.models)

        // 4. 局域网模式拒绝公网、公网模式拒绝明文 HTTP
        try {
            client.fetchModels(lanConfig.copy(endpoint = "https://api.openai.com/v1"), null)
            fail("Expected INVALID_CONFIG for public URL in LAN mode")
        } catch (e: AssistantException) {
            assertEquals(AssistantException.Kind.INVALID_CONFIG, e.kind)
        }
        try {
            client.fetchModels(compatConfig.copy(endpoint = "http://api.openai.com/v1"), apiKey)
            fail("Expected INVALID_CONFIG for cleartext public http")
        } catch (e: AssistantException) {
            assertEquals(AssistantException.Kind.INVALID_CONFIG, e.kind)
        }
    }

    @Test
    fun fetchModelsHandlesErrorsEmptyListAndOversizedBody() = runTest {
        val config = AssistantConfig(
            providerKind = AssistantProviderKind.LAN,
            endpoint = server.url("/v1").toString(),
            timeoutSeconds = 5,
        )

        // 401 鉴权失败
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized"}"""))
        try {
            client.fetchModels(config, "sk-bad")
            fail("Expected AUTH")
        } catch (e: AssistantException) {
            assertEquals(AssistantException.Kind.AUTH, e.kind)
        }

        // 404 未提供模型列表接口
        server.enqueue(MockResponse().setResponseCode(404).setBody("Not Found"))
        try {
            client.fetchModels(config, null)
            fail("Expected SERVER for 404")
        } catch (e: AssistantException) {
            assertEquals(AssistantException.Kind.SERVER, e.kind)
            assertTrue(e.message.orEmpty().contains("404"))
        }

        // 空列表
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[]}"""))
        assertEquals(emptyList<String>(), client.fetchModels(config, null))

        // 超大响应体（> 2MB）
        val huge = "{\"data\":[{\"id\":\"" + "a".repeat(2 * 1024 * 1024 + 128) + "\"}]}"
        server.enqueue(MockResponse().setResponseCode(200).setBody(huge))
        try {
            client.fetchModels(config, null)
            fail("Expected SERVER for oversized response")
        } catch (e: AssistantException) {
            assertEquals(AssistantException.Kind.SERVER, e.kind)
        }
    }

    private fun sampleEvidence() = listOf(
        EvidenceChunk(
            id = "E1",
            chapterKey = "txt:35",
            chapterTitle = "第三十六章 故人",
            chapterOrdinal = 35,
            fingerprint = "fp35",
            start = 0,
            endExclusive = 21,
            text = "他从怀中取出一枚残缺的玉佩，放在少年手中。",
        ),
    )
}
