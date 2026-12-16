package com.lektvo.reader.ui.reader

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import com.lektvo.reader.domain.memory.TextRange
import com.lektvo.reader.domain.reader.ChapterLayout
import com.lektvo.reader.domain.reader.displayRange
import com.lektvo.reader.domain.reader.graphemeAt
import com.lektvo.reader.domain.reader.hitText

@Composable
internal fun Modifier.selectBodyText(
    layout: ChapterLayout,
    top: Float,
    selection: TextRange?,
    enabled: Boolean,
    onSelect: (TextRange) -> Unit,
    onTap: (Offset, Int) -> Unit,
    left: Float = layout.horizontalPaddingPx,
    onEdge: (Offset, Int) -> Unit = { _, _ -> },
): Modifier {
    if (!enabled) return this
    val currentTop by rememberUpdatedState(top)
    val currentEdge by rememberUpdatedState(onEdge)
    return pointerInput(layout, top, left, selection != null) {
        detectTapGestures(
            onTap = { onTap(it, size.width) },
            onLongPress = { point ->
                layout.hitText(point.x - left, point.y - top)?.let(onSelect)
            },
        )
    }.pointerInput(layout, left, selection != null) {
        if (selection == null) return@pointerInput
        fun hit(point: Offset, nearest: Boolean) = layout.hitText(
            point.x - left, point.y - currentTop, nearest,
        )
        var pivot: TextRange? = null
        fun extend(point: Offset) {
            val initial = pivot ?: return
            val target = hit(point, true) ?: return
            onSelect(TextRange(minOf(target.start, initial.start), maxOf(target.end, initial.end)))
            currentEdge(point, size.height)
        }
        detectDragGestures(onDragStart = { point ->
            val target = hit(point, true) ?: return@detectDragGestures
            pivot = if (target.start - selection.start <= selection.end - target.end) {
                layout.graphemeAt(selection.end - 1)
            } else {
                layout.graphemeAt(selection.start)
            }
        }) { change, _ ->
            change.consume()
            extend(change.position)
        }
    }
}

internal fun ChapterLayout.drawSelection(canvas: Canvas, selection: TextRange?) {
    if (selection == null) return
    val (first, last) = displayRange(selection)?.let { it.first to it.last } ?: return
    if (last <= first) return
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55b85442 }
    val outline = Path()
    layout.getSelectionPath(first, last, outline)
    canvas.drawPath(outline, paint)
    paint.color = 0xffb85442.toInt()
    val startLine = layout.getLineForOffset(first)
    val endLine = layout.getLineForOffset(last - 1)
    canvas.drawCircle(layout.getPrimaryHorizontal(first), layout.getLineBaseline(startLine) + 3 * density, 4 * density, paint)
    val endX = if (last == layout.getLineEnd(endLine)) layout.getLineRight(endLine) else layout.getPrimaryHorizontal(last)
    canvas.drawCircle(endX, layout.getLineBaseline(endLine) + 3 * density, 4 * density, paint)
}
