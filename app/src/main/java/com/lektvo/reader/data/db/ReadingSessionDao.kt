package com.lektvo.reader.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "reading_session",
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("bookId", "round", "endedAt")],
)
data class ReadingSessionEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val round: Int,
    val durationMs: Long,
    val newChars: Long,
    val endedAt: Long,
    val lastStep: Int,
    val lastStepDurationMs: Long,
)

@Entity(
    tableName = "reading_session_chapter",
    primaryKeys = ["sessionId", "chapterKey", "fingerprint"],
    foreignKeys = [ForeignKey(ReadingSessionEntity::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE)],
)
data class ReadingSessionChapterEntity(
    val sessionId: String,
    val chapterKey: String,
    val fingerprint: String,
    val start: Int,
    val endExclusive: Int,
    val step: Int,
)

data class LastReading(val bookId: String, val endedAt: Long)

data class SessionAggregateRow(
    val totalDurationMs: Long,
    val totalNewChars: Long,
)

@Dao
interface ReadingSessionDao {
    @Query("SELECT * FROM reading_session WHERE id = :id")
    suspend fun find(id: String): ReadingSessionEntity?

    @Upsert suspend fun save(session: ReadingSessionEntity)
    @Upsert suspend fun saveChapter(chapter: ReadingSessionChapterEntity)

    @Query("SELECT * FROM reading_session_chapter WHERE sessionId = :sessionId AND chapterKey = :chapterKey AND fingerprint = :fingerprint")
    suspend fun findChapter(sessionId: String, chapterKey: String, fingerprint: String): ReadingSessionChapterEntity?

    @Query("SELECT * FROM reading_session WHERE bookId = :bookId AND round = :round ORDER BY endedAt DESC, id DESC")
    suspend fun sessions(bookId: String, round: Int): List<ReadingSessionEntity>

    @Query("""SELECT c.* FROM reading_session_chapter c JOIN reading_session s ON c.sessionId = s.id
        WHERE s.bookId = :bookId AND s.round = :round ORDER BY s.endedAt DESC, s.id DESC, c.step DESC""")
    suspend fun chapters(bookId: String, round: Int): List<ReadingSessionChapterEntity>

    @Query("SELECT bookId, MAX(endedAt) AS endedAt FROM reading_session WHERE round = :round GROUP BY bookId")
    fun observeLastReading(round: Int): Flow<List<LastReading>>

    @Query("""SELECT s.bookId, MAX(s.endedAt) AS endedAt FROM reading_session s
        JOIN book b ON b.id = s.bookId AND b.currentRound = s.round GROUP BY s.bookId""")
    fun observeLastReadingActiveRound(): Flow<List<LastReading>>

    @Query("SELECT * FROM reading_session ORDER BY endedAt DESC")
    fun observeAllSessions(): Flow<List<ReadingSessionEntity>>

    @Query(
        """SELECT
            COALESCE(SUM(durationMs), 0) AS totalDurationMs,
            COALESCE(SUM(newChars), 0) AS totalNewChars
        FROM reading_session""",
    )
    fun observeSessionAggregate(): Flow<SessionAggregateRow>

    @Query("SELECT endedAt FROM reading_session WHERE endedAt > 0")
    fun observeActiveSessionTimestamps(): Flow<List<Long>>

    @Query("SELECT * FROM reading_session ORDER BY endedAt DESC")
    suspend fun listAllSessions(): List<ReadingSessionEntity>
}
