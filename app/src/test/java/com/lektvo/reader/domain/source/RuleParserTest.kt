package com.lektvo.reader.domain.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 任务 2.1 ~ 2.5：规则解析的边界用例。
 *
 * 这里的每条断言都对应真实源里的一个写法（统计见 docs/legado-sources.md），
 * 不是凭空构造的例子。
 */
class RuleParserTest {

    // ---------------------------------------------------------------- 2.1 默认值

    @Test
    fun blankRuleUsesFieldDefault() {
        val title = RuleParser.parseValue(null, RuleDefaults.TITLE)
        assertEquals(Term.Css("", Action.Text), title.groups.single().single())
        assertTrue(title.isUsable)

        val link = RuleParser.parseValue("  ", RuleDefaults.LINK)
        assertEquals(Term.Css("", Action.Attr("href")), link.groups.single().single())

        val content = RuleParser.parseValue("", RuleDefaults.CONTENT)
        assertEquals(Term.Css("", Action.Text), content.groups.single().single())

        // 列表规则为空 = 当前节点自身，用于「单条目」页面
        val list = RuleParser.parseList("")
        assertEquals("", list.selector)
        assertTrue(list.isUsable)
    }

    // ---------------------------------------------------------------- 2.2 取值写法

    @Test
    fun bareAttributeNameTargetsCurrentElement() {
        // 613 条真实源把 chapterUrl 写成裸的 href
        val rule = RuleParser.parseValue("href")
        assertEquals(Term.Css("", Action.Attr("href")), rule.groups.single().single())

        val text = RuleParser.parseValue("text")
        assertEquals(Term.Css("", Action.Text), text.groups.single().single())
    }

    @Test
    fun selectorWithAction() {
        assertEquals(
            Term.Css("a", Action.Attr("href")),
            RuleParser.parseValue("a@href").groups.single().single(),
        )
        assertEquals(
            Term.Css("h1.title", Action.TextNodes),
            RuleParser.parseValue("h1.title@textNodes").groups.single().single(),
        )
        assertEquals(
            Term.Css("#x a", Action.Attr("data-id")),
            RuleParser.parseValue("#x a@data-id").groups.single().single(),
        )
        assertEquals(
            Term.Css("", Action.Html),
            RuleParser.parseValue("@html").groups.single().single(),
        )
        // 选择器里的 @ 是级联：`a@b@href` = 「a 里的 b」的 href
        assertEquals(
            Term.Css("a b", Action.Attr("href")),
            RuleParser.parseValue("a@b@href").groups.single().single(),
        )
    }

    @Test
    fun cssPrefixAndEscapePrefix() {
        assertEquals(
            Term.Css("div#list", Action.Text),
            RuleParser.parseValue("@CSS:div#list@text").groups.single().single(),
        )
        assertEquals(
            Term.Css(".book_name", Action.Attr("href")),
            RuleParser.parseValue("@@.book_name@href").groups.single().single(),
        )
    }

    @Test
    fun jsonPathRule() {
        val rule = RuleParser.parseValue("$.data.list[0].name")
        assertEquals(Term.Json("$.data.list[0].name"), rule.groups.single().single())

        val prefixed = RuleParser.parseValue("@json:data.name")
        assertEquals(Term.Json("data.name"), prefixed.groups.single().single())
    }

    @Test
    fun listRuleKeepsSelectorOnly() {
        assertEquals("div.result-list > div", RuleParser.parseList("div.result-list > div").selector)
        // 列表规则里的 @ 是级联选择，不是属性
        assertEquals("#list dd a", RuleParser.parseList("#list dd@a").selector)
        assertEquals("#list dd a", RuleParser.parseList("id.list@tag.dd@a").selector)
        assertEquals(".catalog li a", RuleParser.parseList("class.catalog@li@tag.a").selector)
        assertEquals(".bookbox", RuleParser.parseList("class.bookbox").selector)
        assertEquals("#content", RuleParser.parseList("id.content").selector)
        assertEquals(Term.Css(".title", Action.Text), RuleParser.parseValue("class.title@text").groups.single().single())
        assertEquals("id.content", RuleParser.parseList("@CSS:id.content").selector)
        assertTrue(RuleParser.parseList("div.item").isUsable)
    }

    @Test
    fun xpathIsMarkedUnsupported() {
        val rule = RuleParser.parseValue("//div[@id='list']")
        assertFalse(rule.isUsable)
        assertTrue(rule.unsupported != null)
        assertNull(rule.unsupported!!.reason.takeIf { it.isBlank() })

        assertFalse(RuleParser.parseList("@XPath://div").isUsable)
    }

    // ---------------------------------------------------------------- 2.3 正则管道

    @Test
    fun singlePipe() {
        val rule = RuleParser.parseValue("a@text##\\s+##")
        val pipe = rule.pipes.single()
        assertEquals("\\s+", pipe.pattern)
        assertEquals("", pipe.replacement)
        assertFalse(pipe.firstOnly)
        assertEquals("第一章", pipe.applyTo("第  一 章"))
    }

    @Test
    fun chainedPipes() {
        val rule = RuleParser.parseValue("a@text##（##(##求票##")
        assertEquals(2, rule.pipes.size)
        assertEquals("(第一章", rule.pipes.fold("（第一章") { acc, p -> p.applyTo(acc) })
    }

    @Test
    fun firstOnlyMarker() {
        val rule = RuleParser.parseValue("a@text##第##X##")
        val pipe = rule.pipes.single()
        assertTrue(pipe.firstOnly)
        assertEquals("X一章", pipe.applyTo("第一章"))
        assertEquals("X一第X二", pipe.applyTo("第一第X二"))
    }

    @Test
    fun invalidRegexKeepsOriginalValue() {
        val pipe = RegexPipe(pattern = "([unclosed", replacement = "", firstOnly = false)
        assertEquals("原文", pipe.applyTo("原文"))

        val emptyPattern = RegexPipe(pattern = "", replacement = "x", firstOnly = false)
        assertEquals("原文", emptyPattern.applyTo("原文"))
    }

    // ---------------------------------------------------------------- 2.4 URL 模板

    @Test
    fun templateWithKeyAndPage() {
        val url = TemplateExpander.expand(
            "https://example.com/search?q={{key}}&p={{page}}",
            mapOf("key" to "斗破苍穹", "page" to "2"),
        )
        assertEquals(
            "https://example.com/search?q=%E6%96%97%E7%A0%B4%E8%8B%8D%E7%A9%B9&p=2",
            url,
        )
    }

    @Test
    fun templateArithmetic() {
        assertEquals("40", TemplateExpander.expand("{{(page-1)*20}}", mapOf("page" to "3")))
        assertEquals("0", TemplateExpander.expand("{{page - 1}}", mapOf("page" to "1")))
        assertEquals("6", TemplateExpander.expand("{{page*2+0}}", mapOf("page" to "3")))
        assertEquals("", TemplateExpander.expand("{{page/0}}", mapOf("page" to "3")))
    }

    @Test
    fun templateUnknownExpressionBecomesEmpty() {
        assertEquals("", TemplateExpander.expand("{{$.book_list_url}}", emptyMap()))
        assertEquals("https://x.com/?q=", TemplateExpander.expand("https://x.com/?q={{java.base64Encode(key)}}", mapOf("key" to "a")))
    }

    @Test
    fun templateTrimsWhitespace() {
        assertEquals("https://x.com/a", TemplateExpander.expand("  https://x.com/a  ", emptyMap()))
        assertEquals("https://x.com/a", TemplateExpander.expand("https://x.com/{{ k }}", mapOf("k" to "a")))
    }

    @Test
    fun absoluteUrlIsNotRebased() {
        assertEquals(
            "https://cdn.example.com/a.txt",
            UrlTools.absolute("https://example.com/book/1", "https://cdn.example.com/a.txt"),
        )
        assertEquals(
            "https://example.com/book/2",
            UrlTools.absolute("https://example.com/book/1", "/book/2"),
        )
        assertEquals(
            "https://example.com/x/y",
            UrlTools.absolute("https://example.com/x/", "y"),
        )
        assertEquals(
            "https://example.com/x",
            UrlTools.absolute("https://example.com/x", ""),
        )
    }

    // ---------------------------------------------------------------- 2.5 组合

    @Test
    fun andCombinationSplitsIntoTerms() {
        val rule = RuleParser.parseValue("h3@text&&span@text")
        assertEquals(Join.AND, rule.join)
        assertEquals(1, rule.groups.size)
        assertEquals(2, rule.groups.single().size)
    }

    @Test
    fun orCombinationSplitsIntoGroups() {
        val rule = RuleParser.parseValue("h3@text||h2@text")
        assertEquals(Join.OR, rule.join)
        assertEquals(2, rule.groups.size)
    }

    @Test
    fun andBindsTighterThanOr() {
        val rule = RuleParser.parseValue("a@text||b@text&&c@text")
        assertEquals(Join.OR, rule.join)
        assertEquals(2, rule.groups.size)
        assertEquals(1, rule.groups[0].size)
        assertEquals(2, rule.groups[1].size)
    }

    @Test
    fun interleaveMarkerIsRejectedNotSilentlyTreated() {
        val rule = RuleParser.parseValue("a@text%%b@text")
        assertFalse(rule.isUsable)
        assertTrue(rule.unsupported!!.reason.contains("交错"))
    }

    // ---------------------------------------------------------------- 2.6 脚本

    @Test
    fun scriptBlockIsDroppedAndFlagged() {
        val rule = RuleParser.parseValue("id@text<js>result.replace('x','')</js>")
        assertTrue(rule.needsScript)
        assertEquals(1, rule.scriptSnippets.size)
        assertEquals(Term.Css("id", Action.Text), rule.groups.single().single())
    }

    @Test
    fun scriptOnlyRuleIsNotUsable() {
        val rule = RuleParser.parseValue("@js:java.ajax(url)")
        assertTrue(rule.needsScript)
        assertFalse(rule.isUsable)
    }

    @Test
    fun jsTermInPipelineIsRejected() {
        val rule = RuleParser.parseValue("div@text&&@js:result+1")
        assertTrue(rule.needsScript)
        // 脚本段被记为不支持，而不是被当成选择器
        assertFalse(rule.isUsable)
    }

    @Test
    fun scriptListRuleIsFlagged() {
        val list = RuleParser.parseList("<js>java.toast('x')</js>")
        assertTrue(list.needsScript)
        assertFalse(list.isUsable)
    }

    @Test
    fun plainRuleHasNoScriptFlag() {
        val rule = RuleParser.parseValue("div.item@text")
        assertFalse(rule.needsScript)
        assertTrue(rule.scriptSnippets.isEmpty())
    }

    @Test
    fun singleHashDeletePipeAndRootRelativeFallbackWork() {
        val rule = RuleParser.parseValue("a@text##广告词")
        assertEquals(1, rule.pipes.size)
        assertEquals("第一章", rule.pipes.single().applyTo("第一章广告词"))

        // 含空格导致 URI.resolve 失败时，根相对路径必须回退到 origin 而非截断域名
        assertEquals(
            "https://example.com/book/1 2",
            UrlTools.absolute("https://example.com", "/book/1 2"),
        )
        assertEquals(
            "https://example.com/book/1 2",
            UrlTools.absolute("https://example.com/a/b/c", "/book/1 2"),
        )
    }
}
