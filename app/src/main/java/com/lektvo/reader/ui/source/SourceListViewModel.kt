package com.lektvo.reader.ui.source

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.data.source.SourceJson
import com.lektvo.reader.domain.source.Source
import com.lektvo.reader.domain.source.SourceKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SourceListUiState(
    val kind: SourceKind = SourceKind.BOOK,
    val sources: List<Source> = emptyList(),
    val groups: List<String> = emptyList(),
    val groupFilter: String? = null,
    val query: String = "",
    val total: Int = 0,
    val enabled: Int = 0,
    val detail: Source? = null,
    val confirmDelete: Source? = null,
) {
    /** 搜索上限（design D5）：启用源超过上限时，搜索只取前 N 个。 */
    val overSearchLimit: Boolean get() = enabled > SourceSearchLimit.MAX_SOURCES

    val detailParsed: com.lektvo.reader.domain.source.BookSource?
        get() = detail?.let { SourceJson.decodeBookSource(it.ruleJson) }
}

object SourceSearchLimit {
    const val MAX_SOURCES = 30
}

@OptIn(ExperimentalCoroutinesApi::class)
class SourceListViewModel(private val container: AppContainer) : ViewModel() {

    private val kind = MutableStateFlow(SourceKind.BOOK)
    private val query = MutableStateFlow("")
    private val groupFilter = MutableStateFlow<String?>(null)
    private val detail = MutableStateFlow<Source?>(null)
    private val confirmDelete = MutableStateFlow<Source?>(null)
    private val groups = MutableStateFlow<List<String>>(emptyList())
    private val counts = MutableStateFlow(0 to 0)

    private val _state = MutableStateFlow(SourceListUiState())
    val state: StateFlow<SourceListUiState> = _state.asStateFlow()

    private data class Filtered(val sources: List<Source>, val group: String?, val query: String)

    init {
        viewModelScope.launch {
            val sourceFlow = kind.flatMapLatest { k -> container.sources.observeByKind(k) }
            combine(sourceFlow, query, groupFilter) { list, q, group ->
                Filtered(
                    sources = list.filter { source ->
                        (group == null || source.group == group) &&
                            (q.isBlank() || source.name.contains(q, ignoreCase = true))
                    },
                    group = group,
                    query = q,
                )
            }.combine(counts) { filtered, count -> filtered to count }
                .combine(groups) { (filtered, count), groupList ->
                    Quad(filtered, count, groupList)
                }
                .combine(detail) { quad, detailSource -> quad to detailSource }
                .combine(confirmDelete) { (quad, detailSource), confirm ->
                    SourceListUiState(
                        kind = kind.value,
                        sources = quad.filtered.sources,
                        groups = quad.groups,
                        groupFilter = quad.filtered.group,
                        query = quad.filtered.query,
                        total = quad.counts.first,
                        enabled = quad.counts.second,
                        detail = detailSource,
                        confirmDelete = confirm,
                    )
                }
                .collect { state -> _state.value = state }
        }

        viewModelScope.launch {
            kind.collect { k ->
                groups.value = container.sources.groups(k)
                counts.value = container.sources.count(k) to container.sources.enabledCount(k)
            }
        }
    }

    fun setKind(value: SourceKind) {
        kind.value = value
        groupFilter.value = null
        _state.update { it.copy(kind = value, query = "", groupFilter = null) }
    }

    fun setQuery(value: String) { query.value = value }

    fun setGroup(value: String?) { groupFilter.value = value }

    fun toggleEnabled(source: Source) {
        viewModelScope.launch {
            container.sources.setEnabled(source.url, !source.enabled)
            refreshCounts()
        }
    }

    /** 按分组批量启用（任务 5.2）：3900 条源逐条点不现实。 */
    fun setGroupEnabled(group: String, enabled: Boolean) {
        viewModelScope.launch {
            container.sources.setGroupEnabled(group, enabled)
            refreshCounts()
        }
    }

    fun openDetail(source: Source) { detail.value = source }
    fun closeDetail() { detail.value = null }

    fun requestDelete(source: Source) { confirmDelete.value = source }
    fun cancelDelete() { confirmDelete.value = null }

    fun confirmDelete() {
        val target = confirmDelete.value ?: return
        viewModelScope.launch {
            container.sources.delete(target.url)
            confirmDelete.value = null
            detail.value = null
            groups.value = container.sources.groups(kind.value)
            refreshCounts()
        }
    }

    private fun refreshCounts() {
        viewModelScope.launch {
            counts.value = container.sources.count(kind.value) to
                container.sources.enabledCount(kind.value)
        }
    }

    private data class Quad(val filtered: Filtered, val counts: Pair<Int, Int>, val groups: List<String>)
}
