package com.lektvo.reader.ui.source

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.data.source.SearchFailure
import com.lektvo.reader.data.source.SearchHit
import com.lektvo.reader.data.source.SearchOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive

internal val SearchHit.identity get() = sourceId to book.bookUrl

private val AUTHOR_PREFIX_REGEX = Regex("""^(?:作者|著)\s*[:：]?\s*""")

internal fun normalizeAuthor(raw: String?): String =
    raw.orEmpty().trim().replace(AUTHOR_PREFIX_REGEX, "").trim()

internal fun groupedHits(hits: List<SearchHit>, query: String, relevant: Boolean): List<List<SearchHit>> {
    val distinct = hits.distinctBy { it.identity }
    val authorsByTitle = distinct
        .mapNotNull { hit ->
            val title = hit.book.name.trim()
            val author = normalizeAuthor(hit.book.author)
            if (title.isNotEmpty() && author.isNotEmpty()) title to author else null
        }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, authors) -> authors.distinct() }

    val groups = distinct.groupBy { hit ->
        val title = hit.book.name.trim()
        val author = normalizeAuthor(hit.book.author)
        val resolvedAuthor = when {
            title.isEmpty() -> ""
            author.isNotEmpty() -> author
            else -> authorsByTitle[title]?.singleOrNull().orEmpty()
        }
        if (title.isEmpty() || resolvedAuthor.isEmpty()) Triple(false, hit.sourceId, hit.book.bookUrl)
        else Triple(true, title, resolvedAuthor)
    }.values.map { group ->
        // Prefer hits with an explicit non-empty author first so the group card displays the author name
        group.sortedByDescending { normalizeAuthor(it.book.author).isNotEmpty() }
    }
    return if (relevant) groups.sortedByDescending { it.first().book.name.trim() == query.trim() } else groups
}

data class SearchUiState(
    val submitted: String = "",
    val query: String = "",
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val enabledSources: Int = 0,
    val hits: List<SearchHit> = emptyList(),
    val failures: List<SearchFailure> = emptyList(),
    val searched: Boolean = false,
    val addingKey: String? = null,
    val addedBookId: String? = null,
    val error: String? = null,
) {
    val truncated: Boolean get() = enabledSources > total && total > 0
    val progressPercent: Float get() = if (total <= 0) 0f else done.toFloat() / total
}

/** 搜索页（任务 10.2 / 10.4）。 */
class SourceSearchViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    fun setQuery(value: String) = _state.update { it.copy(query = value) }

    fun clearError() = _state.update { it.copy(error = null) }

    private var activeSearch: kotlinx.coroutines.Job? = null

    fun search() {
        val query = _state.value.query.trim()
        if (query.isEmpty()) return
        activeSearch?.cancel()
        _state.update {
            it.copy(submitted = query, running = true, done = 0, total = 0, hits = emptyList(), failures = emptyList(), error = null)
        }
        activeSearch = viewModelScope.launch {
            try {
                val outcome: SearchOutcome = container.search.search(query, onBatch = { batch ->
                    if (isActive) _state.update { current ->
                        current.copy(hits = current.hits + batch.hits, failures = current.failures + listOfNotNull(batch.failure))
                    }
                }) { done, total ->
                    _state.update { it.copy(done = done, total = total) }
                }
                if (!isActive) return@launch
                _state.update {
                    it.copy(
                        running = false,
                        searched = true,
                        hits = outcome.hits,
                        failures = outcome.failures,
                        total = outcome.usedSources,
                        enabledSources = outcome.enabledSources,
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                _state.update {
                    it.copy(running = false, searched = true, error = failure.message ?: "搜索失败")
                }
            }
        }
    }

    fun addToShelf(hit: SearchHit) {
        if (_state.value.addingKey != null) return
        val key = hit.sourceId + "|" + hit.book.bookUrl
        _state.update { it.copy(addingKey = key, error = null) }
        viewModelScope.launch {
            try {
                val bookId = container.search.addToShelf(hit)
                _state.update { it.copy(addingKey = null, addedBookId = bookId) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                _state.update {
                    it.copy(
                        addingKey = null,
                        error = "加入书架失败：${com.lektvo.reader.data.source.FailureMessages.describe(failure)}",
                    )
                }
            }
        }
    }

    fun consumeAdded() = _state.update { it.copy(addedBookId = null) }
}
