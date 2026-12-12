package com.lektvo.reader.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SourceDao {

    @Query("SELECT * FROM source ORDER BY customOrder ASC, name ASC")
    fun observeAll(): Flow<List<SourceEntity>>

    @Query("SELECT * FROM source WHERE kind = :kind ORDER BY customOrder ASC, name ASC")
    fun observeByKind(kind: String): Flow<List<SourceEntity>>

    @Query("SELECT * FROM source WHERE kind = :kind AND enabled = 1 ORDER BY customOrder ASC, name ASC")
    fun observeEnabled(kind: String): Flow<List<SourceEntity>>

    @Query("SELECT * FROM source WHERE kind = :kind AND enabled = 1 ORDER BY customOrder ASC, name ASC")
    suspend fun listEnabled(kind: String): List<SourceEntity>

    @Query("SELECT * FROM source WHERE url = :url")
    suspend fun find(url: String): SourceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(source: SourceEntity)

    @Update
    suspend fun update(source: SourceEntity)

    @Query("UPDATE source SET enabled = :enabled WHERE url = :url")
    suspend fun setEnabled(url: String, enabled: Boolean)

    @Query("UPDATE source SET enabled = :enabled WHERE groupName = :group")
    suspend fun setGroupEnabled(group: String, enabled: Boolean)

    @Query("DELETE FROM source WHERE url = :url")
    suspend fun delete(url: String)

    @Query("SELECT COUNT(*) FROM source WHERE kind = :kind")
    suspend fun count(kind: String): Int

    @Query("SELECT COUNT(*) FROM source WHERE kind = :kind AND enabled = 1")
    suspend fun enabledCount(kind: String): Int

    @Query("SELECT url FROM source")
    suspend fun allUrls(): List<String>

    @Query("SELECT DISTINCT groupName FROM source WHERE kind = :kind AND groupName IS NOT NULL ORDER BY groupName")
    suspend fun groups(kind: String): List<String>

    /**
     * 导入时按地址 upsert：已存在则更新规则与元信息，但保留用户设置过的启用状态与排序。
     */
    @Transaction
    suspend fun upsertPreservingUserState(incoming: List<SourceEntity>) {
        for (entity in incoming) {
            val existing = find(entity.url)
            if (existing == null) {
                upsert(entity)
            } else {
                // 使用 UPDATE 而非 INSERT OR REPLACE，避免触发 article.sourceId 的 ON DELETE CASCADE
                update(
                    entity.copy(
                        enabled = existing.enabled,
                        customOrder = existing.customOrder,
                    ),
                )
            }
        }
    }
}
