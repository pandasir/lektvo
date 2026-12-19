package com.lektvo.reader.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class SourceSummaryRow(
    val url: String,
    val kind: String,
    val name: String,
    val groupName: String?,
    val enabled: Boolean,
    val needsScript: Boolean,
    val lastImportedAt: Long,
    val customOrder: Int,
)

data class SourceUserState(
    val url: String,
    val enabled: Boolean,
    val customOrder: Int,
)

@Dao
interface SourceDao {

    @Query("SELECT * FROM source ORDER BY customOrder ASC, name ASC")
    fun observeAll(): Flow<List<SourceEntity>>

    @Query(
        """SELECT url, kind, name, groupName, enabled, needsScript, lastImportedAt, customOrder
        FROM source ORDER BY customOrder ASC, name ASC""",
    )
    fun observeAllSummaries(): Flow<List<SourceSummaryRow>>

    @Query("SELECT * FROM source WHERE kind = :kind ORDER BY customOrder ASC, name ASC")
    fun observeByKind(kind: String): Flow<List<SourceEntity>>

    @Query(
        """SELECT url, kind, name, groupName, enabled, needsScript, lastImportedAt, customOrder
        FROM source WHERE kind = :kind ORDER BY customOrder ASC, name ASC""",
    )
    fun observeSummariesByKind(kind: String): Flow<List<SourceSummaryRow>>

    @Query("SELECT * FROM source WHERE kind = :kind AND enabled = 1 ORDER BY customOrder ASC, name ASC")
    fun observeEnabled(kind: String): Flow<List<SourceEntity>>

    @Query(
        """SELECT url, kind, name, groupName, enabled, needsScript, lastImportedAt, customOrder
        FROM source WHERE kind = :kind AND enabled = 1 ORDER BY customOrder ASC, name ASC""",
    )
    fun observeEnabledSummaries(kind: String): Flow<List<SourceSummaryRow>>

    @Query("SELECT url FROM source WHERE kind = :kind AND enabled = 1")
    fun observeEnabledUrls(kind: String): Flow<List<String>>

    @Query("SELECT * FROM source WHERE kind = :kind AND enabled = 1 ORDER BY customOrder ASC, name ASC")
    suspend fun listEnabled(kind: String): List<SourceEntity>

    @Query("SELECT * FROM source WHERE url = :url")
    suspend fun find(url: String): SourceEntity?

    @Query("SELECT url, enabled, customOrder FROM source WHERE url IN (:urls)")
    suspend fun findUserStates(urls: List<String>): List<SourceUserState>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(source: SourceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(sources: List<SourceEntity>)

    @Update
    suspend fun update(source: SourceEntity)

    @Update
    suspend fun updateAll(sources: List<SourceEntity>)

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
     * 导入时按地址批量 upsert：已存在则仅批量 UPDATE 规则与元信息（不读旧 ruleJson，也不触发
     * article.sourceId 的 ON DELETE CASCADE），保留用户设置过的启用状态与排序。
     */
    @Transaction
    suspend fun upsertPreservingUserState(incoming: List<SourceEntity>) {
        if (incoming.isEmpty()) return
        for (chunk in incoming.chunked(200)) {
            val urls = chunk.map { it.url }.distinct()
            val dbStates = findUserStates(urls).associateBy { it.url }
            val seenNewStates = HashMap<String, Pair<Boolean, Int>>()
            val insertsByUrl = LinkedHashMap<String, SourceEntity>()
            val updatesByUrl = LinkedHashMap<String, SourceEntity>()

            for (entity in chunk) {
                val existingDb = dbStates[entity.url]
                if (existingDb != null) {
                    updatesByUrl[entity.url] = entity.copy(
                        enabled = existingDb.enabled,
                        customOrder = existingDb.customOrder,
                    )
                } else {
                    val priorInBatch = seenNewStates[entity.url]
                    if (priorInBatch == null) {
                        seenNewStates[entity.url] = entity.enabled to entity.customOrder
                        insertsByUrl[entity.url] = entity
                    } else {
                        insertsByUrl[entity.url] = entity.copy(
                            enabled = priorInBatch.first,
                            customOrder = priorInBatch.second,
                        )
                    }
                }
            }

            if (insertsByUrl.isNotEmpty()) insertAll(insertsByUrl.values.toList())
            if (updatesByUrl.isNotEmpty()) updateAll(updatesByUrl.values.toList())
        }
    }
}
