package com.lektvo.reader.domain.reader

import android.icu.text.BreakIterator
import com.lektvo.reader.domain.memory.TextRange

/** Coordinates in the StaticLayout, before page and viewport translation. */
fun ChapterLayout.hitText(x: Float, y: Float, nearest: Boolean = false): TextRange? {
    if (!nearest && (y < 0 || y >= layout.height)) return null
    val line = layout.getLineForVertical(y.toInt().coerceAtLeast(0))
    if (!nearest && (x < layout.getLineLeft(line) || x >= layout.getLineRight(line))) return null
    val start = layout.getLineStart(line)
    val end = layout.getLineVisibleEnd(line)
    if (start >= end) return null
    val displayOffset = layout.getOffsetForHorizontal(line, x).coerceIn(start, end - 1)
    val original = displayText.originalAt(displayOffset)
        ?: (if (nearest) (displayOffset until end).firstNotNullOfOrNull(displayText::originalAt) else null)
        ?: return null
    return graphemeAt(original)
}

fun ChapterLayout.visibleText(top: Float, bottom: Float): TextRange? {
    val lineCount = layout.lineCount
    if (bottom <= top || lineCount <= 0 || sourceText.isEmpty()) return null
    val first = layout.getLineForVertical(top.toInt().coerceAtLeast(0))
    val last = layout.getLineForVertical(bottom.toInt().coerceAtLeast(0))
    var firstOriginal: Int? = null
    var lastOriginal: Int? = null
    for (index in first..last) {
        val lineTop = layout.getLineTop(index).toFloat()
        val lineBottom = layout.getLineBottom(index).toFloat()
        if (lineTop < top || lineBottom > bottom) continue
        val lineStartOffset = layout.getLineStart(index)
        val lineEndOffset = layout.getLineEnd(index)
        val lineStart = (lineStartOffset until lineEndOffset).firstNotNullOfOrNull(displayText::originalAt) ?: continue
        val lineEnd = (lineEndOffset - 1 downTo lineStartOffset).firstNotNullOfOrNull(displayText::originalAt) ?: continue
        if (firstOriginal == null) firstOriginal = lineStart
        lastOriginal = lineEnd
    }
    val rawStart = firstOriginal ?: return null
    val rawEnd = lastOriginal ?: return null
    val iterator = BreakIterator.getCharacterInstance().apply { setText(sourceText) }
    val start = graphemeRangeWith(iterator, sourceText.length, rawStart).start
    val end = graphemeRangeWith(iterator, sourceText.length, rawEnd).end
    return if (end > start) TextRange(start, end) else null
}

fun ChapterLayout.displayRange(range: TextRange): IntRange? {
    val start = displayText.originalDisplayOf(range.start) ?: return null
    val end = displayText.originalDisplayOf(range.end - 1) ?: return null
    return start..(end + 1)
}

fun ChapterLayout.graphemeAt(offset: Int): TextRange {
    val len = sourceText.length
    require(len > 0) { "sourceText is empty" }
    val iterator = BreakIterator.getCharacterInstance().apply { setText(sourceText) }
    return graphemeRangeWith(iterator, len, offset)
}

private fun graphemeRangeWith(iterator: BreakIterator, textLength: Int, offset: Int): TextRange {
    val clamped = offset.coerceIn(0, textLength - 1)
    val start = if (iterator.isBoundary(clamped)) clamped else iterator.preceding(clamped).coerceAtLeast(0)
    val next = iterator.following(start)
    val end = if (next == BreakIterator.DONE || next <= start) textLength else next
    return TextRange(start, end)
}
