package com.lektvo.reader.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "book")
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    val author: String?,
    val sourceFileName: String,
    val encoding: String,
    val totalChars: Int,
    val chapterCount: Int,
    val createdAt: Long,
    val lastOpenedAt: Long?,
    val sourceId: String? = null,
    val sourceBookUrl: String? = null,
    @ColumnInfo(defaultValue = "0") val cachedChapters: Int = 0,
    val coverUrl: String? = null,
    val intro: String? = null,
    val coverTemplate: String? = null,
    val coverMode: String? = null,
    @ColumnInfo(defaultValue = "1") val currentRound: Int = 1,
    val manualSeal: String? = null,
    @ColumnInfo(defaultValue = "0") val hideCoverSeal: Boolean = false,
)
