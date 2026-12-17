package com.lektvo.reader.ui.reader

import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.text.font.FontWeight
import android.app.Activity
import android.content.Context
import android.os.BatteryManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.TextButton
import com.lektvo.reader.domain.reader.LayoutPreset
import com.lektvo.reader.domain.reader.ReaderFont
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import com.lektvo.reader.data.ReadingMemoryRepository
import com.lektvo.reader.data.db.ReadingMemoryEntity
import com.lektvo.reader.data.db.TextAnchor
import com.lektvo.reader.domain.keepsake.LastPageDisposition
import com.lektvo.reader.domain.memory.FIRST_READING_ROUND
import com.lektvo.reader.domain.memory.READING_IDLE_MS
import com.lektvo.reader.domain.memory.READING_STABLE_MS
import com.lektvo.reader.domain.memory.ReadingViewport
import com.lektvo.reader.domain.memory.TextRange
import com.lektvo.reader.domain.reader.visibleText
import kotlinx.coroutines.CancellationException
import java.util.UUID
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.reader.FlipMode
import com.lektvo.reader.domain.reader.Paginated
import com.lektvo.reader.domain.reader.ReaderSettings
import com.lektvo.reader.domain.reader.ReaderTheme
import com.lektvo.reader.ui.common.CircleIconButton
import com.lektvo.reader.ui.common.SegmentedPills
import com.lektvo.reader.ui.common.SettingRow
import com.lektvo.reader.ui.common.SheetHeader
import com.lektvo.reader.ui.common.theme.Motion
import com.lektvo.reader.ui.common.theme.Spacing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 首次进入阅读器时给一次操作提示，进程内只提示一次。 */
private object ReaderHints {
    var shown: Boolean = false
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    onBack: () -> Unit,
    onDetails: (() -> Unit)? = null,
    onRecap: (() -> Unit)? = null,
    onOpenKeepsake: ((Int) -> Unit)? = null,
    selectedChapter: Int? = null,
    onConsumed: () -> Unit = {},
    onPreviewAdded: (String) -> Unit = {},
    relinkRecordId: String? = null,
    restoreMemoryPosition: Boolean = false,
    onMemoryPositionRestored: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val addPreview = if (state.previewTitle != null) viewModel::addPreviewToShelf else null
    val memory = viewModel.readingMemory
    val chapter = state.chapters.getOrNull(state.chapterIndex)
    val layout = state.paginated?.chapter
    var selection by remember(chapter, layout?.fingerprint) { mutableStateOf<TextRange?>(null) }
    var selectionPage by remember(chapter, layout?.fingerprint) { mutableStateOf<Int?>(null) }
    var pageDragging by remember { mutableStateOf(false) }
    LaunchedEffect(selection == null) { if (selection == null) selectionPage = null }
    var editor by remember { mutableStateOf<ReadingMemoryEntity?>(null) }
    var pendingEditor by remember { mutableStateOf<String?>(null) }
    var askToAdd by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf(false) }
    var bookOpen by remember { mutableStateOf(false) }
    var reunionOpen by remember { mutableStateOf(false) }
    var relink by remember { mutableStateOf<ReadingMemoryEntity?>(null) }
    var passage by remember { mutableStateOf<ReadingMemoryRepository.Passage?>(null) }
    var scrollSample by remember { mutableStateOf<Pair<Paginated, TextRange?>?>(null) }
    val scrollRange = scrollSample?.takeIf { it.first === state.paginated }?.second
    var reunion by remember(chapter, layout?.fingerprint, state.pageIndex, scrollRange) {
        mutableStateOf(emptyList<ReadingMemoryEntity>())
    }
    LaunchedEffect(relinkRecordId, chapter?.bookId) {
        val id = chapter?.bookId ?: return@LaunchedEffect
        val recordId = relinkRecordId ?: return@LaunchedEffect
        relink = memory.find(id, recordId)
        if (relink != null) snackbar.showSnackbar("找到原文后长按选择要关联的文字")
    }
    LaunchedEffect(restoreMemoryPosition) {
        if (restoreMemoryPosition) {
            viewModel.restoreMemoryPosition()
            onMemoryPositionRestored()
        }
    }
    LaunchedEffect(state.addedBookId, pendingEditor) {
        if (pendingEditor == null) state.addedBookId?.let(onPreviewAdded)
    }
    LaunchedEffect(state.addPreviewError) {
        state.addPreviewError?.let {
            snackbar.showSnackbar(it)
            viewModel.clearAddPreviewError()
        }
    }
    LaunchedEffect(selectedChapter, state.chapters.size) {
        if (selectedChapter != null && selectedChapter in state.chapters.indices) {
            viewModel.jumpToChapter(selectedChapter)
            onConsumed()
        }
    }
    val palette = state.settings.theme.palette()
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val turner = remember { PageTurnerState() }
    var settingsTab by remember { mutableIntStateOf(0) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var foreground by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            foreground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (event == Lifecycle.Event.ON_PAUSE) viewModel.session.close()
            if (event == Lifecycle.Event.ON_STOP) viewModel.onStop()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.session.close()
            viewModel.onStop()
        }
    }

    DisposableEffect(state.settings.brightness) {
        val window = (view.context as? Activity)?.window
        val previous = window?.attributes?.screenBrightness
        if (window != null && state.settings.brightness >= 0f) {
            window.attributes = window.attributes.also { it.screenBrightness = state.settings.brightness }
        }
        onDispose {
            if (window != null && previous != null) {
                window.attributes = window.attributes.also { it.screenBrightness = previous }
            }
        }
    }

    DisposableEffect(state.settings.keepScreenOn) {
        val window = (view.context as? Activity)?.window
        if (state.settings.keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    // 阅读主题可能是纯黑，而应用主题可能是浅色：状态栏图标跟着阅读主题走。
    DisposableEffect(palette.isDark) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previous = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = !palette.isDark
        controller?.isAppearanceLightNavigationBars = !palette.isDark
        onDispose {
            if (controller != null && previous != null) {
                controller.isAppearanceLightStatusBars = previous
                controller.isAppearanceLightNavigationBars = previous
            }
        }
    }

    // 滚动模式下的按屏滚动回调，由 ScrollReader 注册
    val scrollFlip = remember { mutableStateOf<((Boolean) -> Unit)?>(null) }

    val panelOpen = editor != null || askToAdd || state.addingPreview || search || (bookOpen && relink == null) || reunionOpen || passage != null
    val flip: (Boolean) -> Unit = flip@{ forward ->
        if (selection != null || panelOpen) return@flip
        if (state.settings.flipMode == FlipMode.SCROLL) {
            scrollFlip.value?.invoke(forward)
            return@flip
        }
        val paginated = state.paginated ?: return@flip
        turner.flip(
            forward = forward,
            current = OutgoingPage(paginated, state.pageIndex),
            animated = state.settings.flipMode != FlipMode.NONE,
            scope = scope,
            onAdvance = { if (forward) viewModel.nextPage() else viewModel.prevPage() },
        )
    }
    val currentFlip by rememberUpdatedState(flip)
    val onReaderTap by rememberUpdatedState<(Offset, Int) -> Unit>({ offset, width ->
        val third = width / 3f
        when {
            state.addingPreview -> Unit
            selection != null -> selection = null
            offset.x < third -> currentFlip(false)
            offset.x > width - third -> currentFlip(true)
            else -> viewModel.toggleControls()
        }
    })

    DisposableEffect(state.settings.volumeKeyFlip) {
        if (state.settings.volumeKeyFlip) {
            VolumeKeys.onVolumeDown = { currentFlip(true) }
            VolumeKeys.onVolumeUp = { currentFlip(false) }
        }
        onDispose {
            VolumeKeys.onVolumeDown = null
            VolumeKeys.onVolumeUp = null
        }
    }

    BackHandler {
        when {
            state.addingPreview -> Unit
            selection != null -> selection = null
            relink != null -> relink = null
            state.settingsOpen -> viewModel.closeSettings()
            state.tocOpen -> viewModel.closeToc()
            state.controlsVisible -> viewModel.hideControls()
            else -> onBack()
        }
    }

    var showHint by remember { mutableStateOf(!ReaderHints.shown) }
    LaunchedEffect(showHint) {
        if (showHint) {
            delay(4500)
            showHint = false
            ReaderHints.shown = true
        }
    }

    val paginated = state.paginated
    val visibleRange = if (state.settings.flipMode == FlipMode.SCROLL) scrollRange else remember(paginated, state.pageIndex) {
        val page = paginated?.pages?.getOrNull(state.pageIndex)
        page?.let { paginated.chapter.visibleText(it.top, minOf(it.top + paginated.pageHeight, paginated.lines[it.endLine].bottom)) }
    }
    val stable = foreground && !panelOpen && selection == null && !state.controlsVisible && !state.settingsOpen &&
        !state.tocOpen && !showHint && state.boundaryHint == null && !pageDragging &&
        turner.outgoing == null && state.previewTitle == null
    val stampInMargin = state.settings.horizontalPaddingDp >= 20f
    val reunionName = reunion.joinToString("、") { it.keywords.replace('\n', '、') }
    val records by remember(chapter?.bookId, state.previewTitle) {
        if (chapter != null && state.previewTitle == null) memory.observe(chapter.bookId)
        else kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsStateWithLifecycle(emptyList())
    val viewport = if (stable && chapter != null && layout != null && visibleRange != null) {
        ReadingViewport(chapter, layout.fingerprint, visibleRange)
    } else null
    DisposableEffect(viewport) {
        viewport?.let(viewModel.session::show)
        onDispose { if (viewport != null) viewModel.session.hide() }
    }
    LaunchedEffect(viewport) {
        if (viewport != null) {
            while (true) {
                val wait = viewModel.session.remainingStableMs() ?: return@LaunchedEffect
                if (wait <= 0L) break
                delay(wait)
            }
            viewModel.session.checkpoint()
            delay(READING_IDLE_MS - READING_STABLE_MS)
            viewModel.session.close()
        }
    }
    LaunchedEffect(chapter, layout?.fingerprint, visibleRange, stable, records) {
        if (stable && chapter != null && layout != null && visibleRange != null) {
            delay(READING_STABLE_MS)
            try {
                reunion = memory.reunions(chapter, layout.fingerprint, layout.sourceText, visibleRange)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("ReadingMemory", "Could not record visible text", failure)
            }
        }
    }

    fun openEditor(kind: String) {
        search = false
        pendingEditor = kind
        if (state.previewTitle != null && state.addedBookId == null) askToAdd = true
    }
    LaunchedEffect(pendingEditor, state.addedBookId) {
        val kind = pendingEditor ?: return@LaunchedEffect
        val id = if (state.previewTitle != null) state.addedBookId ?: return@LaunchedEffect else chapter?.bookId
        val range = selection
        if (id != null && range != null && layout != null && chapter != null) {
            try {
                val anchor = memory.makeAnchor(chapter.copy(bookId = id), layout.fingerprint, layout.sourceText, range)
                val now = System.currentTimeMillis()
                editor = ReadingMemoryEntity(UUID.randomUUID().toString(), id, state.book?.currentRound ?: FIRST_READING_ROUND, anchor, kind,
                    anchor.excerpt.takeIf { kind == "clue" }.orEmpty(), "", "", true, 1, null, now, now)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                pendingEditor = null
                snackbar.showSnackbar("无法定位选中的原文")
            }
        } else pendingEditor = null
    }
    suspend fun openPassage(anchor: TextAnchor, boundary: ReadingMemoryRepository.SearchBoundary? = null): Boolean {
        val id = chapter?.bookId ?: return false
        return try {
            val found = memory.passage(id, anchor, boundary) ?: return false
            viewModel.persistProgress()
            passage = found
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { false }
    }

    Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        onReaderTap(offset, size.width)
                    }
                },
        ) {
            if (addPreview != null) {
                // 保留正文视口，避免打开菜单时重新分页。
                val headerModifier = if (state.controlsVisible) {
                    Modifier.alpha(0f).clearAndSetSemantics { }
                } else {
                    Modifier
                }
                ReaderTopBar(state, palette, onBack, headerModifier, addPreview)
            } else if (state.settings.pageInfo) {
                PageHeader(
                    title = state.book?.title.orEmpty(),
                    percent = state.progressPercent,
                    palette = palette,
                    horizontalPaddingDp = state.settings.horizontalPaddingDp,
                )
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val widthPx = constraints.maxWidth
                    val heightPx = constraints.maxHeight
                    val fontScale = LocalConfiguration.current.fontScale
                    LaunchedEffect(widthPx, heightPx, fontScale) {
                        viewModel.onViewport(
                            width = widthPx,
                            height = heightPx,
                            density = density.density,
                            scaledDensity = density.density * fontScale,
                        )
                    }

                    val paginated = state.paginated
                    when {
                        paginated == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            val error = state.chapterError
                            if (error != null) {
                                ChapterErrorCard(
                                    message = error,
                                    palette = palette,
                                    onRetry = { viewModel.retryChapter() },
                                )
                            } else {
                                val message = if (addPreview != null && state.chapters.isEmpty()) "正在加载目录…" else "正在排版…"
                                Text(message, color = palette.secondary)
                            }
                        }

                        state.settings.flipMode == FlipMode.SCROLL -> ScrollReader(
                            state = state,
                            paginated = paginated,
                            scrollFlip = scrollFlip,
                            onPastStart = { viewModel.prevPage() },
                            onNearEnd = { viewModel.nextPage() },
                            onScrollTo = viewModel::onScrollTo,
                            selection = selection,
                            canSelect = !panelOpen && !state.controlsVisible,
                            onSelect = { selection = it },
                            onTap = onReaderTap,
                            onVisible = { sampledLayout, range -> scrollSample = sampledLayout to range },
                        )

                        else -> PagedReader(
                            state = state.copy(pageIndex = selectionPage ?: state.pageIndex),
                            paginated = paginated,
                            palette = palette,
                            turner = turner,
                            onFlip = flip,
                            selection = selection,
                            canSelect = !panelOpen && !state.controlsVisible && turner.outgoing == null,
                            onSelect = { selection = it },
                            onTap = onReaderTap,
                            onSelectionPage = { selectionPage = it },
                            onPageDragging = { pageDragging = it },
                        )
                    }
                }
                if (stampInMargin && reunion.isNotEmpty() && selection == null && !panelOpen && !state.controlsVisible) {
                    TextButton(onClick = { reunionOpen = true }, modifier = Modifier.align(Alignment.CenterEnd)
                        .width(state.settings.horizontalPaddingDp.dp)
                        .semantics { contentDescription = "本页留意 · " + reunionName }, contentPadding = PaddingValues(0.dp)) {
                        Text("逢", color = Color(0xffb85442))
                    }
                }
                val selected = selection
                if (selected != null && layout != null && !panelOpen) {
                    val excerpt = layout.sourceText.substring(selected.start, selected.end)
                    androidx.compose.material3.Surface(
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp, start = 16.dp, end = 16.dp),
                        shape = RoundedCornerShape(24.dp),
                        color = palette.surface,
                        shadowElevation = 6.dp,
                        border = androidx.compose.foundation.BorderStroke(0.5.dp, palette.divider),
                    ) {
                        FlowRow(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            TextButton(
                                onClick = {
                                    val manager = view.context.getSystemService(android.content.ClipboardManager::class.java)
                                    manager?.setPrimaryClip(android.content.ClipData.newPlainText("原文", excerpt))
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            ) { Text("复制", color = palette.text) }
                            val record = relink
                            if (record != null && chapter != null) {
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            try {
                                                val anchor = memory.makeAnchor(chapter, layout.fingerprint, layout.sourceText, selected)
                                                memory.relink(record, anchor)
                                                selection = null
                                                relink = null
                                                if (relinkRecordId != null) onBack()
                                            } catch (cancelled: CancellationException) { throw cancelled }
                                            catch (_: Exception) { snackbar.showSnackbar("重新关联失败") }
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                ) { Text("关联这段原文", color = palette.accent) }
                            } else {
                                TextButton(
                                    onClick = { search = true },
                                    enabled = state.previewTitle == null,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                ) { Text("回溯", color = palette.text) }
                                TextButton(
                                    onClick = { openEditor("clue") },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                ) { Text("留意", color = palette.text) }
                                TextButton(
                                    onClick = { openEditor("note") },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                ) { Text("眉批", color = palette.text) }
                            }
                        }
                    }
                }
            }

            if (state.settings.pageInfo) {
                PageFooter(
                    state = state,
                    palette = palette,
                    horizontalPaddingDp = state.settings.horizontalPaddingDp,
                )
            }
        }

        if (state.controlsVisible) {
            ReaderControls(
                state = state,
                palette = palette,
                onBack = onBack,
                onAddPreview = addPreview,
                onToc = viewModel::openToc,
                onSettings = { tab ->
                    settingsTab = tab
                    viewModel.openSettings()
                },
                onNight = { viewModel.updateSettings { it.toggleNight() } },
                onScrub = { fraction ->
                    val target = (fraction * state.chapters.size).toInt()
                        .coerceIn(0, (state.chapters.size - 1).coerceAtLeast(0))
                    viewModel.jumpToChapter(target)
                },
                onPrevChapter = { viewModel.jumpToChapter((state.chapterIndex - 1).coerceAtLeast(0)) },
                onNextChapter = {
                    viewModel.jumpToChapter((state.chapterIndex + 1).coerceAtMost(state.chapters.lastIndex))
                },
                onHide = viewModel::hideControls,
                onReunion = if (reunion.isNotEmpty() && !stampInMargin) ({ viewModel.hideControls(); reunionOpen = true }) else null,
            )
        }

        state.boundaryHint?.let { hint ->
            LaunchedEffect(hint) {
                delay(1400)
                viewModel.clearBoundaryHint()
            }
            Box(
                modifier = Modifier.fillMaxSize().padding(bottom = 120.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                HintPill(text = hint, palette = palette)
            }
        }

        if (showHint && state.boundaryHint == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(bottom = 96.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                HintPill(text = "点两侧翻页 · 点中间呼出菜单", palette = palette)
            }
        }

        // 目录浮层画在正文之上、同一个 Box 里：不另开对话框窗口，列表怎么滑都不会被拖掉
        AnimatedVisibility(
            visible = state.tocOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            TocOverlay(
                state = state,
                palette = palette,
                onPick = viewModel::jumpToChapter,
                onDismiss = viewModel::closeToc,
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }

    if (state.settingsOpen) {
        ReaderSettingsSheet(
            state = state,
            palette = palette,
            tab = settingsTab,
            onTabChange = { settingsTab = it },
            viewModel = viewModel,
            onDetails = onDetails?.let { open -> { viewModel.closeSettings(); open() } },
            onRecap = onRecap?.let { open -> { viewModel.closeSettings(); open() } },
            onMemory = if (state.previewTitle == null) ({ viewModel.closeSettings(); bookOpen = true }) else null,
            onDismiss = viewModel::closeSettings,
        )
    }

    MaterialTheme(colorScheme = if (palette.isDark) darkColorScheme(
        primary = palette.accent,
        onPrimary = palette.onAccent,
        primaryContainer = palette.accent.copy(alpha = 0.22f),
        onPrimaryContainer = palette.accent,
        surface = palette.surface,
        onSurface = palette.text,
        surfaceContainerLow = palette.background,
        onSurfaceVariant = palette.secondary,
        outlineVariant = palette.divider,
        error = palette.danger,
    ) else lightColorScheme(
        primary = palette.accent,
        onPrimary = palette.onAccent,
        primaryContainer = palette.accent.copy(alpha = 0.16f),
        onPrimaryContainer = palette.accent,
        surface = palette.surface,
        onSurface = palette.text,
        surfaceContainerLow = palette.background,
        onSurfaceVariant = palette.secondary,
        outlineVariant = palette.divider,
        error = palette.danger,
    )) {
        val currentSelection = selection
        if (search && chapter != null && currentSelection != null && layout != null) {
            MemorySearch(memory, chapter, currentSelection.start, layout.sourceText.substring(currentSelection.start, currentSelection.end),
                close = { search = false }, open = { anchor -> scope.launch {
                    if (!openPassage(anchor, ReadingMemoryRepository.SearchBoundary(chapter, currentSelection.start))) {
                        snackbar.showSnackbar("原文暂不可回看")
                    }
                } }, addClue = { openEditor("clue") })
        }
        editor?.let { record ->
            MemoryEditor(record, { editor = null; pendingEditor = null }) { edited ->
                memory.save(edited, editing = false)
                selection = null
            }
        }
        if (askToAdd) {
            AlertDialog(onDismissRequest = { askToAdd = false; pendingEditor = null },
                title = { Text("加入书架后保存拾遗") }, text = { Text("入架后会保留这次选中的原文。") },
                dismissButton = { TextButton(onClick = { askToAdd = false; pendingEditor = null }) { Text("取消") } },
                confirmButton = { TextButton(onClick = { askToAdd = false; addPreview?.invoke() }) { Text("加入书架") } })
        }
        state.lastPagePrompt?.let { prompt ->
            val isCaughtUp = prompt == LastPageDisposition.CAUGHT_UP
            AlertDialog(
                onDismissRequest = viewModel::dismissLastPagePrompt,
                title = { Text(if (isCaughtUp) "已追平最新章节" else "已读至全书末页") },
                text = {
                    Text(
                        if (isCaughtUp) {
                            "连载追平不会自动生成完本纪念，新增章节后可正常续读。如果本书已经完结，你可以手动确认读毕并留存书笺。"
                        } else {
                            "确认本轮读毕后，将保留当前轮次的统计快照与完本书笺，感想可稍后随时填写。"
                        },
                    )
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissLastPagePrompt) {
                        Text(if (isCaughtUp) "暂不" else "稍后填写")
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            scope.launch {
                                val created = viewModel.confirmFinished()
                                if (created != null) onOpenKeepsake?.invoke(created.round)
                            }
                        },
                    ) { Text("确认读毕") }
                },
            )
        }
        if (bookOpen && chapter != null) {
            MemoryBook(memory, chapter.bookId, state.chapters.size, { bookOpen = false }, { openPassage(it) },
                relink = { record ->
                    relink = record
                    selection = null
                    scope.launch { snackbar.showSnackbar("找到原文后长按选择要关联的文字") }
                }, showing = relink == null)
        }
        if (reunionOpen) MemoryReunion(reunion, state.chapters, state.chapterIndex, memory, { reunionOpen = false }, { openPassage(it) })
        passage?.let { opened ->
            MemoryPassage(opened, memory, "回到" + state.chapterTitle, { passage = null }) { target, offset ->
                viewModel.resumePassage(target, offset)
                passage = null
                search = false
                bookOpen = false
                reunionOpen = false
                selection = null
            }
        }
    }
}

@Composable
private fun PageHeader(
    title: String,
    percent: Float,
    palette: ReaderPalette,
    horizontalPaddingDp: Float,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp)
            .padding(horizontal = horizontalPaddingDp.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(Spacing.sm))
        Text(
            text = "${(percent * 100).toInt()}%",
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondary,
        )
    }
}

@Composable
private fun PageFooter(
    state: ReaderUiState,
    palette: ReaderPalette,
    horizontalPaddingDp: Float,
) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    val timeText = remember(now) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now)) }
    val battery = remember { batteryPercent(context) }

    val centerText = if (state.settings.flipMode == FlipMode.SCROLL) {
        "第 ${state.chapterIndex + 1}/${state.chapters.size} 章"
    } else {
        "${state.pageIndex + 1}/${state.pageCount}"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp)
            .padding(horizontal = horizontalPaddingDp.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = timeText,
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondary,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = centerText,
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondary,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = if (battery > 0) "$battery%" else "",
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondary,
        )
    }
}

private fun batteryPercent(context: Context): Int = runCatching {
    val manager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
}.getOrDefault(0).coerceIn(0, 100)

@Composable
private fun HintPill(text: String, palette: ReaderPalette) {
    Surface(color = palette.text.copy(alpha = 0.88f), shape = RoundedCornerShape(50)) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.md),
            color = palette.background,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

// ---------------------------------------------------------------- 翻页

private data class OutgoingPage(val paginated: Paginated, val pageIndex: Int)

/** 翻页动画状态：让「点两侧」与「拖拽」共用同一套动画。 */
@Stable
private class PageTurnerState {
    var outgoing by mutableStateOf<OutgoingPage?>(null)
        private set
    var direction by mutableIntStateOf(0)
        private set
    var animating by mutableStateOf(false)
        private set
    val progress = Animatable(0f)

    fun flip(
        forward: Boolean,
        current: OutgoingPage,
        animated: Boolean,
        scope: CoroutineScope,
        onAdvance: () -> Boolean,
    ) {
        if (animating) return
        if (!onAdvance()) return
        if (!animated) return
        outgoing = current
        direction = if (forward) 1 else -1
        animating = true
        scope.launch {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(durationMillis = Motion.PAGE_TURN, easing = FastOutSlowInEasing))
            outgoing = null
            progress.snapTo(0f)
            animating = false
        }
    }
}

@Composable
private fun PagedReader(
    state: ReaderUiState,
    paginated: Paginated,
    palette: ReaderPalette,
    turner: PageTurnerState,
    onFlip: (Boolean) -> Unit,
    selection: TextRange?,
    canSelect: Boolean,
    onSelect: (TextRange) -> Unit,
    onTap: (Offset, Int) -> Unit,
    onSelectionPage: (Int) -> Unit,
    onPageDragging: (Boolean) -> Unit,
) {
    val currentFlip by rememberUpdatedState(onFlip)
    var dragTotal by remember { mutableFloatStateOf(0f) }
    val mode = state.settings.flipMode
    val page = paginated.pages.getOrNull(state.pageIndex)
    DisposableEffect(Unit) { onDispose { onPageDragging(false) } }
    var lastEdgeStep by remember(selection == null) { mutableStateOf(0L) }
    val selectionModifier = if (page == null) Modifier else Modifier.selectBodyText(
        paginated.chapter, paginated.verticalPaddingPx - page.top, selection, canSelect, onSelect, onTap,
        onEdge = { point, height ->
            val now = android.os.SystemClock.uptimeMillis()
            val step = when {
                point.y >= height - 12.dp.value * paginated.chapter.density -> 1
                point.y <= 12.dp.value * paginated.chapter.density -> -1
                else -> 0
            }
            if (step != 0 && now - lastEdgeStep >= 350L && state.pageIndex + step in paginated.pages.indices) {
                lastEdgeStep = now
                onSelectionPage(state.pageIndex + step)
            }
        },
    )

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .testTag("Reader body")
            .then(selectionModifier)
            .pointerInput(mode, selection == null) {
                if (selection != null) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { dragTotal = 0f; onPageDragging(true) },
                    onDragEnd = {
                        onPageDragging(false)
                        if (dragTotal <= -56f) currentFlip(true) else if (dragTotal >= 56f) currentFlip(false)
                    },
                    onDragCancel = { dragTotal = 0f; onPageDragging(false) },
                ) { _, dragAmount -> dragTotal += dragAmount }
            },
    ) {
        val p = turner.progress.value
        val width = size.width
        val height = size.height
        val out = turner.outgoing
        if (out == null) {
            drawPage(paginated, state.pageIndex, 0f, palette, width, height, selection)
            return@Canvas
        }
        val direction = turner.direction.toFloat()
        when (mode) {
            FlipMode.SLIDE -> {
                drawPage(out.paginated, out.pageIndex, -direction * p * width, palette, width, height)
                drawPage(paginated, state.pageIndex, direction * (1f - p) * width, palette, width, height)
            }

            FlipMode.COVER -> {
                drawPage(out.paginated, out.pageIndex, 0f, palette, width, height)
                val incoming = direction * (1f - p) * width
                drawPage(paginated, state.pageIndex, incoming, palette, width, height)
                // 新页面的前沿留一道阴影，方向感更明确
                val shadowLeft = if (direction > 0f) incoming - 6f else incoming + width
                drawRect(
                    color = Color.Black.copy(alpha = 0.12f),
                    topLeft = Offset(shadowLeft, 0f),
                    size = Size(6f, height),
                )
            }

            else -> drawPage(paginated, state.pageIndex, 0f, palette, width, height)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPage(
    paginated: Paginated,
    pageIndex: Int,
    translateX: Float,
    palette: ReaderPalette,
    width: Float,
    height: Float,
    selection: TextRange? = null,
) {
    val page = paginated.pages.getOrNull(pageIndex) ?: return
    val left = paginated.horizontalPaddingPx + translateX
    val right = (width - paginated.horizontalPaddingPx + translateX).coerceAtLeast(left + 1f)
    val top = paginated.verticalPaddingPx
    // 本页最后一行的下沿是排版坐标里的绝对值，要先减去本页起点才是「本页内容高度」。
    // 直接拿绝对值裁剪会让下一页的头几行漏进当前页。
    val lastLineBottom = paginated.lines.getOrNull(page.endLine)?.bottom
        ?: (page.top + paginated.pageHeight)
    val contentBottom = top + (lastLineBottom - page.top)
    val bottom = contentBottom.coerceAtMost(height)
    clipRect(left = left, top = top, right = right, bottom = bottom) {
        translate(left = left, top = top - page.top) {
            drawIntoCanvas { canvas ->
                paginated.chapter.drawSelection(canvas.nativeCanvas, selection)
                paginated.drawChapter(canvas.nativeCanvas)
            }
        }
    }
}

private fun Paginated.drawChapter(canvas: android.graphics.Canvas) {
    layout.draw(canvas)
    val center = chapter.sealCenter ?: return
    val unit = chapter.density
    val x = contentWidth / 2f
    canvas.save()
    canvas.translate(x, center)
    canvas.scale(unit, unit)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xffb85442.toInt()
        strokeWidth = .7f
        textAlign = android.graphics.Paint.Align.CENTER
    }
    canvas.drawLine(-62f, 0f, -19f, 0f, paint)
    canvas.drawLine(19f, 0f, 62f, 0f, paint)
    canvas.drawRoundRect(-9f, -9f, 9f, 9f, 2f, 2f, paint)
    paint.color = android.graphics.Color.WHITE
    paint.textSize = 13f
    canvas.drawText("卷", 0f, 5f, paint)
    canvas.restore()
}

@Composable
private fun ScrollReader(
    state: ReaderUiState,
    paginated: Paginated,
    scrollFlip: MutableState<((Boolean) -> Unit)?>,
    onPastStart: () -> Unit,
    onNearEnd: () -> Unit,
    onScrollTo: (Int) -> Unit,
    selection: TextRange?,
    canSelect: Boolean,
    onSelect: (TextRange) -> Unit,
    onTap: (Offset, Int) -> Unit,
    onVisible: (Paginated, TextRange?) -> Unit,
) {
    val scrollState = key(state.chapterIndex) { rememberScrollState() }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var restoredFor by remember(scrollState) { mutableStateOf<Paginated?>(null) }
    var restoredScrollValue by remember(scrollState) { mutableStateOf<Int?>(null) }
    // 恢复到章末时不能立刻跳下一章（否则在章末退出再进来会直接跳章）：
    // 只有「从非末尾滚到末尾」才允许触发。
    var wasAtBottom by remember(scrollState) { mutableStateOf(false) }
    val currentOnPastStart by rememberUpdatedState(onPastStart)
    val currentOnNearEnd by rememberUpdatedState(onNearEnd)
    val chapterStartScroll = remember(scrollState, paginated) {
        object : NestedScrollConnection {
            private var draggedPastStart = false
            private var draggedPastEnd = false

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && restoredFor === paginated) {
                    if (available.y > 0f) {
                        draggedPastStart = !scrollState.canScrollBackward
                        draggedPastEnd = false
                    } else if (available.y < 0f) {
                        draggedPastEnd = !scrollState.canScrollForward
                        draggedPastStart = false
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (draggedPastStart) {
                    draggedPastStart = false
                    draggedPastEnd = false
                    currentOnPastStart()
                    return Velocity(0f, available.y)
                }
                if (draggedPastEnd) {
                    draggedPastStart = false
                    draggedPastEnd = false
                    if (paginated.complete) wasAtBottom = true
                    currentOnNearEnd()
                    return Velocity(0f, available.y)
                }
                return Velocity.Zero
            }
        }
    }

    LaunchedEffect(state.chapterIndex, paginated) {
        if (restoredFor !== paginated) {
            val maxScroll = snapshotFlow { scrollState.maxValue }.first { it != Int.MAX_VALUE }
            val target = when {
                state.scrollSourceOffset <= 0 -> 0
                state.scrollSourceOffset > paginated.displayText.sourceOf(paginated.displayText.text.length) -> maxScroll
                else -> {
                    val displayIndex = paginated.displayText.displayOf(state.scrollSourceOffset)
                    val line = paginated.layout.getLineForOffset(displayIndex)
                    (paginated.layout.getLineTop(line).toFloat() + paginated.verticalPaddingPx).toInt()
                }
            }
            scrollState.scrollTo(target)
            restoredScrollValue = scrollState.value.takeUnless {
                state.scrollSourceOffset > paginated.displayText.sourceOf(paginated.displayText.text.length)
            }
            wasAtBottom = maxScroll > 0 && scrollState.value >= maxScroll - 4
            restoredFor = paginated
        }
    }

    LaunchedEffect(scrollState.value, paginated, restoredFor, selection == null) {
        if (restoredFor !== paginated || selection != null) return@LaunchedEffect
        // 把字符定位到所在行时保留原字符偏移。用户滚动后才报告实际视口的行首。
        if (restoredScrollValue == scrollState.value) return@LaunchedEffect
        restoredScrollValue = null
        val offsetPx = (scrollState.value - paginated.verticalPaddingPx).coerceAtLeast(0f)
        val line = paginated.layout.getLineForVertical(offsetPx.toInt())
        val charIndex = paginated.layout.getLineStart(line)
        onScrollTo(paginated.displayText.sourceOf(charIndex))
    }

    LaunchedEffect(paginated, restoredFor, scrollState.value, scrollState.maxValue, scrollState.isScrollInProgress) {
        if (restoredFor !== paginated || selection != null) return@LaunchedEffect
        val atBottom = scrollState.maxValue > 0 && scrollState.value >= scrollState.maxValue - 4
        if (!atBottom) {
            wasAtBottom = false
        } else if (!wasAtBottom && !scrollState.isScrollInProgress) {
            wasAtBottom = true
            onNearEnd()
        }
    }

    // 左右点击 / 音量键按屏滚动，已在章界时翻章。
    DisposableEffect(paginated, scrollState) {
        scrollFlip.value = { forward ->
            scope.launch {
                if (restoredFor !== paginated) return@launch
                val step = paginated.pageHeight.toInt().coerceAtLeast(1)
                val target = (scrollState.value + if (forward) step else -step)
                    .coerceIn(0, scrollState.maxValue)
                if (target == scrollState.value) {
                    if (forward) onNearEnd() else currentOnPastStart()
                } else {
                    scrollState.animateScrollTo(target)
                }
            }
        }
        onDispose { scrollFlip.value = null }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewportPx = if (constraints.hasBoundedHeight) constraints.maxHeight.toFloat() else 0f
        LaunchedEffect(paginated, viewportPx, restoredFor, scrollState.isScrollInProgress, scrollState.value) {
            val top = scrollState.value - paginated.verticalPaddingPx
            onVisible(paginated, if (restoredFor === paginated && !scrollState.isScrollInProgress && viewportPx > 0f) {
                paginated.chapter.visibleText(top, top + viewportPx)
            } else null)
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(chapterStartScroll)
                .verticalScroll(scrollState, enabled = selection == null)
                .padding(
                    horizontal = state.settings.horizontalPaddingDp.dp,
                    vertical = state.settings.verticalPaddingDp.dp,
                ),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("Reader body")
                    .height(with(density) { (paginated.layoutHeight + paginated.verticalPaddingPx * 2).toDp() })
                    .selectBodyText(paginated.chapter, 0f, selection, canSelect, onSelect, onTap, left = 0f,
                        onEdge = { point, _ ->
                            val relativeY = point.y + paginated.verticalPaddingPx - scrollState.value
                            val edge = 20.dp.value * paginated.chapter.density
                            val delta = when {
                                relativeY >= viewportPx - edge -> edge * .35f
                                relativeY <= edge -> -edge * .35f
                                else -> 0f
                            }
                            if (delta != 0f) scope.launch { scrollState.scrollBy(delta) }
                        }),
            ) {
                // 整章高度的 Canvas 若不裁剪，StaticLayout 会把全章每一行都录进 RenderNode
                // （长章节可达数 MB）。这里只裁出视口附近的一段，draw() 会据裁剪区只画可见行；
                // 在绘制阶段读 scrollState.value，滚动时只触发重绘、不触发重组。
                val viewport = if (viewportPx > 0f) viewportPx else size.height
                val margin = viewport / 4f
                // Canvas 顶部在滚动内容里位于上内边距之下
                val visibleTop = scrollState.value - paginated.verticalPaddingPx - margin
                clipRect(
                    top = visibleTop.coerceAtLeast(0f),
                    bottom = (visibleTop + viewport + margin * 2).coerceAtMost(size.height),
                ) {
                    drawIntoCanvas { canvas ->
                        paginated.chapter.drawSelection(canvas.nativeCanvas, selection)
                        paginated.drawChapter(canvas.nativeCanvas)
                    }
                }
            }
        }
    }
}

/** 章节加载失败的面板（任务 6.7）：说清原因 + 给一次重试，不把用户困在空白页。 */
@Composable
private fun ChapterErrorCard(
    message: String,
    palette: ReaderPalette,
    onRetry: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.surface,
        modifier = Modifier.padding(horizontal = Spacing.xl),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.text,
            )
            Spacer(Modifier.height(Spacing.md))
            Surface(
                onClick = onRetry,
                shape = RoundedCornerShape(50),
                color = palette.accent,
                contentColor = palette.onAccent,
            ) {
                Text(
                    text = "重试",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.sm),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 控件

@Composable
private fun ReaderControls(
    state: ReaderUiState,
    palette: ReaderPalette,
    onBack: () -> Unit,
    onAddPreview: (() -> Unit)?,
    onToc: () -> Unit,
    onSettings: (Int) -> Unit,
    onNight: () -> Unit,
    onScrub: (Float) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onHide: () -> Unit,
    onReunion: (() -> Unit)?,
) {
    val scrim = Color.Black.copy(alpha = if (palette.isDark) 0.5f else 0.3f)
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrim)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onHide,
                ),
        )
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            ReaderTopBar(state, palette, onBack, Modifier.statusBarsPadding(), onAddPreview)
            if (onReunion != null) {
                TextButton(onClick = onReunion, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("本页留意", color = palette.text, modifier = Modifier.background(palette.surface).padding(8.dp))
                }
            }
            ReaderBottomBar(
                state = state,
                palette = palette,
                onToc = onToc,
                onSettings = onSettings,
                onNight = onNight,
                onScrub = onScrub,
                onPrevChapter = onPrevChapter,
                onNextChapter = onNextChapter,
            )
        }
    }
}

@Composable
private fun ReaderTopBar(
    state: ReaderUiState,
    palette: ReaderPalette,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onAddPreview: (() -> Unit)? = null,
) {
    Surface(modifier = modifier, color = palette.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "返回",
                onClick = onBack,
                container = palette.background,
                tint = palette.text,
            )
            Spacer(Modifier.width(Spacing.md))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.book?.title ?: state.previewTitle.orEmpty(),
                    color = palette.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = if (state.previewTitle == null) state.chapterTitle else {
                        if (state.chapterTitle.isEmpty()) "试读" else "试读 · ${state.chapterTitle}"
                    },
                    color = palette.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            if (onAddPreview != null) {
                TextButton(
                    onClick = onAddPreview,
                    enabled = state.paginated != null && !state.addingPreview && state.addedBookId == null,
                ) {
                    Text(if (state.addingPreview) "加入中…" else "加入书架")
                }
            }
        }
    }
}

@Composable
private fun ReaderBottomBar(
    state: ReaderUiState,
    palette: ReaderPalette,
    onToc: () -> Unit,
    onSettings: (Int) -> Unit,
    onNight: () -> Unit,
    onScrub: (Float) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
) {
    val chapterCount = state.chapters.size.coerceAtLeast(1)
    var scrubbing by remember(state.chapterIndex) {
        mutableFloatStateOf((state.chapterIndex + 0.5f) / chapterCount)
    }
    val scrubIndex = (scrubbing * chapterCount).toInt().coerceIn(0, chapterCount - 1)
    val scrubTitle = state.chapters.getOrNull(scrubIndex)?.title.orEmpty()

    Surface(
        color = palette.surface,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.xl, vertical = Spacing.lg)
                .navigationBarsPadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChapterStepButton(
                    label = "上一章",
                    enabled = state.chapterIndex > 0,
                    palette = palette,
                    onClick = onPrevChapter,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "第 ${state.chapterIndex + 1}/$chapterCount 章",
                    color = palette.secondary,
                    style = MaterialTheme.typography.labelSmall,
                )
                Spacer(Modifier.weight(1f))
                ChapterStepButton(
                    label = "下一章",
                    enabled = state.chapterIndex < state.chapters.lastIndex,
                    palette = palette,
                    onClick = onNextChapter,
                )
            }

            Slider(
                value = scrubbing,
                onValueChange = { scrubbing = it },
                onValueChangeFinished = { onScrub(scrubbing) },
                colors = sliderColors(palette),
            )

            Text(
                text = scrubTitle,
                color = palette.text,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(Spacing.md))

            ReadingActions(palette, onToc, onSettings, onNight)
        }
    }
}

@Composable
private fun ReadingActions(palette: ReaderPalette, toc: () -> Unit, select: (Int) -> Unit, night: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        ReaderActionButton(Icons.AutoMirrored.Filled.List, "目录", palette, toc, Modifier.weight(1f))
        ReaderActionButton(Icons.Outlined.LightMode, "亮度", palette, { select(1) }, Modifier.weight(1f))
        ReaderActionButton(Icons.Outlined.FormatSize, "排版", palette, { select(0) }, Modifier.weight(1f))
        ReaderActionButton(Icons.Outlined.DarkMode, if (palette.isDark) "日间" else "夜间", palette, night, Modifier.weight(1f))
        ReaderActionButton(Icons.Outlined.MoreHoriz, "更多", palette, { select(2) }, Modifier.weight(1f))
    }
}

@Composable
private fun ChapterStepButton(
    label: String,
    enabled: Boolean,
    palette: ReaderPalette,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = if (enabled) palette.accent else palette.secondary.copy(alpha = 0.5f),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Spacing.md, vertical = Spacing.xs),
    )
}

@Composable
private fun ReaderActionButton(
    icon: ImageVector,
    label: String,
    palette: ReaderPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        contentColor = palette.text,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = Spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, contentDescription = label, tint = palette.accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(Spacing.xs))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = palette.text,
            )
        }
    }
}

// ---------------------------------------------------------------- 目录

/**
 * 目录浮层（铺满高度的自绘浮层，不再用 ModalBottomSheet）。
 *
 * 换掉的三个原因：
 * 1. material3 1.3 的 sheet 内容区整块参与拖拽——滚章节列表时手指稍微带一点竖向离手，
 *    整张 sheet 就被拽下去关掉，这也是「滑着滑着目录就没了」的根因；
 * 2. 默认停在半展开态，列表可视区太小，1600+ 章的书翻起来很累；
 * 3. 独立 dialog 窗口不参与阅读器自身的返回键与主题切换。
 *
 * 现在只有三种明确动作才会关：点右上角 ✕、点上方遮罩、按返回键。
 */
@Composable
private fun TocOverlay(
    state: ReaderUiState,
    palette: ReaderPalette,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val entries: List<Pair<Int, Chapter>> = remember(state.chapters, query) {
        if (query.isBlank()) {
            state.chapters.mapIndexed { index, chapter -> index to chapter }
        } else {
            state.chapters.mapIndexed { index, chapter -> index to chapter }
                .filter { it.second.title.contains(query, ignoreCase = true) }
        }
    }

    LaunchedEffect(Unit) {
        val target = entries.indexOfFirst { it.first == state.chapterIndex }
        if (target >= 0) listState.scrollToItem(target)
    }

    // 状态栏区域归系统所有（点它会拉下通知栏），所以浮层上方要留出一条真正可点的遮罩带
    val topGap = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 44.dp
    val shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    val scrimInteraction = remember { MutableInteractionSource() }
    val panelInteraction = remember { MutableInteractionSource() }

    Box(modifier = Modifier.fillMaxSize()) {
        // 遮罩：必须是一次明确的点击才关，滑动不会经过这里
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.background.copy(alpha = 0.62f))
                .clickable(
                    interactionSource = scrimInteraction,
                    indication = null,
                    onClick = onDismiss,
                ),
        )

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(top = topGap)
                .fillMaxSize()
                .clip(shape),
            shape = shape,
            color = palette.surface,
            contentColor = palette.text,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    // 吃掉落在空白处的点击，避免穿透到下面正文的翻页手势；滚动仍归列表自己
                    .clickable(interactionSource = panelInteraction, indication = null) {},
            ) {
                SheetHeader(
                    title = "目录",
                    subtitle = "共 ${state.chapters.size} 章 · 在读第 ${state.chapterIndex + 1} 章 · 已读 " +
                        "${(state.progressPercent * 100).toInt()}%",
                    onClose = onDismiss,
                    titleColor = palette.text,
                    subtitleColor = palette.secondary,
                    closeContainer = palette.background,
                    closeTint = palette.text,
                    modifier = Modifier.padding(horizontal = Spacing.xl),
                )
                Spacer(Modifier.height(Spacing.md))
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索章节名") },
                    singleLine = true,
                    shape = RoundedCornerShape(50),
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "清空",
                                modifier = Modifier.clickable { query = "" },
                            )
                        }
                    },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = palette.background,
                        unfocusedContainerColor = palette.background,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = palette.accent,
                        focusedTextColor = palette.text,
                        unfocusedTextColor = palette.text,
                        focusedPlaceholderColor = palette.secondary,
                        unfocusedPlaceholderColor = palette.secondary,
                        focusedLeadingIconColor = palette.secondary,
                        unfocusedLeadingIconColor = palette.secondary,
                        focusedTrailingIconColor = palette.secondary,
                        unfocusedTrailingIconColor = palette.secondary,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.xl),
                )
                Spacer(Modifier.height(Spacing.sm))

                if (entries.isEmpty()) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text("没有匹配的章节", color = palette.secondary)
                    }
                } else {
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                            itemsIndexed(entries) { _, (index, chapter) ->
                                val current = index == state.chapterIndex
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        // 行高加大到 48dp 以上，减少误触相邻章节
                                        .clickable { onPick(index) }
                                        .padding(horizontal = Spacing.xl, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${index + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (current) palette.accent else palette.secondary,
                                        modifier = Modifier.width(36.dp),
                                    )
                                    Text(
                                        text = chapter.title,
                                        color = when {
                                            current -> palette.accent
                                            index < state.chapterIndex -> palette.text.copy(alpha = 0.45f)
                                            else -> palette.text
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (current) {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = palette.accent.copy(alpha = 0.16f),
                                        ) {
                                            Text(
                                                "在读",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.accent,
                                                modifier = Modifier.padding(horizontal = Spacing.md, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            item { Spacer(Modifier.navigationBarsPadding().height(80.dp)) }
                        }

                        // 长目录翻远了以后，一键回到正在读的位置
                        Surface(
                            onClick = {
                                val target = entries.indexOfFirst { it.first == state.chapterIndex }
                                if (target >= 0) scope.launch { listState.animateScrollToItem(target) }
                            },
                            shape = RoundedCornerShape(50),
                            color = palette.accent,
                            contentColor = palette.onAccent,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .navigationBarsPadding()
                                .padding(end = Spacing.xl, bottom = Spacing.md),
                        ) {
                            Text(
                                "回到在读",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 设置面板

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSettingsSheet(
    state: ReaderUiState,
    palette: ReaderPalette,
    tab: Int,
    onTabChange: (Int) -> Unit,
    onDetails: (() -> Unit)?,
    onRecap: (() -> Unit)?,
    onMemory: (() -> Unit)?,
    viewModel: ReaderViewModel,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showNurture by remember { mutableStateOf(false) }
    if (showNurture) {
        state.book?.takeIf { it.isRemote }?.let { remoteBook ->
            com.lektvo.reader.ui.common.NurturePlanSheet(
                bookId = remoteBook.id,
                bookTitle = remoteBook.title,
                onDismiss = { showNurture = false },
            )
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface,
        contentColor = palette.text,
        // 不压暗正文：上半屏保持可读，调参数时能直接看到效果
        scrimColor = Color.Transparent,
        dragHandle = { BottomSheetDefaults.DragHandle(color = palette.secondary.copy(alpha = 0.4f)) },
    ) {
        val sheetView = LocalView.current
        androidx.compose.runtime.SideEffect {
            val window = (sheetView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            if (window != null) {
                val bars = WindowCompat.getInsetsController(window, sheetView)
                bars.isAppearanceLightStatusBars = !palette.isDark
                bars.isAppearanceLightNavigationBars = !palette.isDark
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.62f)
                .padding(horizontal = Spacing.xl)
                .padding(bottom = Spacing.lg)
                .navigationBarsPadding(),
        ) {
            SheetHeader(
                title = listOf("排版", "亮度与外观", "更多")[tab],
                onClose = onDismiss,
                titleColor = palette.text,
                closeContainer = palette.background,
                closeTint = palette.text,
            )
            Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                when (tab) {
                    0 -> TypesettingTab(state, palette, viewModel)
                    1 -> AppearanceTab(state, palette, viewModel)
                    else -> Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val quickActions = buildList {
                            if (onDetails != null) add("书籍详情" to onDetails)
                            if (onMemory != null) add("拾遗册" to onMemory)
                            if (onRecap != null && state.previewTitle == null) add("前情回顾" to onRecap)
                            if (state.book?.isRemote == true) add("养书计划" to { showNurture = true })
                        }
                        if (quickActions.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                quickActions.chunked(2).forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        rowItems.forEach { (label, action) ->
                                            Surface(
                                                onClick = action,
                                                shape = MaterialTheme.shapes.small,
                                                color = palette.background,
                                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                                            ) {
                                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                                    Text(label, color = palette.text, style = MaterialTheme.typography.labelLarge)
                                                }
                                            }
                                        }
                                        if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                        FlipTab(state, palette, viewModel)
                    }
                }
            }
            HorizontalDivider(color = palette.divider)
            ReadingActions(palette, { viewModel.closeSettings(); viewModel.openToc() }, onTabChange) {
                viewModel.updateSettings { it.toggleNight() }
            }
        }
    }
}

@Composable
private fun TypesettingTab(state: ReaderUiState, palette: ReaderPalette, viewModel: ReaderViewModel) {
    val settings = state.settings
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        var custom by remember { mutableStateOf(false) }
        SegmentedPills(
            options = listOf(0, 1, 2, 3),
            selected = if (custom) 3 else settings.preset?.ordinal ?: 3,
            onSelect = { index ->
                custom = index == 3
                LayoutPreset.entries.getOrNull(index)?.let { preset -> viewModel.updateSettings(preset::applyTo) }
            },
            label = { LayoutPreset.entries.getOrNull(it)?.label ?: "自定义" },
            fillWidth = true, container = palette.background, selectedContainer = palette.accent,
            contentColor = palette.text, selectedContentColor = palette.onAccent,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("字体", Modifier.weight(1f), color = palette.text)
            ReaderFont.entries.forEach { font ->
                TextButton(onClick = { viewModel.updateSettings { it.copy(font = font) } }) {
                    Text(font.label, color = if (settings.font == font) palette.accent else palette.secondary,
                        fontWeight = if (settings.font == font) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        FontSizeRow(
            value = settings.fontSizeSp,
            onChange = viewModel::setFontSize,
            palette = palette,
        )
        CompactSlider(
            label = "行距",
            valueText = "%.2f".format(settings.lineSpacingMultiplier),
            value = settings.lineSpacingMultiplier,
            range = 1.0f..2.4f,
            palette = palette,
            onChange = viewModel::setLineSpacing,
        )
        CompactSlider(
            label = "段距",
            valueText = "${settings.paragraphSpacingDp.toInt()}",
            value = settings.paragraphSpacingDp,
            range = 0f..24f,
            palette = palette,
            onChange = viewModel::setParagraphSpacing,
        )
        CompactSlider(
            label = "页边距",
            valueText = "${settings.horizontalPaddingDp.toInt()}",
            value = settings.horizontalPaddingDp,
            range = 8f..48f,
            palette = palette,
            onChange = viewModel::setHorizontalPadding,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "首行缩进",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.text,
                modifier = Modifier.width(72.dp),
            )
            Spacer(Modifier.weight(1f))
            SegmentedPills(
                options = listOf(0, 1, 2),
                selected = settings.indentChars,
                onSelect = viewModel::setIndent,
                label = { "$it 字" },
                container = palette.background,
                selectedContainer = palette.accent,
                contentColor = palette.secondary,
                selectedContentColor = palette.onAccent,
            )
        }
    }
}

@Composable
private fun AppearanceTab(state: ReaderUiState, palette: ReaderPalette, viewModel: ReaderViewModel) {
    val settings = state.settings
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            ReaderTheme.entries.forEach { theme ->
                ThemeSwatch(
                    theme = theme,
                    selected = settings.theme == theme,
                    palette = palette,
                    onClick = { viewModel.setTheme(theme) },
                )
            }
        }
        CompactSlider(
            label = "亮度",
            valueText = if (settings.brightness < 0f) "自动" else "${(settings.brightness * 100).toInt()}%",
            value = settings.brightness.coerceAtLeast(0.05f),
            range = 0.05f..1f,
            palette = palette,
            onChange = viewModel::setBrightness,
        )
        if (settings.brightness >= 0f) {
            Text(
                text = "恢复跟随系统亮度",
                style = MaterialTheme.typography.labelMedium,
                color = palette.accent,
                modifier = Modifier
                    .align(Alignment.End)
                    .clip(RoundedCornerShape(50))
                    .clickable { viewModel.setBrightness(-1f) }
                    .padding(horizontal = Spacing.md, vertical = Spacing.xs),
            )
        }
        SettingRow(
            title = "页眉页脚",
            description = "显示章节名、时间、电量与页码",
            titleColor = palette.text,
            descriptionColor = palette.secondary,
            trailing = {
                Switch(
                    checked = settings.pageInfo,
                    onCheckedChange = { viewModel.togglePageInfo() },
                    colors = readerSwitchColors(palette),
                )
            },
        )
        SettingRow(
            title = "屏幕常亮",
            description = "阅读时不自动熄屏",
            titleColor = palette.text,
            descriptionColor = palette.secondary,
            trailing = {
                Switch(
                    checked = settings.keepScreenOn,
                    onCheckedChange = { viewModel.toggleKeepScreenOn() },
                    colors = readerSwitchColors(palette),
                )
            },
        )
    }
}

@Composable
private fun FlipTab(state: ReaderUiState, palette: ReaderPalette, viewModel: ReaderViewModel) {
    val settings = state.settings
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            text = "翻页方式",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.text,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            FlipMode.entries.forEach { mode ->
                val selected = settings.flipMode == mode
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) palette.accent else palette.background,
                    contentColor = if (selected) palette.onAccent else palette.text,
                    modifier = Modifier
                        .weight(1f)
                        .selectable(selected = selected, onClick = { viewModel.setFlipMode(mode) }),
                ) {
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.padding(vertical = Spacing.md, horizontal = Spacing.xs),
                    )
                }
            }
        }
        SettingRow(
            title = "音量键翻页",
            description = "用音量键上下翻页，不改变系统音量",
            titleColor = palette.text,
            descriptionColor = palette.secondary,
            trailing = {
                Switch(
                    checked = settings.volumeKeyFlip,
                    onCheckedChange = { viewModel.toggleVolumeKeyFlip() },
                    colors = readerSwitchColors(palette),
                )
            },
        )
        Text(
            text = "点屏幕两侧翻页，点中间呼出菜单；也可以左右拖动翻页。",
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondary,
        )
    }
}

@Composable
private fun FontSizeRow(value: Float, onChange: (Float) -> Unit, palette: ReaderPalette) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "字号",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.text,
            modifier = Modifier.width(72.dp),
        )
        Spacer(Modifier.weight(1f))
        StepButton(
            text = "A-",
            enabled = value > ReaderSettings.MIN_FONT_SIZE,
            palette = palette,
            onClick = { onChange(value - 1f) },
        )
        Text(
            text = "${value.toInt()}",
            style = MaterialTheme.typography.titleMedium,
            color = palette.text,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(56.dp),
        )
        StepButton(
            text = "A+",
            enabled = value < ReaderSettings.MAX_FONT_SIZE,
            palette = palette,
            onClick = { onChange(value + 1f) },
        )
    }
}

@Composable
private fun StepButton(text: String, enabled: Boolean, palette: ReaderPalette, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        color = palette.background,
        contentColor = if (enabled) palette.text else palette.secondary.copy(alpha = 0.4f),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun CompactSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    palette: ReaderPalette,
    onChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.text,
            modifier = Modifier.width(72.dp),
        )
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            thumb = {
                Box(Modifier.size(16.dp).background(palette.accent, CircleShape).padding(5.dp)
                    .background(palette.surface, CircleShape))
            },
            track = {
                val fraction = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
                Box(Modifier.fillMaxWidth().height(4.dp).background(palette.divider, CircleShape)) {
                    Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(palette.accent, CircleShape))
                }
            },
            colors = sliderColors(palette),
            modifier = Modifier.weight(1f),
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelMedium,
            color = palette.secondary,
            textAlign = TextAlign.End,
            modifier = Modifier.width(48.dp),
        )
    }
}

@Composable
private fun ThemeSwatch(theme: ReaderTheme, selected: Boolean, palette: ReaderPalette, onClick: () -> Unit) {
    val swatch = theme.palette()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(52.dp)) {
        Box(modifier = Modifier.size(52.dp), contentAlignment = Alignment.Center) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(2.dp, palette.accent, CircleShape),
                )
            }
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(swatch.background)
                    .border(1.dp, palette.text.copy(alpha = 0.18f), CircleShape)
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "文",
                    style = MaterialTheme.typography.labelMedium,
                    color = swatch.text,
                )
            }
        }
        Spacer(Modifier.height(Spacing.xs))
        Text(
            theme.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) palette.accent else palette.secondary,
        )
    }
}

@Composable
private fun sliderColors(palette: ReaderPalette) = SliderDefaults.colors(
    thumbColor = palette.accent,
    activeTrackColor = palette.accent,
    inactiveTrackColor = palette.text.copy(alpha = 0.16f),
)

@Composable
private fun readerSwitchColors(palette: ReaderPalette) = SwitchDefaults.colors(
    checkedThumbColor = palette.onAccent,
    checkedTrackColor = palette.accent,
    uncheckedThumbColor = palette.secondary,
    uncheckedTrackColor = palette.background,
    uncheckedBorderColor = palette.secondary.copy(alpha = 0.5f),
)
