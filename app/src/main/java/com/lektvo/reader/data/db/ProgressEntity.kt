package com.lektvo.reader.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

@Entity(
    tableName = "reading_progress",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ProgressEntity(
    @PrimaryKey val bookId: String,
    val chapterOrdinal: Int,
    val charOffset: Int,
    val absoluteChars: Int,
    val updatedAt: Long,
    /** 网络书的章节地址，用于目录刷新后重映射（见 design.md D10）。 */
    val chapterUrl: String? = null,
)
