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
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.decodeToSequence
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 正文体检：不只看「能不能读」，还看**读到的内容是什么水平**。
 *
 * 指标：字数、是否有「下一页/本章未完」残留、是否夹广告（网址/站名）、
 * 是否自重复（同段文字出现两次，典型的翻页拼接错误或站点重复排版）。
 */
@RunWith(AndroidJUnit4::class)
class SourceQualityTest {

    private val args = InstrumentationRegistry.getArguments()
    private val pack = args.getString("pack") ?: "quality-pack.json"
    private val kw = args.getString("keyword") ?: "斗破苍穹"
    private val maxSources = args.getString("max")?.toIntOrNull() ?: 40

    @Test
    fun quality() {
        assumeTrue("维护工具：需 -e manual true 才执行", args.getString("manual") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, pack)
        check(file.exists()) { "源包不存在：${file.absolutePath}" }

        val engine = BookSourceEngine(
            HttpFetcher(
                HttpFetcher.defaultClient(),
                RequestLimiter(globalConcurrency = 6, defaultIntervalMs = 300),
                timeoutMs = 10_000,
                retries = 0,
            )
        )

        val sources = file.inputStream().use { stream ->
            SourceJson.json.decodeToSequence(stream, JsonElement.serializer())
                .mapNotNull { el ->
                    runCatching { SourceJson.json.decodeFromJsonElement(SourceJson.Dto.serializer(), el) }.getOrNull()
                }
                .mapNotNull { (SourceJson.classify(it) as? SourceJson.Classified.Book)?.source }
                .filter { it.searchUrl != null && !it.needsScript }
                .take(maxSources)
                .toList()
        }
        rows.append("体检 ${sources.size} 条，关键词《$kw》\n")
        rows.append("| 源 | 字数 | 续页规则 | 残留 | 广告 | 自重复 | 备注 |\n")
        rows.append("|---|---|---|---|---|---|---|\n")
        sources.forEach { source -> runBlocking { report(engine, source) } }
        File(context.filesDir, "quality-report.md").writeText(rows.toString())
        Log.i(TAG, rows.toString())
    }

    private val rows = StringBuilder()

    private suspend fun report(engine: BookSourceEngine, source: BookSource) {
        val name = source.name
        val hits = runCatching { engine.search(source, kw) }.getOrElse {
            row("$name|—|—|搜索失败：${FailureMessages.describe(it)}|—|—|") ; return
        }
        if (hits.isEmpty()) { row("$name|—|—|无结果|—|—|"); return }

        val toc = runCatching { engine.toc(source, hits.first().bookUrl) }.getOrElse {
            row("$name|—|—|目录失败：${FailureMessages.describe(it)}|—|—|"); return
        }
        if (toc.chapters.isEmpty()) { row("$name|—|—|0 章|—|—|"); return }

        // 取靠后的章节：第一章常是「序」或作者的话
        val index = minOf(3, toc.chapters.size - 1)
        val text = runCatching { engine.content(source, toc.chapters[index].url) }.getOrElse {
            row("$name|—|—|正文失败：${FailureMessages.describe(it)}|—|—|"); return
        }

        val nextRule = source.content.nextContentUrl
        val nextKind = when {
            nextRule == null -> "无"
            nextRule.startsWith("@js:") || nextRule.startsWith("<js>") -> "JS(不支持)"
            else -> nextRule.take(18)
        }
        val residue = listOf("下一页", "本章未完", "点击继续", "请点击").filter { text.contains(it) }
        val ads = listOf("http", "www.", "笔趣阁", "请记住", "手机版").filter { text.contains(it) }
        val dup = duplicated(text)
        row("$name|${text.length}|$nextKind|${residue.ifEmpty { listOf("—") }.joinToString()} | ${ads.ifEmpty { listOf("—") }.joinToString()}|${if (dup) "是" else "否"}|第 ${index + 1} 章/共 ${toc.chapters.size}")
    }

    /** 自重复：正文后半段与前半段高度重合，说明同一段被拼了两遍。 */
    private fun row(cells: String) {
        rows.append(cells.split('|').joinToString(" | ", prefix = "| ", postfix = " |").replace("| — |", "| — |"))
        rows.append('\n')
    }

    private fun duplicated(text: String): Boolean {
        if (text.length < 400) return false
        val half = text.length / 2
        val probe = text.take(60)
        return text.substring(half).contains(probe)
    }

    /** 粗略页数：正文里出现「下一页」分隔的痕迹 + 长度判断 */
    private fun estimatePages(text: String): Int = (text.length / 1800).coerceAtLeast(1)

    private companion object { const val TAG = "QUALITY" }
}
