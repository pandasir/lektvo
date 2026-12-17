package com.lektvo.reader.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.lektvo.reader.domain.nurture.BookNurturePlan
import com.lektvo.reader.domain.nurture.BookUpdateRecord
import com.lektvo.reader.domain.nurture.NurturePlanStatus
import com.lektvo.reader.domain.nurture.NurtureTargetKind
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "book_nurture_plan",
    primaryKeys = ["bookId", "planRound"],
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("bookId")],
)
data class BookNurturePlanEntity(
    val bookId: String,
    val planRound: Int,
    val readingRound: Int,
    val status: String,
    val targetKind: String,
    val targetValue: Long,
    val targetVolumeName: String? = null,
    val startChapterKey: String? = null,
    val startChapterUrl: String? = null,
    val startChapterTitle: String = "",
    val startOrdinal: Int = 0,
    val startLost: Boolean = false,
    val accumulatedChapters: Int = 0,
    val accumulatedChars: Long = 0L,
    val estimatedCount: Int = 0,
    val lastCheckedAt: Long? = null,
    val lastSuccessAt: Long? = null,
    val lastError: String? = null,
    val reminderEnabled: Boolean = false,
    val notifiedAt: Long? = null,
    val notifyCount: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val dismissedAt: Long? = null,
) {
    fun toDomain(): BookNurturePlan = BookNurturePlan(
        bookId = bookId,
        planRound = planRound,
        readingRound = readingRound,
        status = runCatching { NurturePlanStatus.valueOf(status) }.getOrDefault(NurturePlanStatus.ACTIVE),
        targetKind = runCatching { NurtureTargetKind.valueOf(targetKind) }.getOrDefault(NurtureTargetKind.CHAPTERS),
        targetValue = targetValue,
        targetVolumeName = targetVolumeName,
        startChapterKey = startChapterKey,
        startChapterUrl = startChapterUrl,
        startChapterTitle = startChapterTitle,
        startOrdinal = startOrdinal,
        startLost = startLost,
        accumulatedChapters = accumulatedChapters,
        accumulatedChars = accumulatedChars,
        estimatedCount = estimatedCount,
        lastCheckedAt = lastCheckedAt,
        lastSuccessAt = lastSuccessAt,
        lastError = lastError,
        reminderEnabled = reminderEnabled,
        notifiedAt = notifiedAt,
        notifyCount = notifyCount,
        createdAt = createdAt,
        updatedAt = updatedAt,
        dismissedAt = dismissedAt,
    )
}

fun BookNurturePlan.toEntity(): BookNurturePlanEntity = BookNurturePlanEntity(
    bookId = bookId,
    planRound = planRound,
    readingRound = readingRound,
    status = status.name,
    targetKind = targetKind.name,
    targetValue = targetValue,
    targetVolumeName = targetVolumeName,
    startChapterKey = startChapterKey,
    startChapterUrl = startChapterUrl,
    startChapterTitle = startChapterTitle,
    startOrdinal = startOrdinal,
    startLost = startLost,
    accumulatedChapters = accumulatedChapters,
    accumulatedChars = accumulatedChars,
    estimatedCount = estimatedCount,
    lastCheckedAt = lastCheckedAt,
    lastSuccessAt = lastSuccessAt,
    lastError = lastError,
    reminderEnabled = reminderEnabled,
    notifiedAt = notifiedAt,
    notifyCount = notifyCount,
    createdAt = createdAt,
    updatedAt = updatedAt,
    dismissedAt = dismissedAt,
)

@Entity(
    tableName = "book_update_history",
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("bookId", "checkedAt")],
)
data class BookUpdateHistoryEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val checkedAt: Long,
    val addedChapters: Int,
    val removedChapters: Int,
    val totalChapters: Int,
    val addedUrls: String,
) {
    fun toDomain(): BookUpdateRecord = BookUpdateRecord(
        id = id,
        bookId = bookId,
        checkedAt = checkedAt,
        addedChapters = addedChapters,
        removedChapters = removedChapters,
        totalChapters = totalChapters,
        addedUrls = addedUrls.split('\n').filter { it.isNotBlank() },
    )
}

@Dao
interface SerialNurtureDao {
    @Query(
        """
        SELECT p.* FROM book_nurture_plan p
        INNER JOIN (
            SELECT bookId, MAX(planRound) AS maxRound FROM book_nurture_plan GROUP BY bookId
        ) latest ON p.bookId = latest.bookId AND p.planRound = latest.maxRound
        WHERE p.status != 'DISMISSED'
        ORDER BY p.updatedAt DESC
        """,
    )
    fun observeActivePlans(): Flow<List<BookNurturePlanEntity>>

    @Query(
        """
        SELECT p.* FROM book_nurture_plan p
        INNER JOIN (
            SELECT bookId, MAX(planRound) AS maxRound FROM book_nurture_plan GROUP BY bookId
        ) latest ON p.bookId = latest.bookId AND p.planRound = latest.maxRound
        WHERE p.status != 'DISMISSED'
        """,
    )
    suspend fun activePlans(): List<BookNurturePlanEntity>

    @Query("SELECT * FROM book_nurture_plan WHERE bookId = :bookId ORDER BY planRound DESC LIMIT 1")
    fun observeLatestPlan(bookId: String): Flow<BookNurturePlanEntity?>

    @Query("SELECT * FROM book_nurture_plan WHERE bookId = :bookId ORDER BY planRound DESC LIMIT 1")
    suspend fun latestPlan(bookId: String): BookNurturePlanEntity?

    @Query("SELECT * FROM book_nurture_plan WHERE bookId = :bookId ORDER BY planRound ASC")
    suspend fun plansForBook(bookId: String): List<BookNurturePlanEntity>

    @Query("SELECT MAX(planRound) FROM book_nurture_plan WHERE bookId = :bookId")
    suspend fun maxRound(bookId: String): Int?

    @Upsert
    suspend fun upsertPlan(plan: BookNurturePlanEntity)

    @Upsert
    suspend fun insertUpdateHistory(entry: BookUpdateHistoryEntity)

    @Query("SELECT * FROM book_update_history WHERE bookId = :bookId AND checkedAt >= :since ORDER BY checkedAt DESC")
    suspend fun updateHistorySince(bookId: String, since: Long): List<BookUpdateHistoryEntity>

    @Query("SELECT * FROM book_update_history WHERE bookId = :bookId ORDER BY checkedAt DESC")
    fun observeUpdateHistory(bookId: String): Flow<List<BookUpdateHistoryEntity>>

    @Query("DELETE FROM book_nurture_plan WHERE bookId = :bookId")
    suspend fun deletePlansByBook(bookId: String)

    @Query("DELETE FROM book_update_history WHERE bookId = :bookId")
    suspend fun deleteHistoryByBook(bookId: String)
}
