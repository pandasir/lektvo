package com.lektvo.reader.ui.rss

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.data.source.FailureMessages
import com.lektvo.reader.data.source.RssCategory
import com.lektvo.reader.domain.source.Article
import com.lektvo.reader.domain.source.RssSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RssUiState(
    val source: RssSource? = null,
    val categories: List<RssCategory> = emptyList(),
    val selectedCategory: Int = 0,
    val articles: List<Article> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
)

/**
 * 订阅源列表（任务 8.1 / 8.2 / 8.5）。
 *
 * 刷新失败只提示、不清空列表——这是「断网时还能看上次内容」的唯一实现。
 */
/** 按订阅源 URL 记住上次选中的分类地址与各分类滚动位置，返回或切页签后恢复浏览位置（见 design.md Decision 6）。 */
internal object RssBrowseCache {
    private val selectedCategoryUrl = mutableMapOf<String, String>()
    private val scrollPositions = mutableMapOf<String, Pair<Int, Int>>()

    fun getCategoryUrl(sourceUrl: String): String? = selectedCategoryUrl[sourceUrl]
    fun setCategoryUrl(sourceUrl: String, categoryUrl: String) {
        selectedCategoryUrl[sourceUrl] = categoryUrl
    }

    fun getScroll(sourceUrl: String, categoryUrl: String): Pair<Int, Int> =
        scrollPositions["$sourceUrl|$categoryUrl"] ?: (0 to 0)

    fun setScroll(sourceUrl: String, categoryUrl: String, index: Int, offset: Int) {
        scrollPositions["$sourceUrl|$categoryUrl"] = index to offset
    }
}

class RssViewModel(
    private val container: AppContainer,
    private val sourceUrl: String,
) : ViewModel() {

    private val _state = MutableStateFlow(RssUiState())
    val state: StateFlow<RssUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val source = container.sources.rssSource(sourceUrl)
            if (source == null) {
                _state.update { it.copy(loading = false, error = "找不到该订阅源") }
                return@launch
            }
            val categories = container.rss.categories(source)
            val savedUrl = RssBrowseCache.getCategoryUrl(sourceUrl)
            val restoredIndex = if (savedUrl != null) {
                categories.indexOfFirst { it.url == savedUrl }.takeIf { it >= 0 } ?: 0
            } else 0
            _state.update { it.copy(source = source, categories = categories, selectedCategory = restoredIndex) }
            observe(sourceUrl)
            refresh()
        }
    }

    private var refreshJob: kotlinx.coroutines.Job? = null
    private val pages = mutableMapOf<Int, List<Article>>()
    private var stored = emptyList<Article>()

    private fun articles(index: Int): List<Article> {
        val cached = pages[index] ?: return if (_state.value.categories.size <= 1) stored else emptyList()
        val known = stored.associateBy { it.url }
        return cached.map { known[it.url] ?: it }
    }

    fun selectCategory(index: Int) {
        if (index == _state.value.selectedCategory) return
        _state.value.categories.getOrNull(index)?.url?.let { RssBrowseCache.setCategoryUrl(sourceUrl, it) }
        _state.update { it.copy(selectedCategory = index, articles = articles(index)) }
        refresh()
    }

    fun refresh() {
        val current = _state.value
        val source = current.source ?: return
        val category = current.categories.getOrNull(current.selectedCategory) ?: return
        _state.update { it.copy(refreshing = true, error = null) }
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            try {
                val rows = container.rss.refresh(source, category.url)
                if (current.selectedCategory != _state.value.selectedCategory) return@launch
                pages[current.selectedCategory] = rows.distinctBy { it.url }
                _state.update { it.copy(refreshing = false, loading = false, articles = articles(it.selectedCategory)) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                _state.update {
                    it.copy(
                        refreshing = false,
                        loading = false,
                        // 失败保留旧列表，只提示
                        error = "刷新失败：${FailureMessages.describe(failure)}",
                    )
                }
            }
        }
    }

    fun markRead(article: Article) {
        viewModelScope.launch { container.rss.markRead(sourceUrl, article.url) }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    private fun observe(sourceId: String) {
        viewModelScope.launch {
            container.rss.observe(sourceId).collect { list ->
                stored = list
                _state.update { it.copy(articles = articles(it.selectedCategory), loading = false) }
            }
        }
    }
}

data class RssArticleUiState(
    val title: String = "",
    val url: String = "",
    val content: String? = null,
    val loading: Boolean = true,
    /** 没有正文规则或抽取失败 → 用内置网页视图 */
    val openInWebView: Boolean = false,
    val error: String? = null,
)

/** 文章阅读（任务 8.4）：有正文规则抽正文，没有就用内置网页。 */
class RssArticleViewModel(
    private val container: AppContainer,
    private val sourceUrl: String,
    val articleUrl: String,
    title: String,
) : ViewModel() {

    private val _state = MutableStateFlow(RssArticleUiState(title = title, url = articleUrl))
    val state: StateFlow<RssArticleUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val source = container.sources.rssSource(sourceUrl)
            if (source == null) {
                _state.update { it.copy(loading = false, openInWebView = true) }
                return@launch
            }
            if (source.ruleContent.isNullOrBlank()) {
                _state.update { it.copy(loading = false, openInWebView = true) }
                return@launch
            }
            try {
                val content = container.rss.content(source, articleUrl)
                _state.update {
                    it.copy(
                        loading = false,
                        content = content,
                        openInWebView = content == null,
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                // 抽取失败降级为原网页，而不是显示错误页
                _state.update { it.copy(loading = false, openInWebView = true) }
            }
        }
    }
}
