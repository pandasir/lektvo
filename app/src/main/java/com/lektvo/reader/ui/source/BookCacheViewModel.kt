package com.lektvo.reader.ui.source

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.data.source.BulkCacheResult
import com.lektvo.reader.data.source.BookCacheManager
import com.lektvo.reader.data.source.FailureMessages
import com.lektvo.reader.data.source.TocUpdate
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BookCacheUiState(
    val book: Book? = null,
    val chapters: Int = 0,
    val cached: Int = 0,
    val bytes: Long = 0,
    val estimateBytes: Long = 0,
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val result: BulkCacheResult? = null,
    val tocUpdate: TocUpdate? = null,
    val message: String? = null,
    val error: String? = null,
) {
    val percent: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
}

/** 缓存管理（任务 7.1 ~ 7.4）：缓存全本、更新目录、清理。 */
class BookCacheViewModel(
    private val container: AppContainer,
    private val bookId: String,
) : ViewModel() {

    private val _state = MutableStateFlow(BookCacheUiState())
    val state: StateFlow<BookCacheUiState> = _state.asStateFlow()

    private val manager = BookCacheManager(
        books = container.books,
        sources = container.sources,
        cache = container.chapterCache,
        remote = container.netChapters,
        engine = container.bookEngine,
    )

    private var job: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val book = container.books.find(bookId) ?: return@launch
            val chapters: List<Chapter> = container.books.chapters(bookId)
            _state.update {
                it.copy(
                    book = book,
                    chapters = chapters.size,
                    cached = book.cachedChapters,
                    bytes = manager.cacheBytes(bookId),
                    estimateBytes = manager.estimateRemainingBytes(book, chapters),
                )
            }
        }
    }

    fun cacheAll() {
        if (job?.isActive == true) return
        _state.update { it.copy(running = true, done = 0, total = it.chapters, result = null, error = null) }
        job = viewModelScope.launch {
            try {
                val result = manager.cacheAll(
                    bookId = bookId,
                    onProgress = { done, total -> _state.update { it.copy(done = done, total = total) } },
                )
                _state.update { it.copy(running = false, result = result) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                _state.update { it.copy(running = false, message = "已取消，已缓存的章节保留") }
                throw cancelled
            } catch (failure: Throwable) {
                _state.update { it.copy(running = false, error = FailureMessages.describe(failure)) }
            } finally {
                refresh()
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.update { it.copy(running = false) }
        refresh()
    }

    fun refreshToc() {
        if (job?.isActive == true) return
        _state.update { it.copy(running = true, tocUpdate = null, error = null) }
        job = viewModelScope.launch {
            try {
                val update = manager.refreshToc(bookId)
                _state.update { it.copy(running = false, tocUpdate = update) }
            } catch (failure: Throwable) {
                _state.update { it.copy(running = false, error = FailureMessages.describe(failure)) }
            } finally {
                refresh()
            }
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            manager.clearBook(bookId)
            _state.update { it.copy(result = null, message = "已清空本书缓存") }
            refresh()
        }
    }
}
