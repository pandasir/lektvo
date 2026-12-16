package com.lektvo.reader.domain.memory

import com.lektvo.reader.domain.model.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingSessionTest {
    private val chapter = Chapter("book", 0, "第一章", 0, 100, 100)
    private var elapsed = 0L
    private var wall = 1_000_000L

    @Test fun stableViewportIsSettledOnceAndDuplicateCheckpointDoesNotGrow() {
        val saved = mutableListOf<ReadingCheckpoint>()
        val tracker = ReadingSessionTracker({ elapsed }, { wall }, saved::add)
        val viewport = ReadingViewport(chapter, "hash", TextRange(0, 20))
        tracker.show(viewport)
        elapsed += READING_STABLE_MS - 1
        tracker.checkpoint()
        assertTrue(saved.isEmpty())
        elapsed += 1
        tracker.checkpoint()
        tracker.checkpoint()
        assertEquals(1, saved.size)
        assertEquals(READING_STABLE_MS, saved.single().durationMs)
    }

    @Test fun idleClosesSessionAndStartsAnotherRound() {
        val saved = mutableListOf<ReadingCheckpoint>()
        val tracker = ReadingSessionTracker({ elapsed }, { wall }, saved::add)
        val viewport = ReadingViewport(chapter, "hash", TextRange(0, 20))
        tracker.show(viewport)
        elapsed += READING_STABLE_MS
        tracker.checkpoint()
        elapsed += READING_IDLE_MS + 1
        tracker.show(viewport)
        elapsed += READING_STABLE_MS
        tracker.checkpoint()
        assertEquals(3, saved.size)
        assertTrue(saved[0].sessionId == saved[1].sessionId)
        assertTrue(saved[1].sessionId != saved[2].sessionId)
    }

    @Test fun daysAwayUsesSessionEndAndKeepsBoundariesStable() {
        val end = 10_000_000L
        assertEquals(0, daysSinceReading(end, end + 86_399_999L))
        assertEquals(1, daysSinceReading(end, end + 86_400_000L))
        assertEquals(7, daysSinceReading(end, end + 7 * 86_400_000L))
        assertEquals(30, daysSinceReading(end, end + 30 * 86_400_000L))
        assertEquals(180, daysSinceReading(end, end + 180 * 86_400_000L))
    }
}
