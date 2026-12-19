package com.lektvo.reader.data.source

import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.db.SourceSummaryRow
import com.lektvo.reader.data.db.toDomain
import com.lektvo.reader.domain.source.BookSource
import com.lektvo.reader.domain.source.Source
import com.lektvo.reader.domain.source.SourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/**
 * 源的读写门面。UI 只认这一层，不直接碰 DAO 与 JSON 解析。
 */
class SourceRepository(
    private val database: LektvoDatabase,
    private val importer: SourceImporter,
    private val fetcher: HttpFetcher,
) {
    private val dao get() = database.sourceDao()

    /** 列表展示走不含 `ruleJson` 的轻量投影，避免 3900 条源把 ~20MB JSON 常驻堆内存。 */
    fun observeAll(): Flow<List<Source>> =
        dao.observeAllSummaries().map { list -> list.map(SourceSummaryRow::toDomain) }

    fun observeByKind(kind: SourceKind): Flow<List<Source>> =
        dao.observeSummariesByKind(kind.name).map { list -> list.map(SourceSummaryRow::toDomain) }

    fun observeEnabled(kind: SourceKind): Flow<List<Source>> =
        dao.observeEnabledSummaries(kind.name).map { list -> list.map(SourceSummaryRow::toDomain) }

    fun observeEnabledUrls(kind: SourceKind): Flow<Set<String>> =
        dao.observeEnabledUrls(kind.name).map { it.toHashSet() }.distinctUntilChanged()

    suspend fun find(url: String): Source? = dao.find(url)?.toDomain()

    suspend fun count(kind: SourceKind): Int = dao.count(kind.name)

    suspend fun enabledCount(kind: SourceKind): Int = dao.enabledCount(kind.name)

    suspend fun setEnabled(url: String, enabled: Boolean) = dao.setEnabled(url, enabled)

    suspend fun setGroupEnabled(group: String, enabled: Boolean) = dao.setGroupEnabled(group, enabled)

    suspend fun delete(url: String) = dao.delete(url)

    suspend fun groups(kind: SourceKind): List<String> = dao.groups(kind.name)

    suspend fun import(stream: InputStream, onProgress: (Int) -> Unit = {}): ImportSummary =
        importer.import(stream, defaultEnabled = false, onProgress = onProgress)

    suspend fun import(text: String, onProgress: (Int) -> Unit = {}): ImportSummary =
        importer.import(text.byteInputStream(), defaultEnabled = false, onProgress = onProgress)

    /**
     * 从地址导入。先落临时文件再流式解析：20MB 的包不能先读成一个 String。
     */
    suspend fun importUrl(url: String, onProgress: (Int) -> Unit = {}): ImportSummary =
        withContext(Dispatchers.IO) {
            val temp = File.createTempFile("lektvo-source", ".json")
            try {
                fetcher.download(url, temp)
                temp.inputStream().use { importer.import(it, defaultEnabled = false, onProgress = onProgress) }
            } finally {
                temp.delete()
            }
        }

    /** 取出可用的书源（启用 + 规则可解析）。搜索是一次性动作，不需要持续观察。 */
    suspend fun enabledBookSources(): List<BookSource> =
        dao.listEnabled(SourceKind.BOOK.name).mapNotNull { entity ->
            SourceJson.decodeBookSource(entity.ruleJson)?.copy(
                enabled = entity.enabled,
                name = entity.name,
            )
        }

    suspend fun bookSource(url: String): BookSource? =
        dao.find(url)?.let { SourceJson.decodeBookSource(it.ruleJson) }

    suspend fun rssSource(url: String): com.lektvo.reader.domain.source.RssSource? =
        dao.find(url)?.let { SourceJson.decodeRssSource(it.ruleJson) }
}
