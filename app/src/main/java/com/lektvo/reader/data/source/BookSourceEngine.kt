package com.lektvo.reader.data.source

import com.lektvo.reader.domain.source.Action
import com.lektvo.reader.domain.source.BookSource
import com.lektvo.reader.domain.source.ListRule
import com.lektvo.reader.domain.source.RuleDefaults
import com.lektvo.reader.domain.source.RuleParser
import com.lektvo.reader.domain.source.SourceBook
import com.lektvo.reader.domain.source.SourceChapter
import com.lektvo.reader.domain.source.TemplateExpander
import com.lektvo.reader.domain.source.TocRules
import com.lektvo.reader.domain.source.UrlTools
import com.lektvo.reader.domain.source.ValueRule
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** 源规则或页面结构导致的失败（与网络失败区分，UI 上提示不同）。 */
sealed class SourceFailure(message: String) : Exception(message) {
    class MissingRule(what: String) : SourceFailure("该源缺少「$what」规则")

    class NoMatch(what: String) : SourceFailure("规则未命中「$what」，源可能已失效")

    class TooShort(url: String) : SourceFailure("正文为空或过短：$url")

    /** 源规则依赖脚本：本应用不执行脚本（design.md D7） */
    class ScriptRequired : SourceFailure("该源需要脚本")

    /** 选择器语法本应用不支持（例如 Legado 的 `li!0`、`li.0` 下标写法） */
    class BadRule(val detail: String) : SourceFailure("规则语法不受支持：$detail")
}

data class TocResult(
    val chapters: List<SourceChapter>,
    val tocUrl: String,
)

/**
 * 四段抓取（任务 3.5）：搜索 → 书籍详情 → 目录 → 正文。
 *
 * 只做「规则 + HTTP + 求值」的编排，不碰 UI、不落库：
 * 调用方拿到 [SourceBook]/[SourceChapter]/String 之后自己决定是入库还是直读。
 */
class BookSourceEngine(
    private val fetcher: HttpFetcher,
    private val maxPages: Int = 5,
) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun search(source: BookSource, key: String, page: Int = 1): List<SourceBook> {
        val searchUrl = source.searchUrl ?: throw SourceFailure.MissingRule("搜索地址")
        val expanded = TemplateExpander.expand(searchUrl, templateVars(source, key, page))
        val endpoint = parseEndpoint(expanded)
        // 源里大量把搜索地址写成相对路径（`/search?q=`），必须基于源地址补全
        val targetUrl = UrlTools.absolute(source.url, endpoint.url)

        val response = fetcher.fetch(
            FetchRequest(
                url = targetUrl,
                method = endpoint.method,
                body = endpoint.body?.let { TemplateExpander.expand(it, templateVars(source, key, page), encodeUrl = false) },
                headers = headers(source),
            ),
        )

        val document = Jsoup.parse(response.body, response.url)
        val evaluator = HtmlEvaluator(document, templateVars(source, key, page), response.body)
        val listRule = RuleParser.parseList(source.search.bookList)
        val items = evaluator.evaluateList(listRule)
        if (items.isEmpty()) return emptyList()

        val nameRule = RuleParser.parseValue(source.search.name, RuleDefaults.TITLE)
        val urlRule = RuleParser.parseValue(source.search.bookUrl, RuleDefaults.LINK)
        val authorRule = RuleParser.parseValue(source.search.author, RuleDefaults.TITLE)
        val coverRule = RuleParser.parseValue(source.search.coverUrl, RuleDefaults.LINK)
        val introRule = RuleParser.parseValue(source.search.intro, RuleDefaults.CONTENT)
        val kindRule = RuleParser.parseValue(source.search.kind, RuleDefaults.TITLE)
        val lastRule = RuleParser.parseValue(source.search.lastChapter, RuleDefaults.TITLE)

        return items.mapNotNull { element ->
            val name = evaluator.evaluateValue(nameRule, element).trim()
            val bookUrl = absolute(evaluator.evaluateValue(urlRule, element).trim(), response.url)
            if (name.isEmpty() || bookUrl.isEmpty()) return@mapNotNull null
            SourceBook(
                sourceUrl = source.url,
                name = name,
                author = evaluator.evaluateValue(authorRule, element).trim().ifEmpty { null },
                bookUrl = bookUrl,
                coverUrl = absolute(evaluator.evaluateValue(coverRule, element).trim(), response.url).ifEmpty { null },
                intro = evaluator.evaluateValue(introRule, element).trim().ifEmpty { null },
                kind = evaluator.evaluateValue(kindRule, element).trim().ifEmpty { null },
                lastChapter = evaluator.evaluateValue(lastRule, element).trim().ifEmpty { null },
            )
        }
    }

    suspend fun bookInfo(source: BookSource, bookUrl: String): SourceBook {
        val response = fetcher.fetch(FetchRequest(bookUrl, headers = headers(source)))
        val evaluator = HtmlEvaluator(Jsoup.parse(response.body, response.url), variables = emptyMap(), rawBody = response.body)

        fun read(raw: String?, default: Action): String =
            evaluator.evaluateValue(RuleParser.parseValue(raw, default)).trim()

        val name = read(source.bookInfo.name ?: source.search.name, RuleDefaults.TITLE)
        return SourceBook(
            sourceUrl = source.url,
            name = name.ifEmpty { bookUrl.substringAfterLast('/').ifEmpty { bookUrl } },
            author = read(source.bookInfo.author ?: source.search.author, RuleDefaults.TITLE).ifEmpty { null },
            bookUrl = response.url,
            coverUrl = absolute(read(source.bookInfo.coverUrl ?: source.search.coverUrl, RuleDefaults.LINK), response.url).ifEmpty { null },
            intro = read(source.bookInfo.intro ?: source.search.intro, RuleDefaults.CONTENT).ifEmpty { null },
            kind = read(source.bookInfo.kind ?: source.search.kind, RuleDefaults.TITLE).ifEmpty { null },
            lastChapter = read(source.bookInfo.lastChapter ?: source.search.lastChapter, RuleDefaults.TITLE).ifEmpty { null },
        )
    }

    /** 目录：从书籍页取目录地址，再逐页取章节。 */
    suspend fun toc(source: BookSource, bookUrl: String): TocResult {
        val infoResponse = fetcher.fetch(FetchRequest(bookUrl, headers = headers(source)))
        val infoDoc = Jsoup.parse(infoResponse.body, infoResponse.url)
        val infoEvaluator = HtmlEvaluator(infoDoc, rawBody = infoResponse.body)

        val tocUrlRule = RuleParser.parseValue(source.bookInfo.tocUrl, RuleDefaults.LINK)
        val tocUrl = infoEvaluator.evaluateValue(tocUrlRule).trim()
            .let { absolute(it, infoResponse.url) }
            .ifEmpty { infoResponse.url }

        val rules = source.toc
        val listRule = RuleParser.parseList(rules.chapterList)
        if (!listRule.isUsable) throw SourceFailure.NoMatch("目录列表")

        val chapters = mutableListOf<SourceChapter>()
        var nextUrl: String? = tocUrl
        var page = 0
        while (nextUrl != null && page < maxPages) {
            val response = fetcher.fetch(FetchRequest(nextUrl, headers = headers(source)))
            val evaluator = HtmlEvaluator(Jsoup.parse(response.body, response.url), rawBody = response.body)
            val elements = evaluator.evaluateList(listRule)
            if (elements.isEmpty()) {
                if (page == 0) throw SourceFailure.NoMatch("目录列表")
                break
            }
            appendChapters(source, rules, evaluator, elements, response.url, chapters)
            nextUrl = nextPage(rules, elements, evaluator, response.url)
            page++
        }

        return TocResult(chapters = chapters, tocUrl = tocUrl)
    }

    /** 正文：取到 html/文本后清洗；多页正文按续页规则拼接（最多 [maxPages] 页）。 */
    suspend fun content(source: BookSource, chapterUrl: String): String {
        val contentRule = RuleParser.parseValue(source.content.content, RuleDefaults.CONTENT)
        if (!contentRule.isUsable) throw SourceFailure.MissingRule("正文")

        val builder = StringBuilder()
        var nextUrl: String? = chapterUrl
        var page = 0
        while (nextUrl != null && page < maxPages) {
            val response = fetcher.fetch(FetchRequest(nextUrl, headers = headers(source)))
            val document = Jsoup.parse(response.body, response.url)
            val evaluator = HtmlEvaluator(document, rawBody = response.body)
            val raw = evaluator.evaluateValue(contentRule)
            if (raw.isNotBlank()) {
                if (builder.isNotEmpty()) builder.append('\n')
                builder.append(raw)
            }
            nextUrl = if (page == 0) continueUrl(source, document, evaluator, response.url) else null
            page++
        }

        val cleaned = clean(source, builder.toString())
        if (ContentCleaner.tooShort(cleaned)) throw SourceFailure.TooShort(chapterUrl)
        return cleaned
    }

    private fun appendChapters(
        source: BookSource,
        rules: TocRules,
        evaluator: HtmlEvaluator,
        elements: List<Element>,
        baseUrl: String,
        into: MutableList<SourceChapter>,
    ) {
        val nameRule = RuleParser.parseValue(rules.chapterName, RuleDefaults.TITLE)
        val urlRule = RuleParser.parseValue(rules.chapterUrl, RuleDefaults.LINK)
        val vipRule = RuleParser.parseValue(rules.isVip, RuleDefaults.TITLE)

        for (element in elements) {
            val title = evaluator.evaluateValue(nameRule, element).trim()
            val url = absolute(evaluator.evaluateValue(urlRule, element).trim(), baseUrl)
            if (title.isEmpty() || url.isEmpty()) continue
            if (into.any { it.url == url }) continue
            val vip = evaluator.evaluateValue(vipRule, element).trim()
            into += SourceChapter(
                order = into.size,
                title = title,
                url = url,
                vip = vip.isNotEmpty() && vip != "0" && !vip.equals("false", ignoreCase = true),
            )
        }
    }

    private fun nextPage(rules: TocRules, elements: List<Element>, evaluator: HtmlEvaluator, baseUrl: String): String? {
        if (rules.nextTocUrl.isNullOrBlank()) return null
        val rule: ValueRule = RuleParser.parseValue(rules.nextTocUrl, RuleDefaults.LINK)
        val scope = elements.lastOrNull()
        val value = evaluator.evaluateValue(rule, scope).trim()
        return absolute(value, baseUrl).ifEmpty { null }
    }

    private fun continueUrl(source: BookSource, document: Document, evaluator: HtmlEvaluator, baseUrl: String): String? {
        val rule = source.content.nextContentUrl ?: return null
        val value = evaluator.evaluateValue(RuleParser.parseValue(rule, RuleDefaults.LINK)).trim()
        if (value.isEmpty()) return null
        // 有些源把续页规则写成「下一页」链接文本，取不到地址就当作没有下一页
        return absolute(value, baseUrl).takeIf { it.startsWith("http") }
    }

    private fun clean(source: BookSource, raw: String): String {
        var text = raw
        source.content.replaceRegex?.takeIf { it.isNotBlank() }?.let { regex ->
            text = applyReplaceRegex(text, regex)
        }
        return ContentCleaner.clean(text)
    }

    /** Legado 的 `replaceRegex` 是 `##匹配##替换` 串联写法。 */
    private fun applyReplaceRegex(text: String, regex: String): String {
        val pipes = RuleParser.parseValue("x$regex").pipes
        return pipes.fold(text) { acc, pipe -> pipe.applyTo(acc) }
    }

    private fun headers(source: BookSource): Map<String, String> {
        val raw = source.headerJson?.takeIf { it.isNotBlank() } ?: return emptyMap()
        return runCatching {
            val element = json.parseToJsonElement(raw)
            (element as? JsonObject)?.mapNotNull { (key, value) ->
                runCatching { key to value.jsonPrimitive.content }.getOrNull()
            }?.toMap().orEmpty()
        }.getOrDefault(emptyMap())
    }

    private fun absolute(value: String, baseUrl: String): String =
        if (value.isBlank()) "" else UrlTools.absolute(baseUrl, value)

    private fun templateVars(source: BookSource, key: String, page: Int): Map<String, String> = mapOf(
        "key" to key,
        "page" to page.toString(),
        "baseUrl" to source.url,
    )

    /** 搜索地址可能带 POST 配置：`https://x/search,{"method":"POST","body":"kw={{key}}"}` */
    private fun parseEndpoint(raw: String): Endpoint {
        // 配置段从「逗号 + 左花括号」开始；不能用 lastIndexOf(',')，
        // 因为 JSON 内部本身就有逗号（method 与 body 之间）
        val marker = Regex(""",\s*(?=\{)""").find(raw)?.range?.first ?: -1
        if (marker < 0) return Endpoint(raw.trim(), "GET", null)
        val tail = raw.substring(marker + 1).trim()

        val config = runCatching { json.parseToJsonElement(tail) as? JsonObject }.getOrNull()
            ?: return Endpoint(raw.trim(), "GET", null)
        val body = config["body"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
        val method = config["method"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
            ?: if (body != null) "POST" else "GET"
        return Endpoint(raw.substring(0, marker).trim(), method.uppercase(), body)
    }

    internal data class Endpoint(val url: String, val method: String, val body: String?)
}
