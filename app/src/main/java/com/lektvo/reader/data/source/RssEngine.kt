package com.lektvo.reader.data.source

import com.lektvo.reader.domain.source.Article
import com.lektvo.reader.domain.source.RssSource
import com.lektvo.reader.domain.source.RuleDefaults
import com.lektvo.reader.domain.source.RuleParser
import com.lektvo.reader.domain.source.TemplateExpander
import com.lektvo.reader.domain.source.UrlTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.text.SimpleDateFormat
import java.util.Locale

data class RssCategory(val name: String, val url: String)

data class RssPage(val articles: List<Article>, val nextUrl: String?)

/**
 * 订阅源抓取（任务 8.1 / 8.2 / 8.4）。
 *
 * 与书源共用规则语法与抓取器，但流程不同：没有「搜书 → 目录 → 分章」，
 * 只有「分类 → 条目列表 → 文章正文」。
 */
class RssEngine(private val fetcher: HttpFetcher) {

    /**
     * 解析分类地址。Legado 的格式是 `名称::地址` 逐行排列；
     * 单地址源没有分类，直接返回一个与源同名的分类（specs/rss-source「单地址源」）。
     */
    fun categories(source: RssSource): List<RssCategory> {
        val raw = source.sortUrl?.trim().orEmpty()
        if (raw.isEmpty()) {
            return listOf(RssCategory(source.name, source.url))
        }
        val parsed = raw.split('\n', '\r')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val index = line.indexOf("::")
                if (index <= 0) return@mapNotNull null
                val name = line.substring(0, index).trim()
                val url = line.substring(index + 2).trim()
                if (name.isEmpty() || url.isEmpty()) null
                else RssCategory(name, UrlTools.absolute(source.url, url))
            }
        return parsed.ifEmpty { listOf(RssCategory(source.name, source.url)) }
    }

    suspend fun articles(source: RssSource, categoryUrl: String, page: Int = 1): RssPage {
        // 列表规则为空 = 标准 RSS 源，本应用不做 XML 解析，直接视为无条目
        if (source.ruleArticles.isNullOrBlank()) return RssPage(emptyList(), null)
        val listRule = RuleParser.parseList(source.ruleArticles)
        if (!listRule.isUsable) return RssPage(emptyList(), null)

        val target = TemplateExpander.expand(
            categoryUrl,
            mapOf("page" to page.toString(), "baseUrl" to source.url),
        )
        val response = fetcher.fetch(FetchRequest(target))
        return withContext(Dispatchers.Default) {
            val document = Jsoup.parse(response.body, response.url)
            val evaluator = HtmlEvaluator(document, rawBody = response.body)

            val titleRule = RuleParser.parseValue(source.ruleTitle, RuleDefaults.TITLE)
            val linkRule = RuleParser.parseValue(source.ruleLink, RuleDefaults.LINK)
            val dateRule = source.rulePubDate?.takeIf { it.isNotBlank() }?.let { RuleParser.parseValue(it, RuleDefaults.TITLE) }
            val descRule = source.ruleDescription?.takeIf { it.isNotBlank() }?.let { RuleParser.parseValue(it, RuleDefaults.CONTENT) }
            val imageRule = source.ruleImage?.takeIf { it.isNotBlank() }?.let { RuleParser.parseValue(it, RuleDefaults.LINK) }

            val items = evaluator.evaluateList(listRule).mapNotNull { element ->
                val title = evaluator.evaluateValue(titleRule, element).trim()
                val rawLink = evaluator.evaluateValue(linkRule, element).trim()
                val link = if (rawLink.isEmpty()) "" else UrlTools.absolute(response.url, rawLink)
                if (title.isEmpty() || link.isEmpty()) return@mapNotNull null
                val rawImage = imageRule?.let { evaluator.evaluateValue(it, element).trim() }.orEmpty()
                Article(
                    sourceId = source.url,
                    url = link,
                    title = title,
                    publishedAt = dateRule?.let { parseDate(evaluator.evaluateValue(it, element).trim()) },
                    summary = descRule?.let { evaluator.evaluateValue(it, element).trim().ifEmpty { null } },
                    imageUrl = rawImage.takeIf { it.isNotEmpty() }?.let { UrlTools.absolute(response.url, it).ifEmpty { null } },
                    readAt = null,
                    fetchedAt = System.currentTimeMillis(),
                )
            }

            val nextUrl = source.ruleNextPage
                ?.takeIf { it.isNotBlank() }
                ?.let { RuleParser.parseValue(it, RuleDefaults.LINK) }
                // 下一页链接通常在列表容器之外，必须在整页作用域里取
                ?.let { evaluator.evaluateValue(it).trim() }
                ?.takeIf { it.isNotEmpty() }
                ?.let { UrlTools.absolute(response.url, it) }
                ?.takeIf { it.startsWith("http") && it != response.url }

            RssPage(items, nextUrl)
        }
    }

    /**
     * 文章正文：源声明了 `ruleContent` 才抽，否则返回 null（调用方用内置网页打开）。
     * 抽到空内容同样返回 null——把「抽失败」降级为「看原网页」比显示空白页好。
     */
    suspend fun content(source: RssSource, articleUrl: String): String? {
        val rule = RuleParser.parseValue(source.ruleContent, RuleDefaults.CONTENT)
        if (!source.ruleContent.isNullOrBlank() && !rule.isUsable) return null
        if (source.ruleContent.isNullOrBlank()) return null

        val response = fetcher.fetch(FetchRequest(articleUrl))
        return withContext(Dispatchers.Default) {
            val document = Jsoup.parse(response.body, response.url)
            val evaluator = HtmlEvaluator(document, rawBody = response.body)
            val raw = evaluator.evaluateValue(rule)
            val cleaned = ContentCleaner.clean(raw)
            cleaned.takeIf { !ContentCleaner.tooShort(it, minChars = 10) }
        }
    }

    /** 发布时间解析：源里什么格式都有，解析不出来就不显示，绝不因为日期搞坏列表。 */
    fun parseDate(raw: String): Long? {
        if (raw.isBlank()) return null
        val text = raw.trim()
        text.toLongOrNull()?.let { value ->
            return if (value in 1_000_000_000L..4_000_000_000L) value * 1000 else value
        }
        DATE_PATTERNS.forEach { pattern ->
            runCatching {
                val format = SimpleDateFormat(pattern, Locale.CHINA)
                format.parse(text)?.time
            }.getOrNull()?.let { return it }
        }
        return null
    }

    private companion object {
        val DATE_PATTERNS = listOf(
            "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd",
            "yyyy/MM/dd HH:mm", "yyyy/MM/dd", "yyyy年MM月dd日",
        )
    }
}
