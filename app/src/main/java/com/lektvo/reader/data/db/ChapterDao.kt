package com.lektvo.reader.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChapterDao {

    @Query("SELECT * FROM chapter WHERE bookId = :bookId ORDER BY ordinal ASC")
    fun observeByBook(bookId: String): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM chapter WHERE bookId = :bookId ORDER BY ordinal ASC")
    suspend fun listByBook(bookId: String): List<ChapterEntity>

    @Query("SELECT * FROM chapter WHERE bookId = :bookId AND ordinal = :ordinal")
    suspend fun find(bookId: String, ordinal: Int): ChapterEntity?

    @Query("SELECT * FROM chapter WHERE bookId = :bookId AND remoteUrl = :remoteUrl ORDER BY ordinal ASC LIMIT 1")
    suspend fun findByRemoteUrl(bookId: String, remoteUrl: String): ChapterEntity?

    @Query("SELECT * FROM chapter WHERE bookId = :bookId AND remoteUrl IS NULL AND byteStart = :byteStart ORDER BY ordinal ASC LIMIT 1")
    suspend fun findByByteStart(bookId: String, byteStart: Long): ChapterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(chapters: List<ChapterEntity>)

    @Query("DELETE FROM chapter WHERE bookId = :bookId")
    suspend fun deleteByBook(bookId: String)

    @Query("SELECT COUNT(*) FROM chapter WHERE bookId = :bookId")
    suspend fun count(bookId: String): Int

    @Query("UPDATE chapter SET charCount = :charCount WHERE bookId = :bookId AND ordinal = :ordinal")
    suspend fun updateCharCount(bookId: String, ordinal: Int, charCount: Int)

    @Query("SELECT COALESCE(SUM(charCount), 0) FROM chapter WHERE bookId = :bookId AND charCount > 0")
    suspend fun knownChars(bookId: String): Int

    @Query("SELECT COUNT(*) FROM chapter WHERE bookId = :bookId AND charCount > 0")
    suspend fun knownCount(bookId: String): Int

    /** 第 ordinal 章之前的累计字数，用于把「章内偏移」折算成全书百分比。 */
    @Query("SELECT COALESCE(SUM(charCount), 0) FROM chapter WHERE bookId = :bookId AND ordinal < :ordinal")
    suspend fun charsBefore(bookId: String, ordinal: Int): Int

    /** 第 ordinal 章之前尚未缓存（字数未知）的章节数，用于网络书进度估算。 */
    @Query("SELECT COUNT(*) FROM chapter WHERE bookId = :bookId AND ordinal < :ordinal AND charCount <= 0")
    suspend fun unknownCountBefore(bookId: String, ordinal: Int): Int
}
