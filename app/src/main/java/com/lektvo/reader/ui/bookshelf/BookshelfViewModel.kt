package com.lektvo.reader.ui.bookshelf

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.data.ShelfViewMode
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.keepsake.BookSeal
import com.lektvo.reader.domain.keepsake.resolveCoverSeal
import com.lektvo.reader.domain.model.ShelfItem
import com.lektvo.reader.domain.nurture.BookNurturePlan
import com.lektvo.reader.domain.source.SourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ShelfFilter(val label: String) {
    ALL("全部"),
    READING("在读"),
    NURTURING("养书"),
    FINISHED("已读完"),
    UNSTARTED("未读"),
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
    val ordinal: Int = 0,
    val intro: String? = null,
    val coverTemplate: String? = null,
    val coverMode: String? = null,
    val encoding: TextEncoding = TextEncoding.UTF8,
    val totalChars: Int = 0,
    val chapterCount: Int = 0,
    val createdAt: Long = 0L,
    val lastOpenedAt: Long? = null,
    val lastSessionEndedAt: Long? = null,
    val sourceFileName: String = "",
    val isRemote: Boolean = false,
    val cacheState: com.lektvo.reader.domain.model.BookCacheState = com.lektvo.reader.domain.model.BookCacheState.LOCAL,
    val coverUrl: String? = null,
    val sourceId: String? = null,
    val sourceBookUrl: String? = null,
    val currentRound: Int = 1,
    val completedRounds: Int = 0,
    val manualSeal: BookSeal? = null,
    val hideCoverSeal: Boolean = false,
    val coverSeal: BookSeal? = null,
)

data class BookshelfUiState(
    val items: List<ShelfCard> = emptyList(),
    val viewMode: ShelfViewMode = ShelfViewMode.GRID,
    val filter: ShelfFilter = ShelfFilter.ALL,
    val sort: ShelfSort = ShelfSort.RECENT,
    val query: String = "",
    val searchActive: Boolean = false,
    val loading: Boolean = true,
    val selected: Set<String> = emptySet(),
    val selectionMode: Boolean = false,
    val confirmDeleteSelected: Boolean = false,
    val counts: Map<ShelfFilter, Int> = emptyMap(),
    val totalBooks: Int = 0,
    val reading: List<ShelfCard> = emptyList(),
    val focusedId: String? = null,
    val nurturePlans: Map<String, BookNurturePlan> = emptyMap(),
    val reachedNurtureCount: Int = 0,
    val nurtureRefreshing: Boolean = false,
    val singleSelectedRemoteBook: ShelfCard? = null,
) {
    val isEmpty: Boolean get() = !loading && items.isEmpty()
    val emptyBecauseFilter: Boolean get() = items.isEmpty() && (filter != ShelfFilter.ALL || query.isNotBlank())
    val isEmptyShelf: Boolean get() = !loading && totalBooks == 0
    val continueCard: ShelfCard? get() = reading.find { it.id == focusedId } ?: reading.firstOrNull()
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
        nurturePlans: Map<String, BookNurturePlan> = emptyMap(),
        completedRounds: Map<String, Int> = emptyMap(),
        lastSessions: Map<String, Long> = emptyMap(),
    ): List<ShelfCard> {
        val filtered = items.filter { item ->
            when (filter) {
                ShelfFilter.ALL -> true
                ShelfFilter.READING -> item.started && !item.finished
                ShelfFilter.NURTURING -> item.book.id in nurturePlans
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
        return sorted.map {
            it.toCard(
                availableSources = availableSources,
                completedRounds = completedRounds[it.book.id] ?: 0,
                lastSessionEndedAt = lastSessions[it.book.id],
            )
        }
    }

    /** 各状态的数量，用于筛选胶囊上的角标。 */
    fun counts(
        items: List<ShelfItem>,
        nurturePlans: Map<String, BookNurturePlan> = emptyMap(),
    ): Map<ShelfFilter, Int> = mapOf(
        ShelfFilter.ALL to items.size,
        ShelfFilter.READING to items.count { it.started && !it.finished },
        ShelfFilter.NURTURING to items.count { it.book.id in nurturePlans },
        ShelfFilter.FINISHED to items.count { it.finished },
        ShelfFilter.UNSTARTED to items.count { !it.started },
    )

    fun reading(
        items: List<ShelfItem>,
        sources: Set<String> = emptySet(),
        completedRounds: Map<String, Int> = emptyMap(),
        lastSessions: Map<String, Long> = emptyMap(),
    ) = items
        .filter { it.started && !it.finished }
        .sortedByDescending { it.book.lastOpenedAt ?: it.progress?.updatedAt }
        .map { it.toCard(sources, completedRounds[it.book.id] ?: 0, lastSessions[it.book.id]) }

    fun chapterName(card: ShelfCard, title: String?) = title?.takeIf { it.isNotBlank() } ?: card.chapterLabel

    fun ShelfItem.toCard(
        availableSources: Set<String> = emptySet(),
        completedRounds: Int = 0,
        lastSessionEndedAt: Long? = null,
    ): ShelfCard {
        val label = when {
            !started -> "未读"
            finished -> "已读完"
            else -> "第 ${(progress?.chapterOrdinal ?: 0) + 1} 章"
        }
        val manual = BookSeal.fromNameOrNull(book.manualSeal)
        return ShelfCard(
            id = book.id,
            title = book.title,
            author = book.author,
            percent = percent,
            started = started,
            finished = finished,
            chapterLabel = label,
            ordinal = progress?.chapterOrdinal ?: 0,
            intro = book.intro,
            coverTemplate = book.coverTemplate,
            coverMode = book.coverMode,
            encoding = book.encoding,
            totalChars = book.totalChars,
            chapterCount = book.chapterCount,
            createdAt = book.createdAt,
            lastOpenedAt = book.lastOpenedAt,
            lastSessionEndedAt = lastSessionEndedAt,
            sourceFileName = book.sourceFileName,
            isRemote = book.isRemote,
            cacheState = cacheStateOf(book, availableSources),
            coverUrl = book.coverUrl,
            sourceId = book.sourceId,
            sourceBookUrl = book.sourceBookUrl,
            currentRound = book.currentRound,
            completedRounds = completedRounds,
            manualSeal = manual,
            hideCoverSeal = book.hideCoverSeal,
            coverSeal = resolveCoverSeal(completedRounds, manual, book.hideCoverSeal),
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
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class BookshelfViewModel(private val container: AppContainer) : ViewModel() {

    private val repository = container.books

    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow(ShelfFilter.ALL)
    private val sort = MutableStateFlow(ShelfSort.RECENT)
    private val searchActive = MutableStateFlow(false)
    private val focusedId = MutableStateFlow<String?>(null)

    fun focus(id: String) { focusedId.value = id }

    suspend fun chapterName(card: ShelfCard): String = ShelfProjection.chapterName(
        card, repository.chapter(card.id, card.ordinal)?.title,
    )

    suspend fun loadQuickRecap(bookId: String, round: Int): com.lektvo.reader.data.ReadingMemoryRepository.ReadingRecap? =
        container.readingMemory.recap(bookId, round = round)

    private val selection = MutableStateFlow(Selection(false, emptySet()))
    private val confirmDeleteSelected = MutableStateFlow(false)
    private val nurtureRefreshing = MutableStateFlow(false)

    private data class Selection(val active: Boolean, val ids: Set<String>)

    private val eventsChannel = Channel<ShelfEvent>(Channel.BUFFERED)
    val events: Flow<ShelfEvent> = eventsChannel.receiveAsFlow()

    private val shelf = query
        .debounce { if (it.isBlank()) 0L else 180L }
        .distinctUntilChanged()
        .flatMapLatest { q ->
            if (q.isBlank()) repository.observeShelf() else repository.search(q)
        }

    private data class Params(val query: String, val filter: ShelfFilter, val sort: ShelfSort)

    private val params = combine(query, filter, sort) { q, f, s -> Params(q, f, s) }

    private data class Core(
        val items: List<ShelfItem>,
        val params: Params,
        val sources: Set<String>,
    )

    // 本地书不需要书源状态；只有书架里存在网络书时才订阅书源，避免空书架也初始化
    // SourceRepository / OkHttpClient 等一整套网络组件。
    private val shelfAndSources = shelf.flatMapLatest { items ->
        if (items.none { it.book.isRemote }) {
            flowOf(items to emptySet<String>())
        } else {
            container.sources.observeEnabledUrls(SourceKind.BOOK).map { urls ->
                items to urls
            }
        }
    }

    private val core = combine(shelfAndSources, params) { (items, sources), current ->
        Core(items, current, sources)
    }

    private val nurturePlans = container.serialNurture.observeActivePlans()
        .map { list -> list.associateBy { it.bookId } }

    private val completedRounds = container.readingKeepsake.observeCompletedRoundCounts()

    private val lastSessions = container.readingMemory.observeLastReading()
        .map { rows -> rows.associate { it.bookId to it.endedAt } }

    private data class Meta(
        val plans: Map<String, BookNurturePlan>,
        val rounds: Map<String, Int>,
        val sessions: Map<String, Long>,
    )

    val state: StateFlow<BookshelfUiState> = combine(
        core,
        container.settings.shelfViewMode,
        searchActive,
        selection,
        combine(nurturePlans, completedRounds, lastSessions, ::Meta),
    ) { loaded, viewMode, searching, selectionState, meta ->
        val plans = meta.plans
        val rounds = meta.rounds
        val sessions = meta.sessions
        val items = loaded.items
        val current = loaded.params
        val projected = ShelfProjection.project(items, current.filter, current.sort, loaded.sources, plans, rounds, sessions)
        val visibleIds = projected.mapTo(hashSetOf()) { it.id }
        val validSelected = selectionState.ids.filter { it in visibleIds }.toSet()
        val singleRemote = if (selectionState.active && validSelected.size == 1) {
            with(ShelfProjection) {
                items.find { it.book.id == validSelected.first() && it.book.isRemote }
                    ?.toCard(loaded.sources, rounds[validSelected.first()] ?: 0, sessions[validSelected.first()])
            }
        } else {
            null
        }
        BookshelfUiState(
            items = projected,
            viewMode = viewMode,
            filter = current.filter,
            sort = current.sort,
            query = current.query,
            searchActive = searching,
            loading = false,
            counts = ShelfProjection.counts(items, plans),
            totalBooks = items.size,
            reading = ShelfProjection.reading(items, loaded.sources, rounds, sessions),
            selected = validSelected,
            selectionMode = selectionState.active,
            nurturePlans = plans,
            reachedNurtureCount = plans.values.count { it.isReached },
            singleSelectedRemoteBook = singleRemote,
        )
    }.combine(focusedId) { state, id -> state.copy(focusedId = id) }
        .combine(confirmDeleteSelected) { state, confirm -> state.copy(confirmDeleteSelected = confirm) }
        .combine(nurtureRefreshing) { state, refreshing -> state.copy(nurtureRefreshing = refreshing) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BookshelfUiState())

    fun refreshNurturePlans() {
        val ids = state.value.nurturePlans.keys.toList()
        if (ids.isEmpty() || nurtureRefreshing.value) return
        viewModelScope.launch {
            nurtureRefreshing.value = true
            try {
                ids.forEach { id ->
                    runCatching { container.cacheManager.refreshToc(id) }
                }
            } finally {
                nurtureRefreshing.value = false
            }
        }
    }

    fun refreshNurtureBook(bookId: String) {
        if (nurtureRefreshing.value) return
        viewModelScope.launch {
            nurtureRefreshing.value = true
            try {
                runCatching { container.cacheManager.refreshToc(bookId) }
            } finally {
                nurtureRefreshing.value = false
            }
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
        focus(bookId)
        exitSelection()
        viewModelScope.launch {
            repository.touch(bookId)
            eventsChannel.send(ShelfEvent.OpenBook(bookId))
        }
    }

    fun requestImport() {
        viewModelScope.launch { eventsChannel.send(ShelfEvent.OpenImport) }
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
        val ids = state.value.selected.toList()
        confirmDeleteSelected.value = false
        exitSelection()
        if (ids.isEmpty()) return
        viewModelScope.launch { removeBooks(ids) }
    }

    private suspend fun removeBooks(ids: List<String>) = withContext(Dispatchers.IO) {
        ids.forEach { id ->
            container.nurtureCoordinator.onBookDeleted(id)
            container.contentSource.forgetBook(id)
            container.covers.evict(id)
            repository.delete(id)
        }
    }
}
