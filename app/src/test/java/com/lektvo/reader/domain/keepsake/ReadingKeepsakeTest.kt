package com.lektvo.reader.domain.keepsake

import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.ui.keepsake.TimelineDestination
import com.lektvo.reader.ui.keepsake.destinationFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ReadingKeepsakeTest {

    private fun epoch(year: Int, month: Int, day: Int, hour: Int = 10): Long =
        LocalDate.of(year, month, day).atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test
    fun timelineGroupsByLocalMonthAndOrdersEventsDescending() {
        val events = listOf(
            TimelineEvent("e1", "b1", "青山旧事", 1, MilestoneEventType.FIRST_READ, epoch(2025, 1, 5), "第一章"),
            TimelineEvent("e2", "b1", "青山旧事", 1, MilestoneEventType.REUNION, epoch(2025, 1, 20), "「玉佩」"),
            TimelineEvent("e3", "b1", "青山旧事", 1, MilestoneEventType.LONG_AWAY_RESUME, epoch(2025, 3, 2), "相隔 41 天"),
            TimelineEvent("e4", "b1", "青山旧事", 1, MilestoneEventType.FINISHED, epoch(2025, 3, 18), "首次读毕"),
            TimelineEvent("e5", "b1", "青山旧事", 2, MilestoneEventType.REREAD, epoch(2025, 4, 1), "开始第 2 轮重读"),
        )

        val groups = groupTimelineByMonth(events, ZoneOffset.UTC)
        assertEquals(listOf("2025年4月", "2025年3月", "2025年1月"), groups.map { it.label })
        assertEquals(listOf(MilestoneEventType.REREAD), groups[0].events.map { it.type })
        assertEquals(listOf(MilestoneEventType.FINISHED, MilestoneEventType.LONG_AWAY_RESUME), groups[1].events.map { it.type })
        assertEquals(listOf(MilestoneEventType.REUNION, MilestoneEventType.FIRST_READ), groups[2].events.map { it.type })
    }

    @Test
    fun timelineEventDestinationsMatchExpectedEntries() {
        assertEquals(
            TimelineDestination.Keepsake("b1", 2),
            destinationFor(TimelineEvent("1", "b1", "书", 2, MilestoneEventType.FINISHED, 1L, "")),
        )
        assertEquals(
            TimelineDestination.BookDetails("b1"),
            destinationFor(TimelineEvent("2", "b1", "书", 1, MilestoneEventType.REUNION, 1L, "")),
        )
        assertEquals(
            TimelineDestination.Reader("b1"),
            destinationFor(TimelineEvent("3", "b1", "书", 1, MilestoneEventType.FIRST_READ, 1L, "")),
        )
        assertEquals(
            TimelineDestination.Reader("b1"),
            destinationFor(TimelineEvent("4", "b1", "书", 1, MilestoneEventType.LONG_AWAY_RESUME, 1L, "")),
        )
        assertEquals(
            TimelineDestination.Reader("b1"),
            destinationFor(TimelineEvent("5", "b1", "书", 2, MilestoneEventType.REREAD, 1L, "")),
        )
    }

    @Test
    fun readingStatsAggregateDistinctBooksRoundsDurationAndActiveDays() {
        val k1 = ReadingKeepsake("b1", 1, "书一", null, null, epoch(2025, 1, 10), null, 3_600_000L, 10, 2, 1, BookSeal.FINISHED, "", 1L, 1L)
        val k2 = ReadingKeepsake("b1", 2, "书一", null, null, epoch(2025, 2, 10), null, 1_800_000L, 10, 1, 0, BookSeal.REVISITED, "", 2L, 2L)
        val k3 = ReadingKeepsake("b2", 1, "书二", null, null, epoch(2025, 2, 15), null, 900_000L, 5, 0, 2, BookSeal.FINISHED, "", 3L, 3L)

        val stats = computeReadingStats(
            keepsakes = listOf(k1, k2, k3),
            sessionDurationsMs = listOf(3_600_000L, 1_800_000L, 900_000L),
            sessionNewChars = listOf(50_000L, 30_000L, 15_000L),
            sessionEndedAt = listOf(epoch(2025, 1, 10, 9), epoch(2025, 1, 10, 21), epoch(2025, 2, 10, 14)),
            annotationCount = 3,
            clueCount = 3,
            zone = ZoneOffset.UTC,
        )

        assertEquals(2, stats.completedBooks)
        assertEquals(3, stats.completedRounds)
        assertEquals(6_300_000L, stats.totalReadingDurationMs)
        assertEquals(95_000L, stats.totalNewChars)
        assertEquals(2, stats.activeDays)
        assertEquals(3, stats.totalAnnotations)
        assertEquals(3, stats.totalClues)
    }

    @Test
    fun coverSealFollowsRoundHierarchyManualOverrideAndHideToggle() {
        assertNull(resolveCoverSeal(completedRounds = 0, manualSeal = null, hideCoverSeal = false))
        assertEquals(BookSeal.FINISHED, resolveCoverSeal(1, null, false))
        assertEquals(BookSeal.REVISITED, resolveCoverSeal(2, null, false))
        assertEquals(BookSeal.THIRD_READ, resolveCoverSeal(3, null, false))
        assertEquals(BookSeal.THIRD_READ, resolveCoverSeal(5, null, false))
        assertEquals(BookSeal.TREASURED, resolveCoverSeal(1, BookSeal.TREASURED, false))
        assertEquals(BookSeal.FOLLOWING, resolveCoverSeal(0, BookSeal.FOLLOWING, false))
        // 隐藏封面印记后无论手动还是自动印都返回 null
        assertNull(resolveCoverSeal(2, BookSeal.TREASURED, hideCoverSeal = true))
        assertNull(resolveCoverSeal(1, null, hideCoverSeal = true))
    }

    @Test
    fun lastPageEvaluationDistinguishesSerialAndLocalBooks() {
        val localBook = Book("l1", "本地书", null, "a.txt", TextEncoding.UTF8, 1000, 10, 1L, 2L)
        val remoteBook = Book("r1", "连载书", null, "", TextEncoding.UTF8, 1000, 10, 1L, 2L, sourceId = "s", sourceBookUrl = "u")

        assertEquals(LastPageDisposition.OFFER_FINISH, evaluateLastPage(localBook, atLastPage = true, hasCurrentRoundKeepsake = false))
        assertEquals(LastPageDisposition.ALREADY_FINISHED, evaluateLastPage(localBook, atLastPage = true, hasCurrentRoundKeepsake = true))
        assertEquals(LastPageDisposition.CAUGHT_UP, evaluateLastPage(remoteBook, atLastPage = true, hasCurrentRoundKeepsake = false))
        assertEquals(
            LastPageDisposition.OFFER_FINISH,
            evaluateLastPage(remoteBook, atLastPage = true, hasCurrentRoundKeepsake = false, sourceMarkedCompleted = true),
        )
    }

    @Test
    fun companionDaysCountsInclusiveCalendarDays() {
        assertEquals(1, computeCompanionDays(epoch(2025, 5, 1, 8), epoch(2025, 5, 1, 22), ZoneOffset.UTC))
        assertEquals(3, computeCompanionDays(epoch(2025, 5, 1, 22), epoch(2025, 5, 3, 8), ZoneOffset.UTC))
        assertNull(computeCompanionDays(null, epoch(2025, 5, 3), ZoneOffset.UTC))
    }

    @Test
    fun keepsakeCardModelCollapsesMissingFieldsAndRespectsHideReflection() {
        val oldBookKeepsake = ReadingKeepsake(
            bookId = "old",
            round = 1,
            bookTitle = "旧藏书",
            bookAuthor = null,
            startedAt = null,
            finishedAt = epoch(2025, 6, 1),
            companionDays = null,
            readingDurationMs = null,
            chaptersRead = null,
            annotationCount = 0,
            clueCount = 0,
            seal = BookSeal.FINISHED,
            reflection = "久违重逢",
            createdAt = epoch(2025, 6, 1),
            updatedAt = epoch(2025, 6, 1),
        )
        val collapsed = buildKeepsakeCardModel(oldBookKeepsake, hideReflection = false, zone = ZoneOffset.UTC)
        assertEquals(listOf("读毕"), collapsed.fields.map { it.label })
        assertEquals("2025.06.01", collapsed.fields.single().value)
        assertEquals("久违重逢", collapsed.reflection)

        val hidden = buildKeepsakeCardModel(oldBookKeepsake, hideReflection = true, zone = ZoneOffset.UTC)
        assertNull(hidden.reflection)

        val fullKeepsake = oldBookKeepsake.copy(
            round = 2,
            bookAuthor = "故人",
            startedAt = epoch(2025, 5, 1),
            companionDays = 32,
            readingDurationMs = 7_500_000L, // 2h5m
            chaptersRead = 120,
            annotationCount = 4,
            clueCount = 3,
            seal = BookSeal.REVISITED,
        )
        val full = buildKeepsakeCardModel(fullKeepsake, hideReflection = false, zone = ZoneOffset.UTC)
        assertEquals("第 2 轮", full.roundLabel)
        assertEquals("重温", full.sealLabel)
        assertEquals(
            listOf("初见", "读毕", "相伴", "有效时长", "已读章节", "眉批", "留意"),
            full.fields.map { it.label },
        )
        assertEquals("2小时5分", full.fields.first { it.label == "有效时长" }.value)
    }
}
