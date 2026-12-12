package com.lektvo.reader.domain.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * 任务 2.7：把真实源里的全部规则灌进解析器。
 *
 * 语料来自 aoaostar 的实时源包（3907 条源）里 10 个核心字段去重后的 4629 条规则原文，
 * 存在 `src/test/resources/legado-rules-corpus.json`。这里不做语义断言，只保证：
 * 1. 任何一条真实规则都不会让解析器抛异常；
 * 2. 支持率的量级不塌（塌了说明解析器被改坏了）；
 * 3. 脚本标记确实生效。
 */
class RuleCorpusTest {

    private val corpus: Map<String, List<String>> by lazy { loadCorpus() }

    @Test
    fun everyRealRuleParsesWithoutThrowing() {
        var checked = 0
        corpus.forEach { (field, rules) ->
            rules.forEach { raw ->
                checked++
                val outcome = runCatching {
                    if (isListField(field)) {
                        RuleParser.parseList(raw)
                    } else {
                        RuleParser.parseValue(raw, defaultActionFor(field))
                    }
                }
                assertTrue("解析抛出异常：$field -> $raw (${outcome.exceptionOrNull()})", outcome.isSuccess)
            }
        }
        assertTrue("语料太小，检查是否漏了 fixture", checked > 4000)
    }

    @Test
    fun supportedShareStaysAboveFloor() {
        val summary = mutableListOf<String>()
        var totalUsable = 0
        var totalChecked = 0

        for ((field, rules) in corpus) {
            var usable = 0
            var scripted = 0
            var unsupported = 0
            for (raw in rules) {
                if (isListField(field)) {
                    val rule = RuleParser.parseList(raw)
                    if (rule.needsScript) scripted++
                    if (rule.isUsable) usable++ else unsupported++
                } else {
                    val rule = RuleParser.parseValue(raw, defaultActionFor(field))
                    if (rule.needsScript) scripted++
                    if (rule.isUsable) usable++ else unsupported++
                }
            }
            totalUsable += usable
            totalChecked += rules.size
            summary += "$field: ${rules.size} 条，可用 $usable，需脚本 $scripted，不支持 $unsupported"
        }

        summary.forEach { println(it) }
        println("合计：$totalChecked 条规则，可用 $totalUsable (${totalUsable * 100 / totalChecked}%)")

        // 目录链接里 613 条是裸 href，必须接近全量可用；这条断言防的是「把裸规则当选择器」的回归
        val chapterUrl = corpus.getValue("ruleToc.chapterUrl")
        val chapterUrlUsable = chapterUrl.count { RuleParser.parseValue(it, RuleDefaults.LINK).isUsable }
        assertTrue(
            "目录链接规则可用率过低：$chapterUrlUsable/${chapterUrl.size}",
            chapterUrlUsable * 100 >= chapterUrl.size * 85,
        )

        // 整体可用率下限：解析器退化到「大半规则不认识」时立刻失败
        assertTrue(
            "整体可用率过低：$totalUsable/$totalChecked",
            totalUsable * 100 >= totalChecked * 70,
        )

        // 脚本识别必须真的命中，否则「需要脚本」标记形同虚设
        val scriptedAnywhere = corpus.values.sumOf { rules ->
            rules.count { raw ->
                raw.contains("<js>", ignoreCase = true) &&
                    (RuleParser.parseValue(raw).needsScript || RuleParser.parseList(raw).needsScript)
            }
        }
        assertTrue("脚本规则一条也没识别出来", scriptedAnywhere > 0)
    }

    @Test
    fun everyUnsupportedRuleIsGenuinelyScriptBased() {
        // 不支持的写法只应该是「必须执行脚本才能求值」：解析器不该把普通规则判死
        val suspicious = mutableListOf<String>()
        corpus.forEach { (field, rules) ->
            for (raw in rules) {
                val rejected = if (isListField(field)) {
                    !RuleParser.parseList(raw).isUsable
                } else {
                    !RuleParser.parseValue(raw, defaultActionFor(field)).isUsable
                }
                if (!rejected) continue
                val legitimatelyScripted = raw.contains("<js>", ignoreCase = true) ||
                    raw.contains("@js:", ignoreCase = true) ||
                    raw.contains("%%") ||
                    raw.trimStart().startsWith("//") ||
                    raw.contains("@XPath", ignoreCase = true)
                if (!legitimatelyScripted) suspicious += "$field -> $raw"
            }
        }
        assertTrue("这些规则不支持但没有脚本/XPath 特征：${suspicious.take(10)}", suspicious.isEmpty())
    }

    @Test
    fun urlTemplatesFromRealSourcesExpandSafely() {
        var checked = 0
        val vars = mapOf("key" to "斗破苍穹", "page" to "2", "bookName" to "斗破", "url" to "https://x.com/a")
        corpus.values.flatten().filter { it.contains("{{") }.forEach { raw ->
            checked++
            val expanded = runCatching { TemplateExpander.expand(raw, vars) }
            assertTrue("模板展开抛异常：$raw", expanded.isSuccess)
        }
        assertTrue("语料里没有模板规则，fixture 可能不对", checked > 0)
    }

    private fun loadCorpus(): Map<String, List<String>> {
        val file = File("src/test/resources/legado-rules-corpus.json")
        val actual = if (file.exists()) file else File("app/src/test/resources/legado-rules-corpus.json")
        assertTrue("找不到语料文件：${actual.absolutePath}", actual.exists())
        val root = Json.parseToJsonElement(actual.readText()) as JsonObject
        return root.mapValues { (_, value) ->
            (value as JsonArray).map { it.jsonPrimitive.content }
        }
    }

    private fun isListField(field: String) = field.endsWith("bookList") || field.endsWith("chapterList")

    private fun defaultActionFor(field: String): Action = when {
        field.endsWith("bookUrl") || field.endsWith("chapterUrl") || field.endsWith("nextContentUrl") ->
            RuleDefaults.LINK

        field.endsWith("name") || field.endsWith("author") || field.endsWith("intro") ->
            RuleDefaults.TITLE

        else -> RuleDefaults.CONTENT
    }
}
