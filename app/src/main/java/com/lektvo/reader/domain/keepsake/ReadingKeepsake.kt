package com.lektvo.reader.domain.keepsake

import com.lektvo.reader.domain.model.Book
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 藏书印类型（design.md D6 & specs/reading-keepsakes/spec.md）。
 * 自动印按已读毕轮次决定：首轮读毕 -> 读毕，二轮 -> 重温，三轮及以上 -> 三阅。
 * 手动印可选「珍藏」或「追更」；封面仅展示一枚，且支持隐藏。
 */
enum class BookSeal(val label: String, val manualSelectable: Boolean) {
    FINISHED("读毕", false),
    REVISITED("重温", false),
    THIRD_READ("三阅", false),
    TREASURED("珍藏", true),
    FOLLOWING("追更", true);

    companion object {
        fun forCompletedRounds(completedRounds: Int): BookSeal? = when {
            completedRounds >= 3 -> THIRD_READ
            completedRounds == 2 -> REVISITED
            completedRounds == 1 -> FINISHED
            else -> null
        }

        fun forRoundNumber(round: Int): BookSeal = when {
            round >= 3 -> THIRD_READ
            round == 2 -> REVISITED
            else -> FINISHED
        }

        fun fromNameOrNull(name: String?): BookSeal? =
            entries.firstOrNull { it.name == name }
    }
}

/** 计算封面当前应展示的印记；隐藏开关打开时恒返回 null。 */
fun resolveCoverSeal(
    completedRounds: Int,
    manualSeal: BookSeal?,
    hideCoverSeal: Boolean,
): BookSeal? {
    if (hideCoverSeal) return null
    return manualSeal ?: BookSeal.forCompletedRounds(completedRounds)
}

/** 阅历时间轴事件类型（design.md D6）。 */
enum class MilestoneEventType(val label: String) {
    FIRST_READ("初读"),
    REUNION("重逢"),
    LONG_AWAY_RESUME("久别续读"),
    FINISHED("读毕"),
    REREAD("重读");

    companion object {
        fun fromNameOrNull(name: String?): MilestoneEventType? =
            entries.firstOrNull { it.name == name }
    }
}

/** 翻至末页时的状态判定。 */
enum class LastPageDisposition {
    /** 尚未到达末页。 */
    NOT_AT_END,
    /** 当前轮次已确认读毕，不再重复弹窗或生成纪念。 */
    ALREADY_FINISHED,
    /** 连载或完结状态不明：属于追平，不自动生成完本纪念，仅提供手动确认入口。 */
    CAUGHT_UP,
    /** 可信完结（如本地 TXT 或明确完结状态）：可提示确认读毕并留存书笺。 */
    OFFER_FINISH,
}

fun evaluateLastPage(
    book: Book,
    atLastPage: Boolean,
    hasCurrentRoundKeepsake: Boolean,
    sourceMarkedCompleted: Boolean = false,
): LastPageDisposition {
    if (!atLastPage) return LastPageDisposition.NOT_AT_END
    if (hasCurrentRoundKeepsake) return LastPageDisposition.ALREADY_FINISHED
    val trustedCompleted = !book.isRemote || sourceMarkedCompleted
    return if (trustedCompleted) LastPageDisposition.OFFER_FINISH else LastPageDisposition.CAUGHT_UP
}

/** 单书单轮次的完本书笺快照与读后感。 */
data class ReadingKeepsake(
    val bookId: String,
    val round: Int,
    val bookTitle: String,
    val bookAuthor: String?,
    val startedAt: Long?,
    val finishedAt: Long,
    val companionDays: Int?,
    val readingDurationMs: Long?,
    val chaptersRead: Int?,
    val annotationCount: Int,
    val clueCount: Int,
    val seal: BookSeal,
    val reflection: String,
    val createdAt: Long,
    val updatedAt: Long,
)

fun computeCompanionDays(
    startedAt: Long?,
    finishedAt: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): Int? {
    if (startedAt == null || startedAt <= 0L || finishedAt < startedAt) return null
    val startDate = Instant.ofEpochMilli(startedAt).atZone(zone).toLocalDate()
    val endDate = Instant.ofEpochMilli(finishedAt).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(startDate, endDate).toInt() + 1
    return days.coerceAtLeast(1)
}

/** 阅历时间轴中的单条事件。 */
data class TimelineEvent(
    val id: String,
    val bookId: String,
    val bookTitle: String,
    val round: Int,
    val type: MilestoneEventType,
    val occurredAt: Long,
    val detail: String,
    val recordId: String? = null,
)

/** 按本地年月归组的阅历时间轴。 */
data class MonthlyTimelineGroup(
    val year: Int,
    val month: Int,
    val events: List<TimelineEvent>,
) {
    val label: String get() = "${year}年${month}月"
}

/** 按本地年月与事件时间倒序排列时间轴；同一时间戳按类型优先级与 id 稳定排序。 */
fun groupTimelineByMonth(
    events: List<TimelineEvent>,
    zone: ZoneId = ZoneId.systemDefault(),
): List<MonthlyTimelineGroup> {
    if (events.isEmpty()) return emptyList()
    val sorted = events.sortedWith(
        compareByDescending<TimelineEvent> { it.occurredAt }
            .thenByDescending { it.round }
            .thenBy { it.id },
    )
    return sorted
        .groupBy { YearMonth.from(Instant.ofEpochMilli(it.occurredAt).atZone(zone)) }
        .entries
        .sortedByDescending { it.key }
        .map { (ym, list) -> MonthlyTimelineGroup(ym.year, ym.monthValue, list) }
}

/** 「我的」页面阅读统计汇总。 */
data class ReadingStatsSummary(
    val completedBooks: Int = 0,
    val completedRounds: Int = 0,
    val totalReadingDurationMs: Long = 0L,
    val totalNewChars: Long = 0L,
    val totalAnnotations: Int = 0,
    val totalClues: Int = 0,
    val activeDays: Int = 0,
)

fun computeReadingStats(
    keepsakes: List<ReadingKeepsake>,
    sessionDurationsMs: List<Long>,
    sessionNewChars: List<Long>,
    sessionEndedAt: List<Long>,
    annotationCount: Int,
    clueCount: Int,
    zone: ZoneId = ZoneId.systemDefault(),
): ReadingStatsSummary {
    val activeDays = sessionEndedAt
        .filter { it > 0L }
        .mapTo(HashSet()) { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        .size
    return ReadingStatsSummary(
        completedBooks = keepsakes.mapTo(HashSet()) { it.bookId }.size,
        completedRounds = keepsakes.size,
        totalReadingDurationMs = sessionDurationsMs.sum().coerceAtLeast(0L),
        totalNewChars = sessionNewChars.sum().coerceAtLeast(0L),
        totalAnnotations = annotationCount.coerceAtLeast(0),
        totalClues = clueCount.coerceAtLeast(0),
        activeDays = activeDays,
    )
}

/** 单条有效阅读会话的轻量投影，供按月统计使用。 */
data class SessionTiming(
    val durationMs: Long,
    val endedAt: Long,
)

/** 按本地自然月归属的月度阅读汇总（左闭右开 [startOfMonth, startOfNextMonth)）。 */
data class MonthlyReadingSummary(
    val yearMonth: YearMonth,
    val readingDurationMs: Long = 0L,
    val activeDays: Int = 0,
    val completedBooks: Int = 0,
    val keepsakes: List<ReadingKeepsake> = emptyList(),
    val events: List<TimelineEvent> = emptyList(),
) {
    val label: String get() = "${yearMonth.year} 年 ${yearMonth.monthValue} 月"
}

/**
 * 按设备本地月份计算有效阅读统计、月度书笺与月度阅历：
 * - 有效会话按 endedAt 归属所在本地月份与本地自然日，同日多次会话仅计 1 天；
 * - 读毕本数按所选月内确认读毕的不同 bookId 去重，同书多轮均保留在 keepsakes 列表中。
 */
fun computeMonthlyReadingSummary(
    yearMonth: YearMonth,
    sessions: List<SessionTiming>,
    keepsakes: List<ReadingKeepsake>,
    events: List<TimelineEvent>,
    zone: ZoneId = ZoneId.systemDefault(),
): MonthlyReadingSummary {
    val startMs = yearMonth.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val endExclusiveMs = yearMonth.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

    val monthSessions = sessions.filter { it.endedAt in startMs until endExclusiveMs }
    val durationMs = monthSessions.sumOf { it.durationMs.coerceAtLeast(0L) }
    val activeDays = monthSessions
        .mapTo(HashSet()) { Instant.ofEpochMilli(it.endedAt).atZone(zone).toLocalDate() }
        .size

    val monthKeepsakes = keepsakes
        .filter { it.finishedAt in startMs until endExclusiveMs }
        .sortedWith(compareByDescending<ReadingKeepsake> { it.finishedAt }.thenByDescending { it.round })

    val monthEvents = events
        .filter { it.occurredAt in startMs until endExclusiveMs }
        .sortedWith(
            compareByDescending<TimelineEvent> { it.occurredAt }
                .thenByDescending { it.round }
                .thenBy { it.id },
        )

    return MonthlyReadingSummary(
        yearMonth = yearMonth,
        readingDurationMs = durationMs,
        activeDays = activeDays,
        completedBooks = monthKeepsakes.mapTo(HashSet()) { it.bookId }.size,
        keepsakes = monthKeepsakes,
        events = monthEvents,
    )
}
