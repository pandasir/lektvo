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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val coverUrl: String? = null,
    val completed: Boolean? = null,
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
        val vars = templateVars(source, key, page)
        // 先拆分地址与 POST 配置 JSON，再各自展开模板，避免关键词里的引号/反斜杠破坏配置 JSON
        val endpoint = parseEndpoint(searchUrl)
        val expandedUrl = TemplateExpander.expand(endpoint.url, vars, encodeUrl = true)
        // 源里大量把搜索地址写成相对路径（`/search?q=`），必须基于源地址补全
        val targetUrl = UrlTools.absolute(source.url, expandedUrl)
        val expandedBody = endpoint.body?.let { body ->
            val isJsonBody = body.trimStart().startsWith("{") || body.trimStart().startsWith("[")
            TemplateExpander.expand(body, vars, encodeUrl = !isJsonBody)
        }

        val response = fetcher.fetch(
            FetchRequest(
                url = targetUrl,
                method = endpoint.method,
                body = expandedBody,
                headers = headers(source),
            ),
        )

        return withContext(Dispatchers.Default) {
            val document = Jsoup.parse(response.body, response.url)
            val evaluator = HtmlEvaluator(document, vars, response.body)
            val listRule = RuleParser.parseList(source.search.bookList)
            val items = evaluator.evaluateList(listRule)
            if (items.isEmpty()) return@withContext emptyList()

            val nameRule = RuleParser.parseValue(source.search.name, RuleDefaults.TITLE)
            val urlRule = RuleParser.parseValue(source.search.bookUrl, RuleDefaults.LINK)
            val authorRule = parseOptionalValue(source.search.author, RuleDefaults.TITLE)
            val coverRule = parseOptionalValue(source.search.coverUrl, RuleDefaults.LINK)
            val introRule = parseOptionalValue(source.search.intro, RuleDefaults.CONTENT)
            val kindRule = parseOptionalValue(source.search.kind, RuleDefaults.TITLE)
            val lastRule = parseOptionalValue(source.search.lastChapter, RuleDefaults.TITLE)

            items.mapNotNull { element ->
                val name = evaluator.evaluateValue(nameRule, element).trim()
                val bookUrl = absolute(evaluator.evaluateValue(urlRule, element).trim(), response.url)
                if (name.isEmpty() || bookUrl.isEmpty()) return@mapNotNull null
                SourceBook(
                    sourceUrl = source.url,
                    name = name,
                    author = authorRule?.let { evaluator.evaluateValue(it, element).trim().ifEmpty { null } },
                    bookUrl = bookUrl,
                    coverUrl = coverRule?.let { absolute(evaluator.evaluateValue(it, element).trim(), response.url).ifEmpty { null } },
                    intro = introRule?.let { evaluator.evaluateValue(it, element).trim().ifEmpty { null } },
                    kind = kindRule?.let { evaluator.evaluateValue(it, element).trim().ifEmpty { null } },
                    lastChapter = lastRule?.let { evaluator.evaluateValue(it, element).trim().ifEmpty { null } },
                )
            }
        }
    }

    suspend fun bookInfo(source: BookSource, bookUrl: String): SourceBook {
        val response = fetcher.fetch(FetchRequest(bookUrl, headers = headers(source)))
        return withContext(Dispatchers.Default) {
            val evaluator = HtmlEvaluator(Jsoup.parse(response.body, response.url), variables = emptyMap(), rawBody = response.body)

            fun read(raw: String?, default: Action): String {
                if (raw.isNullOrBlank()) return ""
                return evaluator.evaluateValue(RuleParser.parseValue(raw, default)).trim()
            }

            val name = read(source.bookInfo.name ?: source.search.name, RuleDefaults.TITLE)
            SourceBook(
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
    }

    /** 目录：从书籍页取目录地址，再逐页取章节。 */
    suspend fun toc(source: BookSource, bookUrl: String): TocResult {
        val requestHeaders = headers(source)
        val infoResponse = fetcher.fetch(FetchRequest(bookUrl, headers = requestHeaders))
        val parsedInfo = withContext(Dispatchers.Default) {
            val infoDoc = Jsoup.parse(infoResponse.body, infoResponse.url)
            val infoEvaluator = HtmlEvaluator(infoDoc, rawBody = infoResponse.body)

            val tocUrl = parseOptionalValue(source.bookInfo.tocUrl, RuleDefaults.LINK)
                ?.let { infoEvaluator.evaluateValue(it).trim() }
                ?.let { absolute(it, infoResponse.url) }
                ?.ifEmpty { null }
                ?: infoResponse.url

            val coverUrl = parseOptionalValue(source.bookInfo.coverUrl ?: source.search.coverUrl, RuleDefaults.LINK)
                ?.let { infoEvaluator.evaluateValue(it).trim() }
                ?.let { absolute(it, infoResponse.url) }
                ?.ifEmpty { null }

            val kindText = parseOptionalValue(source.bookInfo.kind, RuleDefaults.TITLE)
                ?.let { infoEvaluator.evaluateValue(it).trim() }
                ?.ifEmpty { null }
            val completed = detectCompletionSignal(kindText)
            ParsedTocInfo(infoEvaluator, tocUrl, coverUrl, completed)
        }

        val rules = source.toc
        val listRule = RuleParser.parseList(rules.chapterList)
        if (!listRule.isUsable) throw SourceFailure.NoMatch("目录列表")

        val chapters = mutableListOf<SourceChapter>()
        val seenChapterUrls = hashSetOf<String>()
        val visited = mutableSetOf<String>()
        var nextUrl: String? = parsedInfo.tocUrl
        var page = 0
        while (nextUrl != null && page < maxPages && visited.add(nextUrl)) {
            val (response, existingEvaluator) = if (page == 0 && (nextUrl == infoResponse.url || nextUrl == bookUrl)) {
                infoResponse to parsedInfo.evaluator
            } else {
                fetcher.fetch(FetchRequest(nextUrl, headers = requestHeaders)) to null
            }
            visited.add(response.url)
            val (foundElements, resolvedNext) = withContext(Dispatchers.Default) {
                val evaluator = existingEvaluator ?: HtmlEvaluator(Jsoup.parse(response.body, response.url), rawBody = response.body)
                val elements = evaluator.evaluateList(listRule)
                if (elements.isEmpty()) {
                    false to null
                } else {
                    appendChapters(source, rules, evaluator, elements, response.url, chapters, seenChapterUrls)
                    true to nextPage(rules, evaluator, response.url)
                }
            }
            if (!foundElements) {
                if (page == 0) throw SourceFailure.NoMatch("目录列表")
                break
            }
            nextUrl = resolvedNext
            page++
        }

        return TocResult(
            chapters = chapters,
            tocUrl = parsedInfo.tocUrl,
            coverUrl = parsedInfo.coverUrl,
            completed = parsedInfo.completed,
        )
    }

    private fun detectCompletionSignal(kindText: String?): Boolean? {
        val text = kindText?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        if (text.contains("未完结") || text.contains("未完本")) return false
        if (text.contains("完结") || text.contains("完本") || text.contains("全本") ||
            text.contains("completed") || text.contains("finished")
        ) {
            return true
        }
        if (text.contains("连载") || text.contains("更新中") || text.contains("ongoing")) {
            return false
        }
        return null
    }

    /** 正文：取到 html/文本后清洗；多页正文按续页规则拼接（最多 [maxPages] 页）。 */
    suspend fun content(source: BookSource, chapterUrl: String): String {
        val contentRule = RuleParser.parseValue(source.content.content, RuleDefaults.CONTENT)
        if (!contentRule.isUsable) throw SourceFailure.MissingRule("正文")

        val requestHeaders = headers(source)
        val builder = StringBuilder()
        val visited = mutableSetOf<String>()
        var nextUrl: String? = chapterUrl
        var page = 0
        while (nextUrl != null && page < maxPages && visited.add(nextUrl)) {
            val response = fetcher.fetch(FetchRequest(nextUrl, headers = requestHeaders))
            visited.add(response.url)
            val (raw, resolvedNext) = withContext(Dispatchers.Default) {
                val document = Jsoup.parse(response.body, response.url)
                val evaluator = HtmlEvaluator(document, rawBody = response.body)
                evaluator.evaluateValue(contentRule) to continueUrl(source, document, evaluator, response.url)
            }
            if (raw.isNotBlank()) {
                if (builder.isNotEmpty()) builder.append('\n')
                builder.append(raw)
            }
            nextUrl = resolvedNext
            page++
        }

        val cleaned = withContext(Dispatchers.Default) { clean(source, builder.toString()) }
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
        seenUrls: MutableSet<String>,
    ) {
        val nameRule = RuleParser.parseValue(rules.chapterName, RuleDefaults.TITLE)
        val urlRule = RuleParser.parseValue(rules.chapterUrl, RuleDefaults.LINK)
        val vipRule = parseOptionalValue(rules.isVip, RuleDefaults.TITLE)

        for (element in elements) {
            val title = evaluator.evaluateValue(nameRule, element).trim()
            val url = absolute(evaluator.evaluateValue(urlRule, element).trim(), baseUrl)
            if (title.isEmpty() || url.isEmpty()) continue
            if (!seenUrls.add(url)) continue
            val vip = vipRule?.let { evaluator.evaluateValue(it, element).trim() }.orEmpty()
            into += SourceChapter(
                order = into.size,
                title = title,
                url = url,
                vip = vip.isNotEmpty() && vip != "0" && !vip.equals("false", ignoreCase = true),
            )
        }
    }

    private fun parseOptionalValue(raw: String?, default: Action): ValueRule? =
        raw?.takeIf { it.isNotBlank() }?.let { RuleParser.parseValue(it, default) }

    private fun nextPage(rules: TocRules, evaluator: HtmlEvaluator, baseUrl: String): String? {
        if (rules.nextTocUrl.isNullOrBlank()) return null
        val rule: ValueRule = RuleParser.parseValue(rules.nextTocUrl, RuleDefaults.LINK)
        // 下一页链接通常在章节列表之外，必须在整页作用域求值
        val value = evaluator.evaluateValue(rule).trim()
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
        val marker = ENDPOINT_MARKER_REGEX.find(raw)?.range?.first ?: -1
        if (marker < 0) return Endpoint(raw.trim(), "GET", null)
        val tail = raw.substring(marker + 1).trim()

        val config = runCatching { json.parseToJsonElement(tail) as? JsonObject }.getOrNull()
            ?: return Endpoint(raw.trim(), "GET", null)
        val body = config["body"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
        val method = config["method"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
            ?: if (body != null) "POST" else "GET"
        return Endpoint(raw.substring(0, marker).trim(), method.uppercase(), body)
    }

    private data class ParsedTocInfo(
        val evaluator: HtmlEvaluator,
        val tocUrl: String,
        val coverUrl: String?,
        val completed: Boolean?,
    )

    internal data class Endpoint(val url: String, val method: String, val body: String?)

    private companion object {
        val ENDPOINT_MARKER_REGEX = Regex(""",\s*(?=\{)""")
    }
}
