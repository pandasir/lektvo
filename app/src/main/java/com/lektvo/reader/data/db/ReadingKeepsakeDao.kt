package com.lektvo.reader.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 阅历时间轴事件（design.md D6 & D8）。
 * 挂在 book.id 上，删书时级联删除；不依赖易变的章节表行。
 */
@Entity(
    tableName = "reading_milestone",
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("bookId", "round"), Index("occurredAt")],
)
data class ReadingMilestoneEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val round: Int,
    val type: String,
    val occurredAt: Long,
    val detail: String,
    val recordId: String? = null,
)

/**
 * 完本书笺与感想（design.md D6 & D8）。
 * 联合主键 (bookId, round) 保证每书每轮最多保留一份完本纪念，重复到达末页不会重复创建。
 */
@Entity(
    tableName = "reading_keepsake",
    primaryKeys = ["bookId", "round"],
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("finishedAt")],
)
data class ReadingKeepsakeEntity(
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
    val seal: String,
    val reflection: String,
    val createdAt: Long,
    val updatedAt: Long,
)

data class BookCompletedRoundCount(
    val bookId: String,
    val completedRounds: Int,
)

@Dao
interface ReadingKeepsakeDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMilestone(milestone: ReadingMilestoneEntity): Long

    @Query("SELECT * FROM reading_milestone ORDER BY occurredAt DESC, round DESC, id ASC")
    fun observeMilestones(): Flow<List<ReadingMilestoneEntity>>

    @Query("SELECT * FROM reading_milestone ORDER BY occurredAt DESC, round DESC, id ASC")
    suspend fun listMilestones(): List<ReadingMilestoneEntity>

    @Query("SELECT * FROM reading_milestone WHERE bookId = :bookId ORDER BY occurredAt DESC, round DESC, id ASC")
    suspend fun milestonesByBook(bookId: String): List<ReadingMilestoneEntity>

    @Query("SELECT COUNT(*) FROM reading_milestone WHERE bookId = :bookId AND round = :round AND type = :type")
    suspend fun countMilestones(bookId: String, round: Int, type: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertKeepsake(keepsake: ReadingKeepsakeEntity): Long

    @Query("SELECT * FROM reading_keepsake WHERE bookId = :bookId AND round = :round")
    suspend fun findKeepsake(bookId: String, round: Int): ReadingKeepsakeEntity?

    @Query("SELECT * FROM reading_keepsake WHERE bookId = :bookId ORDER BY round DESC")
    fun observeKeepsakesByBook(bookId: String): Flow<List<ReadingKeepsakeEntity>>

    @Query("SELECT * FROM reading_keepsake WHERE bookId = :bookId ORDER BY round DESC")
    suspend fun listKeepsakesByBook(bookId: String): List<ReadingKeepsakeEntity>

    @Query("SELECT * FROM reading_keepsake ORDER BY finishedAt DESC, round DESC")
    fun observeAllKeepsakes(): Flow<List<ReadingKeepsakeEntity>>

    @Query("SELECT * FROM reading_keepsake ORDER BY finishedAt DESC, round DESC")
    suspend fun listAllKeepsakes(): List<ReadingKeepsakeEntity>

    @Query("SELECT bookId, COUNT(*) AS completedRounds FROM reading_keepsake GROUP BY bookId")
    fun observeCompletedRoundCounts(): Flow<List<BookCompletedRoundCount>>

    @Query("SELECT COUNT(*) FROM reading_keepsake WHERE bookId = :bookId")
    suspend fun completedRoundCount(bookId: String): Int

    @Query("UPDATE reading_keepsake SET reflection = :reflection, updatedAt = :updatedAt WHERE bookId = :bookId AND round = :round")
    suspend fun updateReflection(bookId: String, round: Int, reflection: String, updatedAt: Long): Int
}
