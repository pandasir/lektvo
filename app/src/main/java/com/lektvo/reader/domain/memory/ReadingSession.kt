package com.lektvo.reader.domain.memory

import com.lektvo.reader.domain.model.Chapter
import java.util.UUID

const val READING_STABLE_MS = 800L
const val READING_IDLE_MS = 90_000L

data class ReadingViewport(val chapter: Chapter, val fingerprint: String, val range: TextRange)

data class ReadingCheckpoint(
    val sessionId: String,
    val round: Int,
    val step: Int,
    val viewport: ReadingViewport,
    val durationMs: Long,
    val endedAt: Long,
)

/** Measures stable foreground viewports using a monotonic clock. */
class ReadingSessionTracker(
    private val elapsed: () -> Long,
    private val wallTime: () -> Long,
    private val save: (ReadingCheckpoint) -> Unit,
    private var round: Int = FIRST_READING_ROUND,
) {
    private data class Exposure(val viewport: ReadingViewport, val start: Long, val startedAt: Long, val step: Int)

    private var id: String? = null
    private var step = 0
    private var exposure: Exposure? = null
    private var lastEnd: Long? = null
    private var savedStep = 0
    private var savedDuration = 0L

    fun show(viewport: ReadingViewport) {
        val current = exposure
        if (current?.viewport == viewport && elapsed() - current.start < READING_IDLE_MS) return
        if (current != null && elapsed() - current.start >= READING_IDLE_MS) close()
        hide()
        val now = elapsed()
        if (lastEnd?.let { now - it >= READING_IDLE_MS } == true) close()
        if (id == null) id = UUID.randomUUID().toString()
        exposure = Exposure(viewport, now, wallTime(), ++step)
    }

    fun remainingStableMs(): Long? {
        val reading = exposure ?: return null
        return (READING_STABLE_MS - (elapsed() - reading.start)).coerceAtLeast(0L)
    }

    fun checkpoint() {
        val reading = exposure ?: return
        val duration = (elapsed() - reading.start).coerceAtMost(READING_IDLE_MS)
        if (duration < READING_STABLE_MS) return
        if (reading.step == savedStep && duration <= savedDuration) return
        lastEnd = reading.start + duration
        savedStep = reading.step
        savedDuration = duration
        save(ReadingCheckpoint(checkNotNull(id), round, reading.step, reading.viewport, duration, reading.startedAt + duration))
    }

    fun hide() {
        checkpoint()
        exposure = null
    }

    fun setRound(value: Int) {
        val next = value.coerceAtLeast(FIRST_READING_ROUND)
        if (next == round) return
        close()
        round = next
    }

    fun close() {
        hide()
        id = null
        step = 0
        lastEnd = null
        savedStep = 0
        savedDuration = 0
    }
}

fun daysSinceReading(endedAt: Long, now: Long): Long =
    ((now - endedAt) / 86_400_000L).coerceAtLeast(0)
