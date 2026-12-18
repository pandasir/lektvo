package com.lektvo.reader.data

import androidx.room.withTransaction
import com.lektvo.reader.data.db.BookNurturePlanEntity
import com.lektvo.reader.data.db.BookUpdateHistoryEntity
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.db.toDomain
import com.lektvo.reader.data.db.toEntity
import com.lektvo.reader.domain.memory.FIRST_READING_ROUND
import com.lektvo.reader.domain.memory.memoryKey
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.nurture.BookNurturePlan
import com.lektvo.reader.domain.nurture.BookUpdateRecord
import com.lektvo.reader.domain.nurture.NurturePlanStatus
import com.lektvo.reader.domain.nurture.NurtureProgressCalculator
import com.lektvo.reader.domain.nurture.NurtureTargetKind
import com.lektvo.reader.domain.nurture.ReadableDurationEstimate
import com.lektvo.reader.domain.nurture.ReadingSpeedEstimate
import com.lektvo.reader.domain.nurture.ReadingSpeedEstimator
import com.lektvo.reader.domain.nurture.SessionSample
import com.lektvo.reader.domain.nurture.TocClassifier
import com.lektvo.reader.domain.nurture.TocEntryKind
import com.lektvo.reader.domain.nurture.UpdateTrendEstimate
import com.lektvo.reader.domain.nurture.UpdateTrendEstimator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class SerialNurtureRepository(
    private val db: LektvoDatabase,
    private val books: BookRepository,
) {
    private val dao = db.serialNurtureDao()
    private val memoryDao = db.readingMemoryDao()
    private val sessionDao = db.readingSessionDao()

    data class NurtureInsights(
        val speed: ReadingSpeedEstimate,
        val readableDuration: ReadableDurationEstimate?,
        val trend: UpdateTrendEstimate,
    )

    suspend fun readingSpeed(bookId: String, readingRound: Int = FIRST_READING_ROUND): ReadingSpeedEstimate {
        val samples = sessionDao.sessions(bookId, readingRound).map {
            SessionSample(durationMs = it.durationMs, newChars = it.newChars, endedAt = it.endedAt)
        }
        return ReadingSpeedEstimator.estimate(samples)
    }

    suspend fun insights(bookId: String, now: Long = System.currentTimeMillis()): NurtureInsights {
        val plan = latestPlan(bookId)
        val round = plan?.readingRound ?: activeReadingRound(bookId)
        val speed = readingSpeed(bookId, round)
        val duration = if (plan != null) {
            ReadingSpeedEstimator.estimateReadableDuration(
                accumulatedChars = plan.accumulatedChars,
                charsPerMinute = speed.charsPerMinute,
                hasEstimatedChapters = plan.estimatedCount > 0,
            )
        } else {
            null
        }
        val since = now - UpdateTrendEstimator.WINDOW_DAYS * 86_400_000L
        val history = updateHistorySince(bookId, since)
        val trend = UpdateTrendEstimator.estimate(
            records = history,
            remainingChapters = plan?.remainingChapters() ?: 0,
            nowMillis = now,
        )
        return NurtureInsights(speed = speed, readableDuration = duration, trend = trend)
    }

    fun observeActivePlans(): Flow<List<BookNurturePlan>> =
        dao.observeActivePlans().map { list -> list.map { it.toDomain() } }

    suspend fun activePlans(): List<BookNurturePlan> =
        dao.activePlans().map { it.toDomain() }

    fun observeLatestPlan(bookId: String): Flow<BookNurturePlan?> =
        dao.observeLatestPlan(bookId).map { it?.toDomain() }

    suspend fun latestPlan(bookId: String): BookNurturePlan? =
        dao.latestPlan(bookId)?.toDomain()

    suspend fun plansForBook(bookId: String): List<BookNurturePlan> =
        dao.plansForBook(bookId).map { it.toDomain() }

    fun observeUpdateHistory(bookId: String): Flow<List<BookUpdateRecord>> =
        dao.observeUpdateHistory(bookId).map { list -> list.map { it.toDomain() } }

    suspend fun updateHistorySince(bookId: String, since: Long): List<BookUpdateRecord> =
        dao.updateHistorySince(bookId, since).map { it.toDomain() }

    suspend fun availableTargets(
        bookId: String,
        hasCompletionSignal: Boolean = false,
    ): Map<NurtureTargetKind, String?> {
        val chapters = books.chapters(bookId)
        val round = latestPlan(bookId)?.readingRound ?: activeReadingRound(bookId)
        val speed = readingSpeed(bookId, round)
        return NurtureProgressCalculator.availableTargets(chapters, speed, hasCompletionSignal)
    }

    suspend fun startOrEditPlan(
        bookId: String,
        targetKind: NurtureTargetKind,
        targetValue: Long,
        targetVolumeName: String? = null,
        reminderEnabled: Boolean? = null,
        readingSpeedCharsPerMin: Double? = null,
        bookCompleted: Boolean? = null,
        now: Long = System.currentTimeMillis(),
    ): BookNurturePlan = db.withTransaction {
        val book = checkNotNull(books.find(bookId)) { "书籍不存在: $bookId" }
        require(book.isRemote) { "仅网络书支持养书计划" }
        val normalizedVolume = targetVolumeName?.trim()?.takeIf { it.isNotEmpty() }
        validateTarget(targetKind, targetValue, normalizedVolume, now)

        val current = dao.latestPlan(bookId)?.toDomain()
        if (current != null && current.isActiveOrReached) {
            val speedCpm = resolveSpeed(bookId, current.readingRound, targetKind, readingSpeedCharsPerMin)
            val resolvedCompleted = resolveBookCompleted(current, targetKind, bookCompleted)
            val chapters = books.chapters(bookId)
            val finishedKeys = finishedChapterKeys(bookId, current.readingRound, chapters)
            val calc = NurtureProgressCalculator.calculate(
                chapters = chapters,
                startChapterKey = current.startChapterKey,
                startChapterUrl = current.startChapterUrl,
                finishedChapterKeys = finishedKeys,
                targetKind = targetKind,
                targetValue = targetValue,
                targetVolumeName = normalizedVolume,
                bookCompleted = resolvedCompleted,
                readingSpeedCharsPerMin = speedCpm,
                nowMillis = now,
            )
            val updated = current.copy(
                targetKind = targetKind,
                targetValue = targetValue,
                targetVolumeName = normalizedVolume,
                startLost = !calc.startFound,
                startOrdinal = if (calc.startFound) calc.startOrdinal else current.startOrdinal,
                accumulatedChapters = calc.accumulatedChapters,
                accumulatedChars = calc.accumulatedChars,
                estimatedCount = calc.estimatedCount,
                status = if (calc.startFound && calc.reached) NurturePlanStatus.REACHED else NurturePlanStatus.ACTIVE,
                reminderEnabled = reminderEnabled ?: current.reminderEnabled,
                updatedAt = now,
            )
            dao.upsertPlan(updated.toEntity())
            updated
        } else {
            createNewRoundLocked(
                bookId = bookId,
                readingRound = book.currentRound.coerceAtLeast(FIRST_READING_ROUND),
                targetKind = targetKind,
                targetValue = targetValue,
                targetVolumeName = normalizedVolume,
                reminderEnabled = reminderEnabled ?: false,
                readingSpeedCharsPerMin = readingSpeedCharsPerMin,
                bookCompleted = bookCompleted ?: false,
                now = now,
            )
        }
    }

    suspend fun startNewRound(
        bookId: String,
        targetKind: NurtureTargetKind,
        targetValue: Long,
        targetVolumeName: String? = null,
        reminderEnabled: Boolean? = null,
        readingSpeedCharsPerMin: Double? = null,
        bookCompleted: Boolean? = null,
        now: Long = System.currentTimeMillis(),
    ): BookNurturePlan = db.withTransaction {
        val book = checkNotNull(books.find(bookId)) { "书籍不存在: $bookId" }
        require(book.isRemote) { "仅网络书支持养书计划" }
        val normalizedVolume = targetVolumeName?.trim()?.takeIf { it.isNotEmpty() }
        validateTarget(targetKind, targetValue, normalizedVolume, now)
        val previous = dao.latestPlan(bookId)?.toDomain()
        createNewRoundLocked(
            bookId = bookId,
            readingRound = book.currentRound.coerceAtLeast(FIRST_READING_ROUND),
            targetKind = targetKind,
            targetValue = targetValue,
            targetVolumeName = normalizedVolume,
            reminderEnabled = reminderEnabled ?: previous?.reminderEnabled ?: false,
            readingSpeedCharsPerMin = readingSpeedCharsPerMin,
            bookCompleted = bookCompleted ?: false,
            now = now,
        )
    }

    private suspend fun createNewRoundLocked(
        bookId: String,
        readingRound: Int,
        targetKind: NurtureTargetKind,
        targetValue: Long,
        targetVolumeName: String?,
        reminderEnabled: Boolean,
        readingSpeedCharsPerMin: Double?,
        bookCompleted: Boolean,
        now: Long,
    ): BookNurturePlan {
        val nextRound = (dao.maxRound(bookId) ?: 0) + 1
        val chapters = books.chapters(bookId)
        val progress = books.progress(bookId)
        val startIndex = if (chapters.isEmpty()) -1 else {
            val located = progress?.let {
                com.lektvo.reader.domain.source.ChapterLocator.locate(chapters, it.chapterUrl, it.chapterOrdinal)
            } ?: 0
            located.coerceIn(0, chapters.lastIndex)
        }
        val startChapter = chapters.getOrNull(startIndex)
        val speedCpm = resolveSpeed(bookId, readingRound, targetKind, readingSpeedCharsPerMin)
        val finishedKeys = finishedChapterKeys(bookId, readingRound, chapters)
        val calc = if (startChapter != null) {
            NurtureProgressCalculator.calculate(
                chapters = chapters,
                startChapterKey = startChapter.memoryKey(),
                startChapterUrl = startChapter.remoteUrl,
                finishedChapterKeys = finishedKeys,
                targetKind = targetKind,
                targetValue = targetValue,
                targetVolumeName = targetVolumeName,
                bookCompleted = bookCompleted,
                readingSpeedCharsPerMin = speedCpm,
                nowMillis = now,
            )
        } else {
            null
        }

        val plan = BookNurturePlan(
            bookId = bookId,
            planRound = nextRound,
            readingRound = readingRound,
            status = if (calc != null && calc.startFound && calc.reached) {
                NurturePlanStatus.REACHED
            } else {
                NurturePlanStatus.ACTIVE
            },
            targetKind = targetKind,
            targetValue = targetValue,
            targetVolumeName = targetVolumeName,
            startChapterKey = startChapter?.memoryKey(),
            startChapterUrl = startChapter?.remoteUrl,
            startChapterTitle = startChapter?.title.orEmpty(),
            startOrdinal = startChapter?.ordinal ?: 0,
            startLost = startChapter == null || calc?.startFound == false,
            accumulatedChapters = calc?.accumulatedChapters ?: 0,
            accumulatedChars = calc?.accumulatedChars ?: 0L,
            estimatedCount = calc?.estimatedCount ?: 0,
            reminderEnabled = reminderEnabled,
            createdAt = now,
            updatedAt = now,
        )
        dao.upsertPlan(plan.toEntity())
        return plan
    }

    suspend fun dismissPlan(bookId: String, now: Long = System.currentTimeMillis()): BookNurturePlan? =
        db.withTransaction {
            val current = dao.latestPlan(bookId)?.toDomain() ?: return@withTransaction null
            if (current.status == NurturePlanStatus.DISMISSED) return@withTransaction current
            val dismissed = current.copy(
                status = NurturePlanStatus.DISMISSED,
                dismissedAt = now,
                updatedAt = now,
            )
            dao.upsertPlan(dismissed.toEntity())
            dismissed
        }

    suspend fun relocateStart(
        bookId: String,
        chapterOrdinal: Int,
        readingSpeedCharsPerMin: Double? = null,
        bookCompleted: Boolean? = null,
        now: Long = System.currentTimeMillis(),
    ): BookNurturePlan? = db.withTransaction {
        val current = dao.latestPlan(bookId)?.toDomain() ?: return@withTransaction null
        if (!current.isActiveOrReached) return@withTransaction current
        val chapters = books.chapters(bookId)
        val anchor = chapters.firstOrNull { it.ordinal == chapterOrdinal } ?: return@withTransaction current
        val speedCpm = resolveSpeed(bookId, current.readingRound, current.targetKind, readingSpeedCharsPerMin)
        val resolvedCompleted = resolveBookCompleted(current, current.targetKind, bookCompleted)
        val finishedKeys = finishedChapterKeys(bookId, current.readingRound, chapters)
        val calc = NurtureProgressCalculator.calculate(
            chapters = chapters,
            startChapterKey = anchor.memoryKey(),
            startChapterUrl = anchor.remoteUrl,
            finishedChapterKeys = finishedKeys,
            targetKind = current.targetKind,
            targetValue = current.targetValue,
            targetVolumeName = current.targetVolumeName,
            bookCompleted = resolvedCompleted,
            readingSpeedCharsPerMin = speedCpm,
            nowMillis = now,
        )
        val updated = current.copy(
            startChapterKey = anchor.memoryKey(),
            startChapterUrl = anchor.remoteUrl,
            startChapterTitle = anchor.title,
            startOrdinal = anchor.ordinal,
            startLost = !calc.startFound,
            accumulatedChapters = calc.accumulatedChapters,
            accumulatedChars = calc.accumulatedChars,
            estimatedCount = calc.estimatedCount,
            status = if (calc.startFound && calc.reached) NurturePlanStatus.REACHED else NurturePlanStatus.ACTIVE,
            updatedAt = now,
        )
        dao.upsertPlan(updated.toEntity())
        updated
    }

    suspend fun recalculate(
        bookId: String,
        readingSpeedCharsPerMin: Double? = null,
        bookCompleted: Boolean? = null,
        now: Long = System.currentTimeMillis(),
    ): BookNurturePlan? = db.withTransaction {
        val current = dao.latestPlan(bookId)?.toDomain() ?: return@withTransaction null
        if (!current.isActiveOrReached) return@withTransaction current
        val speedCpm = resolveSpeed(bookId, current.readingRound, current.targetKind, readingSpeedCharsPerMin)
        val resolvedCompleted = resolveBookCompleted(current, current.targetKind, bookCompleted)
        val chapters = books.chapters(bookId)
        val finishedKeys = finishedChapterKeys(bookId, current.readingRound, chapters)
        val calc = NurtureProgressCalculator.calculate(
            chapters = chapters,
            startChapterKey = current.startChapterKey,
            startChapterUrl = current.startChapterUrl,
            finishedChapterKeys = finishedKeys,
            targetKind = current.targetKind,
            targetValue = current.targetValue,
            targetVolumeName = current.targetVolumeName,
            bookCompleted = resolvedCompleted,
            readingSpeedCharsPerMin = speedCpm,
            nowMillis = now,
        )
        val updated = current.copy(
            startLost = !calc.startFound,
            startOrdinal = if (calc.startFound) calc.startOrdinal else current.startOrdinal,
            accumulatedChapters = calc.accumulatedChapters,
            accumulatedChars = calc.accumulatedChars,
            estimatedCount = calc.estimatedCount,
            status = if (calc.startFound && calc.reached) NurturePlanStatus.REACHED else NurturePlanStatus.ACTIVE,
            updatedAt = now,
        )
        dao.upsertPlan(updated.toEntity())
        updated
    }

    suspend fun recordTocCheckSuccess(
        bookId: String,
        oldChapters: List<Chapter>,
        newChapters: List<Chapter>,
        readingSpeedCharsPerMin: Double? = null,
        bookCompleted: Boolean? = null,
        now: Long = System.currentTimeMillis(),
    ): BookNurturePlan? = db.withTransaction {
        val oldUrls = oldChapters.mapNotNull { it.remoteUrl?.trim()?.takeIf { u -> u.isNotEmpty() } }.toSet()
        val classifiedNew = TocClassifier.classify(newChapters)
        val newRegularUrls = classifiedNew
            .filter { it.kind == TocEntryKind.CHAPTER }
            .mapNotNull { it.chapter.remoteUrl?.trim()?.takeIf { u -> u.isNotEmpty() } }
        val newUrlSet = newRegularUrls.toSet()

        val addedUrls = newRegularUrls.filter { it !in oldUrls }
        val removedCount = oldUrls.count { it !in newUrlSet }

        dao.insertUpdateHistory(
            BookUpdateHistoryEntity(
                id = UUID.randomUUID().toString(),
                bookId = bookId,
                checkedAt = now,
                addedChapters = addedUrls.size,
                removedChapters = removedCount,
                totalChapters = newRegularUrls.size,
                addedUrls = addedUrls.joinToString("\n"),
            ),
        )

        val current = dao.latestPlan(bookId)?.toDomain() ?: return@withTransaction null
        if (!current.isActiveOrReached) return@withTransaction current

        val speedCpm = resolveSpeed(bookId, current.readingRound, current.targetKind, readingSpeedCharsPerMin)
        val resolvedCompleted = resolveBookCompleted(current, current.targetKind, bookCompleted)
        val finishedKeys = finishedChapterKeys(bookId, current.readingRound, newChapters)
        val calc = NurtureProgressCalculator.calculate(
            chapters = newChapters,
            startChapterKey = current.startChapterKey,
            startChapterUrl = current.startChapterUrl,
            finishedChapterKeys = finishedKeys,
            targetKind = current.targetKind,
            targetValue = current.targetValue,
            targetVolumeName = current.targetVolumeName,
            bookCompleted = resolvedCompleted,
            readingSpeedCharsPerMin = speedCpm,
            nowMillis = now,
        )
        val updated = current.copy(
            startLost = !calc.startFound,
            startOrdinal = if (calc.startFound) calc.startOrdinal else current.startOrdinal,
            accumulatedChapters = calc.accumulatedChapters,
            accumulatedChars = calc.accumulatedChars,
            estimatedCount = calc.estimatedCount,
            status = if (calc.startFound && calc.reached) NurturePlanStatus.REACHED else NurturePlanStatus.ACTIVE,
            lastCheckedAt = now,
            lastSuccessAt = now,
            lastError = null,
            updatedAt = now,
        )
        dao.upsertPlan(updated.toEntity())
        updated
    }

    suspend fun recordTocCheckFailure(
        bookId: String,
        errorMessage: String,
        now: Long = System.currentTimeMillis(),
    ): BookNurturePlan? = db.withTransaction {
        val current = dao.latestPlan(bookId)?.toDomain() ?: return@withTransaction null
        if (!current.isActiveOrReached) return@withTransaction current
        val updated = current.copy(
            lastCheckedAt = now,
            lastError = errorMessage,
            updatedAt = now,
        )
        dao.upsertPlan(updated.toEntity())
        updated
    }

    suspend fun markNotified(bookId: String, planRound: Int, now: Long = System.currentTimeMillis()): Boolean =
        db.withTransaction {
            val current = dao.plansForBook(bookId).firstOrNull { it.planRound == planRound } ?: return@withTransaction false
            if (current.notifiedAt != null || current.notifyCount > 0) return@withTransaction false
            dao.upsertPlan(
                current.copy(
                    notifiedAt = now,
                    notifyCount = current.notifyCount + 1,
                    updatedAt = now,
                ),
            )
            true
        }

    suspend fun deleteByBook(bookId: String) = db.withTransaction {
        dao.deletePlansByBook(bookId)
        dao.deleteHistoryByBook(bookId)
    }

    private suspend fun finishedChapterKeys(
        bookId: String,
        readingRound: Int,
        chapters: List<Chapter>,
    ): Set<String> {
        val rangesByChapter = memoryDao.ranges(bookId, readingRound).groupBy { it.chapterKey }
        return chapters.mapNotNull { chapter ->
            val key = chapter.memoryKey()
            val ranges = rangesByChapter[key].orEmpty()
            val finished = chapter.charCount > 0 && ranges.any { it.endExclusive >= chapter.charCount }
            if (finished) key else null
        }.toSet()
    }

    private suspend fun activeReadingRound(bookId: String): Int =
        books.find(bookId)?.currentRound?.coerceAtLeast(FIRST_READING_ROUND) ?: FIRST_READING_ROUND

    private suspend fun resolveSpeed(
        bookId: String,
        readingRound: Int,
        targetKind: NurtureTargetKind,
        explicit: Double?,
    ): Double? = explicit ?: if (targetKind == NurtureTargetKind.DURATION) {
        readingSpeed(bookId, readingRound).charsPerMinute
    } else {
        null
    }

    private fun resolveBookCompleted(
        current: BookNurturePlan,
        targetKind: NurtureTargetKind,
        explicit: Boolean?,
    ): Boolean = explicit ?: (targetKind == NurtureTargetKind.COMPLETION && current.targetKind == NurtureTargetKind.COMPLETION && current.isReached)

    private fun validateTarget(kind: NurtureTargetKind, value: Long, targetVolumeName: String?, now: Long) {
        when (kind) {
            NurtureTargetKind.CHAPTERS -> require(value > 0) { "章节目标必须为正整数" }
            NurtureTargetKind.DATE -> {
                val today = NurtureProgressCalculator.todayEpochDay(now)
                require(value > today) { "目标日期必须在今天之后" }
            }
            NurtureTargetKind.CHARS -> require(value > 0) { "字数目标必须为正整数" }
            NurtureTargetKind.DURATION -> require(value > 0) { "时长目标必须大于 0" }
            NurtureTargetKind.VOLUME_END -> require(!targetVolumeName.isNullOrBlank()) { "请填写目标卷名关键词" }
            NurtureTargetKind.COMPLETION -> Unit
        }
    }
}
