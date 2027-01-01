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
    val currentSelection by rememberUpdatedState(selection)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnTap by rememberUpdatedState(onTap)
    return pointerInput(layout, left, selection != null) {
        detectTapGestures(
            onTap = { currentOnTap(it, size.width) },
            onLongPress = { point ->
                layout.hitText(point.x - left, point.y - currentTop)?.let(currentOnSelect)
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
            currentOnSelect(TextRange(minOf(target.start, initial.start), maxOf(target.end, initial.end)))
            currentEdge(point, size.height)
        }
        detectDragGestures(
            onDragStart = { point ->
                val active = currentSelection ?: return@detectDragGestures
                val target = hit(point, true) ?: return@detectDragGestures
                pivot = if (target.start - active.start <= active.end - target.end) {
                    layout.graphemeAt((active.end - 1).coerceAtLeast(active.start))
                } else {
                    layout.graphemeAt(active.start)
                }
                extend(point)
            },
            onDragEnd = { pivot = null },
            onDragCancel = { pivot = null },
        ) { change, _ ->
            change.consume()
            extend(change.position)
        }
    }
}

private const val SELECTION_HIGHLIGHT_LIGHT = 0x36121214
private const val SELECTION_HANDLE_LIGHT = 0xFF121214.toInt()
private const val SELECTION_HIGHLIGHT_DARK = 0x44F2F2F3
private const val SELECTION_HANDLE_DARK = 0xFFF2F2F3.toInt()

// Canvas 绘制总在主线程执行，复用 Paint / Path 避免划词拖拽与滚动时逐帧分配。
private val selectionHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
private val selectionHandlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
private val selectionOutlinePath = Path()

internal fun ChapterLayout.drawSelection(canvas: Canvas, selection: TextRange?, isDark: Boolean = false) {
    if (selection == null) return
    val (first, last) = displayRange(selection)?.let { it.first to it.last } ?: return
    if (last <= first) return
    selectionHighlightPaint.color = if (isDark) SELECTION_HIGHLIGHT_DARK else SELECTION_HIGHLIGHT_LIGHT
    selectionHandlePaint.color = if (isDark) SELECTION_HANDLE_DARK else SELECTION_HANDLE_LIGHT
    selectionOutlinePath.rewind()
    layout.getSelectionPath(first, last, selectionOutlinePath)
    canvas.drawPath(selectionOutlinePath, selectionHighlightPaint)
    val startLine = layout.getLineForOffset(first)
    val endLine = layout.getLineForOffset(last - 1)
    canvas.drawCircle(layout.getPrimaryHorizontal(first), layout.getLineBaseline(startLine) + 3 * density, 4 * density, selectionHandlePaint)
    val endX = if (last == layout.getLineEnd(endLine)) layout.getLineRight(endLine) else layout.getPrimaryHorizontal(last)
    canvas.drawCircle(endX, layout.getLineBaseline(endLine) + 3 * density, 4 * density, selectionHandlePaint)
}
