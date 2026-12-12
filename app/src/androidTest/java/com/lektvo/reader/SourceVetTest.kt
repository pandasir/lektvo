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
import com.lektvo.reader.domain.source.SourceBook
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.decodeToSequence
import kotlinx.serialization.json.put
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Collections

/**
 * 源选优：把源包里**今天真的能搜到书**的源筛出来，输出可直接导入的 JSON。
 *
 * 跑在设备上（目标站点只对手机网络可达）。
 * ```
 * adb shell "run-as com.lektvo.reader sh -c 'base64 -d > cache/vet-pack.json'" < <(base64 -i pack.json)
 * adb shell am instrument -w \
 *   -e class com.lektvo.reader.SourceVetTest \
 *   -e pack vet-pack.json -e keyword 斗破苍穹 -e targetPass 40 \
 *   com.lektvo.reader.test/androidx.test.runner.AndroidJUnitRunner
 * adb exec-out run-as com.lektvo.reader cat files/vet-report.json > report.json
 * adb exec-out run-as com.lektvo.reader cat files/vet-passed.json > passed.json
 * ```
 */
@RunWith(AndroidJUnit4::class)
class SourceVetTest {

    private val args = InstrumentationRegistry.getArguments()
    /** 多个关键词按顺序尝试：keyword / keyword2 / keyword3 */
    private val keywords: List<String> = listOfNotNull(
        args.getString("keyword"),
        args.getString("keyword2"),
        args.getString("keyword3"),
    ).map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("斗破苍穹") }
    private val keyword = keywords.first()
    private val pack = args.getString("pack") ?: "vet-pack.json"
    private val targetPass = args.getString("targetPass")?.toIntOrNull() ?: 40
    private val minChars = args.getString("minChars")?.toIntOrNull() ?: 300
    private val budgetSec = args.getString("budgetSec")?.toIntOrNull() ?: 1_200
    private val window = args.getString("window")?.toIntOrNull() ?: 12
    /** 1 = 只验首章；3 = 验前三章可连读 */
    private val deepChapters = args.getString("deepChapters")?.toIntOrNull() ?: 1

    private data class Pass(
        val name: String,
        val host: String,
        val hits: Int,
        val chapters: Int,
        val chars: Int,
        val raw: JsonElement,
    )

    private data class Fail(val name: String, val stage: String, val reason: String)

    @Test
    fun vet() = runBlocking<Unit> {
        assumeTrue("维护工具：需 -e manual true 才执行", args.getString("manual") == "true")

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, pack)
        assertTrue("源包不存在：${file.absolutePath}", file.exists())

        val engine = BookSourceEngine(
            HttpFetcher(
                HttpFetcher.defaultClient(),
                RequestLimiter(globalConcurrency = 6, defaultIntervalMs = 300),
                timeoutMs = 8_000,
                retries = 0,
            )
        )

        val candidates = file.inputStream().use { stream ->
            SourceJson.json.decodeToSequence(stream, JsonElement.serializer())
                .mapNotNull { element ->
                    runCatching {
                        element to SourceJson.json.decodeFromJsonElement(SourceJson.Dto.serializer(), element)
                    }.getOrNull()
                }
                .mapNotNull { (element, dto) ->
                    (SourceJson.classify(dto) as? SourceJson.Classified.Book)
                        ?.let { element to it.source }
                }
                .filter { (_, source) ->
                    source.searchUrl != null && !source.needsScript &&
                        !source.search.bookList.isNullOrBlank() &&
                        !source.toc.chapterList.isNullOrBlank() &&
                        !source.content.content.isNullOrBlank()
                }
                .toList()
        }
        Log.i(TAG, "包 $pack：候选 ${candidates.size} 条（启用/无脚本/三段规则齐全），关键词 ${keywords.joinToString("/")}，连读 ${deepChapters} 章，目标 $targetPass 条通过")

        val passed = Collections.synchronizedList(mutableListOf<Pass>())
        val failed = Collections.synchronizedList(mutableListOf<Fail>())
        val startedAt = System.currentTimeMillis()

        outer@ for (batch in candidates.chunked(window)) {
            if (passed.size >= targetPass) break
            if ((System.currentTimeMillis() - startedAt) / 1000 > budgetSec) {
                Log.i(TAG, "预算 $budgetSec s 用尽，提前停止")
                break
            }
            val results = batch.map { (element, source) ->
                async {
                    when (val outcome = probe(engine, source)) {
                        is Pass -> passed.add(outcome.copy(raw = element))
                        is Fail -> failed.add(outcome)
                    }
                }
            }.awaitAll()
            if (results.isEmpty()) break
        }

        val elapsed = (System.currentTimeMillis() - startedAt) / 1000
        val expected = candidates.size.coerceAtMost(passed.size + failed.size)
        writeReport(context.filesDir, passed.toList(), failed.toList(), elapsed, candidates.size)
        Log.i(TAG, "完成：检查 ${passed.size + failed.size} 条，通过 ${passed.size}，用时 ${elapsed}s")
    }

    private suspend fun probe(engine: BookSourceEngine, source: BookSource): Any {
        var lastFail: Fail? = null
        var found: List<SourceBook>? = null
        for (kw in keywords) {
            val attempt = try {
                engine.search(source, kw)
            } catch (e: Exception) {
                lastFail = Fail(source.name, "搜索", FailureMessages.describe(e))
                null
            }
            if (attempt != null && attempt.isNotEmpty()) {
                found = attempt
                break
            }
            lastFail = Fail(source.name, "搜索", "无结果")
        }
        val hits = found ?: return lastFail ?: Fail(source.name, "搜索", "无结果")
        val book = hits.first()

        val toc = try {
            engine.toc(source, book.bookUrl)
        } catch (e: Exception) {
            return Fail(source.name, "目录", FailureMessages.describe(e))
        }
        if (toc.chapters.isEmpty()) return Fail(source.name, "目录", "0 章")

        val text = try {
            engine.content(source, toc.chapters.first().url)
        } catch (e: Exception) {
            return Fail(source.name, "正文", FailureMessages.describe(e))
        }
        if (text.length < minChars) return Fail(source.name, "正文", "仅 ${text.length} 字")

        // 连读校验：目录顺序与逐章正文都得立得住，避免「只有第一章能读」
        for (index in 1 until minOf(deepChapters, toc.chapters.size)) {
            val next = try {
                engine.content(source, toc.chapters[index].url)
            } catch (e: Exception) {
                return Fail(source.name, "正文", "第 ${index + 1} 章：" + FailureMessages.describe(e))
            }
            if (next.length < minChars) return Fail(source.name, "正文", "第 ${index + 1} 章仅 ${next.length} 字")
        }

        return Pass(
            name = source.name,
            host = source.origin,
            hits = hits.size,
            chapters = toc.chapters.size,
            chars = text.length,
            raw = kotlinx.serialization.json.JsonNull,
        )
    }

    private fun writeReport(dir: File, passed: List<Pass>, failed: List<Fail>, elapsed: Long, total: Int) {
        val passedJson = buildJsonArray {
            passed.forEach { add(it.raw) }
        }
        File(dir, "vet-passed.json").writeText(passedJson.toString())

        val report = buildJsonObject {
            put("pack", pack)
            put("keyword", keyword)
            put("candidates", total)
            put("checked", passed.size + failed.size)
            put("passed", passed.size)
            put("elapsedSec", elapsed)
            put("passes", buildJsonArray {
                passed.forEach {
                    add(buildJsonObject {
                        put("name", it.name); put("host", it.host)
                        put("hits", it.hits); put("chapters", it.chapters); put("chars", it.chars)
                    })
                }
            })
            put("stages", buildJsonObject {
                failed.groupingBy { it.stage }.eachCount().forEach { (k, v) -> put(k, JsonPrimitive(v)) }
            })
            put("reasons", buildJsonObject {
                failed.groupingBy { it.reason.substringBefore('，').substringBefore('（') }
                    .eachCount().entries.sortedByDescending { it.value }
                    .forEach { (k, v) -> put(k, JsonPrimitive(v)) }
            })
            put("failures", buildJsonArray {
                failed.forEach {
                    add(buildJsonObject {
                        put("name", it.name); put("stage", it.stage); put("reason", it.reason)
                    })
                }
            })
        }
        File(dir, "vet-report.json").writeText(report.toString())

        Log.i(TAG, "通过清单：" + passed.joinToString("，") { "${it.name}(${it.hits}/${it.chapters}/${it.chars})" })
        Log.i(TAG, "阶段分布：" + failed.groupingBy { it.stage }.eachCount())
        Log.i(TAG, "失败原因：" + failed.groupingBy { it.reason.substringBefore('，').substringBefore('（') }
            .eachCount().entries.sortedByDescending { it.value }.take(8).joinToString("，") { "${it.key} ${it.value}" })
    }

    private companion object {
        const val TAG = "VET"
    }
}
