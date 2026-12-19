package com.lektvo.reader.data.source

import com.lektvo.reader.domain.source.Action
import com.lektvo.reader.domain.source.JsonRule
import com.lektvo.reader.domain.source.ListRule
import com.lektvo.reader.domain.source.SelectorIndex
import com.lektvo.reader.domain.source.SelectorPlan
import com.lektvo.reader.domain.source.Term
import com.lektvo.reader.domain.source.TemplateExpander
import com.lektvo.reader.domain.source.ValueRule
import kotlinx.serialization.json.Json
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * HTML 规则求值（任务 3.1）。
 *
 * 规则解析在 domain，求值在 data：这里只做「把 AST 落到 Jsoup 上」，
 * 不在这一层做任何语法判断，否则同一套边界逻辑会分裂成两份。
 */
class HtmlEvaluator private constructor(
    documentProvider: () -> Document,
    private val variables: Map<String, String>,
    /** 原始响应体：JSON 接口返回的不是 HTML，Jsoup 会把裸 JSON 包成 <html><body>，必须用原文解析。 */
    private val rawBody: String?,
) {
    constructor(
        document: Document,
        variables: Map<String, String> = emptyMap(),
        rawBody: String? = null,
    ) : this({ document }, variables, rawBody)

    private val document: Document by lazy(LazyThreadSafetyMode.NONE, documentProvider)

    private val parsedJson by lazy(LazyThreadSafetyMode.NONE) {
        val text = rawBody ?: document.body()?.text().orEmpty()
        runCatching { Json.parseToJsonElement(text) }.getOrNull()
    }

    companion object {
        /** 按需懒解析 HTML DOM：纯 JSON 规则源无需构造 Jsoup Document。 */
        fun fromRaw(
            rawBody: String,
            baseUri: String,
            variables: Map<String, String> = emptyMap(),
        ): HtmlEvaluator = HtmlEvaluator(
            documentProvider = { org.jsoup.Jsoup.parse(rawBody, baseUri) },
            variables = variables,
            rawBody = rawBody,
        )
    }

    /** 列表规则：取出候选节点。选择器为空时返回根节点自身。 */
    fun evaluateList(rule: ListRule): List<Element> {
        if (!rule.isUsable) return emptyList()
        val selector = rule.selector
        return if (selector.isBlank()) listOf(document) else select(selector)
    }

    /**
     * Jsoup 会对不支持的写法抛 `SelectorParseException`（例如 Legado 的 `li!0` 下标语法）。
     * 这里转成中文可读的失败原因——把英文异常直接显示给用户等于没做错误处理。
     */
    private fun select(selector: String): List<Element> = selectIn(document, selector)

    /** 支持 Legado 的下标语法：`a.1`、`li!0`、`p!0:-1`（见 SelectorIndex）。 */
    private fun selectIn(root: Element, selector: String): List<Element> {
        val (css, spec) = SelectorIndex.parse(selector)
        if (css.isBlank()) return SelectorPlan(css, spec).apply(listOf(root))
        val matched = runCatching { root.select(css).toList() }.getOrElse {
            throw SourceFailure.BadRule(selector)
        }
        return SelectorPlan(css, spec).apply(matched)
    }

    /** 取值规则：返回拼接后的字符串。 */
    fun evaluateValue(rule: ValueRule, scope: Element? = null): String {
        val values = stringList(rule, scope)
        return values.joinToString("\n")
    }

    fun stringList(rule: ValueRule, scope: Element? = null): List<String> {
        if (!rule.isUsable) return emptyList()

        val results = mutableListOf<List<String>>()
        for (group in rule.groups) {
            val groupValues = mutableListOf<String>()
            for (term in group) {
                groupValues += termValues(term, scope)
            }
            results += groupValues
            // `||`：第一段非空即止
            if (rule.join == com.lektvo.reader.domain.source.Join.OR && groupValues.isNotEmpty()) break
        }

        val collected = results.flatten()
        if (collected.isEmpty()) return emptyList()
        if (rule.pipes.isEmpty()) return collected

        return collected.map { value -> rule.pipes.fold(value) { acc, pipe -> pipe.applyTo(acc) } }
    }

    private fun termValues(term: Term, scope: Element?): List<String> = when (term) {
        is Term.Css -> cssValues(term, scope)
        is Term.Json -> jsonValues(term)
        is Term.Literal -> listOf(TemplateExpander.expand(term.template, variables))
        is Term.Unsupported -> emptyList()
    }

    private fun cssValues(term: Term.Css, scope: Element?): List<String> {
        val root: Element = scope ?: document
        val elements = if (term.selector.isBlank()) {
            listOf(root)
        } else {
            selectIn(root, term.selector)
        }
        if (elements.isEmpty()) return emptyList()

        return when (val action = term.action) {
            Action.Text -> elements.map { it.text() }.filter { it.isNotBlank() }
            Action.TextNodes -> elements.mapNotNull { element ->
                element.textNodes()
                    .map { it.text().trim() }
                    .filter { it.isNotEmpty() }
                    .takeIf { it.isNotEmpty() }
                    ?.joinToString("\n")
            }

            Action.OwnText -> elements.map { it.ownText() }.filter { it.isNotBlank() }
            Action.Html -> elements.map { clean(it).outerHtml() }.filter { it.isNotBlank() }
            Action.All -> elements.map { it.outerHtml() }.filter { it.isNotBlank() }
            is Action.Attr -> elements.map { it.attr(action.name) }.filter { it.isNotBlank() }.distinct()
        }
    }

    /** 正文取 html 时先摘掉脚本与样式，否则会带进一堆不可读文本。 */
    private fun clean(element: Element): Element {
        val copy = element.clone()
        copy.select("script, style, iframe").remove()
        return copy
    }

    private fun jsonValues(term: Term.Json): List<String> {
        val path = JsonRule.parsePath(term.path) ?: return emptyList()
        val element = parsedJson ?: return emptyList()
        return listOfNotNull(JsonRule.lookup(element, path))
    }
}
