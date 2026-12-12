package com.lektvo.reader.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "chapter",
    primaryKeys = ["bookId", "ordinal"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("bookId")],
)
data class ChapterEntity(
    val bookId: String,
    val ordinal: Int,
    val title: String,
    val byteStart: Long,
    val byteLength: Long,
    val charCount: Int,
    /** 网络章的源站地址；本地 TXT 为 null。 */
    val remoteUrl: String? = null,
)
