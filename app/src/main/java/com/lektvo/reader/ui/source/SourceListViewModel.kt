package com.lektvo.reader.ui.source

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.data.source.SourceJson
import com.lektvo.reader.domain.source.Source
import com.lektvo.reader.domain.source.SourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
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
    val error: String? = null,
) {
    /** 搜索上限（design D5）：启用源超过上限时，搜索只取前 N 个。 */
    val overSearchLimit: Boolean get() = enabled > SourceSearchLimit.MAX_SOURCES

    val detailParsed: com.lektvo.reader.domain.source.BookSource?
        get() = detail?.let { SourceJson.decodeBookSource(it.ruleJson) }
}

object SourceSearchLimit {
    const val MAX_SOURCES = 30
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class SourceListViewModel(
    private val container: AppContainer,
    initialKind: SourceKind = SourceKind.BOOK,
) : ViewModel() {

    private data class SourceSnapshot(
        val list: List<Source>,
        val groups: List<String>,
        val enabled: Int,
    )

    private val kind = MutableStateFlow(initialKind)
    private val query = MutableStateFlow("")
    private val debouncedQuery = query
        .debounce { if (it.isBlank()) 0L else 150L }
        .distinctUntilChanged()
    private val groupFilter = MutableStateFlow<String?>(null)
    private val detail = MutableStateFlow<Source?>(null)
    private val confirmDelete = MutableStateFlow<Source?>(null)
    private val error = MutableStateFlow<String?>(null)
    private val _state = MutableStateFlow(SourceListUiState(kind = initialKind))
    val state: StateFlow<SourceListUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val filtered = kind.flatMapLatest { type ->
                val snapshot = container.sources.observeByKind(type).map { list ->
                    SourceSnapshot(
                        list = list,
                        groups = list.mapNotNull { it.group }.filter { it.isNotBlank() }.distinct().sorted(),
                        enabled = list.count { it.enabled },
                    )
                }
                combine(snapshot, debouncedQuery, groupFilter) { snap, text, group ->
                    SourceListUiState(
                        kind = type,
                        sources = snap.list.filter { (group == null || it.group == group) && it.name.contains(text, true) },
                        groups = snap.groups,
                        groupFilter = group,
                        query = text,
                        total = snap.list.size,
                        enabled = snap.enabled,
                    )
                }.flowOn(Dispatchers.Default)
            }
            combine(filtered, query, detail, confirmDelete, error) { list, rawQuery, selected, pending, message ->
                list.copy(query = rawQuery, detail = selected, confirmDelete = pending, error = message)
            }.collect { _state.value = it }
        }
    }

    fun setKind(value: SourceKind) {
        query.value = ""
        kind.value = value
        groupFilter.value = null
        _state.update { it.copy(kind = value, query = "", groupFilter = null) }
    }

    fun setQuery(value: String) { query.value = value }

    fun setGroup(value: String?) { groupFilter.value = value }

    private fun updateSource(action: suspend () -> Unit) {
        viewModelScope.launch {
            error.value = null
            try {
                action()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error.value = "状态更新失败，请重试"
            }
        }
    }

    fun toggleEnabled(source: Source) = updateSource {
        container.sources.setEnabled(source.url, !source.enabled)
        if (detail.value?.url == source.url) detail.value = source.copy(enabled = !source.enabled)
    }

    /** 按分组批量启用（任务 5.2）：3900 条源逐条点不现实。 */
    fun setGroupEnabled(group: String, enabled: Boolean) {
        updateSource {
            container.sources.setGroupEnabled(group, enabled)
        }
    }

    fun openDetail(source: Source) {
        detail.value = source
        if (source.ruleJson.isEmpty()) {
            viewModelScope.launch {
                val full = container.sources.find(source.url)
                if (full != null && detail.value?.url == source.url) {
                    detail.value = full
                }
            }
        }
    }
    fun closeDetail() { detail.value = null }

    fun requestDelete(source: Source) { confirmDelete.value = source }
    fun cancelDelete() { confirmDelete.value = null }

    fun confirmDelete() {
        val target = confirmDelete.value ?: return
        updateSource {
            container.sources.delete(target.url)
            confirmDelete.value = null
            detail.value = null
        }
    }
}
