package com.lektvo.reader.domain.nurture

import com.lektvo.reader.domain.model.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtendedNurtureTargetsTest {

    private fun chapter(ordinal: Int, title: String, chars: Int = 5000) = Chapter(
        bookId = "b1",
        ordinal = ordinal,
        title = title,
        byteStart = -1,
        byteLength = -1,
        charCount = chars,
        remoteUrl = "https://example.com/$ordinal",
    )

    @Test
    fun availabilityReflectsMissingVsReliableSourceInfo() {
        val noCharsNoVol = listOf(chapter(0, "第1章", chars = 0), chapter(1, "第2章", chars = 0))
        val noSpeed = ReadingSpeedEstimate(charsPerMinute = null, sampleCount = 1, totalDurationMs = 1000L, totalChars = 500L)

        val missing = NurtureProgressCalculator.availableTargets(noCharsNoVol, noSpeed, hasCompletionSignal = false)
        assertNull(missing[NurtureTargetKind.CHAPTERS])
        assertNull(missing[NurtureTargetKind.DATE])
        assertNotNull(missing[NurtureTargetKind.CHARS])
        assertNotNull(missing[NurtureTargetKind.DURATION])
        assertNotNull(missing[NurtureTargetKind.VOLUME_END])
        assertNotNull(missing[NurtureTargetKind.COMPLETION])

        val withInfo = listOf(chapter(0, "第一卷 初入", chars = 0), chapter(1, "第1章", chars = 5000))
        val reliableSpeed = ReadingSpeedEstimate(charsPerMinute = 500.0, sampleCount = 3, totalDurationMs = 600_000L, totalChars = 5000L)
        val available = NurtureProgressCalculator.availableTargets(withInfo, reliableSpeed, hasCompletionSignal = true)
        NurtureTargetKind.entries.forEach { kind ->
            assertNull("Expected $kind to be available", available[kind])
        }
    }

    @Test
    fun charsDurationVolumeEndAndCompletionReachAppropriately() {
        val chapters = listOf(
            chapter(0, "第一卷 初入", chars = 0),
            chapter(1, "第1章", chars = 10_000),
            chapter(2, "第2章", chars = 30_000),
            chapter(3, "第3章", chars = 30_000),
            chapter(4, "第二卷 再起", chars = 0),
            chapter(5, "第4章", chars = 20_000),
        )

        // Chars target: 80,000 chars (accumulated after 第1章 = 30k + 30k + 20k = 80k)
        val charsCalc = NurtureProgressCalculator.calculate(
            chapters = chapters,
            startChapterKey = null,
            startChapterUrl = chapters[1].remoteUrl,
            finishedChapterKeys = emptySet(),
            targetKind = NurtureTargetKind.CHARS,
            targetValue = 80_000L,
        )
        assertEquals(80_000L, charsCalc.accumulatedChars)
        assertTrue(charsCalc.reached)

        // Duration target: 80,000 chars at 500 cpm = 160 min; 180 min not reached, 120 min reached
        val durNotReached = NurtureProgressCalculator.calculate(
            chapters = chapters,
            startChapterKey = null,
            startChapterUrl = chapters[1].remoteUrl,
            finishedChapterKeys = emptySet(),
            targetKind = NurtureTargetKind.DURATION,
            targetValue = 180L,
            readingSpeedCharsPerMin = 500.0,
        )
        assertFalse(durNotReached.reached)

        val durReached = NurtureProgressCalculator.calculate(
            chapters = chapters,
            startChapterKey = null,
            startChapterUrl = chapters[1].remoteUrl,
            finishedChapterKeys = emptySet(),
            targetKind = NurtureTargetKind.DURATION,
            targetValue = 120L,
            readingSpeedCharsPerMin = 500.0,
        )
        assertTrue(durReached.reached)

        // Volume end: 第一卷 ended because 第二卷 appeared
        val volEnded = NurtureProgressCalculator.calculate(
            chapters = chapters,
            startChapterKey = null,
            startChapterUrl = chapters[1].remoteUrl,
            finishedChapterKeys = emptySet(),
            targetKind = NurtureTargetKind.VOLUME_END,
            targetValue = 1L,
            targetVolumeName = "第一卷",
        )
        assertTrue(volEnded.reached)

        // Volume end for 第二卷: not yet ended
        val volNotEnded = NurtureProgressCalculator.calculate(
            chapters = chapters,
            startChapterKey = null,
            startChapterUrl = chapters[1].remoteUrl,
            finishedChapterKeys = emptySet(),
            targetKind = NurtureTargetKind.VOLUME_END,
            targetValue = 1L,
            targetVolumeName = "第二卷",
        )
        assertFalse(volNotEnded.reached)

        // Completion target
        val notComplete = NurtureProgressCalculator.calculate(
            chapters = chapters,
            startChapterKey = null,
            startChapterUrl = chapters[1].remoteUrl,
            finishedChapterKeys = emptySet(),
            targetKind = NurtureTargetKind.COMPLETION,
            targetValue = 1L,
            bookCompleted = false,
        )
        assertFalse(notComplete.reached)

        val complete = NurtureProgressCalculator.calculate(
            chapters = chapters,
            startChapterKey = null,
            startChapterUrl = chapters[1].remoteUrl,
            finishedChapterKeys = emptySet(),
            targetKind = NurtureTargetKind.COMPLETION,
            targetValue = 1L,
            bookCompleted = true,
        )
        assertTrue(complete.reached)
    }
}
