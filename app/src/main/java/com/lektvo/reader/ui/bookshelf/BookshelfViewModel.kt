package com.lektvo.reader.ui.bookshelf

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.data.ShelfViewMode
import com.lektvo.reader.domain.model.ShelfItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class ShelfFilter(val label: String) {
    ALL("全部"),
    READING("在读"),
    FINISHED("已读完"),
    UNSTARTED("未开始"),
}

enum class ShelfSort(val label: String) {
    RECENT("最近阅读"),
    TITLE("书名"),
    IMPORTED("导入时间"),
}

data class ShelfCard(
    val id: String,
    val title: String,
    val author: String?,
    val percent: Float,
    val started: Boolean,
    val finished: Boolean,
    val chapterLabel: String,
)

data class BookshelfUiState(
    val items: List<ShelfCard> = emptyList(),
    val viewMode: ShelfViewMode = ShelfViewMode.GRID,
    val filter: ShelfFilter = ShelfFilter.ALL,
    val sort: ShelfSort = ShelfSort.RECENT,
    val query: String = "",
    val searchActive: Boolean = false,
    val loading: Boolean = true,
    val editing: ShelfCard? = null,
    val deleting: ShelfCard? = null,
) {
    val isEmpty: Boolean get() = !loading && items.isEmpty()
    val emptyBecauseFilter: Boolean get() = items.isEmpty() && (filter != ShelfFilter.ALL || query.isNotBlank())
}

/** 筛选/排序/卡片投影：纯函数，便于单测（任务 5.3）。 */
object ShelfProjection {

    fun project(items: List<ShelfItem>, filter: ShelfFilter, sort: ShelfSort): List<ShelfCard> {
        val filtered = items.filter { item ->
            when (filter) {
                ShelfFilter.ALL -> true
                ShelfFilter.READING -> item.started && !item.finished
                ShelfFilter.FINISHED -> item.finished
                ShelfFilter.UNSTARTED -> !item.started
            }
        }
        val sorted = when (sort) {
            ShelfSort.RECENT -> filtered.sortedWith(
                compareByDescending<ShelfItem> { it.book.lastOpenedAt ?: Long.MIN_VALUE }
                    .thenByDescending { it.book.createdAt },
            )
            ShelfSort.TITLE -> filtered.sortedBy { it.book.title }
            ShelfSort.IMPORTED -> filtered.sortedByDescending { it.book.createdAt }
        }
        return sorted.map { it.toCard() }
    }

    private fun ShelfItem.toCard(): ShelfCard {
        val label = when {
            !started -> "未读"
            finished -> "已读完"
            else -> "第 ${(progress?.chapterOrdinal ?: 0) + 1} 章"
        }
        return ShelfCard(
            id = book.id,
            title = book.title,
            author = book.author,
            percent = percent,
            started = started,
            finished = finished,
            chapterLabel = label,
        )
    }
}

sealed interface ShelfEvent {
    data class OpenBook(val bookId: String) : ShelfEvent
    data object OpenImport : ShelfEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class BookshelfViewModel(private val container: AppContainer) : ViewModel() {

    private val repository = container.books

    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow(ShelfFilter.ALL)
    private val sort = MutableStateFlow(ShelfSort.RECENT)
    private val searchActive = MutableStateFlow(false)
    private val editing = MutableStateFlow<ShelfCard?>(null)
    private val deleting = MutableStateFlow<ShelfCard?>(null)

    private val eventsChannel = Channel<ShelfEvent>(Channel.BUFFERED)
    val events: Flow<ShelfEvent> = eventsChannel.receiveAsFlow()

    private val shelf = query.flatMapLatest { q ->
        if (q.isBlank()) repository.observeShelf() else repository.search(q)
    }

    private data class Params(val query: String, val filter: ShelfFilter, val sort: ShelfSort)

    private val params = combine(query, filter, sort) { q, f, s -> Params(q, f, s) }

    val state: StateFlow<BookshelfUiState> = combine(
        shelf,
        params,
        container.settings.shelfViewMode,
        searchActive,
    ) { items, current, viewMode, searching ->
        BookshelfUiState(
            items = applyFilterAndSort(items, current.filter, current.sort),
            viewMode = viewMode,
            filter = current.filter,
            sort = current.sort,
            query = current.query,
            searchActive = searching,
            loading = false,
        )
    }.combine(editing) { state, editingCard -> state.copy(editing = editingCard) }
        .combine(deleting) { state, deletingCard -> state.copy(deleting = deletingCard) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BookshelfUiState())

    private fun applyFilterAndSort(
        items: List<ShelfItem>,
        filter: ShelfFilter,
        sort: ShelfSort,
    ): List<ShelfCard> = ShelfProjection.project(items, filter, sort)

    fun setViewMode(mode: ShelfViewMode) {
        viewModelScope.launch { container.settings.setShelfViewMode(mode) }
    }

    fun setFilter(value: ShelfFilter) { filter.value = value }

    fun setSort(value: ShelfSort) { sort.value = value }

    fun toggleSearch() {
        searchActive.value = !searchActive.value
        if (!searchActive.value) query.value = ""
    }

    fun setQuery(value: String) { query.value = value }

    fun open(bookId: String) {
        viewModelScope.launch {
            repository.touch(bookId)
            eventsChannel.send(ShelfEvent.OpenBook(bookId))
        }
    }

    fun requestImport() {
        viewModelScope.launch { eventsChannel.send(ShelfEvent.OpenImport) }
    }

    fun startEdit(card: ShelfCard) { editing.value = card }

    fun cancelEdit() { editing.value = null }

    fun saveEdit(title: String, author: String?) {
        val card = editing.value ?: return
        editing.value = null
        viewModelScope.launch { repository.updateMeta(card.id, title.trim(), author?.trim()?.ifBlank { null }) }
    }

    fun startDelete(card: ShelfCard) { deleting.value = card }

    fun cancelDelete() { deleting.value = null }

    fun confirmDelete() {
        val card = deleting.value ?: return
        deleting.value = null
        viewModelScope.launch {
            container.contentSource.forgetBook(card.id)
            repository.delete(card.id)
        }
    }
}
