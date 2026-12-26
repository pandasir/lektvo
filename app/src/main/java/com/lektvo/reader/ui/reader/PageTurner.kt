package com.lektvo.reader.ui.reader

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lektvo.reader.domain.reader.Paginated
import com.lektvo.reader.ui.common.theme.Motion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** 单页快照，用于翻页过渡期间同时绘制当前页与邻页。 */
data class PageSnapshot(
    val paginated: Paginated,
    val pageIndex: Int,
)

internal enum class PageTurnPhase {
    IDLE,
    DRAGGING,
    SETTLING,
}

private const val COMMIT_DISTANCE_FRACTION = 0.25f
private const val BOUNDARY_DAMPING = 0.2f
private const val UNCACHED_CHAPTER_DAMPING = 0.35f
private const val MIN_TURN_DURATION_MS = 80

/** 判断横向拖拽松手后是否应当提交翻页（位移达到阈值或同向速度达标）。 */
internal fun shouldCommitPageTurn(
    dragOffsetPx: Float,
    velocityPxPerSec: Float,
    widthPx: Float,
    minVelocityPxPerSec: Float,
    minFlingDistancePx: Float,
): Boolean {
    if (widthPx <= 0f || dragOffsetPx == 0f) return false
    val absOffset = abs(dragOffsetPx)
    if (absOffset >= widthPx * COMMIT_DISTANCE_FRACTION) return true
    val sameDirectionFling = (dragOffsetPx < 0f && velocityPxPerSec <= -minVelocityPxPerSec) ||
        (dragOffsetPx > 0f && velocityPxPerSec >= minVelocityPxPerSec)
    return sameDirectionFling && absOffset >= minFlingDistancePx
}

/** 根据边界与邻章缓存状态计算跟手位移（有邻页 1:1 跟手，无缓存或全书边界施加阻尼）。 */
internal fun applyDragDamping(
    rawDragPx: Float,
    widthPx: Float,
    hasAdjacent: Boolean,
    canFlip: Boolean,
    maxBoundaryPx: Float,
): Float {
    if (widthPx <= 0f || rawDragPx == 0f) return 0f
    return when {
        !canFlip -> {
            val limit = maxBoundaryPx.coerceAtLeast(0f)
            (rawDragPx * BOUNDARY_DAMPING).coerceIn(-limit, limit)
        }
        !hasAdjacent -> {
            val limit = widthPx * UNCACHED_CHAPTER_DAMPING
            (rawDragPx * UNCACHED_CHAPTER_DAMPING).coerceIn(-limit, limit)
        }
        else -> rawDragPx.coerceIn(-widthPx, widthPx)
    }
}

/** 按剩余位移比例计算补间时长，既保留流畅过渡又不拖沓。 */
internal fun remainingTurnDurationMs(
    currentOffsetPx: Float,
    targetOffsetPx: Float,
    widthPx: Float,
    baseDurationMs: Int = Motion.PAGE_TURN,
): Int {
    if (widthPx <= 0f) return MIN_TURN_DURATION_MS
    val fraction = (abs(targetOffsetPx - currentOffsetPx) / widthPx).coerceIn(0f, 1f)
    return (fraction * baseDurationMs).roundToInt().coerceIn(MIN_TURN_DURATION_MS, baseDurationMs)
}

internal typealias PageTurnAnimator = suspend (
    start: Float,
    target: Float,
    durationMs: Int,
    onUpdate: (Float) -> Unit,
) -> Unit

private val defaultPageTurnAnimator: PageTurnAnimator = { start, target, durationMs, onUpdate ->
    animate(
        initialValue = start,
        targetValue = target,
        animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
    ) { value, _ ->
        onUpdate(value)
    }
}

/**
 * 统一的分页翻页状态机：覆盖/滑动/无动画下的点击、音量键、实时跟手拖拽与连点中断均经此驱动。
 */
@Stable
internal class PageTurnerState(
    private val animator: PageTurnAnimator = defaultPageTurnAnimator,
) {
    var phase by mutableStateOf(PageTurnPhase.IDLE)
        private set
    var direction by mutableIntStateOf(0)
        private set
    var outgoing by mutableStateOf<PageSnapshot?>(null)
        private set
    var dragPreview by mutableStateOf<PageSnapshot?>(null)
        private set
    var currentOffsetPx by mutableFloatStateOf(0f)
        private set
    var activeWidthPx by mutableFloatStateOf(0f)
        private set

    val isActive: Boolean get() = phase != PageTurnPhase.IDLE

    private var settleJob: Job? = null
    private var rawDragPx: Float = 0f
    private var dragHasAdjacent: Boolean = false
    private var dragCanFlip: Boolean = false

    fun interruptAndReset() {
        settleJob?.cancel()
        settleJob = null
        resetState()
    }

    fun flip(
        forward: Boolean,
        current: PageSnapshot,
        widthPx: Float,
        animated: Boolean,
        scope: CoroutineScope,
        onAdvance: () -> Boolean,
    ) {
        if (phase == PageTurnPhase.DRAGGING) return
        if (phase == PageTurnPhase.SETTLING) {
            interruptAndReset()
        }
        if (!onAdvance()) {
            resetState()
            return
        }
        if (!animated || widthPx <= 0f) {
            resetState()
            return
        }
        outgoing = current
        dragPreview = null
        direction = if (forward) 1 else -1
        activeWidthPx = widthPx
        currentOffsetPx = 0f
        phase = PageTurnPhase.SETTLING
        val target = if (forward) -widthPx else widthPx
        launchSettle(start = 0f, target = target, durationMs = Motion.PAGE_TURN, scope = scope)
    }

    fun beginDrag(widthPx: Float) {
        if (phase == PageTurnPhase.SETTLING) {
            interruptAndReset()
        }
        activeWidthPx = widthPx
        rawDragPx = 0f
        direction = 0
        outgoing = null
        dragPreview = null
        dragHasAdjacent = false
        dragCanFlip = false
        currentOffsetPx = 0f
        phase = PageTurnPhase.DRAGGING
    }

    fun updateDrag(
        deltaPx: Float,
        maxBoundaryPx: Float,
        animated: Boolean,
        canFlip: (Boolean) -> Boolean,
        peekAdjacent: (Boolean) -> PageSnapshot?,
    ) {
        if (phase != PageTurnPhase.DRAGGING) return
        rawDragPx += deltaPx
        val nextDirection = when {
            rawDragPx < 0f -> 1
            rawDragPx > 0f -> -1
            else -> 0
        }
        if (nextDirection != direction) {
            direction = nextDirection
            if (nextDirection == 0) {
                dragCanFlip = false
                dragHasAdjacent = false
                dragPreview = null
            } else {
                val forward = nextDirection > 0
                dragCanFlip = canFlip(forward)
                val preview = if (dragCanFlip && animated) peekAdjacent(forward) else null
                dragPreview = preview
                dragHasAdjacent = preview != null
            }
        }
        currentOffsetPx = if (!animated) {
            0f
        } else {
            applyDragDamping(
                rawDragPx = rawDragPx,
                widthPx = activeWidthPx,
                hasAdjacent = dragHasAdjacent,
                canFlip = dragCanFlip,
                maxBoundaryPx = maxBoundaryPx,
            )
        }
    }

    fun finishDrag(
        current: PageSnapshot,
        velocityPxPerSec: Float,
        minVelocityPxPerSec: Float,
        minFlingDistancePx: Float,
        animated: Boolean,
        scope: CoroutineScope,
        onAdvance: (Boolean) -> Boolean,
    ) {
        if (phase != PageTurnPhase.DRAGGING) return
        val dir = direction
        val offset = currentOffsetPx
        val raw = rawDragPx
        val width = activeWidthPx
        val hadAdjacent = dragHasAdjacent
        val couldFlip = dragCanFlip

        if (dir == 0 || width <= 0f) {
            resetState()
            return
        }
        val forward = dir > 0

        if (!couldFlip) {
            val boundaryTriggered = shouldCommitPageTurn(
                dragOffsetPx = raw,
                velocityPxPerSec = velocityPxPerSec,
                widthPx = width,
                minVelocityPxPerSec = minVelocityPxPerSec,
                minFlingDistancePx = minFlingDistancePx,
            ) || abs(raw) >= minFlingDistancePx * 3f
            if (boundaryTriggered) {
                onAdvance(forward)
            }
            if (animated && offset != 0f) {
                phase = PageTurnPhase.SETTLING
                launchSettle(
                    start = offset,
                    target = 0f,
                    durationMs = remainingTurnDurationMs(offset, 0f, width),
                    scope = scope,
                )
            } else {
                resetState()
            }
            return
        }

        val effectiveOffset = if (animated && hadAdjacent) offset else raw
        val commit = shouldCommitPageTurn(
            dragOffsetPx = effectiveOffset,
            velocityPxPerSec = velocityPxPerSec,
            widthPx = width,
            minVelocityPxPerSec = minVelocityPxPerSec,
            minFlingDistancePx = minFlingDistancePx,
        )

        if (commit) {
            val advanced = onAdvance(forward)
            if (!advanced || !animated || !hadAdjacent) {
                resetState()
                return
            }
            outgoing = current
            dragPreview = null
            phase = PageTurnPhase.SETTLING
            val target = if (forward) -width else width
            launchSettle(
                start = offset,
                target = target,
                durationMs = remainingTurnDurationMs(offset, target, width),
                scope = scope,
            )
        } else if (animated && offset != 0f) {
            outgoing = null
            phase = PageTurnPhase.SETTLING
            launchSettle(
                start = offset,
                target = 0f,
                durationMs = remainingTurnDurationMs(offset, 0f, width),
                scope = scope,
            )
        } else {
            resetState()
        }
    }

    fun cancelDrag(animated: Boolean, scope: CoroutineScope) {
        if (phase != PageTurnPhase.DRAGGING) return
        val offset = currentOffsetPx
        val width = activeWidthPx
        if (!animated || offset == 0f || width <= 0f) {
            resetState()
            return
        }
        outgoing = null
        phase = PageTurnPhase.SETTLING
        launchSettle(
            start = offset,
            target = 0f,
            durationMs = remainingTurnDurationMs(offset, 0f, width),
            scope = scope,
        )
    }

    private fun launchSettle(
        start: Float,
        target: Float,
        durationMs: Int,
        scope: CoroutineScope,
    ) {
        settleJob?.cancel()
        settleJob = scope.launch {
            try {
                animator(start, target, durationMs) { value ->
                    currentOffsetPx = value
                }
                resetState()
            } catch (cancelled: CancellationException) {
                throw cancelled
            }
        }
    }

    private fun resetState() {
        phase = PageTurnPhase.IDLE
        direction = 0
        outgoing = null
        dragPreview = null
        currentOffsetPx = 0f
        rawDragPx = 0f
        dragHasAdjacent = false
        dragCanFlip = false
    }
}
