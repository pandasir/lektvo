package com.lektvo.reader.ui.reader

import android.graphics.Typeface
import com.lektvo.reader.domain.reader.PaginationEngine
import com.lektvo.reader.domain.reader.ReaderSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PageTurnerTest {

    private fun sampleSnapshot(pageIndex: Int = 0): PageSnapshot {
        val text = (1..25).joinToString("\n") { "　　第${it}段测试正文，用于构造多页分页快照以验证翻页状态机。" }
        val paginated = PaginationEngine().paginate(
            chapterText = text,
            settings = ReaderSettings(),
            widthPx = 600,
            heightPx = 500,
            density = 2f,
            scaledDensity = 2f,
            typeface = Typeface.SERIF,
        )
        return PageSnapshot(paginated, pageIndex.coerceIn(0, paginated.pageCount - 1))
    }

    @Test
    fun shouldCommitMatchesDistanceVelocityAndBounds() {
        assertTrue(shouldCommitPageTurn(-260f, 0f, 1000f, 1200f, 24f))
        assertTrue(shouldCommitPageTurn(250f, 0f, 1000f, 1200f, 24f))
        assertTrue(shouldCommitPageTurn(-40f, -1500f, 1000f, 1200f, 24f))
        assertTrue(shouldCommitPageTurn(40f, 1500f, 1000f, 1200f, 24f))

        // 距离不足且速度不足 -> 取消
        assertFalse(shouldCommitPageTurn(-100f, -500f, 1000f, 1200f, 24f))
        // 拖回反方向速度 -> 取消
        assertFalse(shouldCommitPageTurn(-80f, 1800f, 1000f, 1200f, 24f))
        // 位移太小即使速度大 -> 不误触
        assertFalse(shouldCommitPageTurn(-10f, -2000f, 1000f, 1200f, 24f))
        // 零宽边界 -> 安全返回 false
        assertFalse(shouldCommitPageTurn(-300f, -2000f, 0f, 1200f, 24f))
    }

    @Test
    fun dampingAndRemainingDurationBehaveAsExpected() {
        assertEquals(-180f, applyDragDamping(-180f, 1000f, hasAdjacent = true, canFlip = true, maxBoundaryPx = 96f), 0.01f)
        assertEquals(-1000f, applyDragDamping(-1500f, 1000f, hasAdjacent = true, canFlip = true, maxBoundaryPx = 96f), 0.01f)
        assertEquals(-70f, applyDragDamping(-200f, 1000f, hasAdjacent = false, canFlip = true, maxBoundaryPx = 96f), 0.01f)
        assertEquals(-40f, applyDragDamping(-200f, 1000f, hasAdjacent = false, canFlip = false, maxBoundaryPx = 96f), 0.01f)
        assertEquals(-96f, applyDragDamping(-900f, 1000f, hasAdjacent = false, canFlip = false, maxBoundaryPx = 96f), 0.01f)
        assertEquals(0f, applyDragDamping(-200f, 0f, hasAdjacent = true, canFlip = true, maxBoundaryPx = 96f), 0.01f)

        assertEquals(240, remainingTurnDurationMs(0f, -1000f, 1000f, 240))
        assertEquals(120, remainingTurnDurationMs(-500f, -1000f, 1000f, 240))
        assertEquals(80, remainingTurnDurationMs(-950f, -1000f, 1000f, 240))
        assertEquals(80, remainingTurnDurationMs(0f, -1000f, 0f, 240))
    }

    @Test
    fun rapidFlipInterruptsInFlightSettlingWithoutDroppingInput() = runTest {
        val gates = ArrayDeque<CompletableDeferred<Unit>>()
        val starts = mutableListOf<Float>()
        val targets = mutableListOf<Float>()
        val turner = PageTurnerState { start, target, _, onUpdate ->
            starts += start
            targets += target
            val gate = CompletableDeferred<Unit>()
            gates.addLast(gate)
            onUpdate((start + target) / 2f)
            gate.await()
            onUpdate(target)
        }

        val page0 = sampleSnapshot(0)
        val page1 = sampleSnapshot(1)
        var advances = 0

        turner.flip(forward = true, current = page0, widthPx = 1000f, animated = true, scope = this) {
            advances++
            true
        }
        runCurrent()
        assertEquals(1, advances)
        assertEquals(PageTurnPhase.SETTLING, turner.phase)
        assertSame(page0, turner.outgoing)
        assertEquals(-500f, turner.currentOffsetPx, 0.01f)

        // 动画尚未结束再次点击：必须立刻中断上一跳并承接第二次翻页
        turner.flip(forward = true, current = page1, widthPx = 1000f, animated = true, scope = this) {
            advances++
            true
        }
        runCurrent()
        assertEquals(2, advances)
        assertEquals(PageTurnPhase.SETTLING, turner.phase)
        assertSame(page1, turner.outgoing)
        assertEquals(listOf(0f, 0f), starts)
        assertEquals(listOf(-1000f, -1000f), targets)

        gates.last().complete(Unit)
        runCurrent()
        assertEquals(PageTurnPhase.IDLE, turner.phase)
        assertNull(turner.outgoing)
        assertEquals(0f, turner.currentOffsetPx, 0.01f)
    }

    @Test
    fun dragCommitAndCancelRestoreCorrectState() = runTest {
        val gate = CompletableDeferred<Unit>()
        var lastStart = 0f
        var lastTarget = 0f
        val turner = PageTurnerState { start, target, _, onUpdate ->
            lastStart = start
            lastTarget = target
            onUpdate(target)
            gate.await()
        }

        val page0 = sampleSnapshot(0)
        val page1 = sampleSnapshot(1)
        var advances = 0

        // 拖回取消：不触发 onAdvance，最终回弹到 0
        turner.beginDrag(1000f)
        turner.updateDrag(
            deltaPx = -120f,
            maxBoundaryPx = 96f,
            animated = true,
            canFlip = { true },
            peekAdjacent = { page1 },
        )
        assertEquals(PageTurnPhase.DRAGGING, turner.phase)
        assertSame(page1, turner.dragPreview)
        assertEquals(-120f, turner.currentOffsetPx, 0.01f)

        turner.finishDrag(
            current = page0,
            velocityPxPerSec = 0f,
            minVelocityPxPerSec = 1200f,
            minFlingDistancePx = 24f,
            animated = true,
            scope = this,
            onAdvance = { advances++; true },
        )
        runCurrent()
        assertEquals(0, advances)
        assertEquals(-120f, lastStart, 0.01f)
        assertEquals(0f, lastTarget, 0.01f)
        assertSame(page1, turner.dragPreview)
        gate.complete(Unit)
        runCurrent()
        assertEquals(PageTurnPhase.IDLE, turner.phase)
        assertNull(turner.dragPreview)

        // 达到提交阈值：立即提交 onAdvance 并从当前偏移补间至 -width
        val commitGate = CompletableDeferred<Unit>()
        val commitTurner = PageTurnerState { start, target, _, onUpdate ->
            lastStart = start
            lastTarget = target
            onUpdate(target)
            commitGate.await()
        }
        commitTurner.beginDrag(1000f)
        commitTurner.updateDrag(
            deltaPx = -320f,
            maxBoundaryPx = 96f,
            animated = true,
            canFlip = { true },
            peekAdjacent = { page1 },
        )
        commitTurner.finishDrag(
            current = page0,
            velocityPxPerSec = -200f,
            minVelocityPxPerSec = 1200f,
            minFlingDistancePx = 24f,
            animated = true,
            scope = this,
            onAdvance = { advances++; true },
        )
        runCurrent()
        assertEquals(1, advances)
        assertSame(page0, commitTurner.outgoing)
        assertEquals(-320f, lastStart, 0.01f)
        assertEquals(-1000f, lastTarget, 0.01f)
        commitGate.complete(Unit)
        runCurrent()
        assertEquals(PageTurnPhase.IDLE, commitTurner.phase)
    }
}
