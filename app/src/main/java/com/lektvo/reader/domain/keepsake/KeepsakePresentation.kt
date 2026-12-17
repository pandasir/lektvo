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
 * 缺少可靠记录的字段自动收起；勾选隐藏感想时 reflection 为 null。
 */
data class KeepsakeCardModel(
    val bookTitle: String,
    val bookAuthor: String?,
    val roundLabel: String,
    val sealLabel: String,
    val fields: List<KeepsakeField>,
    val reflection: String?,
)

private val dateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd")

fun buildKeepsakeCardModel(
    keepsake: ReadingKeepsake,
    hideReflection: Boolean = false,
    zone: ZoneId = ZoneId.systemDefault(),
): KeepsakeCardModel {
    val fields = buildList {
        keepsake.startedAt?.takeIf { it > 0L }?.let { start ->
            add(KeepsakeField("初见", formatDate(start, zone)))
        }
        add(KeepsakeField("读毕", formatDate(keepsake.finishedAt, zone)))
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
