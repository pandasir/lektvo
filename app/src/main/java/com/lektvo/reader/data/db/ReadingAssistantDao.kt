package com.lektvo.reader.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "chapter_summary",
    primaryKeys = ["bookId", "round", "chapterKey"],
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("bookId", "round")],
)
data class ChapterSummaryEntity(
    val bookId: String,
    val round: Int,
    val chapterKey: String,
    val chapterTitle: String,
    val chapterOrdinal: Int,
    val fingerprint: String,
    val rangeSignature: String,
    val configSignature: String,
    val summary: String,
    val payloadJson: String,
    val updatedAt: Long,
)

@Dao
interface ReadingAssistantDao {

    @Query(
        "SELECT * FROM chapter_summary WHERE bookId = :bookId AND round = :round " +
            "ORDER BY chapterOrdinal ASC, updatedAt DESC",
    )
    fun observeByBook(bookId: String, round: Int): Flow<List<ChapterSummaryEntity>>

    @Query(
        "SELECT * FROM chapter_summary WHERE bookId = :bookId AND round = :round " +
            "ORDER BY chapterOrdinal ASC, updatedAt DESC",
    )
    suspend fun listByBook(bookId: String, round: Int): List<ChapterSummaryEntity>

    @Query("SELECT * FROM chapter_summary WHERE bookId = :bookId AND round = :round AND chapterKey = :chapterKey")
    suspend fun find(bookId: String, round: Int, chapterKey: String): ChapterSummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ChapterSummaryEntity)

    @Query("DELETE FROM chapter_summary WHERE bookId = :bookId AND round = :round AND chapterKey = :chapterKey")
    suspend fun deleteChapter(bookId: String, round: Int, chapterKey: String)

    @Query("DELETE FROM chapter_summary WHERE bookId = :bookId AND round = :round")
    suspend fun deleteByBookRound(bookId: String, round: Int)

    @Query("DELETE FROM chapter_summary WHERE bookId = :bookId")
    suspend fun deleteByBook(bookId: String)

    @Query("DELETE FROM chapter_summary")
    suspend fun deleteAll()
}
