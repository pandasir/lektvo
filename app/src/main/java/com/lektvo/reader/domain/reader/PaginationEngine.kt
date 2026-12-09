package com.lektvo.reader.domain.reader

import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.LineHeightSpan

/**
 * 分页测量（见 design.md D5）。
 *
 * 用 StaticLayout 完成断行与避头尾，再按页高贪心装页。Page 只记字符区间，不记像素，
 * 这样「进度按字符偏移」才成立，屏幕旋转后重新算页面也不会漂。
 */
class PaginationEngine {

    companion object {
        /** 段后间距：只在段落的最后一行下沿加，不改变行高本身。 */
        private class ParagraphSpacingSpan(private val extraPx: Int) : LineHeightSpan {
            override fun chooseHeight(
                text: CharSequence,
                start: Int,
                end: Int,
                spanstartv: Int,
                lineHeight: Int,
                fm: Paint.FontMetricsInt,
            ) {
                val lastLineOfParagraph = end >= text.length || text[end] == '\n'
                if (lastLineOfParagraph && extraPx > 0) {
                    fm.descent += extraPx
                    fm.bottom += extraPx
                }
            }
        }
    }

    fun paginate(
        chapterText: String,
        settings: ReaderSettings,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        scaledDensity: Float,
        typeface: Typeface,
    ): Paginated {
        val display = DisplayText.from(chapterText, settings.indentChars)
        val contentWidth = (widthPx - 2 * settings.horizontalPaddingDp * density).toInt().coerceAtLeast(80)
        val pageHeight = (heightPx - 2 * settings.verticalPaddingDp * density).coerceAtLeast(80f)

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = settings.fontSizeSp * scaledDensity
            color = android.graphics.Color.BLACK
        }

        val spanned = SpannableString(display.text).apply {
            val extra = settings.paragraphSpacingDp * density
            if (extra > 0 && isNotEmpty()) {
                var start = 0
                while (start <= length) {
                    val newline = indexOf('\n', start)
                    val end = if (newline < 0) length else newline
                    if (end > start) {
                        setSpan(
                            ParagraphSpacingSpan(extra.toInt()),
                            start,
                            end,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                        )
                    }
                    if (newline < 0) break
                    start = newline + 1
                }
            }
        }

        val builder = StaticLayout.Builder
            .obtain(spanned, 0, spanned.length, paint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setLineSpacing(0f, settings.lineSpacingMultiplier)
            .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
        }
        val layout = builder.build()

        val lines = ArrayList<LineMetrics>(layout.lineCount)
        for (i in 0 until layout.lineCount) {
            lines += LineMetrics(
                top = layout.getLineTop(i).toFloat(),
                bottom = layout.getLineBottom(i).toFloat(),
                start = layout.getLineStart(i),
                end = layout.getLineEnd(i),
            )
        }

        val pages = PageBreaker.pack(lines, pageHeight, display.text.length).map { page ->
            page.copy(
                startSource = display.sourceOf(page.startChar),
                endSource = display.sourceOf((page.endChar - 1).coerceAtLeast(page.startChar)),
            )
        }

        return Paginated(
            displayText = display,
            layout = layout,
            lines = lines,
            pages = pages,
            configHash = settings.configHash(),
            contentWidth = contentWidth,
            pageHeight = pageHeight,
            horizontalPaddingPx = settings.horizontalPaddingDp * density,
            verticalPaddingPx = settings.verticalPaddingDp * density,
        )
    }
}

data class Paginated(
    val displayText: DisplayText,
    val layout: StaticLayout,
    val lines: List<LineMetrics>,
    val pages: List<PageSpec>,
    val configHash: Int,
    val contentWidth: Int,
    val pageHeight: Float,
    val horizontalPaddingPx: Float,
    val verticalPaddingPx: Float,
) {
    val pageCount: Int get() = pages.size
    val layoutHeight: Float get() = layout.height.toFloat()
}
