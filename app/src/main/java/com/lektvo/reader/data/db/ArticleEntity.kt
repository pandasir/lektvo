package com.lektvo.reader.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "article",
    primaryKeys = ["sourceId", "url"],
    foreignKeys = [
        ForeignKey(
            entity = SourceEntity::class,
            parentColumns = ["url"],
            childColumns = ["sourceId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("sourceId"), Index("fetchedAt")],
)
data class ArticleEntity(
    val sourceId: String,
    val url: String,
    val title: String,
    val publishedAt: Long?,
    val summary: String?,
    val imageUrl: String?,
    /** 非空即已读；刷新列表不得覆盖（见 ArticleDao.upsertPreservingRead）。 */
    val readAt: Long?,
    val fetchedAt: Long,
)
