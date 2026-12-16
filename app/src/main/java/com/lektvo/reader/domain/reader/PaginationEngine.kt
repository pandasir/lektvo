package com.lektvo.reader.domain.reader

import android.annotation.SuppressLint

import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.style.AlignmentSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.TextPaint
import android.text.style.LineHeightSpan
import com.lektvo.reader.domain.memory.chapterFingerprint

/**
 * 分页测量（见 design.md D5）。
 *
 * 用 StaticLayout 完成断行与避头尾，再按页高贪心装页。Page 只记字符区间，不记像素，
 * 这样「进度按字符偏移」才成立，屏幕旋转后重新算页面也不会漂。
 */
class PaginationEngine {

    companion object {
        /** 章节标题相对正文的放大倍数 */
        const val TITLE_SCALE = 1.35f

        private fun startsWithTitle(chapterText: String, title: String?): Boolean {
            if (title.isNullOrBlank()) return false
            val first = chapterText.lineSequence()
                .firstOrNull { it.isNotBlank() }?.trim() ?: return false
            val normalizedTitle = title.filterNot { it.isWhitespace() }
            val normalizedFirst = first.filterNot { it.isWhitespace() }
            if (normalizedTitle.isEmpty() || normalizedFirst.isEmpty()) return false
            return normalizedFirst == normalizedTitle ||
                (normalizedTitle.matches(Regex("第[0-9]+节")) && normalizedFirst.length < 70 &&
                    normalizedFirst.contains(Regex("^第[零一二三四五六七八九十百千万0-9]+[章节回卷]")))
        }

        /**
         * 段后间距：只在段落的最后一行下沿加。
         *
         * 关键点是用**基准字体度量做绝对赋值**，而不是在原值上累加：`chooseHeight` 在测量与
         * 绘制过程中会被反复调用，累加会让后续行的实际位置越来越偏离 `getLineBottom()`，
         * 表现为页尾最后一行被裁掉半个字。
         */
        private class ParagraphSpacingSpan(
            private val extraPx: Int,
            private val baseDescent: Int,
            private val baseBottom: Int,
        ) : LineHeightSpan {
            override fun chooseHeight(
                text: CharSequence,
                start: Int,
                end: Int,
                spanstartv: Int,
                lineHeight: Int,
                fm: Paint.FontMetricsInt,
            ) {
                val lastLineOfParagraph = end >= text.length || text[end] == '\n' || (end > 0 && text[end - 1] == '\n')
                if (!lastLineOfParagraph || extraPx <= 0) return
                fm.descent = baseDescent + extraPx
                fm.bottom = baseBottom + extraPx
            }
        }
    }

    /**
     * 只做排版，不分页。[maxChars] 非空时只排前缀（在段落边界截断），用于超长章节先出首页。
     */
    // Lint 的 WrongConstant 按 LineBreaker.* 校验，但 StaticLayout.Builder 接受 Layout.* 常量
    //（两者数值相同）。这是 lint 注解的误报，显式抑制。
    @SuppressLint("WrongConstant")
    fun layout(
        chapterText: String,
        settings: ReaderSettings,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        scaledDensity: Float,
        typeface: Typeface,
        maxChars: Int? = null,
        /** 目录里的章节标题；正文首行与它一致时按标题排版 */
        title: String? = null,
        fingerprint: String = chapterFingerprint(chapterText),
    ): ChapterLayout {
        val hasTitle = startsWithTitle(chapterText, title)
        val body = DisplayText.from(chapterText, settings.indentChars, indentFirstParagraph = !hasTitle)
        val full = if (!hasTitle && !title.isNullOrBlank()) body.withHeading(title) else body
        val partial = maxChars != null && full.text.length > maxChars
        val display = if (partial) truncateAtParagraph(full, maxChars!!) else full

        val contentWidth = (widthPx - 2 * settings.horizontalPaddingDp * density).toInt().coerceAtLeast(80)
        val pageHeight = (heightPx - 2 * settings.verticalPaddingDp * density).coerceAtLeast(80f)

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = settings.fontSizeSp * scaledDensity
            color = settings.theme.textArgb
        }

        // 标题段：正文首段就是章节标题时，居中、加粗、放大，并在下方多留一点空白
        val titleEnd = if (!title.isNullOrBlank()) {
            display.text.indexOf('\n').let { if (it < 0) display.text.length else it }
        } else {
            -1
        }

        val decoration = if (pageHeight > 260 * density && titleEnd > 0 && titleEnd < 70) 38f * density else 0f
        val baseMetrics = Paint.FontMetricsInt().also { paint.getFontMetricsInt(it) }
        val spanned = SpannableString(display.text).apply {
            val extra = settings.paragraphSpacingDp * density
            if (titleEnd > 0) {
                setSpan(RelativeSizeSpan(TITLE_SCALE), 0, titleEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(StyleSpan(Typeface.BOLD), 0, titleEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(
                    AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER),
                    0,
                    titleEnd,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
            if (extra > 0 || titleEnd > 0) {
                var start = 0
                while (start <= length) {
                    val newline = indexOf('\n', start)
                    val end = if (newline < 0) length else newline
                    if (end > start) {
                        val gap = if (start == 0 && titleEnd > 0) {
                            extra + decoration
                        } else {
                            extra
                        }
                        if (gap > 0) {
                            setSpan(
                                ParagraphSpacingSpan(gap.toInt(), baseMetrics.descent, baseMetrics.bottom),
                                start,
                                end,
                                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                            )
                        }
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

        return ChapterLayout(
            displayText = display,
            layout = layout,
            lines = lines,
            configHash = settings.configHash(),
            contentWidth = contentWidth,
            pageHeight = pageHeight,
            horizontalPaddingPx = settings.horizontalPaddingDp * density,
            verticalPaddingPx = settings.verticalPaddingDp * density,
            partial = partial,
            sealCenter = if (decoration > 0) {
                layout.getLineBottom(layout.getLineForOffset(titleEnd - 1)) - decoration * .65f
            } else null,
            density = density,
            sourceText = chapterText,
            fingerprint = fingerprint,
        )
    }

    /** 把排版结果切成页；[fromLine] 用于增量补齐。 */
    fun pack(
        chapter: ChapterLayout,
        fromLine: Int = 0,
        indexOffset: Int = 0,
    ): List<PageSpec> {
        val packed = PageBreaker.packFrom(
            lines = chapter.lines,
            pageHeight = chapter.pageHeight,
            textLength = chapter.displayText.text.length,
            fromLine = fromLine,
            indexOffset = indexOffset,
        )
        return packed.map { page ->
            page.copy(
                startSource = chapter.displayText.sourceOf(page.startChar),
                endSource = chapter.displayText.sourceOf((page.endChar - 1).coerceAtLeast(page.startChar)),
            )
        }
    }

    /** 一次性排完整章并分页（测试与小章节用）。 */
    fun paginate(
        chapterText: String,
        settings: ReaderSettings,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        scaledDensity: Float,
        typeface: Typeface,
    ): Paginated {
        val chapter = layout(
            chapterText, settings, widthPx, heightPx, density, scaledDensity, typeface,
        )
        return Paginated(chapter, pack(chapter), complete = true)
    }

    private fun truncateAtParagraph(display: DisplayText, maxChars: Int): DisplayText {
        val cut = display.text.lastIndexOf('\n', maxChars.coerceAtMost(display.text.length - 1))
        val end = if (cut < maxChars / 2) maxChars.coerceAtMost(display.text.length) else cut
        val safeEnd = if (end < display.text.length && display.text[end].isLowSurrogate()) end - 1 else end
        return display.prefix(safeEnd)
    }
}
