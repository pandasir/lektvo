package com.lektvo.reader.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "source",
    indices = [Index("kind")],
)
data class SourceEntity(
    /** 书源 `bookSourceUrl` / 订阅源 `sourceUrl`，即去重键。 */
    @PrimaryKey val url: String,
    val kind: String,
    val name: String,
    val groupName: String?,
    val enabled: Boolean,
    val needsScript: Boolean,
    val ruleJson: String,
    val lastImportedAt: Long,
    val customOrder: Int = 0,
)
