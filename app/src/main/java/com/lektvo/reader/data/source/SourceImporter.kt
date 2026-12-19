package com.lektvo.reader.data.source

import com.lektvo.reader.data.db.SourceDao
import com.lektvo.reader.data.db.SourceEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.decodeToSequence
import java.io.InputStream

/** 导入结果（任务 4.3）：界面要能说清「进了多少、跳过多少、为什么」。 */
data class ImportSummary(
    val added: Int = 0,
    val updated: Int = 0,
    val needsScript: Int = 0,
    val unsupportedBookTypes: Int = 0,
    val unsupportedOther: Map<String, Int> = emptyMap(),
    val failed: Int = 0,
    val failureReasons: List<String> = emptyList(),
    /** 数组里一共读了多少条 */
    val total: Int = 0,
) {
    val imported: Int get() = added + updated

    val skipped: Int get() = unsupportedBookTypes + unsupportedOther.values.sum() + failed

    val isEmpty: Boolean get() = total == 0
}

/**
 * 源包导入（任务 4.1 ~ 4.3 / 4.6，design.md D8）。
 *
 * 三个约束：
 * 1. **流式**：用 `decodeToSequence` 逐条解码，20MB 包的峰值内存与条目数无关；
 * 2. **逐条提交**：取消时已写入的条目保留，不存在「半条记录」；
 * 3. **原文入库**：`ruleJson` 存这条记录的原始 JSON，调试面板要展示用户真正看到的内容。
 */
class SourceImporter(
    private val sourceDao: SourceDao,
    private val now: () -> Long = { System.currentTimeMillis() },
) {

    @OptIn(ExperimentalSerializationApi::class)
    suspend fun import(
        stream: InputStream,
        defaultEnabled: Boolean = false,
        onProgress: (Int) -> Unit = {},
    ): ImportSummary {
        val existing = sourceDao.allUrls().toHashSet()
        val unsupported = mutableMapOf<String, Int>()
        val failureReasons = mutableListOf<String>()

        var added = 0
        var updated = 0
        var needsScript = 0
        var unsupportedTypes = 0
        var failed = 0
        var total = 0

        val pending = ArrayList<SourceEntity>(BATCH_SIZE)
        suspend fun flushPending() {
            if (pending.isNotEmpty()) {
                val batch = pending.toList()
                pending.clear()
                sourceDao.upsertPreservingUserState(batch)
            }
        }

        val sequence = SourceJson.json.decodeToSequence(stream, JsonElement.serializer())
        try {
            for (element in sequence) {
                currentCoroutineContext().ensureActive()
                total++
                try {
                    val dto = SourceJson.json.decodeFromJsonElement(SourceJson.Dto.serializer(), element)
                    when (val classified = SourceJson.classify(dto)) {
                        is SourceJson.Classified.Book -> {
                            val entity = entityOf(classified.source, SourceJson.SourceKindHolder.BOOK, element, defaultEnabled, existing)
                            if (existing.add(entity.url)) added++ else updated++
                            if (classified.needsScript) needsScript++
                            pending += entity
                            if (pending.size >= BATCH_SIZE) flushPending()
                        }

                        is SourceJson.Classified.Rss -> {
                            val entity = entityOf(classified.source, SourceJson.SourceKindHolder.RSS, element, defaultEnabled, existing)
                            if (existing.add(entity.url)) added++ else updated++
                            if (classified.needsScript) needsScript++
                            pending += entity
                            if (pending.size >= BATCH_SIZE) flushPending()
                        }

                        is SourceJson.Classified.Unsupported -> {
                            // 「源类型不支持」与「根本不是源」分开计数：前者是已知能力边界，后者是坏数据
                            if (classified.reason.contains("源类型")) {
                                unsupportedTypes++
                            } else {
                                unsupported[classified.reason] = (unsupported[classified.reason] ?: 0) + 1
                            }
                        }

                        is SourceJson.Classified.Invalid -> {
                            failed++
                            if (failureReasons.size < MAX_REASONS) failureReasons += classified.reason
                        }
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    failed++
                    if (failureReasons.size < MAX_REASONS) {
                        failureReasons += "第 $total 条解析失败：${error.message ?: error::class.simpleName}"
                    }
                }
                onProgress(total)
            }
            flushPending()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                flushPending()
            }
            throw cancelled
        }

        return ImportSummary(
            added = added,
            updated = updated,
            needsScript = needsScript,
            unsupportedBookTypes = unsupportedTypes,
            unsupportedOther = unsupported,
            failed = failed,
            failureReasons = failureReasons,
            total = total,
        )
    }

    private fun entityOf(
        source: com.lektvo.reader.domain.source.BookSource,
        kind: SourceJson.SourceKindHolder,
        raw: JsonElement,
        defaultEnabled: Boolean,
        existing: Set<String>,
    ) = SourceEntity(
        url = source.url,
        kind = kind.kind.name,
        name = source.name,
        groupName = source.group,
        // 新源默认禁用：3900 条全启用会让第一次搜索直接超时（design D5）
        enabled = if (source.url in existing) source.enabled else defaultEnabled,
        needsScript = source.needsScript,
        ruleJson = raw.toString(),
        lastImportedAt = now(),
    )

    private fun entityOf(
        source: com.lektvo.reader.domain.source.RssSource,
        kind: SourceJson.SourceKindHolder,
        raw: JsonElement,
        defaultEnabled: Boolean,
        existing: Set<String>,
    ) = SourceEntity(
        url = source.url,
        kind = kind.kind.name,
        name = source.name,
        groupName = source.group,
        enabled = if (source.url in existing) source.enabled else defaultEnabled,
        needsScript = source.needsScript,
        ruleJson = raw.toString(),
        lastImportedAt = now(),
    )

    companion object {
        private const val MAX_REASONS = 5
        private const val BATCH_SIZE = 128
    }
}
