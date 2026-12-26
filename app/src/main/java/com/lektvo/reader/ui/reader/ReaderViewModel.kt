package com.lektvo.reader.ui.reader

import androidx.collection.LruCache
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lektvo.reader.AppContainer
import com.lektvo.reader.data.source.BookPreview
import com.lektvo.reader.data.source.FailureMessages
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.reader.FlipMode
import com.lektvo.reader.domain.reader.ReaderFont
import com.lektvo.reader.domain.reader.PageBreaker
import com.lektvo.reader.domain.reader.ChapterLayout
import com.lektvo.reader.domain.reader.Paginated
import com.lektvo.reader.domain.reader.PaginationEngine
import com.lektvo.reader.domain.reader.ReaderSettings
import com.lektvo.reader.domain.reader.ReaderTheme
import com.lektvo.reader.domain.source.ChapterLocator
import com.lektvo.reader.domain.source.SourceBook
import android.os.SystemClock
import android.graphics.Typeface
import com.lektvo.reader.domain.keepsake.LastPageDisposition
import com.lektvo.reader.domain.keepsake.ReadingKeepsake
import com.lektvo.reader.domain.memory.ReadingCheckpoint
import com.lektvo.reader.domain.memory.ReadingSessionTracker
import com.lektvo.reader.domain.memory.chapterFingerprint
import kotlinx.coroutines.channels.Channel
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 显式跳转（目录/进度条/上下章）前的阅读位置，供一步撤回使用。 */
data class JumpOrigin(
    val chapterIndex: Int,
    val sourceOffset: Int,
    val chapterTitle: String,
    val showFloatingUndo: Boolean = false,
)

data class ReaderUiState(
    val book: Book? = null,
    val chapters: List<Chapter> = emptyList(),
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val paginated: Paginated? = null,
    val pageIndex: Int = 0,
    /** 分页模式的阅读位置。重排时保留原章偏移，实际翻页时移到新一页的页首。 */
    val pageSourceOffset: Int = 0,
    val settings: ReaderSettings = ReaderSettings(),
    val controlsVisible: Boolean = false,
    val tocOpen: Boolean = false,
    val settingsOpen: Boolean = false,
    val loading: Boolean = true,
    val boundaryHint: String? = null,
    /** 滚动模式下当前可见区域首字符在原章中的位置（分页模式不使用）。 */
    val scrollSourceOffset: Int = 0,
    /** 滚动模式下当前窗口内已排好版的章节（键为章节序号，通常包含当前章及相邻章）。 */
    val scrollChapters: Map<Int, Paginated> = emptyMap(),
    /** 滚动模式下正在后台加载的相邻章节序号。 */
    val scrollLoadingChapters: Set<Int> = emptySet(),
    /** 滚动模式下相邻章节的加载失败原因（键为章节序号）。 */
    val scrollChapterErrors: Map<Int, String> = emptyMap(),
    /** 显式跳转/重排版本号：仅在需要强制重定位滚动位置时递增，自然滚过章界时不递增。 */
    val scrollJumpVersion: Int = 0,
    /** 章节加载失败的可读原因；非空时正文区显示错误卡片（任务 6.7）。 */
    val chapterError: String? = null,
    val previewTitle: String? = null,
    val addingPreview: Boolean = false,
    val addedBookId: String? = null,
    val addPreviewError: String? = null,
    val lastPagePrompt: LastPageDisposition? = null,
    /** 显式跳章/跳页前的位置，供一步撤回；手动翻页或跨章滚动后自动清空。 */
    val jumpOrigin: JumpOrigin? = null,
) {
    val pageCount: Int get() = paginated?.pageCount ?: 0
    val progressPercent: Float
        get() {
            if (paginated == null) return 0f
            val total = book?.totalChars ?: 0
            if (total > 0 && chapters.isNotEmpty()) {
                val within = currentSourceOffset().toLong()
                val before = if (book?.isRemote == true) {
                    var knownTotal = 0L
                    var unknownTotal = 0
                    var knownBefore = 0L
                    var unknownBefore = 0
                    for (i in chapters.indices) {
                        val c = chapters[i].charCount
                        if (c > 0) {
                            knownTotal += c
                            if (i < chapterIndex) knownBefore += c
                        } else {
                            unknownTotal++
                            if (i < chapterIndex) unknownBefore++
                        }
                    }
                    val avg = if (unknownTotal > 0) {
                        ((total.toLong() - knownTotal).coerceAtLeast(0L) / unknownTotal)
                            .takeIf { it > 0L }
                            ?: (total.toLong() / chapters.size.coerceAtLeast(1))
                    } else {
                        0L
                    }
                    knownBefore + unknownBefore * avg
                } else {
                    var sum = 0L
                    val limit = chapterIndex.coerceIn(0, chapters.size)
                    for (i in 0 until limit) sum += chapters[i].charCount
                    sum
                }
                return ((before + within).toFloat() / total.toFloat()).coerceIn(0f, 1f)
            }
            if (chapters.isEmpty()) return 0f
            val inChapter = if (settings.flipMode == FlipMode.SCROLL) {
                val chapterLen = (paginated.displayText.sourceIndex.lastOrNull() ?: 0).coerceAtLeast(1)
                (scrollSourceOffset.toFloat() / chapterLen).coerceIn(0f, 1f)
            } else {
                (pageIndex.toFloat() / paginated.pageCount.coerceAtLeast(1)).coerceIn(0f, 1f)
            }
            return ((chapterIndex + inChapter) / chapters.size.toFloat()).coerceIn(0f, 1f)
        }

    val canGoPrev: Boolean get() = chapterIndex > 0 || pageIndex > 0
    val canGoNext: Boolean get() = chapterIndex < chapters.lastIndex || pageIndex < pageCount - 1
}

class ReaderViewModel private constructor(
    private val container: AppContainer,
    private val bookId: String?,
    private val previewBook: SourceBook?,
) : ViewModel() {
    constructor(container: AppContainer, bookId: String) : this(container, bookId, null)
    constructor(container: AppContainer, previewBook: SourceBook) : this(container, null, previewBook)

    internal val readingMemory get() = container.readingMemory
    internal val readingKeepsake get() = container.readingKeepsake
    private val readingWrites = bookId?.let {
        Channel<ReadingCheckpoint>(Channel.UNLIMITED).also { queue ->
            container.appScope.launch {
                for (checkpoint in queue) {
                    try {
                        readingMemory.recordReading(checkpoint)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        android.util.Log.w("ReadingMemory", "Could not save reading session", failure)
                    }
                }
            }
        }
    }
    internal val session = ReadingSessionTracker(SystemClock::elapsedRealtime, System::currentTimeMillis,
        { readingWrites?.trySend(it) })

    internal suspend fun restoreMemoryPosition() = progressWrites.withLock {
        val id = bookId ?: return@withLock
        val progress = container.books.progress(id) ?: return@withLock
        saveJob?.cancel()
        pendingSourceOffset = progress.charOffset
        _state.update { it.copy(chapterIndex = progress.chapterOrdinal, paginated = null, loading = true, jumpOrigin = null) }
        loadChapter(progress.chapterOrdinal, progress.charOffset, useCache = false)
    }

    internal suspend fun resumePassage(passage: com.lektvo.reader.data.ReadingMemoryRepository.Passage, offset: Int) {
        val id = requireNotNull(bookId)
        val current = _state.value
        check(current.chapters.getOrNull(passage.chapter.ordinal) == passage.chapter)
        saveJob?.cancel()
        progressWrites.withLock {
            val (chapter, text) = readingMemory.commitPosition(id, passage, offset)
            pendingSourceOffset = offset
            _state.update { it.copy(paginated = null, loading = true, chapterIndex = chapter.ordinal, jumpOrigin = null) }
            loadChapter(chapter.ordinal, offset, useCache = false, verifiedText = text)
        }
    }

    private val _state = MutableStateFlow(ReaderUiState(previewTitle = previewBook?.name))
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private var preview: BookPreview? = null
    private val engine = PaginationEngine()
    private val layoutCache = object : LruCache<String, ChapterLayout>(MAX_CACHED_LAYOUT_CHARS) {
        override fun sizeOf(key: String, value: ChapterLayout): Int =
            maxOf(value.sourceText.length, value.displayText.text.length).coerceAtLeast(1)
    }
    private val paginatedCache = LruCache<String, Paginated>(4)
    private val trimListener: () -> Unit = {
        layoutCache.evictAll()
        paginatedCache.evictAll()
    }
    private val song by lazy { com.lektvo.reader.ui.common.theme.AppFonts.serif(container.appContext) }
    private fun typeface(settings: ReaderSettings) = when (settings.font) {
        ReaderFont.SONG -> song
        ReaderFont.SANS -> Typeface.SANS_SERIF
    }
    private var loadJob: Job? = null
    private var nextPrefetchJob: Job? = null
    private var prevPrefetchJob: Job? = null
    private var nextPrefetchAttemptedKey: String? = null
    private var prevPrefetchAttemptedKey: String? = null
    private val adjacentJobs = mutableMapOf<Int, Job>()
    private var layoutGeneration = 0

    private var viewportWidth = 0
    private var viewportHeight = 0
    private var density = 3f
    private var scaledDensity = 3f
    private var saveJob: Job? = null
    private val progressWrites = Mutex()
    private var completionJob: Job? = null
    private var loadToken = 0
    private var pendingSettingsWrites = 0
    private var explicitJumpApplied = false
    private data class PendingLoad(val index: Int, val offset: Int, val verifiedText: String?)
    private var pendingLoad: PendingLoad? = null

    /**
     * 还没排出第一页时（视口未就绪 / 章节未加载）要恢复的章内偏移。
     * 没有它的话，[onViewport] 只能退回到 0，重新进入时就会停在章首。
     */
    private var pendingSourceOffset: Int? = null

    init {
        container.addMemoryTrimmer(trimListener)
        viewModelScope.launch {
            val settings = container.settings.readerSettings.first()
            _state.update { it.copy(settings = settings) }
            if (previewBook != null) {
                loadPreview(previewBook)
                return@launch
            }
            val bookId = requireNotNull(bookId)
            val book = container.books.find(bookId)
            val chapters = container.books.chapters(bookId)
            val progress = container.books.progress(bookId)
            if (book == null) {
                _state.update { it.copy(loading = false) }
                return@launch
            }
            session.setRound(book.currentRound)
            pendingSourceOffset = progress?.charOffset ?: 0
            // 网络书的目录会变：按地址（再按标题）重定位，序号只作兜底
            val restoredIndex = if (progress == null) {
                0
            } else {
                ChapterLocator.locate(
                    chapters = chapters,
                    chapterUrl = progress.chapterUrl,
                    savedOrdinal = progress.chapterOrdinal,
                )
            }
            _state.update {
                it.copy(
                    book = book,
                    chapters = chapters,
                    chapterIndex = restoredIndex,
                    loading = chapters.isEmpty(),
                )
            }
            viewModelScope.launch {
                container.books.observeBook(bookId).collect { updated ->
                    if (updated != null) {
                        session.setRound(updated.currentRound)
                        _state.update { it.copy(book = updated) }
                    } else {
                        loadJob?.cancel()
                        cancelPrefetchJobs()
                        cancelAdjacentLoads()
                        saveJob?.cancel()
                        pendingLoad = null
                        _state.update { ReaderUiState(settings = it.settings, loading = false, chapterError = "书籍已删除") }
                    }
                }
            }
            container.books.touch(bookId)
            if (chapters.isNotEmpty() && !explicitJumpApplied) {
                loadChapter(
                    index = _state.value.chapterIndex,
                    targetSourceOffset = progress?.charOffset ?: 0,
                )
            }
        }
        viewModelScope.launch {
            container.settings.readerSettings.collect { settings ->
                if (pendingSettingsWrites > 0) return@collect
                applySettingsInMemory(settings)
            }
        }
    }

    override fun onCleared() {
        session.close()
        readingWrites?.close()
        container.removeMemoryTrimmer(trimListener)
        super.onCleared()
    }

    private suspend fun loadPreview(result: SourceBook) {
        val loaded = try {
            container.search.loadPreview(result)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            _state.update {
                it.copy(loading = false, chapterError = "目录加载失败：${FailureMessages.describe(failure)}")
            }
            return
        }
        preview = loaded
        _state.update { it.copy(book = loaded.book, chapters = loaded.chapters) }
        loadChapter(0, 0)
    }

    fun addPreviewToShelf() {
        val loaded = preview ?: return
        val current = _state.value
        if (current.addingPreview || current.addedBookId != null || current.paginated == null) return
        _state.update { it.copy(addingPreview = true, addPreviewError = null) }
        viewModelScope.launch {
            try {
                val id = container.search.addToShelf(loaded, current.chapterIndex, current.currentSourceOffset())
                val chapter = current.chapters.getOrNull(current.chapterIndex)
                val layout = current.paginated.chapter
                val url = chapter?.remoteUrl
                if (url != null && layout.sourceText.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        val saved = container.books.chapter(id, chapter.ordinal)
                        if (saved?.remoteUrl == url && !container.chapterCache.exists(id, url) &&
                            container.chapterCache.write(id, url, layout.sourceText)) {
                            container.books.recordChapterCached(id, chapter.ordinal, layout.sourceText.length)
                        }
                    }
                }
                _state.update { it.copy(addingPreview = false, addedBookId = id) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _state.update {
                    it.copy(addingPreview = false, addPreviewError = "加入书架失败：${FailureMessages.describe(failure)}")
                }
            }
        }
    }

    fun clearAddPreviewError() = _state.update { it.copy(addPreviewError = null) }

    fun onViewport(width: Int, height: Int, density: Float, scaledDensity: Float) {
        if (width == viewportWidth && height == viewportHeight && density == this.density && scaledDensity == this.scaledDensity) return
        viewportWidth = width
        viewportHeight = height
        this.density = density
        this.scaledDensity = scaledDensity
        val current = _state.value
        if (current.chapters.isEmpty()) return
        reloadLayout(restoreTarget())
    }

    private fun reloadLayout(fallbackOffset: Int) {
        val request = pendingLoad ?: PendingLoad(_state.value.chapterIndex, fallbackOffset, null)
        loadChapter(request.index, request.offset, useCache = false, verifiedText = request.verifiedText)
    }

    /**
     * 重排时要回到的章内偏移：已经排过版就用当前位置，否则用落库的进度。
     * 滚动模式必须取滚动位置而不是页起点，否则恢复后会偏到页首。
     */
    private fun restoreTarget(): Int {
        val current = _state.value
        return if (current.paginated != null) current.currentSourceOffset() else (pendingSourceOffset ?: 0)
    }

    private fun loadChapter(index: Int, targetSourceOffset: Int, useCache: Boolean = true, verifiedText: String? = null) {
        val chapters = _state.value.chapters
        val chapter = chapters.getOrNull(index) ?: return
        pendingLoad = PendingLoad(index, targetSourceOffset, verifiedText)
        if (viewportWidth <= 0) return
        val settings = _state.value.settings
        val key = cacheKey(chapter.ordinal, settings)
        val token = ++loadToken
        loadJob?.cancel()
        completionJob?.cancel()
        cancelPrefetchJobs()
        val viewportWidth = this.viewportWidth
        val viewportHeight = this.viewportHeight
        val density = this.density
        val scaledDensity = this.scaledDensity

        if (!useCache) {
            layoutGeneration++
            paginatedCache.evictAll()
            cancelAdjacentLoads()
            _state.update {
                it.copy(
                    scrollChapters = emptyMap(),
                    scrollLoadingChapters = emptySet(),
                    scrollChapterErrors = emptyMap(),
                )
            }
        }

        if (useCache) {
            layoutCache[key]?.let { cached ->
                publish(index, chapter, paginatedFor(key, cached), targetSourceOffset)
                scheduleSave()
                return
            }
        }

        loadJob = viewModelScope.launch {
            val text = try {
                verifiedText ?: withContext(Dispatchers.IO) { loadText(chapter) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (token == loadToken) {
                    pendingLoad = null
                    _state.update {
                        it.copy(
                            // 失败时也要把「当前是第几章」切过去，否则标题还停在上一次成功的章，
                            // 用户会以为报错的是上一章
                            chapterIndex = index,
                            chapterTitle = chapter.title,
                            loading = false,
                            paginated = null,
                            chapterError = FailureMessages.describe(failure),
                        )
                    }
                }
                return@launch
            }
            if (token != loadToken) return@launch
            val fp = withContext(Dispatchers.Default) { chapterFingerprint(text) }
            if (token != loadToken) return@launch

            // 超长章节先排前缀，首屏立刻可见；整章排版在后台补全（见 design.md D5）
            var publishedPrefix = false
            if (text.length > LARGE_CHAPTER_CHARS && targetSourceOffset < PREFIX_CHARS / 2) {
                val prefix = withContext(Dispatchers.Default) {
                    engine.layout(
                        chapterText = text,
                        settings = settings,
                        widthPx = viewportWidth,
                        heightPx = viewportHeight,
                        density = density,
                        scaledDensity = scaledDensity,
                        typeface = typeface(settings),
                        maxChars = PREFIX_CHARS,
                        title = chapter.title,
                        fingerprint = fp,
                    )
                }
                if (token != loadToken) return@launch
                publishedPrefix = true
                publish(
                    index,
                    chapter,
                    Paginated(prefix, engine.pack(prefix), complete = false),
                    targetSourceOffset,
                )
                scheduleSave()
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
                        typeface = typeface(settings),
                        title = chapter.title,
                        fingerprint = fp,
                    )
                }
                if (token != loadToken) return@launch
                layoutCache.put(key, full)
                val fullPaginated = Paginated(full, engine.pack(full), complete = true)
                paginatedCache.put(key, fullPaginated)
                val keepSource = if (publishedPrefix) _state.value.currentSourceOffset() else targetSourceOffset
                publish(
                    index = index,
                    chapter = chapter,
                    paginated = fullPaginated,
                    targetSourceOffset = keepSource,
                    bumpJumpVersion = !publishedPrefix,
                )
                scheduleSave()
            }
        }
    }

    private fun publish(
        index: Int,
        chapter: Chapter,
        paginated: Paginated,
        targetSourceOffset: Int,
        bumpJumpVersion: Boolean = true,
    ) {
        pendingSourceOffset = null
        pendingLoad = null
        val goToLastPage = targetSourceOffset == LAST_PAGE_OFFSET
        val resolvedPageIndex = if (goToLastPage) {
            (paginated.pageCount - 1).coerceAtLeast(0)
        } else {
            PageBreaker.pageOfSource(paginated.pages, targetSourceOffset)
        }
        val resolvedScrollOffset = if (goToLastPage) {
            // 用正文末尾后的偏移定位到滚动区域底部，首屏绘制后会换成实际可见位置。
            paginated.displayText.sourceOf(paginated.displayText.text.length) + 1
        } else {
            targetSourceOffset
        }
        val resolvedPageOffset = if (goToLastPage) {
            paginated.pages.getOrNull(resolvedPageIndex)?.startSource ?: 0
        } else {
            targetSourceOffset.coerceIn(0, paginated.displayText.sourceOf(paginated.displayText.text.length))
        }
        val keepRange = (index - 1)..(index + 1)
        _state.update {
            val nextScrollChapters = if (it.settings.flipMode == FlipMode.SCROLL) {
                (it.scrollChapters + (index to paginated)).filterKeys { k -> k in keepRange }
            } else {
                emptyMap()
            }
            val nextLoading = if (it.settings.flipMode == FlipMode.SCROLL) {
                (it.scrollLoadingChapters - index).filter { k -> k in keepRange }.toSet()
            } else {
                emptySet()
            }
            val nextErrors = if (it.settings.flipMode == FlipMode.SCROLL) {
                (it.scrollChapterErrors - index).filterKeys { k -> k in keepRange }
            } else {
                emptyMap()
            }
            it.copy(
                chapterIndex = index,
                chapterTitle = chapter.title,
                paginated = paginated,
                pageIndex = resolvedPageIndex,
                pageSourceOffset = resolvedPageOffset,
                // 滚动模式靠它恢复位置；不写的话重新进入会停在章首
                scrollSourceOffset = resolvedScrollOffset,
                scrollChapters = nextScrollChapters,
                scrollLoadingChapters = nextLoading,
                scrollChapterErrors = nextErrors,
                scrollJumpVersion = if (bumpJumpVersion) it.scrollJumpVersion + 1 else it.scrollJumpVersion,
                loading = false,
                chapterError = null,
            )
        }
        if (_state.value.settings.flipMode == FlipMode.SCROLL) {
            ensureScrollWindow(index)
        } else {
            maybePrefetchAdjacent()
        }
    }

    private fun cancelAdjacentLoads() {
        adjacentJobs.values.forEach { it.cancel() }
        adjacentJobs.clear()
    }

    private fun ensureScrollWindow(centerIndex: Int) {
        val current = _state.value
        if (current.settings.flipMode != FlipMode.SCROLL || viewportWidth <= 0) return
        val centerPaginated = current.scrollChapters[centerIndex] ?: current.paginated
        if (centerPaginated == null || !centerPaginated.complete) return
        val targets = listOfNotNull(
            (centerIndex + 1).takeIf { it <= current.chapters.lastIndex },
            (centerIndex - 1).takeIf { it >= 0 },
        )
        for (targetIndex in targets) {
            loadScrollNeighbor(targetIndex)
        }
    }

    private fun loadScrollNeighbor(targetIndex: Int) {
        val current = _state.value
        if (current.settings.flipMode != FlipMode.SCROLL || viewportWidth <= 0) return
        if (targetIndex in current.scrollChapters || targetIndex in current.scrollChapterErrors) return
        if (adjacentJobs[targetIndex]?.isActive == true) return
        val chapter = current.chapters.getOrNull(targetIndex) ?: return
        val settings = current.settings
        val key = cacheKey(chapter.ordinal, settings)
        layoutCache[key]?.let { cached ->
            val scrollOnly = Paginated(cached, emptyList(), complete = true)
            _state.update {
                if (it.settings.flipMode != FlipMode.SCROLL) it
                else it.copy(
                    scrollChapters = it.scrollChapters + (targetIndex to scrollOnly),
                    scrollLoadingChapters = it.scrollLoadingChapters - targetIndex,
                    scrollChapterErrors = it.scrollChapterErrors - targetIndex,
                )
            }
            return
        }
        val gen = layoutGeneration
        val vw = viewportWidth
        val vh = viewportHeight
        val d = density
        val sd = scaledDensity
        _state.update {
            it.copy(
                scrollLoadingChapters = it.scrollLoadingChapters + targetIndex,
                scrollChapterErrors = it.scrollChapterErrors - targetIndex,
            )
        }
        adjacentJobs[targetIndex] = viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) { loadText(chapter) }
                val layout = withContext(Dispatchers.Default) {
                    engine.layout(
                        chapterText = text,
                        settings = settings,
                        widthPx = vw,
                        heightPx = vh,
                        density = d,
                        scaledDensity = sd,
                        typeface = typeface(settings),
                        title = chapter.title,
                    )
                }
                if (gen != layoutGeneration) return@launch
                if (key == cacheKey(chapter.ordinal, _state.value.settings)) {
                    layoutCache.put(key, layout)
                }
                val scrollOnly = Paginated(layout, emptyList(), complete = true)
                _state.update {
                    val center = it.chapterIndex
                    if (it.settings.flipMode != FlipMode.SCROLL || targetIndex !in (center - 1)..(center + 1)) {
                        it.copy(scrollLoadingChapters = it.scrollLoadingChapters - targetIndex)
                    } else {
                        it.copy(
                            scrollChapters = it.scrollChapters + (targetIndex to scrollOnly),
                            scrollLoadingChapters = it.scrollLoadingChapters - targetIndex,
                            scrollChapterErrors = it.scrollChapterErrors - targetIndex,
                        )
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (gen != layoutGeneration) return@launch
                _state.update {
                    val center = it.chapterIndex
                    if (it.settings.flipMode != FlipMode.SCROLL || targetIndex !in (center - 1)..(center + 1)) {
                        it.copy(scrollLoadingChapters = it.scrollLoadingChapters - targetIndex)
                    } else {
                        it.copy(
                            scrollLoadingChapters = it.scrollLoadingChapters - targetIndex,
                            scrollChapterErrors = it.scrollChapterErrors + (targetIndex to FailureMessages.describe(failure)),
                        )
                    }
                }
            } finally {
                adjacentJobs.remove(targetIndex)
            }
        }
    }

    fun retryScrollChapter(index: Int) {
        _state.update { it.copy(scrollChapterErrors = it.scrollChapterErrors - index) }
        loadScrollNeighbor(index)
    }

    private fun cacheKey(ordinal: Int, settings: ReaderSettings): String =
        "$ordinal:${settings.configHash()}:$viewportWidth:$viewportHeight:$density:$scaledDensity"

    private suspend fun loadText(chapter: Chapter): String =
        preview?.loadChapter?.invoke(chapter) ?: container.contentSource.load(chapter)

    private fun paginatedFor(key: String, layout: ChapterLayout): Paginated =
        paginatedCache[key]?.takeIf { it.chapter === layout }
            ?: Paginated(layout, engine.pack(layout), complete = true).also { paginatedCache.put(key, it) }

    private fun cancelPrefetchJobs() {
        nextPrefetchJob?.cancel()
        nextPrefetchJob = null
        prevPrefetchJob?.cancel()
        prevPrefetchJob = null
        nextPrefetchAttemptedKey = null
        prevPrefetchAttemptedKey = null
    }

    /**
     * 同步获取当前页在指定方向上的相邻页快照，供覆盖/滑动跟手拖拽使用。
     * 同章直接取页；跨章仅命中内存排版缓存时返回，不触发阻塞 I/O。
     */
    fun peekAdjacentPage(forward: Boolean): PageSnapshot? {
        val current = _state.value
        val paginated = current.paginated ?: return null
        if (current.settings.flipMode == FlipMode.SCROLL) return null
        if (forward) {
            if (current.pageIndex + 1 < paginated.pageCount) {
                return PageSnapshot(paginated, current.pageIndex + 1)
            }
            val nextChapter = current.chapters.getOrNull(current.chapterIndex + 1) ?: return null
            if (viewportWidth <= 0) return null
            val key = cacheKey(nextChapter.ordinal, current.settings)
            val cached = layoutCache[key] ?: return null
            val nextPaginated = paginatedFor(key, cached)
            return if (nextPaginated.pageCount > 0) PageSnapshot(nextPaginated, 0) else null
        } else {
            if (current.pageIndex > 0) {
                return PageSnapshot(paginated, current.pageIndex - 1)
            }
            val prevChapter = current.chapters.getOrNull(current.chapterIndex - 1) ?: return null
            if (viewportWidth <= 0) return null
            val key = cacheKey(prevChapter.ordinal, current.settings)
            val cached = layoutCache[key] ?: return null
            val prevPaginated = paginatedFor(key, cached)
            return if (prevPaginated.pageCount > 0) PageSnapshot(prevPaginated, prevPaginated.pageCount - 1) else null
        }
    }

    /**
     * 不再一进章节就预排全邻章：大章节的 StaticLayout 很占内存，只在接近章末/章首时按需预取。
     * 分页模式章末最后 3 页预取下一章、章首前 2 页预取上一章；滚动模式过 80% 预取下一章。
     */
    private fun maybePrefetchAdjacent() {
        val current = _state.value
        val paginated = current.paginated ?: return
        if (!paginated.complete) return
        val next = current.chapters.getOrNull(current.chapterIndex + 1)
        val nearEnd = if (current.settings.flipMode == FlipMode.SCROLL) {
            val chapterEnd = paginated.displayText.sourceOf(paginated.displayText.text.length)
            chapterEnd > 0 && current.scrollSourceOffset >= (chapterEnd * 0.8f).toInt()
        } else {
            current.pageIndex >= paginated.pageCount - 3
        }
        if (nearEnd && next != null) {
            prefetchChapter(next, current.settings, forward = true)
        }
        if (current.settings.flipMode != FlipMode.SCROLL && current.pageIndex <= 1) {
            val prev = current.chapters.getOrNull(current.chapterIndex - 1)
            if (prev != null) {
                prefetchChapter(prev, current.settings, forward = false)
            }
        }
    }

    private fun prefetchChapter(chapter: Chapter, settings: ReaderSettings, forward: Boolean) {
        if (viewportWidth <= 0) return
        val key = cacheKey(chapter.ordinal, settings)
        val attempted = if (forward) nextPrefetchAttemptedKey else prevPrefetchAttemptedKey
        if (layoutCache[key] != null || attempted == key) return
        if (forward) {
            nextPrefetchAttemptedKey = key
            nextPrefetchJob?.cancel()
        } else {
            prevPrefetchAttemptedKey = key
            prevPrefetchJob?.cancel()
        }
        val vw = viewportWidth
        val vh = viewportHeight
        val d = density
        val sd = scaledDensity
        val job = viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) { loadText(chapter) }
                val layout = withContext(Dispatchers.Default) {
                    engine.layout(
                        text, settings, vw, vh, d, sd, typeface(settings),
                        title = chapter.title,
                    )
                }
                if (key == cacheKey(chapter.ordinal, _state.value.settings)) {
                    layoutCache.put(key, layout)
                    paginatedCache.put(key, Paginated(layout, engine.pack(layout), complete = true))
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // 预取失败不影响当前阅读，真正翻到邻章时会重试并展示错误
            }
        }
        if (forward) nextPrefetchJob = job else prevPrefetchJob = job
    }

    // ------------------------------------------------------------ 翻页

    fun nextPage(): Boolean {
        val current = _state.value
        val paginated = current.paginated ?: return false
        val scrolling = current.settings.flipMode == FlipMode.SCROLL

        if (!paginated.complete) {
            if (scrolling) {
                // 滚动模式：正文还在后台补全，补全后能接着往下滚，不能把当前末尾当成章末
                return true
            }
            if (current.pageIndex >= paginated.pageCount - 1) {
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
        }

        return when {
            // 滚动模式没有「页」的概念：滚到底就是下一章
            !scrolling && current.pageIndex < paginated.pageCount - 1 -> {
                val page = paginated.pages[current.pageIndex + 1]
                _state.update {
                    it.copy(
                        pageIndex = page.index,
                        pageSourceOffset = page.startSource,
                        boundaryHint = null,
                        jumpOrigin = null,
                    )
                }
                maybePrefetchAdjacent()
                scheduleSave()
                true
            }
            current.chapterIndex < current.chapters.lastIndex -> {
                _state.update { it.copy(jumpOrigin = null) }
                // 进度由 loadChapter 排完版后落库：这里立刻存会把「上一章」写进去
                loadChapter(current.chapterIndex + 1, 0)
                true
            }
            else -> {
                _state.update { it.copy(boundaryHint = "已经是全书最后一页") }
                onReachedLastPage()
                false
            }
        }
    }

    fun prevPage(): Boolean {
        val current = _state.value
        val paginated = current.paginated ?: return false
        val scrolling = current.settings.flipMode == FlipMode.SCROLL
        return when {
            // 滚动模式的 pageIndex 不跟随滚动，不能拿它判断是否在章首
            !scrolling && current.pageIndex > 0 -> {
                val page = paginated.pages[current.pageIndex - 1]
                _state.update {
                    it.copy(
                        pageIndex = page.index,
                        pageSourceOffset = page.startSource,
                        boundaryHint = null,
                        jumpOrigin = null,
                    )
                }
                maybePrefetchAdjacent()
                scheduleSave()
                true
            }
            current.chapterIndex > 0 -> {
                _state.update { it.copy(jumpOrigin = null) }
                loadChapter(current.chapterIndex - 1, LAST_PAGE_OFFSET)
                true
            }
            else -> {
                _state.update { it.copy(boundaryHint = "已经是全书第一页") }
                false
            }
        }
    }

    fun clearBoundaryHint() {
        if (_state.value.boundaryHint != null) _state.update { it.copy(boundaryHint = null) }
    }

    fun jumpToChapter(
        ordinal: Int,
        recordUndo: Boolean = false,
        showFloatingUndo: Boolean = false,
        preserveOrigin: Boolean = false,
    ) {
        val current = _state.value
        if (ordinal !in current.chapters.indices) return
        if (ordinal == current.chapterIndex && current.paginated != null && current.currentSourceOffset() == 0) {
            _state.update { it.copy(tocOpen = false) }
            return
        }
        val nextOrigin = resolveJumpOrigin(
            current = current,
            recordUndo = recordUndo,
            showFloatingUndo = showFloatingUndo,
            preserveOrigin = preserveOrigin,
        )
        // 进度由 loadChapter 排完版后落库；这里立刻存的话写的还是跳之前的章节
        explicitJumpApplied = true
        pendingSourceOffset = 0
        _state.update { it.copy(tocOpen = false, chapterIndex = ordinal, jumpOrigin = nextOrigin) }
        loadChapter(ordinal, 0)
    }

    /** 单章书籍分页模式按页跳转（供底部滑块退化为章内页进度时使用）。 */
    fun jumpToPage(
        pageIndex: Int,
        recordUndo: Boolean = true,
        preserveOrigin: Boolean = true,
    ) {
        val current = _state.value
        val paginated = current.paginated ?: return
        if (current.settings.flipMode == FlipMode.SCROLL || paginated.pageCount <= 0) return
        val targetIndex = pageIndex.coerceIn(0, paginated.pageCount - 1)
        if (targetIndex == current.pageIndex) return
        val targetPage = paginated.pages[targetIndex]
        val nextOrigin = resolveJumpOrigin(
            current = current,
            recordUndo = recordUndo,
            showFloatingUndo = false,
            preserveOrigin = preserveOrigin,
        )
        _state.update {
            it.copy(
                pageIndex = targetPage.index,
                pageSourceOffset = targetPage.startSource,
                boundaryHint = null,
                jumpOrigin = nextOrigin,
            )
        }
        maybePrefetchAdjacent()
        scheduleSave()
    }

    /** 一步撤回上一次显式跳转，精确回到原章节与原字符偏移。 */
    fun undoJump() {
        val current = _state.value
        val origin = current.jumpOrigin ?: return
        if (origin.chapterIndex !in current.chapters.indices) {
            _state.update { it.copy(jumpOrigin = null) }
            return
        }
        val paginated = current.paginated
        if (
            origin.chapterIndex == current.chapterIndex &&
            paginated != null &&
            current.settings.flipMode != FlipMode.SCROLL
        ) {
            val resolvedPage = PageBreaker.pageOfSource(paginated.pages, origin.sourceOffset)
            val clampedOffset = origin.sourceOffset.coerceIn(
                0,
                paginated.displayText.sourceOf(paginated.displayText.text.length),
            )
            _state.update {
                it.copy(
                    pageIndex = resolvedPage,
                    pageSourceOffset = clampedOffset,
                    jumpOrigin = null,
                    boundaryHint = null,
                )
            }
            maybePrefetchAdjacent()
            scheduleSave()
            return
        }
        explicitJumpApplied = true
        pendingSourceOffset = origin.sourceOffset
        _state.update {
            it.copy(
                tocOpen = false,
                chapterIndex = origin.chapterIndex,
                jumpOrigin = null,
                boundaryHint = null,
            )
        }
        loadChapter(origin.chapterIndex, origin.sourceOffset)
    }

    /** 收起目录跳转后的自动淡出悬浮撤回条。 */
    fun clearFloatingUndo() {
        val origin = _state.value.jumpOrigin ?: return
        if (origin.showFloatingUndo) {
            _state.update { it.copy(jumpOrigin = origin.copy(showFloatingUndo = false)) }
        }
    }

    private fun resolveJumpOrigin(
        current: ReaderUiState,
        recordUndo: Boolean,
        showFloatingUndo: Boolean,
        preserveOrigin: Boolean,
    ): JumpOrigin? {
        if (!recordUndo) return null
        if (preserveOrigin && current.jumpOrigin != null) {
            return current.jumpOrigin.copy(showFloatingUndo = showFloatingUndo)
        }
        if (current.paginated == null) return null
        val title = current.chapterTitle.ifBlank {
            current.chapters.getOrNull(current.chapterIndex)?.title.orEmpty()
        }
        return JumpOrigin(
            chapterIndex = current.chapterIndex,
            sourceOffset = current.currentSourceOffset(),
            chapterTitle = title,
            showFloatingUndo = showFloatingUndo,
        )
    }

    /** 从头阅读：回到第一章首页。 */
    fun restartFromBeginning() = jumpToChapter(0)

    // ------------------------------------------------------------ 界面状态

    fun toggleControls() { _state.update { it.copy(controlsVisible = !it.controlsVisible) } }

    fun hideControls() { _state.update { it.copy(controlsVisible = false) } }

    fun openToc() { _state.update { it.copy(tocOpen = true, controlsVisible = false) } }

    fun closeToc() { _state.update { it.copy(tocOpen = false) } }

    fun openSettings() { _state.update { it.copy(settingsOpen = true, controlsVisible = false) } }

    fun closeSettings() { _state.update { it.copy(settingsOpen = false) } }



    private fun applySettingsInMemory(next: ReaderSettings) {
        val current = _state.value
        if (current.settings == next) return
        val target = restoreTarget()
        val changedLayout = current.settings.configHash() != next.configHash() ||
            current.settings.flipMode != next.flipMode
        _state.update { it.copy(settings = next) }
        if (changedLayout && viewportWidth > 0 && current.chapters.isNotEmpty()) {
            reloadLayout(target)
        }
    }

    /** 仅更新内存态供滑块实时预览，不触发 DataStore 落盘。 */
    fun previewSettings(transform: (ReaderSettings) -> ReaderSettings) {
        applySettingsInMemory(transform(_state.value.settings))
    }

    fun updateSettings(transform: (ReaderSettings) -> ReaderSettings) {
        applySettingsInMemory(transform(_state.value.settings))
        pendingSettingsWrites++
        viewModelScope.launch {
            try {
                container.settings.updateReaderSettings(transform)
            } finally {
                pendingSettingsWrites--
            }
        }
    }

    fun setTheme(theme: ReaderTheme) = updateSettings { it.copy(theme = theme) }

    fun setFlipMode(mode: FlipMode) = updateSettings { it.copy(flipMode = mode) }

    fun setFontSize(size: Float) = updateSettings {
        it.copy(fontSizeSp = size.coerceIn(ReaderSettings.MIN_FONT_SIZE, ReaderSettings.MAX_FONT_SIZE))
    }

    fun previewLineSpacing(value: Float) = previewSettings { it.copy(lineSpacingMultiplier = value) }

    fun setLineSpacing(value: Float) = updateSettings { it.copy(lineSpacingMultiplier = value) }

    fun previewParagraphSpacing(value: Float) = previewSettings { it.copy(paragraphSpacingDp = value) }

    fun setParagraphSpacing(value: Float) = updateSettings { it.copy(paragraphSpacingDp = value) }

    fun previewHorizontalPadding(value: Float) = previewSettings { it.copy(horizontalPaddingDp = value) }

    fun setHorizontalPadding(value: Float) = updateSettings { it.copy(horizontalPaddingDp = value) }

    fun setIndent(value: Int) = updateSettings { it.copy(indentChars = value) }

    fun previewBrightness(value: Float) = previewSettings { it.copy(brightness = value) }

    fun setBrightness(value: Float) = updateSettings { it.copy(brightness = value) }

    fun toggleVolumeKeyFlip() = updateSettings { it.copy(volumeKeyFlip = !it.volumeKeyFlip) }

    fun toggleKeepScreenOn() = updateSettings { it.copy(keepScreenOn = !it.keepScreenOn) }

    fun togglePageInfo() = updateSettings { it.copy(pageInfo = !it.pageInfo) }

    fun toggleFullscreen() = updateSettings { it.copy(fullscreen = !it.fullscreen) }

    // ------------------------------------------------------------ 进度

    private fun scheduleSave(immediate: Boolean = false) {
        if (bookId == null) return
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            if (!immediate) delay(300)
            persistProgress()
        }
    }

    suspend fun persistProgress() = progressWrites.withLock {
        val bookId = bookId ?: return@withLock
        val current = _state.value
        if (current.paginated == null) return@withLock
        container.books.saveProgress(
            bookId = bookId,
            chapterOrdinal = current.chapterIndex,
            charOffset = current.currentSourceOffset(),
            chapterUrl = current.chapters.getOrNull(current.chapterIndex)?.remoteUrl,
        )
    }

    /** 失败后重试当前章：清掉错误并重新抓取（任务 6.7）。 */
    fun retryChapter() {
        val current = _state.value
        if (current.chapters.isEmpty()) {
            val result = previewBook ?: return
            if (current.loading) return
            _state.update { it.copy(chapterError = null, loading = true) }
            viewModelScope.launch { loadPreview(result) }
            return
        }
        _state.update { it.copy(chapterError = null, loading = true) }
        loadChapter(current.chapterIndex, restoreTarget(), useCache = false)
    }

    /** 滚动模式回报当前视口所在章节与可见首字符；跨章时静默切换并预加载相邻章，不打断滚动。 */
    fun onScrollPosition(chapterIndex: Int, sourceOffset: Int) {
        val current = _state.value
        if (current.settings.flipMode != FlipMode.SCROLL) return
        val targetPaginated = current.scrollChapters[chapterIndex] ?: return
        val chapter = current.chapters.getOrNull(chapterIndex) ?: return
        if (current.chapterIndex == chapterIndex) {
            if (current.scrollSourceOffset == sourceOffset) return
            _state.update { it.copy(scrollSourceOffset = sourceOffset, boundaryHint = null) }
            scheduleSave()
            return
        }
        val keepRange = (chapterIndex - 1)..(chapterIndex + 1)
        _state.update {
            it.copy(
                chapterIndex = chapterIndex,
                chapterTitle = chapter.title,
                paginated = targetPaginated,
                pageIndex = 0,
                pageSourceOffset = sourceOffset,
                scrollSourceOffset = sourceOffset,
                scrollChapters = it.scrollChapters.filterKeys { k -> k in keepRange },
                scrollLoadingChapters = it.scrollLoadingChapters.filter { k -> k in keepRange }.toSet(),
                scrollChapterErrors = it.scrollChapterErrors.filterKeys { k -> k in keepRange },
                boundaryHint = null,
                chapterError = null,
                jumpOrigin = null,
            )
        }
        val iter = adjacentJobs.entries.iterator()
        while (iter.hasNext()) {
            val (idx, job) = iter.next()
            if (idx !in keepRange) {
                job.cancel()
                iter.remove()
            }
        }
        ensureScrollWindow(chapterIndex)
        scheduleSave()
    }

    /** 滚动模式回报可见区域首字符，用于进度与断点续读。 */
    fun onScrollTo(sourceOffset: Int) {
        onScrollPosition(_state.value.chapterIndex, sourceOffset)
    }

    fun onStop() {
        if (bookId == null) return
        // 用应用级作用域：退出阅读器时 ViewModel 会被立刻清掉，viewModelScope 里的写入会被取消
        container.appScope.launch { persistProgress() }
    }

    private fun onReachedLastPage() {
        val id = bookId ?: return
        viewModelScope.launch {
            val disposition = container.readingKeepsake.evaluateBookLastPage(id, atLastPage = true)
            when (disposition) {
                LastPageDisposition.CAUGHT_UP -> _state.update {
                    it.copy(boundaryHint = "已追平最新章节", lastPagePrompt = disposition)
                }
                LastPageDisposition.OFFER_FINISH -> _state.update {
                    it.copy(lastPagePrompt = disposition)
                }
                LastPageDisposition.ALREADY_FINISHED,
                LastPageDisposition.NOT_AT_END -> Unit
            }
        }
    }

    fun dismissLastPagePrompt() {
        _state.update { it.copy(lastPagePrompt = null) }
    }

    suspend fun confirmFinished(reflection: String = ""): ReadingKeepsake? {
        val id = bookId ?: return null
        session.checkpoint()
        val keepsake = container.readingKeepsake.confirmFinished(id, reflection)
        _state.update { it.copy(lastPagePrompt = null) }
        return keepsake
    }

    suspend fun startReread(): Int? {
        val id = bookId ?: return null
        session.close()
        val nextRound = container.readingKeepsake.startReread(id) ?: return null
        session.setRound(nextRound)
        _state.update { it.copy(lastPagePrompt = null) }
        jumpToChapter(0)
        return nextRound
    }
}

/** 当前阅读位置（原章字符偏移）。 */
private fun ReaderUiState.currentSourceOffset(): Int =
    if (settings.flipMode == FlipMode.SCROLL) {
        scrollSourceOffset
    } else {
        pageSourceOffset
    }

private const val LARGE_CHAPTER_CHARS = 20_000
private const val PREFIX_CHARS = 8_000
private const val LAST_PAGE_OFFSET = Int.MAX_VALUE
private const val MAX_CACHED_LAYOUT_CHARS = 120_000
