package com.lektvo.reader.domain.reader

data class LineMetrics(val top: Float, val bottom: Float, val start: Int, val end: Int)

/**
 * 一页。字符区间以「呈现文本」为准；[startSource] / [endSource] 是对应原章坐标。
 */
data class PageSpec(
    val index: Int,
    val startChar: Int,
    val endChar: Int,
    val startSource: Int,
    val endSource: Int,
    val startLine: Int,
    val endLine: Int,
    val top: Float,
)

/**
 * 装页数学（纯函数，见 design.md D5）。
 *
 * 从排版结果拿到行高与行首行尾字符下标后，按页高贪心装满即可。与 Android 无关，
 * 因此可以用固定的假行做金标测试。
 */
object PageBreaker {

    fun pack(lines: List<LineMetrics>, pageHeight: Float, textLength: Int): List<PageSpec> =
        packFrom(lines, pageHeight, textLength, fromLine = 0, indexOffset = 0)

    /**
     * 从第 [fromLine] 行开始继续装页，用于「先出首页、后台补齐」（见 design.md D5）。
     * [indexOffset] 让补齐出来的页沿用正确的页码。
     */
    fun packFrom(
        lines: List<LineMetrics>,
        pageHeight: Float,
        textLength: Int,
        fromLine: Int,
        indexOffset: Int,
    ): List<PageSpec> {
        if (lines.isEmpty() || pageHeight <= 0f || fromLine >= lines.size) return emptyList()
        val pages = mutableListOf<PageSpec>()
        var startLine = fromLine
        while (startLine < lines.size) {
            val pageTop = lines[startLine].top
            var endLine = startLine
            while (endLine + 1 < lines.size && lines[endLine + 1].bottom - pageTop <= pageHeight) {
                endLine++
            }
            val startChar = lines[startLine].start
            val endChar = if (endLine + 1 < lines.size) lines[endLine + 1].start else textLength
            pages += PageSpec(
                index = indexOffset + pages.size,
                startChar = startChar,
                endChar = endChar,
                startSource = -1,
                endSource = -1,
                startLine = startLine,
                endLine = endLine,
                top = pageTop,
            )
            startLine = endLine + 1
        }
        return pages
    }

    /** 从当前字符位置找到它所在的页。 */
    fun pageOf(pages: List<PageSpec>, charIndex: Int): Int {
        if (pages.isEmpty()) return 0
        pages.forEachIndexed { index, page ->
            if (charIndex < page.endChar) return index
        }
        return pages.lastIndex
    }

    /** 用原文章内偏移恢复页码，避免段落换行和段首缩进映射到同一偏移时退到上一页。 */
    fun pageOfSource(pages: List<PageSpec>, sourceOffset: Int): Int {
        if (sourceOffset <= 0) return 0
        return pages.indexOfLast { it.startSource <= sourceOffset }.coerceAtLeast(0)
    }
}
