package com.lektvo.reader.domain.keepsake

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class KeepsakeField(
    val label: String,
    val value: String,
)

/**
 * 完本书笺展示与导出共用的纯模型：
 * 缺少可靠记录的字段自动收起；勾选隐藏感想时 reflection 与 displayReflection 均为 null。
 * 预览与导出 PNG 共用同一可见感想截断规则，完整感想仍保存在数据库并可继续编辑。
 */
data class KeepsakeCardModel(
    val bookTitle: String,
    val bookAuthor: String?,
    val roundLabel: String,
    val sealLabel: String,
    val fields: List<KeepsakeField>,
    val reflection: String?,
    val startedDate: String? = null,
    val finishedDate: String = "",
    val coverTemplate: String? = null,
    val displayReflection: String? = reflection?.let(::truncateReflectionForCard),
) {
    /** 海报中栏展示的非日期阅读数据字段（相伴、有效时长、已读章节、眉批、留意）。 */
    val metricFields: List<KeepsakeField>
        get() = fields.filter { it.label != "初见" && it.label != "读毕" }
}

private val dateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd")

internal const val MAX_CARD_REFLECTION_CHARS = 320
internal const val MAX_CARD_REFLECTION_LINES = 8

/** 预览与导出共用的感想可见截断：超出高度预算时统一以省略号收尾。 */
fun truncateReflectionForCard(raw: String): String {
    val normalized = raw.trim().replace("\r\n", "\n").replace('\r', '\n')
    if (normalized.isEmpty()) return ""
    val lines = normalized.split('\n')
    val clippedLines = if (lines.size > MAX_CARD_REFLECTION_LINES) {
        lines.take(MAX_CARD_REFLECTION_LINES).joinToString("\n")
    } else {
        normalized
    }
    val truncatedByLines = lines.size > MAX_CARD_REFLECTION_LINES
    return when {
        clippedLines.length > MAX_CARD_REFLECTION_CHARS ->
            clippedLines.take(MAX_CARD_REFLECTION_CHARS).trimEnd() + "…"
        truncatedByLines ->
            clippedLines.trimEnd() + "…"
        else -> clippedLines
    }
}

fun buildKeepsakeCardModel(
    keepsake: ReadingKeepsake,
    hideReflection: Boolean = false,
    zone: ZoneId = ZoneId.systemDefault(),
    coverTemplate: String? = null,
): KeepsakeCardModel {
    val startedDate = keepsake.startedAt?.takeIf { it > 0L }?.let { formatDate(it, zone) }
    val finishedDate = formatDate(keepsake.finishedAt, zone)
    val fields = buildList {
        startedDate?.let { add(KeepsakeField("初见", it)) }
        add(KeepsakeField("读毕", finishedDate))
        keepsake.companionDays?.takeIf { it > 0 }?.let { days ->
            add(KeepsakeField("相伴", "${days}天"))
        }
        keepsake.readingDurationMs?.takeIf { it > 0L }?.let { ms ->
            add(KeepsakeField("有效时长", formatDurationForCard(ms)))
        }
        keepsake.chaptersRead?.takeIf { it > 0 }?.let { count ->
            add(KeepsakeField("已读章节", "${count}章"))
        }
        if (keepsake.annotationCount > 0) {
            add(KeepsakeField("眉批", "${keepsake.annotationCount}条"))
        }
        if (keepsake.clueCount > 0) {
            add(KeepsakeField("留意", "${keepsake.clueCount}条"))
        }
    }
    val visibleReflection = if (hideReflection) null else keepsake.reflection.trim().takeIf { it.isNotEmpty() }
    return KeepsakeCardModel(
        bookTitle = keepsake.bookTitle,
        bookAuthor = keepsake.bookAuthor?.takeIf { it.isNotBlank() },
        roundLabel = if (keepsake.round <= 1) "初读" else "第 ${keepsake.round} 轮",
        sealLabel = keepsake.seal.label,
        fields = fields,
        reflection = visibleReflection,
        startedDate = startedDate,
        finishedDate = finishedDate,
        coverTemplate = coverTemplate,
        displayReflection = visibleReflection?.let(::truncateReflectionForCard),
    )
}

private fun formatDate(epochMillis: Long, zone: ZoneId): String =
    Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate().format(dateFormat)

private fun formatDurationForCard(durationMs: Long): String {
    val totalMinutes = (durationMs / 60_000L).toInt()
    if (totalMinutes <= 0) return "不足 1 分"
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "${hours}小时${minutes}分"
        hours > 0 -> "${hours}小时"
        else -> "${minutes}分钟"
    }
}
