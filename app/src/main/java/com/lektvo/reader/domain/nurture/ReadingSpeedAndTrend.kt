package com.lektvo.reader.domain.nurture

import java.time.Instant
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.roundToInt

data class SessionSample(
    val durationMs: Long,
    val newChars: Long,
    val endedAt: Long,
)

data class ReadingSpeedEstimate(
    val charsPerMinute: Double?,
    val sampleCount: Int,
    val totalDurationMs: Long,
    val totalChars: Long,
) {
    val isReliable: Boolean get() = charsPerMinute != null && charsPerMinute > 0.0
}

data class ReadableDurationEstimate(
    val totalMinutes: Int,
    val isEstimatedChars: Boolean,
) {
    fun formatLabel(): String {
        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        return when {
            hours > 0 && mins > 0 -> "约 $hours 小时 $mins 分"
            hours > 0 -> "约 $hours 小时"
            else -> "约 $mins 分钟"
        }
    }
}

data class UpdateTrendEstimate(
    val updateDaysIn30d: Int,
    val totalAddedIn30d: Int,
    val dailyAverage: Double?,
    val lastAddedAt: Long?,
    val lastAddedCount: Int?,
    val lastCheckedAt: Long?,
    val estimatedDaysRemaining: Int?,
) {
    val hasReliableTrend: Boolean get() = dailyAverage != null && dailyAverage > 0.0
}

object ReadingSpeedEstimator {
    const val MIN_SESSIONS = 3
    const val MIN_DURATION_MS = 10 * 60_000L
    const val MAX_RECENT_SESSIONS = 20

    fun estimate(samples: List<SessionSample>): ReadingSpeedEstimate {
        val valid = samples
            .filter { it.durationMs > 0L && it.newChars > 0L }
            .sortedByDescending { it.endedAt }
            .take(MAX_RECENT_SESSIONS)
        val totalDuration = valid.sumOf { it.durationMs }
        val totalChars = valid.sumOf { it.newChars }
        val cpm = if (valid.size >= MIN_SESSIONS && totalDuration >= MIN_DURATION_MS) {
            totalChars.toDouble() / (totalDuration.toDouble() / 60_000.0)
        } else {
            null
        }
        return ReadingSpeedEstimate(
            charsPerMinute = cpm,
            sampleCount = valid.size,
            totalDurationMs = totalDuration,
            totalChars = totalChars,
        )
    }

    fun estimateReadableDuration(
        accumulatedChars: Long,
        charsPerMinute: Double?,
        hasEstimatedChapters: Boolean,
    ): ReadableDurationEstimate? {
        if (accumulatedChars <= 0L || charsPerMinute == null || charsPerMinute <= 0.0) return null
        val minutes = (accumulatedChars.toDouble() / charsPerMinute).roundToInt().coerceAtLeast(1)
        return ReadableDurationEstimate(
            totalMinutes = minutes,
            isEstimatedChars = hasEstimatedChapters,
        )
    }
}

object UpdateTrendEstimator {
    const val WINDOW_DAYS = 30L
    private const val DAY_MS = 86_400_000L

    fun estimate(
        records: List<BookUpdateRecord>,
        remainingChapters: Int,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): UpdateTrendEstimate {
        val since = nowMillis - WINDOW_DAYS * DAY_MS
        val inWindow = records.filter { it.checkedAt in since..nowMillis }.sortedByDescending { it.checkedAt }
        if (inWindow.isEmpty()) {
            return UpdateTrendEstimate(
                updateDaysIn30d = 0,
                totalAddedIn30d = 0,
                dailyAverage = null,
                lastAddedAt = null,
                lastAddedCount = null,
                lastCheckedAt = records.maxOfOrNull { it.checkedAt },
                estimatedDaysRemaining = null,
            )
        }

        val updateDays = inWindow
            .filter { it.addedChapters > 0 }
            .map { Instant.ofEpochMilli(it.checkedAt).atZone(zoneId).toLocalDate() }
            .toSet()
            .size
        val totalAdded = inWindow.sumOf { it.addedChapters }
        val latestAdd = inWindow.firstOrNull { it.addedChapters > 0 }

        val oldestInWindow = inWindow.minOf { it.checkedAt }
        val spanDays = ((nowMillis - oldestInWindow) / DAY_MS).toInt() + 1
        val dailyAvg = if (inWindow.size >= 2 && spanDays >= 3 && totalAdded > 0) {
            totalAdded.toDouble() / spanDays.toDouble()
        } else {
            null
        }
        val etaDays = if (remainingChapters > 0 && dailyAvg != null && dailyAvg > 0.0) {
            ceil(remainingChapters.toDouble() / dailyAvg).toInt()
        } else {
            null
        }

        return UpdateTrendEstimate(
            updateDaysIn30d = updateDays,
            totalAddedIn30d = totalAdded,
            dailyAverage = dailyAvg,
            lastAddedAt = latestAdd?.checkedAt,
            lastAddedCount = latestAdd?.addedChapters,
            lastCheckedAt = inWindow.first().checkedAt,
            estimatedDaysRemaining = etaDays,
        )
    }
}
