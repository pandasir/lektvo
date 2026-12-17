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
