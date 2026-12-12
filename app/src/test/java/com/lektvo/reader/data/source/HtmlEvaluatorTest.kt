package com.lektvo.reader.data.source

import com.lektvo.reader.domain.source.Action
import com.lektvo.reader.domain.source.RuleDefaults
import com.lektvo.reader.domain.source.RuleParser
import com.lektvo.reader.domain.source.Term
import com.lektvo.reader.domain.source.ValueRule
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 任务 3.1 / 3.2 / 3.6：用本地保存的真实形态页面断言抽取结果。
 *
 * 三个样本模仿的是笔趣阁一类的实际结构（搜索结果页 / 目录页 / 正文页），
 * 用来锁住「选择器 + 取值 + 管道 + 清洗」的联合行为，而不是单测每个函数。
 */
class HtmlEvaluatorTest {

    private fun evaluator(name: String, vars: Map<String, String> = emptyMap()) =
        HtmlEvaluator(Jsoup.parse(readSample(name)), vars)

    private fun readSample(name: String): String {
        val file = listOf(
            File("src/test/resources/html/$name"),
            File("app/src/test/resources/html/$name"),
        ).first { it.exists() }
        return file.readText()
    }

    // ---------------------------------------------------------------- 3.1 列表与取值

    @Test
    fun searchPageExtractsBookList() {
        val evaluator = evaluator("search.html")
        val items = evaluator.evaluateList(RuleParser.parseList("div.result-list > div"))
        assertEquals(2, items.size)

        val nameRule = RuleParser.parseValue("h3 a@text", RuleDefaults.TITLE)
        assertEquals("斗破苍穹", HtmlEvaluator(documentOf(items[0])).evaluateValue(nameRule, items[0]))

        val linkRule = RuleParser.parseValue("h3 a@href", RuleDefaults.LINK)
        assertEquals("/book/1/", evaluator.evaluateValue(linkRule, items[0]))

        val authorRule = RuleParser.parseValue("span.author@text", RuleDefaults.TITLE)
        assertEquals("天蚕土豆", evaluator.evaluateValue(authorRule, items[0]))
    }

    @Test
    fun tocPageAndBareHrefRule() {
        val evaluator = evaluator("toc.html")
        val chapters = evaluator.evaluateList(RuleParser.parseList("#list dd"))
        assertEquals(3, chapters.size)

        val titleRule = RuleParser.parseValue("a@text", RuleDefaults.TITLE)
        assertEquals("第一章 陨落的天才", evaluator.evaluateValue(titleRule, chapters[0]))

        // 真实源里 613 条这么写：裸 href = 当前元素的 href 属性。
        // 前提是列表规则已经指到 <a>（语料里 `#list dd a`、`.chapter li a` 都是这个配对）
        val anchors = evaluator.evaluateList(RuleParser.parseList("#list dd a"))
        val urlRule = RuleParser.parseValue("href", RuleDefaults.LINK)
        assertEquals("/book/1/1.html", evaluator.evaluateValue(urlRule, anchors[0]))

        val textNodesRule = RuleParser.parseValue("a@textNodes", RuleDefaults.TITLE)
        assertEquals("第一章 陨落的天才", evaluator.evaluateValue(textNodesRule, chapters[0]))
    }

    @Test
    fun contentPageUsesHtmlThenCleaner() {
        val evaluator = evaluator("content.html")
        val rule = RuleParser.parseValue("#content@html", RuleDefaults.CONTENT)
        val raw = evaluator.evaluateValue(rule)

        assertTrue(raw.contains("斗之力"))
        assertFalse("取 html 时必须先摘掉脚本", raw.contains("var ad"))

        val text = ContentCleaner.clean(raw)
        assertTrue(text.contains("斗之力，三段！"))
        assertTrue(text.contains("测验魔石碑"))
        assertFalse("站点地址行应被丢弃", text.contains("www.example.com"))
        assertFalse("追更提示应被丢弃", text.contains("本章未完"))
        assertFalse("章末标记应被丢弃", text.contains("本章完"))
        // 段落之间保留一个空行，供排版层做段距
        assertTrue(text.contains("\n\n"))
        assertFalse(ContentCleaner.tooShort(text))
    }

    @Test
    fun pipesApplyAfterExtraction() {
        val evaluator = evaluator("toc.html")
        val chapter = evaluator.evaluateList(RuleParser.parseList("#list dd")).first()
        // 去掉「第X章 」前缀
        val rule = RuleParser.parseValue("a@text##^第.+?章\\s*##", RuleDefaults.TITLE)
        assertEquals("陨落的天才", evaluator.evaluateValue(rule, chapter))
    }

    @Test
    fun attributeAndOwnTextActions() {
        val doc = Jsoup.parse("""<div class="x" data-id="42">  外层 <b>内层</b> </div>""")
        val evaluator = HtmlEvaluator(doc)

        val attr = ValueRule(
            groups = listOf(listOf(Term.Css(".x", Action.Attr("data-id")))),
            join = com.lektvo.reader.domain.source.Join.SINGLE,
            pipes = emptyList(),
            needsScript = false,
        )
        assertEquals("42", evaluator.evaluateValue(attr))

        val own = ValueRule(
            groups = listOf(listOf(Term.Css(".x", Action.OwnText))),
            join = com.lektvo.reader.domain.source.Join.SINGLE,
            pipes = emptyList(),
            needsScript = false,
        )
        assertEquals("外层", evaluator.evaluateValue(own).trim())
    }

    @Test
    fun andConcatenatesAndOrTakesFirstNonEmpty() {
        val evaluator = evaluator("search.html")
        val first = evaluator.evaluateList(RuleParser.parseList(".result-item")).first()

        val and = RuleParser.parseValue("h3 a@text&&span.author@text")
        assertEquals("斗破苍穹\n天蚕土豆", evaluator.evaluateValue(and, first))

        val orMiss = RuleParser.parseValue("span.missing@text||span.author@text")
        assertEquals("天蚕土豆", evaluator.evaluateValue(orMiss, first))
    }

    @Test
    fun scriptOnlyRuleYieldsNothing() {
        val evaluator = evaluator("search.html")
        val rule = RuleParser.parseValue("@js:java.ajax(url)")
        assertEquals("", evaluator.evaluateValue(rule))
    }

    @Test
    fun emptyListRuleMeansCurrentNode() {
        val evaluator = evaluator("search.html")
        assertEquals(1, evaluator.evaluateList(RuleParser.parseList("")).size)
    }

    @Test
    fun legadoIndexSyntaxSelectsByPosition() {
        val evaluator = evaluator("toc.html")
        // #list dd 的第 0 个 / 第 2 个 / 倒数第 1 个
        assertEquals(1, evaluator.evaluateList(RuleParser.parseList("#list dd.0")).size)
        // 下标写在选择器链末尾（真实源的写法），不是夹在 CSS 中间
        assertEquals(
            "第一章 陨落的天才",
            evaluator.evaluateValue(RuleParser.parseValue("#list dd.0@text")),
        )
        assertEquals(
            "第三章 客人",
            evaluator.evaluateValue(RuleParser.parseValue("#list dd.-1@text")),
        )
        // 排除写法：跳过第 0 个，保留其余两章
        assertEquals(2, evaluator.evaluateList(RuleParser.parseList("#list dd!0")).size)
        // 区间写法：前两个结果项（换到搜索结果页）
        val searchPage = evaluator("search.html")
        assertEquals(2, searchPage.evaluateList(RuleParser.parseList("div.result-item.0:1")).size)
    }

    @Test
    fun unsupportedSelectorSyntaxIsReportedInChinese() {
        val evaluator = evaluator("search.html")
        val failure = runCatching {
            evaluator.evaluateList(RuleParser.parseList("div["))
        }.exceptionOrNull()
        assertTrue("应转成 SourceFailure.BadRule，实际 $failure", failure is SourceFailure.BadRule)

        val message = com.lektvo.reader.data.source.FailureMessages.describe(failure!!)
        assertTrue(message.contains("不支持"))
        assertFalse("不能把英文异常直接透给用户", message.contains("unexpected token"))
    }

    // ---------------------------------------------------------------- 3.2 JSON

    @Test
    fun jsonLookupForms() {
        val json = """
            {"data":{"list":[{"name":"甲","url":"/a"},{"name":"乙","url":"/b"}],"total":2}}
        """.trimIndent()
        val evaluator = HtmlEvaluator(Jsoup.parse("<html><body></body></html>"), rawBody = json)

        assertEquals("甲", evaluator.evaluateValue(RuleParser.parseValue("$.data.list[0].name")))
        assertEquals("/b", evaluator.evaluateValue(RuleParser.parseValue("$.data.list[1].url")))
        assertEquals("2", evaluator.evaluateValue(RuleParser.parseValue("$.data.total")))
        assertEquals("", evaluator.evaluateValue(RuleParser.parseValue("$.data.missing")))
    }

    @Test
    fun jsonPathRejectsRecursiveAndFilters() {
        assertEquals(null, com.lektvo.reader.domain.source.JsonRule.parsePath("$..name"))
        assertEquals(null, com.lektvo.reader.domain.source.JsonRule.parsePath("$.list[?(@.x==1)].name"))
        assertEquals(listOf("data", "list", "0", "name"), com.lektvo.reader.domain.source.JsonRule.parsePath("$.data.list[0].name"))
        assertEquals(listOf("name"), com.lektvo.reader.domain.source.JsonRule.parsePath("@json:name"))
    }

    // ---------------------------------------------------------------- 3.6 清洗

    @Test
    fun cleanerCollapsesBlankLinesAndTrimsTail() {
        val raw = "第一段\r\n\r\n\r\n\r\n第二段\n请记住本站域名 abc.com\n"
        assertEquals("第一段\n\n第二段", ContentCleaner.clean(raw))
    }

    @Test
    fun cleanerMarksEmptyContentAsTooShort() {
        assertTrue(ContentCleaner.tooShort(""))
        assertTrue(ContentCleaner.tooShort("广告"))
        assertFalse(ContentCleaner.tooShort("这是一段足够长的正文内容，用来判断是否过短。"))
    }

    private fun documentOf(element: org.jsoup.nodes.Element): org.jsoup.nodes.Document =
        Jsoup.parse(element.outerHtml())
}
