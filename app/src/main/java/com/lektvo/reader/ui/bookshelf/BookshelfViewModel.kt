package com.lektvo.reader.ui.bookshelf

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.data.ShelfViewMode
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.ShelfItem
import com.lektvo.reader.ui.common.BookInfo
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
    val encoding: TextEncoding = TextEncoding.UTF8,
    val totalChars: Int = 0,
    val chapterCount: Int = 0,
    val createdAt: Long = 0L,
    val lastOpenedAt: Long? = null,
    val sourceFileName: String = "",
    val isRemote: Boolean = false,
    val cacheState: com.lektvo.reader.domain.model.BookCacheState = com.lektvo.reader.domain.model.BookCacheState.LOCAL,
    val coverUrl: String? = null,
    val sourceId: String? = null,
    val sourceBookUrl: String? = null,
) {
    fun toInfo(): BookInfo = BookInfo(
        id = id,
        title = title,
        author = author,
        encoding = encoding,
        totalChars = totalChars,
        chapterCount = chapterCount,
        createdAt = createdAt,
        lastOpenedAt = lastOpenedAt,
        percent = percent,
        started = started,
        finished = finished,
        chapterLabel = chapterLabel,
        sourceFileName = sourceFileName,
        coverUrl = coverUrl,
        sourceId = sourceId,
        sourceBookUrl = sourceBookUrl,
    )
}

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
    val detail: ShelfCard? = null,
    val selected: Set<String> = emptySet(),
    val selectionMode: Boolean = false,
    val confirmDeleteSelected: Boolean = false,
    val counts: Map<ShelfFilter, Int> = emptyMap(),
    val totalBooks: Int = 0,
    val continueCard: ShelfCard? = null,
) {
    val isEmpty: Boolean get() = !loading && items.isEmpty()
    val emptyBecauseFilter: Boolean get() = items.isEmpty() && (filter != ShelfFilter.ALL || query.isNotBlank())
    val isEmptyShelf: Boolean get() = !loading && totalBooks == 0
    val showContinueCard: Boolean
        get() = continueCard != null && !searchActive && filter == ShelfFilter.ALL && !selectionMode
}

/** 筛选/排序/卡片投影：纯函数，便于单测（任务 5.3）。 */
object ShelfProjection {

    fun project(
        items: List<ShelfItem>,
        filter: ShelfFilter,
        sort: ShelfSort,
        availableSources: Set<String> = emptySet(),
    ): List<ShelfCard> {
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
        return sorted.map { it.toCard(availableSources) }
    }

    /** 各状态的数量，用于筛选胶囊上的角标。 */
    fun counts(items: List<ShelfItem>): Map<ShelfFilter, Int> = mapOf(
        ShelfFilter.ALL to items.size,
        ShelfFilter.READING to items.count { it.started && !it.finished },
        ShelfFilter.FINISHED to items.count { it.finished },
        ShelfFilter.UNSTARTED to items.count { !it.started },
    )

    /** 「继续阅读」卡片：最近打开过、还没读完的那一本。 */
    fun continueCard(items: List<ShelfItem>, availableSources: Set<String> = emptySet()): ShelfCard? = items
        .filter { it.started && !it.finished }
        .maxWithOrNull(
            compareBy<ShelfItem> { it.book.lastOpenedAt ?: Long.MIN_VALUE }
                .thenBy { it.progress?.updatedAt ?: 0L },
        )
        ?.toCard(availableSources)

    private fun ShelfItem.toCard(availableSources: Set<String> = emptySet()): ShelfCard {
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
            encoding = book.encoding,
            totalChars = book.totalChars,
            chapterCount = book.chapterCount,
            createdAt = book.createdAt,
            lastOpenedAt = book.lastOpenedAt,
            sourceFileName = book.sourceFileName,
            isRemote = book.isRemote,
            cacheState = cacheStateOf(book, availableSources),
            coverUrl = book.coverUrl,
            sourceId = book.sourceId,
            sourceBookUrl = book.sourceBookUrl,
        )
    }

    /** 五种状态：本地 / 需联网 / 部分缓存 / 可离线 / 源已失效（任务 6.4）。 */
    fun cacheStateOf(
        book: com.lektvo.reader.domain.model.Book,
        availableSources: Set<String>,
    ): com.lektvo.reader.domain.model.BookCacheState {
        if (!book.isRemote) return com.lektvo.reader.domain.model.BookCacheState.LOCAL
        if (book.sourceId !in availableSources) return com.lektvo.reader.domain.model.BookCacheState.SOURCE_MISSING
        return when {
            book.cachedChapters <= 0 -> com.lektvo.reader.domain.model.BookCacheState.NO_CACHE
            book.cachedChapters >= book.chapterCount -> com.lektvo.reader.domain.model.BookCacheState.FULL
            else -> com.lektvo.reader.domain.model.BookCacheState.PARTIAL
        }
    }
}

sealed interface ShelfEvent {
    data class OpenBook(val bookId: String) : ShelfEvent
    data object OpenImport : ShelfEvent
    data object OpenSettings : ShelfEvent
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
    private val detail = MutableStateFlow<ShelfCard?>(null)
    private val selection = MutableStateFlow(Selection(false, emptySet()))
    private val confirmDeleteSelected = MutableStateFlow(false)

    private data class Selection(val active: Boolean, val ids: Set<String>)

    private val eventsChannel = Channel<ShelfEvent>(Channel.BUFFERED)
    val events: Flow<ShelfEvent> = eventsChannel.receiveAsFlow()

    private val enabledSources = MutableStateFlow<Set<String>>(emptySet())

    private val shelf = query.flatMapLatest { q ->
        if (q.isBlank()) repository.observeShelf() else repository.search(q)
    }

    private data class Params(val query: String, val filter: ShelfFilter, val sort: ShelfSort)

    private val params = combine(query, filter, sort) { q, f, s -> Params(q, f, s) }

    private data class Core(
        val items: List<ShelfItem>,
        val params: Params,
        val sources: Set<String>,
    )

    private val core = combine(shelf, params, enabledSources) { items, current, sources ->
        Core(items, current, sources)
    }

    val state: StateFlow<BookshelfUiState> = combine(
        core,
        container.settings.shelfViewMode,
        searchActive,
        selection,
    ) { loaded, viewMode, searching, selectionState ->
        val items = loaded.items
        val current = loaded.params
        BookshelfUiState(
            items = applyFilterAndSort(items, current.filter, current.sort, loaded.sources),
            viewMode = viewMode,
            filter = current.filter,
            sort = current.sort,
            query = current.query,
            searchActive = searching,
            loading = false,
            counts = ShelfProjection.counts(items),
            totalBooks = items.size,
            continueCard = ShelfProjection.continueCard(items, loaded.sources),
            selected = selectionState.ids.filter { id -> items.any { it.book.id == id } }.toSet(),
            selectionMode = selectionState.active,
        )
    }.combine(editing) { state, editingCard -> state.copy(editing = editingCard) }
        .combine(deleting) { state, deletingCard -> state.copy(deleting = deletingCard) }
        .combine(detail) { state, detailCard -> state.copy(detail = detailCard) }
        .combine(confirmDeleteSelected) { state, confirm -> state.copy(confirmDeleteSelected = confirm) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BookshelfUiState())

    private fun applyFilterAndSort(
        items: List<ShelfItem>,
        filter: ShelfFilter,
        sort: ShelfSort,
        availableSources: Set<String> = emptySet(),
    ): List<ShelfCard> = ShelfProjection.project(items, filter, sort, availableSources)

    init {
        viewModelScope.launch {
            container.sources.observeEnabled(com.lektvo.reader.domain.source.SourceKind.BOOK)
                .collect { list -> enabledSources.value = list.map { it.url }.toSet() }
        }
    }

    fun setViewMode(mode: ShelfViewMode) {
        viewModelScope.launch { container.settings.setShelfViewMode(mode) }
    }

    fun setFilter(value: ShelfFilter) { filter.value = value }

    fun setSort(value: ShelfSort) { sort.value = value }

    fun toggleSearch() {
        searchActive.value = !searchActive.value
        if (!searchActive.value) query.value = ""
    }

    fun closeSearch() {
        searchActive.value = false
        query.value = ""
    }

    fun setQuery(value: String) { query.value = value }

    fun clearFilters() {
        filter.value = ShelfFilter.ALL
        query.value = ""
    }

    fun open(bookId: String) {
        exitSelection()
        viewModelScope.launch {
            repository.touch(bookId)
            eventsChannel.send(ShelfEvent.OpenBook(bookId))
        }
    }

    fun requestImport() {
        viewModelScope.launch { eventsChannel.send(ShelfEvent.OpenImport) }
    }

    /** 从头阅读：先把进度重置到第一章开头再打开。 */
    fun openFromStart(bookId: String) {
        exitSelection()
        viewModelScope.launch {
            repository.saveProgress(bookId, 0, 0)
            repository.touch(bookId)
            eventsChannel.send(ShelfEvent.OpenBook(bookId))
        }
    }

    fun requestSettings() {
        viewModelScope.launch { eventsChannel.send(ShelfEvent.OpenSettings) }
    }

    // ------------------------------------------------------------ 详情 / 编辑 / 删除

    fun openDetail(card: ShelfCard) { detail.value = card }

    fun closeDetail() { detail.value = null }

    fun startEdit(card: ShelfCard) {
        detail.value = null
        editing.value = card
    }

    fun cancelEdit() { editing.value = null }

    fun saveEdit(title: String, author: String?) {
        val card = editing.value ?: return
        editing.value = null
        viewModelScope.launch { repository.updateMeta(card.id, title.trim(), author?.trim()?.ifBlank { null }) }
    }

    fun setCustomCover(bookId: String, uri: android.net.Uri) {
        viewModelScope.launch {
            container.covers.saveCustomCover(bookId, uri, container.appContext.contentResolver)
        }
    }

    fun clearCover(bookId: String) {
        viewModelScope.launch {
            container.covers.clearCover(bookId)
        }
    }

    fun startDelete(card: ShelfCard) {
        detail.value = null
        deleting.value = card
    }

    fun cancelDelete() { deleting.value = null }

    fun confirmDelete() {
        val card = deleting.value ?: return
        deleting.value = null
        viewModelScope.launch { removeBooks(listOf(card.id)) }
    }

    // ------------------------------------------------------------ 多选

    fun toggleSelection(id: String) {
        val current = selection.value
        val ids = if (id in current.ids) current.ids - id else current.ids + id
        selection.value = current.copy(active = true, ids = ids)
    }

    fun beginSelection(id: String? = null) {
        selection.value = Selection(true, if (id == null) emptySet() else setOf(id))
    }

    fun exitSelection() { selection.value = Selection(false, emptySet()) }

    fun selectAll() {
        selection.value = Selection(true, state.value.items.map { it.id }.toSet())
    }

    fun requestDeleteSelected() { confirmDeleteSelected.value = true }

    fun cancelDeleteSelected() { confirmDeleteSelected.value = false }

    fun confirmDeleteSelected() {
        val ids = selection.value.ids.toList()
        confirmDeleteSelected.value = false
        exitSelection()
        if (ids.isEmpty()) return
        viewModelScope.launch { removeBooks(ids) }
    }

    private suspend fun removeBooks(ids: List<String>) {
        ids.forEach { id ->
            container.contentSource.forgetBook(id)
            container.covers.evict(id)
            repository.delete(id)
        }
    }
}
