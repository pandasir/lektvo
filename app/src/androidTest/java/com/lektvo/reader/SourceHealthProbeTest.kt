package com.lektvo.reader

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lektvo.reader.data.source.BookSourceEngine
import com.lektvo.reader.data.source.FailureMessages
import com.lektvo.reader.data.source.HttpFetcher
import com.lektvo.reader.data.source.RequestLimiter
import com.lektvo.reader.data.source.SourceJson
import com.lektvo.reader.domain.source.BookSource
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.decodeToSequence
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 任务 9.1：30 条真实源的全链路探测（在**设备**上跑，用手机的网络）。
 *
 * 为什么必须是 instrumentation：中文关键词写在代码里，不依赖 adb 注入；
 * 而目标站点只对手机网络可达。
 *
 * 用法：
 * ```
 * adb push <pack.json> 不需要 —— 测试自己下载源包
 * ./gradlew :app:installDebugAndroidTest
 * adb shell am instrument -w \
 *   -e class com.lektvo.reader.SourceHealthProbeTest \
 *   -e packUrl https://legado.aoaostar.com/sources/4dc410d1.json \
 *   -e keyword 斗破苍穹 -e limit 30 \
 *   com.lektvo.reader.test/androidx.test.runner.AndroidJUnitRunner
 *
 * # 只看结果
 * adb logcat -d -s HEALTH
 * ```
 * 通过率与失败分布由测试打印成 markdown 表格，直接贴进 docs/legado-sources.md。
 */
@RunWith(AndroidJUnit4::class)
class SourceHealthProbeTest {

    private val args = InstrumentationRegistry.getArguments()
    private val keyword = args.getString("keyword") ?: "斗破苍穹"
    private val packUrl = args.getString("packUrl")
        ?: "https://legado.aoaostar.com/sources/4dc410d1.json"
    private val limit = args.getString("limit")?.toIntOrNull() ?: 30
    private val requireLive = args.getString("requireLive") == "true"

    private data class Row(
        val name: String,
        val stage: String,
        val detail: String,
        val ms: Long,
    )

    @Test
    fun probeThirtySources() {
        assumeTrue("维护工具：需 -e manual true 才执行", args.getString("manual") == "true")

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fetcher = HttpFetcher(
            HttpFetcher.defaultClient(),
            RequestLimiter(globalConcurrency = 6, defaultIntervalMs = 300),
            timeoutMs = 8_000,
            retries = 0,
        )
        val engine = BookSourceEngine(fetcher)

        val packFile = File(context.cacheDir, "health-pack.json")
        if (!packFile.exists() || packFile.length() == 0L) {
            HttpFetcher(HttpFetcher.defaultClient()).let { downloader ->
                kotlinx.coroutines.runBlocking { downloader.download(packUrl, packFile) }
            }
        }
        Log.i(TAG, "源包 ${packFile.length() / 1024}KB，关键词《$keyword》，上限 $limit")

        val candidates = packFile.inputStream().use { stream ->
            SourceJson.json.decodeToSequence(stream, JsonElement.serializer())
                .mapNotNull { element ->
                    runCatching {
                        SourceJson.json.decodeFromJsonElement(SourceJson.Dto.serializer(), element)
                    }.getOrNull()
                }
                .map { SourceJson.classify(it) }
                .filterIsInstance<SourceJson.Classified.Book>()
                .map { it.source }
                .filter { it.isProbeable() }
                .take(limit)
                .toList()
        }
        Log.i(TAG, "候选源 ${candidates.size} 条（已启用/无脚本/三段规则齐全）")

        val rows = candidates.map { source -> kotlinx.coroutines.runBlocking { probe(engine, source) } }

        report(rows)
        val passed = rows.count { it.stage == "通过" }
        Log.i(TAG, "通过 $passed/${rows.size}")
        if (requireLive) {
            assertTrue("需要至少 1 条源跑通全链路，实际 $passed/${rows.size}", passed >= 1)
        }
    }

    private fun BookSource.isProbeable(): Boolean =
        searchUrl != null &&
            !needsScript &&
            !search.bookList.isNullOrBlank() &&
            !toc.chapterList.isNullOrBlank() &&
            !content.content.isNullOrBlank()

    private suspend fun probe(engine: BookSourceEngine, source: BookSource): Row {
        val started = System.currentTimeMillis()
        val search = runCatching { engine.search(source, keyword) }
        val hits = search.getOrNull()
        if (hits == null) {
            return Row(source.name, "搜索失败", FailureMessages.describe(search.exceptionOrNull()!!), elapsed(started))
        }
        if (hits.isEmpty()) {
            return Row(source.name, "搜索无结果", "0 条", elapsed(started))
        }

        val book = hits.first()
        val toc = runCatching { engine.toc(source, book.bookUrl) }
        if (toc.isFailure) {
            return Row(source.name, "目录失败", FailureMessages.describe(toc.exceptionOrNull()!!), elapsed(started))
        }
        val chapters = toc.getOrThrow().chapters
        if (chapters.isEmpty()) return Row(source.name, "目录为空", "0 章", elapsed(started))

        val content = runCatching { engine.content(source, chapters.first().url) }
        if (content.isFailure) {
            return Row(source.name, "正文失败", FailureMessages.describe(content.exceptionOrNull()!!), elapsed(started))
        }
        val chars = content.getOrThrow().length
        return Row(source.name, "通过", "${hits.size} 结果 / ${chapters.size} 章 / 首章 $chars 字", elapsed(started))
    }

    private fun elapsed(started: Long) = System.currentTimeMillis() - started

    /** 打印成 markdown，便于直接贴进文档；同时按阶段统计。 */
    private fun report(rows: List<Row>) {
        val stageCounts = rows.groupingBy { it.stage }.eachCount()
        Log.i(TAG, "| # | 源 | 阶段 | 详情 | 耗时 |")
        Log.i(TAG, "|---|---|---|---|---|")
        rows.forEachIndexed { index, row ->
            Log.i(TAG, "| ${index + 1} | ${row.name} | ${row.stage} | ${row.detail} | ${row.ms}ms |")
        }
        Log.i(TAG, "阶段分布：" + stageCounts.entries.joinToString("，") { "${it.key} ${it.value}" })

        // 失败原因聚合：按文案前缀归并，便于看主要矛盾
        val reasons = rows.filter { it.stage != "通过" }
            .groupingBy { it.detail.substringBefore('，').substringBefore('（') }
            .eachCount()
            .entries.sortedByDescending { it.value }
        Log.i(TAG, "失败原因 Top：" + reasons.take(6).joinToString("，") { "${it.key} ${it.value}" })
    }

    private companion object {
        const val TAG = "HEALTH"
    }
}
