package com.lektvo.reader.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "read_range",
    primaryKeys = ["bookId", "round", "chapterKey", "fingerprint", "manual", "start"],
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
)
data class ReadRangeEntity(
    val bookId: String,
    val round: Int,
    val chapterKey: String,
    val fingerprint: String,
    val manual: Boolean,
    val start: Int,
    val endExclusive: Int,
)

data class TextAnchor(
    val chapterKey: String,
    val chapterTitle: String,
    val chapterOrdinal: Int,
    val fingerprint: String,
    val start: Int,
    val endExclusive: Int,
    val excerpt: String,
    val before: String,
    val after: String,
)

@Entity(
    tableName = "reading_memory",
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("bookId", "round")],
)
data class ReadingMemoryEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val round: Int,
    @Embedded val anchor: TextAnchor,
    val kind: String,
    val keywords: String,
    val category: String,
    val note: String,
    val reminders: Boolean,
    val interval: Int,
    val archivedAt: Long?,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "memory_occurrence",
    primaryKeys = ["memoryId", "chapterKey"],
    foreignKeys = [ForeignKey(ReadingMemoryEntity::class, ["id"], ["memoryId"], onDelete = ForeignKey.CASCADE)],
)
data class MemoryOccurrenceEntity(
    val memoryId: String,
    val chapterKey: String,
    val fingerprint: String,
    val start: Int,
    val endExclusive: Int,
    val createdAt: Long,
)

data class MemoryKindCounts(
    val annotations: Int,
    val clues: Int,
)

@Dao
interface ReadingMemoryDao {
    @Query("SELECT * FROM read_range WHERE bookId = :bookId AND round = :round")
    suspend fun ranges(bookId: String, round: Int): List<ReadRangeEntity>

    @Query("SELECT * FROM read_range WHERE bookId = :bookId AND round = :round AND chapterKey = :chapterKey")
    suspend fun rangesForChapter(bookId: String, round: Int, chapterKey: String): List<ReadRangeEntity>

    @Query("""SELECT * FROM read_range WHERE bookId = :bookId AND round = :round AND chapterKey = :key
        AND fingerprint = :fingerprint AND manual = :manual AND start <= :end AND endExclusive >= :start""")
    suspend fun touching(bookId: String, round: Int, key: String, fingerprint: String,
                         manual: Boolean, start: Int, end: Int): List<ReadRangeEntity>

    @Query("""SELECT * FROM read_range WHERE bookId = :bookId AND round = :round AND chapterKey = :key
        AND fingerprint = :fingerprint AND start < :end AND endExclusive > :start""")
    suspend fun overlapping(bookId: String, round: Int, key: String, fingerprint: String, start: Int, end: Int): List<ReadRangeEntity>

    @Query("""DELETE FROM read_range WHERE bookId = :bookId AND round = :round AND chapterKey = :key
        AND fingerprint = :fingerprint AND manual = :manual AND start <= :end AND endExclusive >= :start""")
    suspend fun deleteTouching(bookId: String, round: Int, key: String, fingerprint: String,
                               manual: Boolean, start: Int, end: Int)

    @Insert
    suspend fun insertRange(row: ReadRangeEntity)

    @Query("DELETE FROM read_range WHERE bookId = :bookId AND round = :round AND manual = 1")
    suspend fun clearManual(bookId: String, round: Int)

    @Query("SELECT * FROM reading_memory WHERE bookId = :bookId AND round = :round ORDER BY updatedAt DESC")
    fun observe(bookId: String, round: Int): Flow<List<ReadingMemoryEntity>>

    @Query("SELECT * FROM reading_memory ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ReadingMemoryEntity>>

    @Query(
        """SELECT
            COALESCE(SUM(CASE WHEN kind = 'note' THEN 1 ELSE 0 END), 0) AS annotations,
            COALESCE(SUM(CASE WHEN kind = 'clue' THEN 1 ELSE 0 END), 0) AS clues
        FROM reading_memory""",
    )
    fun observeKindCounts(): Flow<MemoryKindCounts>

    @Query("SELECT * FROM reading_memory WHERE bookId = :bookId AND round = :round ORDER BY updatedAt DESC")
    suspend fun records(bookId: String, round: Int): List<ReadingMemoryEntity>

    @Query("SELECT * FROM reading_memory WHERE id = :id")
    suspend fun record(id: String): ReadingMemoryEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRecord(record: ReadingMemoryEntity)

    @Update
    suspend fun updateRecord(record: ReadingMemoryEntity): Int

    @Query("DELETE FROM reading_memory WHERE id = :id")
    suspend fun deleteRecord(id: String)

    @Query("SELECT * FROM memory_occurrence WHERE memoryId = :memoryId ORDER BY createdAt DESC")
    suspend fun occurrences(memoryId: String): List<MemoryOccurrenceEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOccurrence(occurrence: MemoryOccurrenceEntity)
}
