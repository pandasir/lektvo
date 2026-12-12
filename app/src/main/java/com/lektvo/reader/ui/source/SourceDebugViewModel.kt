package com.lektvo.reader.ui.source

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.data.source.FailureMessages
import com.lektvo.reader.data.source.HtmlEvaluator
import com.lektvo.reader.data.source.SourceJson
import com.lektvo.reader.domain.source.ListRule
import com.lektvo.reader.domain.source.RuleDefaults
import com.lektvo.reader.domain.source.RuleParser
import com.lektvo.reader.domain.source.UrlTools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup

data class DebugRow(val field: String, val value: String, val elapsedMs: Long)

data class DebugUiState(
    val sourceUrl: String = "",
    val sourceName: String = "",
    val pageUrl: String = "",
    val running: Boolean = false,
    val totalMs: Long = 0,
    val html: String = "",
    val rows: List<DebugRow> = emptyList(),
    val error: String? = null,
    val finalUrl: String = "",
)

/**
 * 规则调试面板（任务 5.3）。
 *
 * 书源写不出来 90% 的时间花在「为什么抓不到」，所以这里必须逐字段显示取到了什么、
 * 没取到的是空还是规则不支持——只有这一层能区分「请求失败」和「规则没命中」。
 */
class SourceDebugViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(DebugUiState())
    val state: StateFlow<DebugUiState> = _state.asStateFlow()

    fun setPageUrl(value: String) = _state.update { it.copy(pageUrl = value) }

    fun prepare(sourceUrl: String, name: String) {
        _state.update { it.copy(sourceUrl = sourceUrl, sourceName = name) }
    }

    fun run() {
        val current = _state.value
        if (current.running) return
        val pageUrl = current.pageUrl.trim()
        if (pageUrl.isEmpty()) {
            _state.update { it.copy(error = "请填写要抓取的页面地址") }
            return
        }
        _state.update { it.copy(running = true, error = null, rows = emptyList(), html = "") }

        viewModelScope.launch {
            val started = System.currentTimeMillis()
            try {
                val bookSource = container.sources.bookSource(current.sourceUrl)
                val rssSource = if (bookSource == null) container.sources.rssSource(current.sourceUrl) else null
                if (bookSource == null && rssSource == null) {
                    throw IllegalStateException("找不到该源（可能已被删除）")
                }

                val headerJson = bookSource?.headerJson ?: rssSource?.headerJson
                val response = container.fetcher.fetch(
                    com.lektvo.reader.data.source.FetchRequest(
                        url = pageUrl,
                        headers = parseHeaders(headerJson),
                    ),
                )

                val rows = withContext(Dispatchers.Default) {
                    val document = Jsoup.parse(response.body, response.url)
                    val evaluator = HtmlEvaluator(document, rawBody = response.body)
                    val out = mutableListOf<DebugRow>()

                    fun valueRule(
                        field: String,
                        raw: String?,
                        default: com.lektvo.reader.domain.source.Action,
                        isUrl: Boolean = false,
                    ) {
                        val t0 = System.currentTimeMillis()
                        if (raw.isNullOrBlank()) {
                            out += DebugRow(field, "（未配置）", System.currentTimeMillis() - t0)
                            return
                        }
                        val rule = RuleParser.parseValue(raw, default)
                        val text = if (!rule.isUsable) {
                            "[不支持] " + (rule.unsupported?.reason ?: "规则无法解析")
                        } else {
                            val value = evaluator.evaluateValue(rule).trim()
                            if (isUrl && value.isNotEmpty()) UrlTools.absolute(response.url, value) else value
                        }
                        out += DebugRow(field, text.ifEmpty { "（空）" }, System.currentTimeMillis() - t0)
                    }

                    fun listRuleRow(field: String, raw: String?, emptyHint: String = "") {
                        val t0 = System.currentTimeMillis()
                        if (raw.isNullOrBlank()) {
                            out += DebugRow(field, "（未配置）", System.currentTimeMillis() - t0)
                            return
                        }
                        val rule: ListRule = RuleParser.parseList(raw)
                        val count = if (rule.isUsable) evaluator.evaluateList(rule).size else -1
                        out += DebugRow(
                            field,
                            when {
                                !rule.isUsable -> "[不支持] ${rule.unsupportedReason}"
                                count == 0 && emptyHint.isNotEmpty() -> "0 项$emptyHint"
                                else -> "$count 项"
                            },
                            System.currentTimeMillis() - t0,
                        )
                    }

                    if (bookSource != null) {
                        listRuleRow("搜索列表 bookList", bookSource.search.bookList, "（规则可能已失效）")
                        valueRule("搜索书名 name", bookSource.search.name, RuleDefaults.TITLE)
                        valueRule("搜索作者 author", bookSource.search.author, RuleDefaults.TITLE)
                        valueRule("搜索书籍地址 bookUrl", bookSource.search.bookUrl, RuleDefaults.LINK, isUrl = true)
                        valueRule("简介 intro", bookSource.bookInfo.intro ?: bookSource.search.intro, RuleDefaults.CONTENT)
                        valueRule("目录地址 tocUrl", bookSource.bookInfo.tocUrl, RuleDefaults.LINK, isUrl = true)
                        listRuleRow("目录列表 chapterList", bookSource.toc.chapterList)
                        valueRule("目录章节名 chapterName", bookSource.toc.chapterName, RuleDefaults.TITLE)
                        valueRule("正文 content", bookSource.content.content, RuleDefaults.CONTENT)
                    } else if (rssSource != null) {
                        listRuleRow("条目列表 ruleArticles", rssSource.ruleArticles, "（规则可能已失效）")
                        valueRule("标题 ruleTitle", rssSource.ruleTitle, RuleDefaults.TITLE)
                        valueRule("链接 ruleLink", rssSource.ruleLink, RuleDefaults.LINK, isUrl = true)
                        valueRule("时间 rulePubDate", rssSource.rulePubDate, RuleDefaults.TITLE)
                        valueRule("摘要 ruleDescription", rssSource.ruleDescription, RuleDefaults.CONTENT)
                        valueRule("封面 ruleImage", rssSource.ruleImage, RuleDefaults.LINK, isUrl = true)
                        valueRule("下一页 ruleNextPage", rssSource.ruleNextPage, RuleDefaults.LINK, isUrl = true)
                        valueRule("正文 ruleContent", rssSource.ruleContent, RuleDefaults.CONTENT)
                    }
                    out
                }

                _state.update {
                    it.copy(
                        running = false,
                        rows = rows,
                        totalMs = System.currentTimeMillis() - started,
                        html = response.body.take(SNIPPET_CHARS),
                        finalUrl = response.url,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                _state.update {
                    it.copy(
                        running = false,
                        error = FailureMessages.describe(failure),
                        totalMs = System.currentTimeMillis() - started,
                    )
                }
            }
        }
    }

    private fun parseHeaders(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = SourceJson.json.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject
                ?: return emptyMap()
            obj.mapNotNull { entry ->
                runCatching { entry.key to entry.value.jsonPrimitive.content }.getOrNull()
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    private companion object {
        const val SNIPPET_CHARS = 1_500
    }
}
