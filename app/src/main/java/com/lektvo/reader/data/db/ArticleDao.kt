package com.lektvo.reader.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ArticleDao {

    @Query("SELECT * FROM article WHERE sourceId = :sourceId ORDER BY publishedAt IS NULL, publishedAt DESC, fetchedAt DESC")
    fun observeBySource(sourceId: String): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM article WHERE sourceId = :sourceId AND url = :url")
    suspend fun find(sourceId: String, url: String): ArticleEntity?

    @Query("SELECT COUNT(*) FROM article WHERE sourceId = :sourceId")
    suspend fun count(sourceId: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(article: ArticleEntity)

    @Query(
        "UPDATE article SET title = :title, publishedAt = :publishedAt, summary = :summary, " +
            "imageUrl = :imageUrl, fetchedAt = :fetchedAt WHERE sourceId = :sourceId AND url = :url",
    )
    suspend fun updateFetched(
        sourceId: String,
        url: String,
        title: String,
        publishedAt: Long?,
        summary: String?,
        imageUrl: String?,
        fetchedAt: Long,
    )

    @Query("UPDATE article SET readAt = :readAt WHERE sourceId = :sourceId AND url = :url")
    suspend fun markRead(sourceId: String, url: String, readAt: Long)

    @Query("DELETE FROM article WHERE sourceId = :sourceId")
    suspend fun deleteBySource(sourceId: String)

    /**
     * 刷新列表时写入条目：新条目插入，已有条目只更新展示字段。
     * 已读状态（`readAt`）属于用户数据，任何一次抓取都不得覆盖或重置。
     */
    @Transaction
    suspend fun upsertPreservingRead(articles: List<ArticleEntity>) {
        for (article in articles) {
            insertIgnore(article)
            updateFetched(
                sourceId = article.sourceId,
                url = article.url,
                title = article.title,
                publishedAt = article.publishedAt,
                summary = article.summary,
                imageUrl = article.imageUrl,
                fetchedAt = article.fetchedAt,
            )
        }
    }
}
