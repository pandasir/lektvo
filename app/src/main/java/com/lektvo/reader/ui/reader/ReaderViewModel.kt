package com.lektvo.reader.ui.reader

import androidx.collection.LruCache
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.reader.FlipMode
import com.lektvo.reader.domain.reader.PageBreaker
import com.lektvo.reader.domain.reader.ChapterLayout
import com.lektvo.reader.domain.reader.Paginated
import com.lektvo.reader.domain.reader.PaginationEngine
import com.lektvo.reader.domain.reader.ReaderSettings
import com.lektvo.reader.domain.reader.ReaderTheme
import android.graphics.Typeface
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

data class ReaderUiState(
    val book: Book? = null,
    val chapters: List<Chapter> = emptyList(),
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val paginated: Paginated? = null,
    val pageIndex: Int = 0,
    val settings: ReaderSettings = ReaderSettings(),
    val controlsVisible: Boolean = false,
    val tocOpen: Boolean = false,
    val settingsOpen: Boolean = false,
    val loading: Boolean = true,
    val boundaryHint: String? = null,
    /** 滚动模式下当前可见区域首字符在原章中的位置（分页模式不使用）。 */
    val scrollSourceOffset: Int = 0,
) {
    val pageCount: Int get() = paginated?.pageCount ?: 0
    val progressPercent: Float
        get() {
            val total = book?.totalChars ?: 0
            if (total <= 0 || paginated == null) return 0f
            val before = chapters.take(chapterIndex).sumOf { it.charCount }
            val within = if (settings.flipMode == FlipMode.SCROLL) {
                scrollSourceOffset
            } else {
                paginated.pages.getOrNull(pageIndex)?.startSource ?: 0
            }
            return ((before + within).toFloat() / total).coerceIn(0f, 1f)
        }

    val canGoPrev: Boolean get() = chapterIndex > 0 || pageIndex > 0
    val canGoNext: Boolean get() = chapterIndex < chapters.lastIndex || pageIndex < pageCount - 1
}

class ReaderViewModel(
    private val container: AppContainer,
    private val bookId: String,
) : ViewModel() {

    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private val engine = PaginationEngine()
    private val layoutCache = LruCache<String, ChapterLayout>(3)
    private val typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)

    private var viewportWidth = 0
    private var viewportHeight = 0
    private var density = 3f
    private var scaledDensity = 3f
    private var saveJob: Job? = null
    private var completionJob: Job? = null
    private var loadToken = 0

    init {
        viewModelScope.launch {
            val settings = container.settings.readerSettings.first()
            _state.update { it.copy(settings = settings) }
            val book = container.books.find(bookId)
            val chapters = container.books.chapters(bookId)
            val progress = container.books.progress(bookId)
            if (book == null) {
                _state.update { it.copy(loading = false) }
                return@launch
            }
            _state.update {
                it.copy(
                    book = book,
                    chapters = chapters,
                    chapterIndex = (progress?.chapterOrdinal ?: 0).coerceIn(0, (chapters.size - 1).coerceAtLeast(0)),
                    loading = chapters.isEmpty(),
                )
            }
            container.books.touch(bookId)
            if (chapters.isNotEmpty()) {
                loadChapter(
                    index = _state.value.chapterIndex,
                    targetSourceOffset = progress?.charOffset ?: 0,
                )
            }
        }
        viewModelScope.launch {
            container.settings.readerSettings.collect { settings ->
                val current = _state.value
                if (current.settings == settings) return@collect
                val changedLayout = current.settings.configHash() != settings.configHash()
                _state.update { it.copy(settings = settings) }
                if (changedLayout && viewportWidth > 0 && current.chapters.isNotEmpty()) {
                    loadChapter(
                        index = _state.value.chapterIndex,
                        targetSourceOffset = _state.value.paginated
                            ?.pages?.getOrNull(_state.value.pageIndex)?.startSource ?: 0,
                        useCache = false,
                    )
                }
            }
        }
    }

    fun onViewport(width: Int, height: Int, density: Float, scaledDensity: Float) {
        if (width == viewportWidth && height == viewportHeight) return
        viewportWidth = width
        viewportHeight = height
        this.density = density
        this.scaledDensity = scaledDensity
        val current = _state.value
        if (current.chapters.isEmpty()) return
        val target = current.paginated?.pages?.getOrNull(current.pageIndex)?.startSource ?: 0
        loadChapter(current.chapterIndex, target, useCache = false)
    }

    private fun loadChapter(index: Int, targetSourceOffset: Int, useCache: Boolean = true) {
        val chapters = _state.value.chapters
        val chapter = chapters.getOrNull(index) ?: return
        if (viewportWidth <= 0) return
        val settings = _state.value.settings
        val key = cacheKey(chapter.ordinal, settings)
        val token = ++loadToken

        if (useCache) {
            layoutCache[key]?.let { cached ->
                publish(index, chapter, Paginated(cached, engine.pack(cached), complete = true), targetSourceOffset)
                prefetch(chapters.getOrNull(index + 1), settings)
                scheduleSave()
                return
            }
        }

        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) { container.contentSource.load(chapter) }
            if (token != loadToken) return@launch

            // 超长章节先排前缀，首屏立刻可见；整章排版在后台补全（见 design.md D5）
            if (text.length > LARGE_CHAPTER_CHARS) {
                val prefix = withContext(Dispatchers.Default) {
                    engine.layout(
                        chapterText = text,
                        settings = settings,
                        widthPx = viewportWidth,
                        heightPx = viewportHeight,
                        density = density,
                        scaledDensity = scaledDensity,
                        typeface = typeface,
                        maxChars = PREFIX_CHARS,
                    )
                }
                if (token != loadToken) return@launch
                publish(
                    index,
                    chapter,
                    Paginated(prefix, engine.pack(prefix), complete = false),
                    targetSourceOffset,
                )
            }

            completionJob = viewModelScope.launch {
                val full = withContext(Dispatchers.Default) {
                    engine.layout(
                        chapterText = text,
                        settings = settings,
                        widthPx = viewportWidth,
                        heightPx = viewportHeight,
                        density = density,
                        scaledDensity = scaledDensity,
                        typeface = typeface,
                    )
                }
                if (token != loadToken) return@launch
                layoutCache.put(key, full)
                val keepSource = _state.value.paginated?.pages
                    ?.getOrNull(_state.value.pageIndex)?.startSource ?: targetSourceOffset
                publish(index, chapter, Paginated(full, engine.pack(full), complete = true), keepSource)
                prefetch(chapters.getOrNull(index + 1), settings)
                scheduleSave()
            }
        }
    }

    private fun publish(index: Int, chapter: Chapter, paginated: Paginated, targetSourceOffset: Int) {
        _state.update {
            it.copy(
                chapterIndex = index,
                chapterTitle = chapter.title,
                paginated = paginated,
                pageIndex = PageBreaker.pageOf(
                    paginated.pages,
                    paginated.displayText.displayOf(targetSourceOffset),
                ),
                loading = false,
            )
        }
    }

    private fun cacheKey(ordinal: Int, settings: ReaderSettings): String =
        "$ordinal:${settings.configHash()}:$viewportWidth:$viewportHeight"

    private fun prefetch(chapter: Chapter?, settings: ReaderSettings) {
        if (chapter == null) return
        val key = cacheKey(chapter.ordinal, settings)
        if (layoutCache[key] != null) return
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) { container.contentSource.load(chapter) }
            val layout = withContext(Dispatchers.Default) {
                engine.layout(text, settings, viewportWidth, viewportHeight, density, scaledDensity, typeface)
            }
            layoutCache.put(key, layout)
        }
    }

    // ------------------------------------------------------------ 翻页

    fun nextPage(): Boolean {
        val current = _state.value
        val paginated = current.paginated ?: return false
        if (!paginated.complete && current.pageIndex >= paginated.pageCount - 1) {
            // 已到已算完的最后一页：等后台补全后继续
            val job = completionJob
            if (job != null) {
                viewModelScope.launch {
                    job.join()
                    if (_state.value.chapterIndex == current.chapterIndex) nextPage()
                }
                return true
            }
        }
        return if (current.pageIndex < paginated.pageCount - 1) {
            _state.update { it.copy(pageIndex = it.pageIndex + 1, boundaryHint = null) }
            scheduleSave()
            true
        } else if (current.chapterIndex < current.chapters.lastIndex) {
            loadChapter(current.chapterIndex + 1, 0)
            scheduleSave()
            true
        } else {
            _state.update { it.copy(boundaryHint = "已经是全书最后一页") }
            false
        }
    }

    fun prevPage(): Boolean {
        val current = _state.value
        val paginated = current.paginated ?: return false
        return if (current.pageIndex > 0) {
            _state.update { it.copy(pageIndex = it.pageIndex - 1, boundaryHint = null) }
            scheduleSave()
            true
        } else if (current.chapterIndex > 0) {
            val previous = current.chapters.getOrNull(current.chapterIndex - 1)
            val previousChars = previous?.charCount ?: 0
            loadChapter(current.chapterIndex - 1, (previousChars - 1).coerceAtLeast(0))
            scheduleSave()
            true
        } else {
            _state.update { it.copy(boundaryHint = "已经是全书第一页") }
            false
        }
    }

    fun clearBoundaryHint() {
        if (_state.value.boundaryHint != null) _state.update { it.copy(boundaryHint = null) }
    }

    fun jumpToChapter(ordinal: Int) {
        _state.update { it.copy(tocOpen = false) }
        loadChapter(ordinal, 0)
        scheduleSave(immediate = true)
    }

    // ------------------------------------------------------------ 界面状态

    fun toggleControls() { _state.update { it.copy(controlsVisible = !it.controlsVisible) } }

    fun hideControls() { _state.update { it.copy(controlsVisible = false) } }

    fun openToc() { _state.update { it.copy(tocOpen = true, controlsVisible = false) } }

    fun closeToc() { _state.update { it.copy(tocOpen = false) } }

    fun openSettings() { _state.update { it.copy(settingsOpen = true, controlsVisible = false) } }

    fun closeSettings() { _state.update { it.copy(settingsOpen = false) } }

    fun updateSettings(transform: (ReaderSettings) -> ReaderSettings) {
        viewModelScope.launch { container.settings.updateReaderSettings(transform) }
    }

    fun setTheme(theme: ReaderTheme) = updateSettings { it.copy(theme = theme) }

    fun setFlipMode(mode: FlipMode) = updateSettings { it.copy(flipMode = mode) }

    fun setFontSize(size: Float) = updateSettings {
        it.copy(fontSizeSp = size.coerceIn(ReaderSettings.MIN_FONT_SIZE, ReaderSettings.MAX_FONT_SIZE))
    }

    fun setLineSpacing(value: Float) = updateSettings { it.copy(lineSpacingMultiplier = value) }

    fun setParagraphSpacing(value: Float) = updateSettings { it.copy(paragraphSpacingDp = value) }

    fun setHorizontalPadding(value: Float) = updateSettings { it.copy(horizontalPaddingDp = value) }

    fun setIndent(value: Int) = updateSettings { it.copy(indentChars = value) }

    fun setBrightness(value: Float) = updateSettings { it.copy(brightness = value) }

    fun toggleVolumeKeyFlip() = updateSettings { it.copy(volumeKeyFlip = !it.volumeKeyFlip) }

    // ------------------------------------------------------------ 进度

    private fun scheduleSave(immediate: Boolean = false) {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            if (!immediate) delay(300)
            persistProgress()
        }
    }

    suspend fun persistProgress() {
        val current = _state.value
        val paginated = current.paginated ?: return
        val within = if (current.settings.flipMode == FlipMode.SCROLL) {
            current.scrollSourceOffset
        } else {
            paginated.pages.getOrNull(current.pageIndex)?.startSource ?: return
        }
        container.books.saveProgress(bookId, current.chapterIndex, within)
    }

    /** 滚动模式回报可见区域首字符，用于进度与断点续读。 */
    fun onScrollTo(sourceOffset: Int) {
        if (_state.value.scrollSourceOffset == sourceOffset) return
        _state.update { it.copy(scrollSourceOffset = sourceOffset) }
        scheduleSave()
    }

    fun onStop() {
        viewModelScope.launch { persistProgress() }
    }
}

private const val LARGE_CHAPTER_CHARS = 20_000
private const val PREFIX_CHARS = 8_000
