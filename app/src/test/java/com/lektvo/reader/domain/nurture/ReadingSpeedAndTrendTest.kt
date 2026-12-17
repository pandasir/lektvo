package com.lektvo.reader.domain.nurture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingSpeedAndTrendTest {

    @Test
    fun readableDurationMatches150kCharsAt638Cpm() {
        val duration = ReadingSpeedEstimator.estimateReadableDuration(
            accumulatedChars = 150_000L,
            charsPerMinute = 638.0,
            hasEstimatedChapters = false,
        )
        assertNotNull(duration)
        assertEquals(235, duration!!.totalMinutes)
        assertEquals("约 3 小时 55 分", duration.formatLabel())
        assertFalse(duration.isEstimatedChars)

        val estimated = ReadingSpeedEstimator.estimateReadableDuration(
            accumulatedChars = 150_000L,
            charsPerMinute = 638.0,
            hasEstimatedChapters = true,
        )!!
        assertTrue(estimated.isEstimatedChars)
    }

    @Test
    fun insufficientSamplesCollapseSpeedAndDuration() {
        // Only 2 sessions (need >= 3)
        val tooFewSessions = ReadingSpeedEstimator.estimate(
            listOf(
                SessionSample(durationMs = 600_000L, newChars = 6000L, endedAt = 1000L),
                SessionSample(durationMs = 600_000L, newChars = 6000L, endedAt = 2000L),
            ),
        )
        assertFalse(tooFewSessions.isReliable)
        assertNull(tooFewSessions.charsPerMinute)

        // 3 sessions, but total duration < 10 minutes
        val tooShortDuration = ReadingSpeedEstimator.estimate(
            listOf(
                SessionSample(durationMs = 120_000L, newChars = 1200L, endedAt = 1000L),
                SessionSample(durationMs = 120_000L, newChars = 1200L, endedAt = 2000L),
                SessionSample(durationMs = 120_000L, newChars = 1200L, endedAt = 3000L),
            ),
        )
        assertFalse(tooShortDuration.isReliable)
        assertNull(ReadingSpeedEstimator.estimateReadableDuration(150_000L, tooShortDuration.charsPerMinute, false))

        // 3 sessions totaling 10 minutes at 638 chars/min
        val valid = ReadingSpeedEstimator.estimate(
            listOf(
                SessionSample(durationMs = 200_000L, newChars = 2127L, endedAt = 1000L),
                SessionSample(durationMs = 200_000L, newChars = 2127L, endedAt = 2000L),
                SessionSample(durationMs = 200_000L, newChars = 2126L, endedAt = 3000L),
            ),
        )
        assertTrue(valid.isReliable)
        assertEquals(638.0, valid.charsPerMinute!!, 0.5)
    }

    @Test
    fun updateTrendComputesDaysDailyAverageAndEta() {
        val dayMs = 86_400_000L
        val now = 1_700_000_000_000L
        val records = listOf(
            BookUpdateRecord("1", "b1", now - 6 * dayMs, 3, 0, 103, emptyList()),
            BookUpdateRecord("2", "b1", now - 3 * dayMs, 4, 0, 107, emptyList()),
            BookUpdateRecord("3", "b1", now, 7, 0, 114, emptyList()),
        )
        val trend = UpdateTrendEstimator.estimate(records, remainingChapters = 27, nowMillis = now)
        assertEquals(3, trend.updateDaysIn30d)
        assertEquals(14, trend.totalAddedIn30d)
        assertTrue(trend.hasReliableTrend)
        // 14 chapters over 7 days = 2.0/day -> ceil(27 / 2.0) = 14 days
        assertEquals(2.0, trend.dailyAverage!!, 0.01)
        assertEquals(14, trend.estimatedDaysRemaining)

        // Single check is not sustained observation -> no daily average / no ETA
        val single = UpdateTrendEstimator.estimate(listOf(records.last()), remainingChapters = 27, nowMillis = now)
        assertFalse(single.hasReliableTrend)
        assertNull(single.dailyAverage)
        assertNull(single.estimatedDaysRemaining)
    }
}
