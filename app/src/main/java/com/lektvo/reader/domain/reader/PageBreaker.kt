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

    fun pack(lines: List<LineMetrics>, pageHeight: Float, textLength: Int): List<PageSpec> {
        if (lines.isEmpty() || pageHeight <= 0f) return emptyList()
        val pages = mutableListOf<PageSpec>()
        var startLine = 0
        while (startLine < lines.size) {
            val pageTop = lines[startLine].top
            var endLine = startLine
            while (endLine + 1 < lines.size && lines[endLine + 1].bottom - pageTop <= pageHeight) {
                endLine++
            }
            val startChar = lines[startLine].start
            val endChar = if (endLine + 1 < lines.size) lines[endLine + 1].start else textLength
            pages += PageSpec(
                index = pages.size,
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
}
