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
    if (bottom <= top || lines.isEmpty()) return null
    val first = layout.getLineForVertical(top.toInt().coerceAtLeast(0))
    val last = layout.getLineForVertical(bottom.toInt().coerceAtLeast(0))
    var start: Int? = null
    var end: Int? = null
    for (index in first..last) {
        val line = lines[index]
        if (line.top < top || line.bottom > bottom) continue
        val lineStart = (line.start until line.end).firstNotNullOfOrNull(displayText::originalAt) ?: continue
        val lineEnd = (line.end - 1 downTo line.start).firstNotNullOfOrNull(displayText::originalAt) ?: continue
        if (start == null) start = graphemeAt(lineStart).start
        end = graphemeAt(lineEnd).end
    }
    return if (start != null && end != null && end > start) TextRange(start, end) else null
}

fun ChapterLayout.displayRange(range: TextRange): IntRange? {
    val start = displayText.originalDisplayOf(range.start) ?: return null
    val end = displayText.originalDisplayOf(range.end - 1) ?: return null
    return start..(end + 1)
}

fun ChapterLayout.graphemeAt(offset: Int): TextRange {
    val iterator = BreakIterator.getCharacterInstance().apply { setText(sourceText) }
    val start = if (iterator.isBoundary(offset)) offset else iterator.preceding(offset)
    return TextRange(start, iterator.following(start))
}
