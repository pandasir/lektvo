package com.lektvo.reader.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {

    @Query("SELECT * FROM book ORDER BY lastOpenedAt IS NULL, lastOpenedAt DESC, createdAt DESC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM book WHERE id = :id")
    fun observeBook(id: String): Flow<BookEntity?>

    @Query("SELECT * FROM book WHERE id = :id")
    suspend fun findById(id: String): BookEntity?

    @Query("SELECT * FROM book WHERE title LIKE '%' || :query || '%' OR author LIKE '%' || :query || '%'")
    fun search(query: String): Flow<List<BookEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(book: BookEntity): Long

    @Update
    suspend fun update(book: BookEntity)

    @Query("UPDATE book SET title = :title, author = :author WHERE id = :id")
    suspend fun updateMeta(id: String, title: String, author: String?)

    @Query("UPDATE book SET title = :title, author = :author, intro = :intro WHERE id = :id")
    suspend fun editDetails(id: String, title: String, author: String?, intro: String?)

    @Query("UPDATE book SET coverMode = :mode, coverTemplate = COALESCE(:template, coverTemplate) WHERE id = :id")
    suspend fun setCoverMode(id: String, mode: String?, template: String?)

    @Query("UPDATE book SET coverUrl = :coverUrl WHERE id = :id")
    suspend fun updateCoverUrl(id: String, coverUrl: String?)

    @Query("UPDATE book SET lastOpenedAt = :timestamp WHERE id = :id")
    suspend fun touch(id: String, timestamp: Long)

    @Query("DELETE FROM book WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE book SET cachedChapters = :count WHERE id = :id")
    suspend fun updateCachedChapters(id: String, count: Int)

    @Query("UPDATE book SET cachedChapters = cachedChapters + 1 WHERE id = :id")
    suspend fun incrementCachedChapters(id: String)

    @Query("UPDATE book SET totalChars = :totalChars WHERE id = :id")
    suspend fun updateTotalChars(id: String, totalChars: Int)

    @Query("SELECT * FROM book WHERE sourceId = :sourceId AND sourceBookUrl = :bookUrl LIMIT 1")
    suspend fun findBySourceBook(sourceId: String, bookUrl: String): BookEntity?

    @Query("SELECT * FROM book WHERE sourceId = :sourceId")
    suspend fun listBySource(sourceId: String): List<BookEntity>

    @Query("SELECT COUNT(*) FROM book")
    suspend fun count(): Int

    @Query("UPDATE book SET currentRound = :round WHERE id = :id")
    suspend fun updateCurrentRound(id: String, round: Int)

    @Query("UPDATE book SET manualSeal = :seal WHERE id = :id")
    suspend fun updateManualSeal(id: String, seal: String?)

    @Query("UPDATE book SET hideCoverSeal = :hide WHERE id = :id")
    suspend fun updateHideCoverSeal(id: String, hide: Boolean)
}
