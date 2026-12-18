package com.lektvo.reader.domain.assistant

import com.lektvo.reader.domain.memory.TextRange

const val NO_EVIDENCE_MESSAGE = "已读内容中暂未找到依据"
const val MAX_EVIDENCE_CHUNKS = 12
const val MAX_EVIDENCE_CHUNK_CHARS = 1200

enum class AssistantProviderKind(val label: String) {
    ON_DEVICE("设备端"),
    LAN("局域网"),
    OPENAI_COMPATIBLE("兼容接口"),
}

data class AssistantDisclosure(
    val location: String,
    val recipient: String,
    val sendScope: String,
    val excludedScope: String,
)

data class AssistantConfig(
    val enabled: Boolean = false,
    val confirmed: Boolean = false,
    val providerKind: AssistantProviderKind = AssistantProviderKind.ON_DEVICE,
    val endpoint: String = "",
    val modelName: String = "",
    val timeoutSeconds: Int = 30,
    val configVersion: Int = 1,
) {
    /** 必须同时显式启用且完成披露确认，才允许发起任何生成或问答请求。 */
    fun isReadyForRequests(): Boolean = enabled && confirmed

    fun configSignature(): String {
        val normalizedEndpoint = endpoint.trim().trimEnd('/')
        val normalizedModel = modelName.trim()
        return "${providerKind.name}|$normalizedEndpoint|$normalizedModel|v$configVersion"
    }

    fun disclosure(): AssistantDisclosure = when (providerKind) {
        AssistantProviderKind.ON_DEVICE -> AssistantDisclosure(
            location = "本机设备端处理，不经由网络外发",
            recipient = "本机端侧模型引擎",
            sendScope = "仅使用当前阅读轮次中已读且已核验的正文片段，以及你主动提交的本次问题",
            excludedScope = "不包含未读章节、半章未读后文、私人眉批、留意猜想与完本书笺",
        )
        AssistantProviderKind.LAN -> AssistantDisclosure(
            location = "局域网自建服务处理",
            recipient = endpoint.trim().ifEmpty { "尚未填写局域网服务地址" },
            sendScope = "仅发送当前阅读轮次中已读且已核验的正文片段，以及你主动提交的本次问题",
            excludedScope = "不发送未读章节、半章未读后文、私人眉批、留意猜想与完本书笺",
        )
        AssistantProviderKind.OPENAI_COMPATIBLE -> AssistantDisclosure(
            location = "远端兼容接口服务处理",
            recipient = endpoint.trim().ifEmpty { "尚未填写兼容接口地址" },
            sendScope = "仅发送当前阅读轮次中已读且已核验的正文片段，以及你主动提交的本次问题",
            excludedScope = "不发送未读章节、半章未读后文、私人眉批、留意猜想与完本书笺",
        )
    }
}

sealed interface AssistantAvailability {
    data class Available(
        val detail: String,
        val models: List<String> = emptyList(),
    ) : AssistantAvailability
    data class Unsupported(val reason: String) : AssistantAvailability
    data class Unavailable(val reason: String) : AssistantAvailability
}

data class PartitionedAssistantModels(
    val chatModels: List<String>,
    val otherModels: List<String>,
) {
    val allModels: List<String> get() = chatModels + otherModels
    val totalCount: Int get() = chatModels.size + otherModels.size
}

private val NON_CHAT_SUBSTRINGS = listOf(
    "embedding",
    "text-similarity",
    "text-search",
    "dall-e",
    "dalle",
    "stable-diffusion",
    "midjourney",
    "whisper",
    "transcribe",
    "rerank",
    "moderation",
    "paraformer",
    "sensevoice",
    "cosyvoice",
    "cogview",
    "seedream",
    "kolors",
    "imagen",
)

private val NON_CHAT_TOKENS = setOf(
    "embed",
    "tts",
    "asr",
    "sdxl",
    "flux",
    "sora",
    "wanx",
    "bge",
)

private val MODEL_TOKEN_REGEX = Regex("[^a-z0-9]+")

fun isLikelyNonChatModel(modelId: String): Boolean {
    val lower = modelId.trim().lowercase()
    if (lower.isEmpty()) return false
    if (NON_CHAT_SUBSTRINGS.any { lower.contains(it) }) return true
    val tokens = lower.split(MODEL_TOKEN_REGEX).filter { it.isNotEmpty() }
    return tokens.any { it in NON_CHAT_TOKENS }
}

/**
 * 规范化并分组远端模型列表：去空、去重、忽略大小写字典序排序，
 * 并将明显的非对话模型归入 [PartitionedAssistantModels.otherModels]。
 */
fun partitionAssistantModels(models: List<String>): PartitionedAssistantModels {
    val seen = LinkedHashSet<String>()
    val normalized = mutableListOf<String>()
    for (raw in models) {
        val trimmed = raw.trim()
        if (trimmed.isNotEmpty() && seen.add(trimmed)) {
            normalized += trimmed
        }
    }
    normalized.sortWith(compareBy<String>({ it.lowercase() }, { it }))
    val (other, chat) = normalized.partition { isLikelyNonChatModel(it) }
    return PartitionedAssistantModels(
        chatModels = chat,
        otherModels = other,
    )
}

class AssistantException(
    val kind: Kind,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    enum class Kind {
        DISABLED,
        UNSUPPORTED_DEVICE,
        INVALID_CONFIG,
        TIMEOUT,
        NETWORK,
        AUTH,
        SERVER,
        CANCELLED,
    }
}

data class EvidenceChunk(
    val id: String,
    val chapterKey: String,
    val chapterTitle: String,
    val chapterOrdinal: Int,
    val fingerprint: String,
    val start: Int,
    val endExclusive: Int,
    val text: String,
)

data class RawCitation(
    val evidenceId: String,
    val quote: String,
)

data class AssistantCitation(
    val evidenceId: String,
    val chapterKey: String,
    val chapterTitle: String,
    val chapterOrdinal: Int,
    val fingerprint: String,
    val start: Int,
    val endExclusive: Int,
    val quote: String,
)

data class VerifiedStatement(
    val text: String,
    val citations: List<AssistantCitation>,
)

data class CharacterEntry(
    val name: String,
    val aliases: List<String>,
    val status: String,
    val citations: List<AssistantCitation>,
)

data class RawStatement(
    val text: String,
    val citations: List<RawCitation>,
)

data class RawCharacterEntry(
    val name: String,
    val aliases: List<String> = emptyList(),
    val status: String,
    val citations: List<RawCitation>,
)

data class RawSummaryResponse(
    val summary: String,
    val citations: List<RawCitation>,
    val characters: List<RawCharacterEntry> = emptyList(),
    val goals: List<RawStatement> = emptyList(),
    val events: List<RawStatement> = emptyList(),
    val openThreads: List<RawStatement> = emptyList(),
)

data class RawQaResponse(
    val answer: String,
    val citations: List<RawCitation>,
)

data class ChapterSummaryResult(
    val bookId: String,
    val round: Int,
    val chapterKey: String,
    val chapterTitle: String,
    val chapterOrdinal: Int,
    val fingerprint: String,
    val rangeSignature: String,
    val configSignature: String,
    val summary: String,
    val citations: List<AssistantCitation>,
    val characters: List<CharacterEntry>,
    val goals: List<VerifiedStatement>,
    val events: List<VerifiedStatement>,
    val openThreads: List<VerifiedStatement>,
    val updatedAt: Long,
)

data class BookAssistantOverview(
    val bookId: String,
    val round: Int,
    val summaries: List<ChapterSummaryResult>,
    val characters: List<CharacterEntry>,
    val goals: List<VerifiedStatement>,
    val events: List<VerifiedStatement>,
    val openThreads: List<VerifiedStatement>,
)

data class AssistantQaAnswer(
    val question: String,
    val answer: String,
    val citations: List<AssistantCitation>,
    val grounded: Boolean,
    val fallbackQuotesOnly: Boolean = false,
)

/**
 * 规范化区间签名：用于判断某章当前有效已读范围是否与缓存摘要完全一致。
 */
fun rangeSignature(ranges: List<TextRange>): String =
    ranges.sortedWith(compareBy<TextRange> { it.start }.thenBy { it.end })
        .joinToString(",") { "${it.start}:${it.end}" }

/**
 * 清理日志文本，确保 API Key、Bearer 令牌、正文片段与用户问题不会进入任何日志。
 */
fun sanitizeLogMessage(
    message: String,
    secrets: Collection<String> = emptyList(),
    sensitiveTexts: Collection<String> = emptyList(),
): String {
    var result = message
        .replace(Regex("(?i)Bearer\\s+[A-Za-z0-9._\\-+/=]+"), "Bearer [REDACTED]")
        .replace(Regex("(?i)(api[_-]?key|authorization|token)\\s*[:=]\\s*[^\\s,;\"']+"), "$1=[REDACTED]")
        .replace(Regex("sk-[A-Za-z0-9_\\-]{8,}"), "[REDACTED]")
    for (secret in secrets) {
        val trimmed = secret.trim()
        if (trimmed.length >= 4) {
            result = result.replace(trimmed, "[REDACTED]")
        }
    }
    for (sensitive in sensitiveTexts) {
        val trimmed = sensitive.trim()
        if (trimmed.length >= 4) {
            result = result.replace(trimmed, "[REDACTED_TEXT]")
        }
    }
    return result
}
