package com.lektvo.reader.data

import androidx.room.withTransaction
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.db.ReadingKeepsakeEntity
import com.lektvo.reader.data.db.ReadingMilestoneEntity
import com.lektvo.reader.data.db.toDomain
import com.lektvo.reader.domain.keepsake.BookSeal
import com.lektvo.reader.domain.keepsake.LastPageDisposition
import com.lektvo.reader.domain.keepsake.MilestoneEventType
import com.lektvo.reader.domain.keepsake.MonthlyReadingSummary
import com.lektvo.reader.domain.keepsake.MonthlyTimelineGroup
import com.lektvo.reader.domain.keepsake.ReadingKeepsake
import com.lektvo.reader.domain.keepsake.ReadingStatsSummary
import com.lektvo.reader.domain.keepsake.SessionTiming
import com.lektvo.reader.domain.keepsake.TimelineEvent
import com.lektvo.reader.domain.keepsake.computeCompanionDays
import com.lektvo.reader.domain.keepsake.computeMonthlyReadingSummary
import com.lektvo.reader.domain.keepsake.computeReadingStats
import com.lektvo.reader.domain.keepsake.evaluateLastPage
import com.lektvo.reader.domain.keepsake.groupTimelineByMonth
import com.lektvo.reader.domain.memory.FIRST_READING_ROUND
import com.lektvo.reader.domain.memory.daysSinceReading
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID

class ReadingKeepsakeRepository(
    private val db: LektvoDatabase,
    private val books: BookRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val keepsakeDao = db.readingKeepsakeDao()
    private val bookDao = db.bookDao()
    private val sessionDao = db.readingSessionDao()
    private val memoryDao = db.readingMemoryDao()

    fun observeCompletedRoundCounts(): Flow<Map<String, Int>> =
        keepsakeDao.observeCompletedRoundCounts().map { rows ->
            rows.associate { it.bookId to it.completedRounds }
        }

    fun observeKeepsakes(bookId: String): Flow<List<ReadingKeepsake>> =
        keepsakeDao.observeKeepsakesByBook(bookId).map { list -> list.map { it.toDomain() } }

    fun observeAllKeepsakes(): Flow<List<ReadingKeepsake>> =
        keepsakeDao.observeAllKeepsakes().map { list -> list.map { it.toDomain() } }

    suspend fun findKeepsake(bookId: String, round: Int): ReadingKeepsake? =
        keepsakeDao.findKeepsake(bookId, round)?.toDomain()

    suspend fun listKeepsakes(bookId: String): List<ReadingKeepsake> =
        keepsakeDao.listKeepsakesByBook(bookId).map { it.toDomain() }

    fun observeTimeline(zone: ZoneId = ZoneId.systemDefault()): Flow<List<MonthlyTimelineGroup>> =
        combine(keepsakeDao.observeMilestones(), bookDao.observeAll()) { milestones, allBooks ->
            val titles = allBooks.associate { it.id to it.title }
            val events = milestones.mapNotNull { row ->
                val type = MilestoneEventType.fromNameOrNull(row.type) ?: return@mapNotNull null
                val title = titles[row.bookId] ?: return@mapNotNull null
                TimelineEvent(
                    id = row.id,
                    bookId = row.bookId,
                    bookTitle = title,
                    round = row.round,
                    type = type,
                    occurredAt = row.occurredAt,
                    detail = row.detail,
                    recordId = row.recordId,
                )
            }
            groupTimelineByMonth(events, zone)
        }

    fun observeStats(zone: ZoneId = ZoneId.systemDefault()): Flow<ReadingStatsSummary> =
        combine(
            keepsakeDao.observeCompletedRoundCounts(),
            sessionDao.observeSessionAggregate(),
            sessionDao.observeActiveSessionTimestamps(),
            memoryDao.observeKindCounts(),
        ) { roundCounts, sessionAgg, endedAtList, kindCounts ->
            val activeDays = endedAtList
                .mapTo(HashSet()) { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
                .size
            ReadingStatsSummary(
                completedBooks = roundCounts.count { it.completedRounds > 0 },
                completedRounds = roundCounts.sumOf { it.completedRounds },
                totalReadingDurationMs = sessionAgg.totalDurationMs.coerceAtLeast(0L),
                totalNewChars = sessionAgg.totalNewChars.coerceAtLeast(0L),
                totalAnnotations = kindCounts.annotations.coerceAtLeast(0),
                totalClues = kindCounts.clues.coerceAtLeast(0),
                activeDays = activeDays,
            )
        }

    /** 按设备本地自然月观察有效阅读时长、活跃天数、读毕本数、月度书笺与阅历事件。 */
    fun observeMonthlySummary(
        yearMonth: YearMonth,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Flow<MonthlyReadingSummary> = combine(
        sessionDao.observeAllSessions(),
        observeAllKeepsakes(),
        keepsakeDao.observeMilestones(),
        bookDao.observeAll(),
    ) { sessions, allKeepsakes, milestones, allBooks ->
        val titles = allBooks.associate { it.id to it.title }
        val events = milestones.mapNotNull { row ->
            val type = MilestoneEventType.fromNameOrNull(row.type) ?: return@mapNotNull null
            val title = titles[row.bookId] ?: return@mapNotNull null
            TimelineEvent(
                id = row.id,
                bookId = row.bookId,
                bookTitle = title,
                round = row.round,
                type = type,
                occurredAt = row.occurredAt,
                detail = row.detail,
                recordId = row.recordId,
            )
        }
        computeMonthlyReadingSummary(
            yearMonth = yearMonth,
            sessions = sessions.map { SessionTiming(durationMs = it.durationMs, endedAt = it.endedAt) },
            keepsakes = allKeepsakes,
            events = events,
            zone = zone,
        )
    }

    /** 返回存在任何有效阅读、书笺或阅历事件的本地年月（倒序，始终包含当月）。 */
    fun observeAvailableMonths(zone: ZoneId = ZoneId.systemDefault()): Flow<List<YearMonth>> = combine(
        sessionDao.observeActiveSessionTimestamps(),
        keepsakeDao.observeAllKeepsakes(),
        keepsakeDao.observeMilestones(),
    ) { sessionEndedAt, keepsakes, milestones ->
        val months = LinkedHashSet<YearMonth>()
        months += YearMonth.from(Instant.ofEpochMilli(clock()).atZone(zone))
        sessionEndedAt.filter { it > 0L }.forEach {
            months += YearMonth.from(Instant.ofEpochMilli(it).atZone(zone))
        }
        keepsakes.filter { it.finishedAt > 0L }.forEach {
            months += YearMonth.from(Instant.ofEpochMilli(it.finishedAt).atZone(zone))
        }
        milestones.filter { it.occurredAt > 0L }.forEach {
            months += YearMonth.from(Instant.ofEpochMilli(it.occurredAt).atZone(zone))
        }
        months.sortedDescending()
    }

    suspend fun evaluateBookLastPage(
        bookId: String,
        atLastPage: Boolean,
        sourceMarkedCompleted: Boolean = false,
    ): LastPageDisposition {
        val book = bookDao.findById(bookId)?.toDomain() ?: return LastPageDisposition.NOT_AT_END
        val hasKeepsake = keepsakeDao.findKeepsake(bookId, book.currentRound) != null
        return evaluateLastPage(book, atLastPage, hasKeepsake, sourceMarkedCompleted)
    }

    /**
     * 确认当前轮次读毕并生成唯一书笺快照。
     * 同一 (bookId, round) 重复调用时直接返回已有书笺，不覆盖、不重复创建。
     */
    suspend fun confirmFinished(
        bookId: String,
        reflection: String = "",
        finishedAt: Long = clock(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): ReadingKeepsake? = db.withTransaction {
        val book = bookDao.findById(bookId)?.toDomain() ?: return@withTransaction null
        val round = book.currentRound.coerceAtLeast(FIRST_READING_ROUND)
        keepsakeDao.findKeepsake(bookId, round)?.let { return@withTransaction it.toDomain() }

        val sessions = sessionDao.sessions(bookId, round)
        val ranges = memoryDao.ranges(bookId, round)
        val records = memoryDao.records(bookId, round)
        val roundMilestones = keepsakeDao.milestonesByBook(bookId).filter { it.round == round }

        val earliestSessionStart = sessions
            .map { (it.endedAt - it.durationMs).coerceAtLeast(0L) }
            .filter { it > 0L }
            .minOrNull()
        val earliestMilestone = roundMilestones
            .filter { it.type == MilestoneEventType.FIRST_READ.name || it.type == MilestoneEventType.REREAD.name }
            .minOfOrNull { it.occurredAt }
        val startedAt = listOfNotNull(earliestSessionStart, earliestMilestone).minOrNull()
        val companionDays = computeCompanionDays(startedAt, finishedAt, zone)
        val durationMs = sessions.sumOf { it.durationMs }.takeIf { it > 0L }
        val chaptersRead = ranges.mapTo(HashSet()) { it.chapterKey }.size.takeIf { it > 0 }
        val annotationCount = records.count { it.kind == "note" }
        val clueCount = records.count { it.kind == "clue" }
        val seal = BookSeal.forRoundNumber(round)

        val entity = ReadingKeepsakeEntity(
            bookId = bookId,
            round = round,
            bookTitle = book.title,
            bookAuthor = book.author,
            startedAt = startedAt,
            finishedAt = finishedAt,
            companionDays = companionDays,
            readingDurationMs = durationMs,
            chaptersRead = chaptersRead,
            annotationCount = annotationCount,
            clueCount = clueCount,
            seal = seal.name,
            reflection = reflection.trim(),
            createdAt = finishedAt,
            updatedAt = finishedAt,
        )
        keepsakeDao.insertKeepsake(entity)
        keepsakeDao.insertMilestone(
            ReadingMilestoneEntity(
                id = "finish:$bookId:$round",
                bookId = bookId,
                round = round,
                type = MilestoneEventType.FINISHED.name,
                occurredAt = finishedAt,
                detail = if (round == FIRST_READING_ROUND) "首次读毕" else "第 $round 轮读毕",
                recordId = "$bookId:$round",
            ),
        )
        keepsakeDao.findKeepsake(bookId, round)?.toDomain()
    }

    suspend fun updateReflection(
        bookId: String,
        round: Int,
        reflection: String,
        updatedAt: Long = clock(),
    ): Boolean = keepsakeDao.updateReflection(bookId, round, reflection.trim(), updatedAt) == 1

    /**
     * 明确开启新一轮重读：递增 currentRound、重置正式进度至第一章开头并记录重读事件。
     * 上一轮的书笺、感想、已读区间与拾遗全部原样保留。
     */
    suspend fun startReread(
        bookId: String,
        startedAt: Long = clock(),
    ): Int? = db.withTransaction {
        val book = bookDao.findById(bookId) ?: return@withTransaction null
        val nextRound = book.currentRound.coerceAtLeast(FIRST_READING_ROUND) + 1
        bookDao.updateCurrentRound(bookId, nextRound)
        val firstChapter = db.chapterDao().find(bookId, 0)
        books.saveProgress(bookId, 0, 0, firstChapter?.remoteUrl)
        keepsakeDao.insertMilestone(
            ReadingMilestoneEntity(
                id = "reread:$bookId:$nextRound",
                bookId = bookId,
                round = nextRound,
                type = MilestoneEventType.REREAD.name,
                occurredAt = startedAt,
                detail = "开始第 $nextRound 轮重读",
                recordId = "$bookId:$nextRound",
            ),
        )
        nextRound
    }

    suspend fun setManualSeal(bookId: String, seal: BookSeal?) {
        val stored = seal?.takeIf { it.manualSelectable }?.name
        bookDao.updateManualSeal(bookId, stored)
    }

    suspend fun setHideCoverSeal(bookId: String, hide: Boolean) {
        bookDao.updateHideCoverSeal(bookId, hide)
    }

    /** 会话写入后的自动阅历事件：初读 & 久别续读（>= 7 天）。 */
    suspend fun onSessionRecorded(
        bookId: String,
        round: Int,
        chapterTitle: String,
        occurredAt: Long,
        previousEndedAt: Long?,
    ) {
        if (round == FIRST_READING_ROUND &&
            keepsakeDao.countMilestones(bookId, FIRST_READING_ROUND, MilestoneEventType.FIRST_READ.name) == 0
        ) {
            keepsakeDao.insertMilestone(
                ReadingMilestoneEntity(
                    id = "first:$bookId:$FIRST_READING_ROUND",
                    bookId = bookId,
                    round = FIRST_READING_ROUND,
                    type = MilestoneEventType.FIRST_READ.name,
                    occurredAt = occurredAt,
                    detail = chapterTitle.ifBlank { "初见此书" },
                ),
            )
        }
        if (previousEndedAt != null && occurredAt > previousEndedAt) {
            val daysAway = daysSinceReading(previousEndedAt, occurredAt)
            if (daysAway >= 7L) {
                val dayBucket = occurredAt / 86_400_000L
                keepsakeDao.insertMilestone(
                    ReadingMilestoneEntity(
                        id = "resume:$bookId:$round:$dayBucket",
                        bookId = bookId,
                        round = round,
                        type = MilestoneEventType.LONG_AWAY_RESUME.name,
                        occurredAt = occurredAt,
                        detail = "相隔 $daysAway 天后重拾 · ${chapterTitle.ifBlank { "继续阅读" }}",
                    ),
                )
            }
        }
    }

    /** 重逢触发时的自动阅历事件。 */
    suspend fun onReunion(
        bookId: String,
        round: Int,
        memoryId: String,
        keyword: String,
        chapterTitle: String,
        occurredAt: Long,
    ) {
        val label = keyword.lineSequence().map(String::trim).firstOrNull(String::isNotEmpty).orEmpty()
        val detail = listOfNotNull(
            label.takeIf { it.isNotEmpty() }?.let { "「$it」" },
            chapterTitle.takeIf { it.isNotBlank() },
        ).joinToString(" · ").ifEmpty { "重逢旧事" }
        keepsakeDao.insertMilestone(
            ReadingMilestoneEntity(
                id = "reunion:$memoryId:${UUID.randomUUID()}",
                bookId = bookId,
                round = round,
                type = MilestoneEventType.REUNION.name,
                occurredAt = occurredAt,
                detail = detail,
                recordId = memoryId,
            ),
        )
    }

    private fun ReadingKeepsakeEntity.toDomain(): ReadingKeepsake = ReadingKeepsake(
        bookId = bookId,
        round = round,
        bookTitle = bookTitle,
        bookAuthor = bookAuthor,
        startedAt = startedAt,
        finishedAt = finishedAt,
        companionDays = companionDays,
        readingDurationMs = readingDurationMs,
        chaptersRead = chaptersRead,
        annotationCount = annotationCount,
        clueCount = clueCount,
        seal = BookSeal.fromNameOrNull(seal) ?: BookSeal.forRoundNumber(round),
        reflection = reflection,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
