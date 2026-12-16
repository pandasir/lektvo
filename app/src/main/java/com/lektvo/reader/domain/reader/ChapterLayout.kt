package com.lektvo.reader.domain.reader

import android.text.StaticLayout

/**
 * 一章的排版结果（整章或前缀），分页数学与它解耦，便于"先排前缀、后台补全"。
 */
class ChapterLayout(
    val displayText: DisplayText,
    val layout: StaticLayout,
    val lines: List<LineMetrics>,
    val configHash: Int,
    val contentWidth: Int,
    val pageHeight: Float,
    val horizontalPaddingPx: Float,
    val verticalPaddingPx: Float,
    /** true 表示这只是整章的前缀排版，后续还会补全 */
    val partial: Boolean,
    val sealCenter: Float? = null,
    val density: Float = 1f,
    val sourceText: String = "",
    val fingerprint: String = "",
) {
    val layoutHeight: Float get() = layout.height.toFloat()
}

/**
 * 一次可渲染的分页结果。[complete] = false 时表示还在补齐剩余页。
 */
class Paginated(
    val chapter: ChapterLayout,
    val pages: List<PageSpec>,
    val complete: Boolean,
) {
    val displayText: DisplayText get() = chapter.displayText
    val layout: StaticLayout get() = chapter.layout
    val lines: List<LineMetrics> get() = chapter.lines
    val configHash: Int get() = chapter.configHash
    val contentWidth: Int get() = chapter.contentWidth
    val pageHeight: Float get() = chapter.pageHeight
    val horizontalPaddingPx: Float get() = chapter.horizontalPaddingPx
    val verticalPaddingPx: Float get() = chapter.verticalPaddingPx
    val layoutHeight: Float get() = chapter.layoutHeight
    val pageCount: Int get() = pages.size
}
