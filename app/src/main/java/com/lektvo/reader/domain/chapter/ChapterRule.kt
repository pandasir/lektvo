package com.lektvo.reader.domain.chapter

/**
 * 一条分章规则（见 design.md D4）。
 *
 * [maxTitleLength] 用来挡掉「正文段落以『第一章』开头」这类误判：真正的标题行很短。
 */
data class ChapterRule(
    val id: String,
    val displayName: String,
    val pattern: Regex,
    val maxTitleLength: Int = 60,
) {
    fun matches(line: String): Boolean =
        line.isNotEmpty() && line.length <= maxTitleLength && pattern.containsMatchIn(line)
}
