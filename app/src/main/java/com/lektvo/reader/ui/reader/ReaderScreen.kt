package com.lektvo.reader.ui.reader

import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.text.font.FontWeight
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.view.WindowManager
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.outlined.*
import com.lektvo.reader.ui.common.icons.*
import androidx.compose.material3.TextButton
import com.lektvo.reader.domain.reader.LayoutPreset
import com.lektvo.reader.domain.reader.ReaderFont
import com.lektvo.reader.domain.reader.displayRange
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.SnackbarDuration
import androidx.compose.ui.text.font.FontFamily
import com.lektvo.reader.ui.common.theme.PaperSerif
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.ui.platform.LocalLayoutDirection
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import kotlin.math.roundToInt
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.lektvo.reader.domain.memory.memoryKey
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
import androidx.compose.foundation.gestures.animateScrollBy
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
    LaunchedEffect(selection == null) {
        if (selection == null) {
            selectionPage = null
        } else {
            snackbar.currentSnackbarData?.dismiss()
        }
    }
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
    var viewportWidthPx by remember { mutableFloatStateOf(0f) }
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

    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val initialBrightness = window?.attributes?.screenBrightness
        onDispose {
            if (window != null && initialBrightness != null) {
                window.attributes = window.attributes.also { it.screenBrightness = initialBrightness }
            }
        }
    }
    LaunchedEffect(view, state.settings.brightness) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        val target = if (state.settings.brightness >= 0f) {
            state.settings.brightness
        } else {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        if (window.attributes.screenBrightness != target) {
            window.attributes = window.attributes.also { it.screenBrightness = target }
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
    val immersiveFullscreen = state.settings.fullscreen && addPreview == null
    val showSystemBars = !immersiveFullscreen || state.controlsVisible || state.tocOpen || state.settingsOpen || panelOpen

    DisposableEffect(immersiveFullscreen) {
        val window = (view.context as? Activity)?.window
        val previousCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && window != null) {
            window.attributes.layoutInDisplayCutoutMode
        } else null
        if (immersiveFullscreen && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && window != null) {
            window.attributes = window.attributes.also {
                it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        onDispose {
            if (previousCutoutMode != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && window != null) {
                window.attributes = window.attributes.also {
                    it.layoutInDisplayCutoutMode = previousCutoutMode
                }
            }
        }
    }

    DisposableEffect(view) {
        onDispose {
            val window = (view.context as? Activity)?.window
            val controller = window?.let { WindowCompat.getInsetsController(it, view) }
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    LaunchedEffect(immersiveFullscreen, showSystemBars) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (showSystemBars) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
    val flip: (Boolean) -> Unit = flip@{ forward ->
        if (selection != null || panelOpen) return@flip
        if (state.settings.flipMode == FlipMode.SCROLL) {
            scrollFlip.value?.invoke(forward)
            return@flip
        }
        val paginated = state.paginated ?: return@flip
        val canAnimate = state.settings.flipMode != FlipMode.NONE && viewModel.peekAdjacentPage(forward) != null
        turner.flip(
            forward = forward,
            current = PageSnapshot(paginated, state.pageIndex),
            widthPx = viewportWidthPx,
            animated = canAnimate,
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
        !turner.isActive && state.previewTitle == null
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

    val layoutDirection = LocalLayoutDirection.current
    val cutoutPadding = WindowInsets.displayCutout.asPaddingValues()
    // 沉浸全屏时固定按硬件刘海安全区留白，脱离动态 statusBars/navigationBars，避免开关控制栏引起重排或跳行。
    val contentInsetModifier = if (immersiveFullscreen) {
        Modifier.padding(
            start = cutoutPadding.calculateStartPadding(layoutDirection),
            top = maxOf(cutoutPadding.calculateTopPadding(), 6.dp),
            end = cutoutPadding.calculateEndPadding(layoutDirection),
            bottom = maxOf(cutoutPadding.calculateBottomPadding(), 6.dp),
        )
    } else {
        Modifier.safeDrawingPadding()
    }

    Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(contentInsetModifier)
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
                    title = state.chapterTitle.ifBlank { state.book?.title.orEmpty() },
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
                    viewportWidthPx = widthPx.toFloat()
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
                            palette = palette,
                            scrollFlip = scrollFlip,
                            onPastStart = { viewModel.prevPage() },
                            onNearEnd = { viewModel.nextPage() },
                            onScrollPosition = viewModel::onScrollPosition,
                            onRetryChapter = viewModel::retryScrollChapter,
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
                            canDrag = !panelOpen && !state.controlsVisible && selection == null,
                            peekAdjacent = viewModel::peekAdjacentPage,
                            onAdvance = { forward -> if (forward) viewModel.nextPage() else viewModel.prevPage() },
                            selection = selection,
                            canSelect = !panelOpen && !state.controlsVisible,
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
                    val placeAtBottom = remember(selected, layout, state.settings.flipMode, state.paginated, selectionPage, state.pageIndex, scrollSample) {
                        if (state.settings.flipMode == FlipMode.SCROLL) {
                            val vis = scrollSample?.second
                            vis != null && vis.end > vis.start && (selected.start - vis.start) < (vis.end - vis.start) * 0.42f
                        } else {
                            val activePage = state.paginated?.pages?.getOrNull(selectionPage ?: state.pageIndex)
                            val displayStart = layout.displayRange(selected)?.first
                            if (activePage != null && displayStart != null) {
                                val firstLine = layout.layout.getLineForOffset(displayStart)
                                val pageLines = (activePage.endLine - activePage.startLine).coerceAtLeast(1)
                                (firstLine - activePage.startLine) < pageLines * 0.35f
                            } else {
                                false
                            }
                        }
                    }
                    val toolbarModifier = if (placeAtBottom) {
                        Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp, start = 16.dp, end = 16.dp)
                    } else {
                        Modifier.align(Alignment.TopCenter).padding(top = 12.dp, start = 16.dp, end = 16.dp)
                    }
                    androidx.compose.material3.Surface(
                        modifier = toolbarModifier,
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
                                    selection = null
                                    scope.launch {
                                        snackbar.currentSnackbarData?.dismiss()
                                        snackbar.showSnackbar("已复制", duration = SnackbarDuration.Short)
                                    }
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
                                val canBacktrack = state.previewTitle == null
                                TextButton(
                                    onClick = { search = true },
                                    enabled = canBacktrack,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        "回溯",
                                        color = if (canBacktrack) palette.text else palette.secondary.copy(alpha = 0.45f),
                                    )
                                }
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

        ReaderControls(
            visible = state.controlsVisible,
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
            onScrubChapter = { target ->
                viewModel.jumpToChapter(
                    ordinal = target,
                    recordUndo = true,
                    showFloatingUndo = false,
                    preserveOrigin = true,
                )
            },
            onScrubPage = { page ->
                viewModel.jumpToPage(page, recordUndo = true, preserveOrigin = true)
            },
            onPrevChapter = {
                viewModel.jumpToChapter(
                    ordinal = (state.chapterIndex - 1).coerceAtLeast(0),
                    recordUndo = true,
                    showFloatingUndo = false,
                    preserveOrigin = true,
                )
            },
            onNextChapter = {
                viewModel.jumpToChapter(
                    ordinal = (state.chapterIndex + 1).coerceAtMost(state.chapters.lastIndex),
                    recordUndo = true,
                    showFloatingUndo = false,
                    preserveOrigin = true,
                )
            },
            onUndoJump = viewModel::undoJump,
            onHide = viewModel::hideControls,
            onReunion = if (reunion.isNotEmpty() && !stampInMargin) ({ viewModel.hideControls(); reunionOpen = true }) else null,
            onRecap = if (state.previewTitle == null) onRecap?.let { open -> { viewModel.hideControls(); open() } } else null,
            onMemory = if (state.previewTitle == null) ({ viewModel.hideControls(); bookOpen = true }) else null,
        )

        val floatingUndo = state.jumpOrigin?.takeIf {
            it.showFloatingUndo &&
                !state.controlsVisible &&
                !state.tocOpen &&
                !state.settingsOpen &&
                !panelOpen &&
                selection == null &&
                state.boundaryHint == null &&
                !showHint
        }
        if (floatingUndo != null) {
            LaunchedEffect(floatingUndo) {
                delay(6_000)
                viewModel.clearFloatingUndo()
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .padding(bottom = 84.dp, start = Spacing.lg, end = Spacing.lg),
                contentAlignment = Alignment.BottomCenter,
            ) {
                JumpUndoPill(
                    origin = floatingUndo,
                    palette = palette,
                    onUndo = viewModel::undoJump,
                    onDismiss = viewModel::clearFloatingUndo,
                )
            }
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
                memory = memory,
                onPick = { ordinal ->
                    viewModel.jumpToChapter(
                        ordinal = ordinal,
                        recordUndo = true,
                        showFloatingUndo = true,
                        preserveOrigin = false,
                    )
                },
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
            val returnText = "回到第 ${state.chapterIndex + 1} 章"
            MemoryPassage(
                initial = opened,
                memory = memory,
                returnLabel = returnText,
                close = {
                    passage = null
                    search = false
                    selection = null
                },
                bookTitle = state.book?.title ?: state.previewTitle,
                allowCommit = opened.round == (state.book?.currentRound ?: 1),
            ) { target, offset ->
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
    var battery by remember(context) { mutableIntStateOf(batteryPercent(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
            battery = batteryPercent(context)
        }
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                battery = if (level >= 0 && scale > 0) {
                    ((level * 100f) / scale).toInt().coerceIn(0, 100)
                } else {
                    batteryPercent(ctx)
                }
            }
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }.getOrNull()
        if (sticky != null) {
            receiver.onReceive(context, sticky)
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    val timeText = remember(now) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now)) }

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

private data class ScrollSample(val chapterIndex: Int, val sourceOffset: Int, val matchesRestored: Boolean)

@Composable
private fun PagedReader(
    state: ReaderUiState,
    paginated: Paginated,
    palette: ReaderPalette,
    turner: PageTurnerState,
    canDrag: Boolean,
    peekAdjacent: (Boolean) -> PageSnapshot?,
    onAdvance: (Boolean) -> Boolean,
    selection: TextRange?,
    canSelect: Boolean,
    onSelect: (TextRange) -> Unit,
    onTap: (Offset, Int) -> Unit,
    onSelectionPage: (Int) -> Unit,
    onPageDragging: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val mode = state.settings.flipMode
    val animated = mode != FlipMode.NONE
    val page = paginated.pages.getOrNull(state.pageIndex)

    val currentPaginated by rememberUpdatedState(paginated)
    val currentPageIndex by rememberUpdatedState(state.pageIndex)
    val currentCanFlip by rememberUpdatedState<(Boolean) -> Boolean>({ forward ->
        if (forward) state.canGoNext else state.canGoPrev
    })
    val currentPeekAdjacent by rememberUpdatedState(peekAdjacent)
    val currentOnAdvance by rememberUpdatedState(onAdvance)
    val currentAnimated by rememberUpdatedState(animated)
    val currentSelection by rememberUpdatedState(selection)
    val currentCanDrag by rememberUpdatedState(canDrag)

    val maxBoundaryPx = with(density) { 48.dp.toPx() }
    val minVelocityPxPerSec = with(density) { 600.dp.toPx() }
    val minFlingDistancePx = with(density) { 12.dp.toPx() }
    val coverShadowWidthPx = with(density) { 16.dp.toPx() }

    DisposableEffect(Unit) {
        onDispose {
            turner.interruptAndReset()
            onPageDragging(false)
        }
    }
    LaunchedEffect(mode) {
        turner.interruptAndReset()
        onPageDragging(false)
    }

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
            .pointerInput(mode, canDrag) {
                if (!canDrag) return@pointerInput
                val velocityTracker = VelocityTracker()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    velocityTracker.resetTracking()
                    velocityTracker.addPosition(down.uptimeMillis, down.position)
                    var dragStarted = false
                    val change = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                        if (!currentCanDrag || currentSelection != null) return@awaitHorizontalTouchSlopOrCancellation
                        change.consume()
                        dragStarted = true
                        onPageDragging(true)
                        turner.beginDrag(size.width.toFloat())
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        turner.updateDrag(
                            deltaPx = over,
                            maxBoundaryPx = maxBoundaryPx,
                            animated = currentAnimated,
                            canFlip = currentCanFlip,
                            peekAdjacent = currentPeekAdjacent,
                        )
                    }
                    if (change != null && dragStarted) {
                        val completed = horizontalDrag(change.id) { dragChange ->
                            val delta = dragChange.positionChange().x
                            dragChange.consume()
                            velocityTracker.addPosition(dragChange.uptimeMillis, dragChange.position)
                            turner.updateDrag(
                                deltaPx = delta,
                                maxBoundaryPx = maxBoundaryPx,
                                animated = currentAnimated,
                                canFlip = currentCanFlip,
                                peekAdjacent = currentPeekAdjacent,
                            )
                        }
                        onPageDragging(false)
                        if (!completed) {
                            turner.cancelDrag(animated = currentAnimated, scope = scope)
                        } else {
                            val vx = velocityTracker.calculateVelocity().x
                            turner.finishDrag(
                                current = PageSnapshot(currentPaginated, currentPageIndex),
                                velocityPxPerSec = vx,
                                minVelocityPxPerSec = minVelocityPxPerSec,
                                minFlingDistancePx = minFlingDistancePx,
                                animated = currentAnimated,
                                scope = scope,
                                onAdvance = currentOnAdvance,
                            )
                        }
                    }
                }
            },
    ) {
        val width = size.width
        val height = size.height
        val dx = turner.currentOffsetPx
        val dir = turner.direction
        val out = turner.outgoing
        val preview = turner.dragPreview

        if (!turner.isActive || dir == 0 || mode == FlipMode.NONE) {
            drawPage(paginated, state.pageIndex, 0f, palette, width, height, selection)
            return@Canvas
        }

        when (mode) {
            FlipMode.SLIDE -> {
                if (out != null) {
                    drawPage(out.paginated, out.pageIndex, dx, palette, width, height)
                    val incomingX = if (dir > 0) width + dx else -width + dx
                    drawPage(paginated, state.pageIndex, incomingX, palette, width, height)
                } else {
                    drawPage(paginated, state.pageIndex, dx, palette, width, height)
                    if (preview != null) {
                        val previewX = if (dir > 0) width + dx else -width + dx
                        drawPage(preview.paginated, preview.pageIndex, previewX, palette, width, height)
                    }
                }
            }

            FlipMode.COVER -> {
                if (out != null) {
                    if (dir > 0) {
                        // 经典抽页向后翻：底层静止露出下一页，顶层当前页带不透明底色向左滑出
                        drawPage(paginated, state.pageIndex, 0f, palette, width, height)
                        drawPage(out.paginated, out.pageIndex, dx, palette, width, height, fillBackground = true)
                        drawCoverEdgeShadow(edgeX = dx + width, height = height, palette = palette, shadowWidthPx = coverShadowWidthPx)
                    } else {
                        // 经典抽页向前翻：底层静止保留旧页，顶层上一页带不透明底色从左侧滑入覆盖
                        drawPage(out.paginated, out.pageIndex, 0f, palette, width, height)
                        drawPage(paginated, state.pageIndex, -width + dx, palette, width, height, fillBackground = true)
                        drawCoverEdgeShadow(edgeX = dx, height = height, palette = palette, shadowWidthPx = coverShadowWidthPx)
                    }
                } else {
                    if (dir > 0) {
                        if (preview != null) {
                            drawPage(preview.paginated, preview.pageIndex, 0f, palette, width, height)
                        }
                        drawPage(paginated, state.pageIndex, dx, palette, width, height, fillBackground = true)
                        drawCoverEdgeShadow(edgeX = dx + width, height = height, palette = palette, shadowWidthPx = coverShadowWidthPx)
                    } else {
                        if (preview != null) {
                            drawPage(paginated, state.pageIndex, 0f, palette, width, height)
                            drawPage(preview.paginated, preview.pageIndex, -width + dx, palette, width, height, fillBackground = true)
                            drawCoverEdgeShadow(edgeX = dx, height = height, palette = palette, shadowWidthPx = coverShadowWidthPx)
                        } else {
                            // 边界/未缓存阻尼拖拽时轻推当前页提供回弹手感
                            drawPage(paginated, state.pageIndex, dx, palette, width, height, fillBackground = true)
                        }
                    }
                }
            }

            else -> drawPage(paginated, state.pageIndex, 0f, palette, width, height, selection)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCoverEdgeShadow(
    edgeX: Float,
    height: Float,
    palette: ReaderPalette,
    shadowWidthPx: Float,
) {
    if (edgeX <= 0f || edgeX >= size.width) return
    val startAlpha = if (palette.isDark) 0.30f else 0.14f
    drawRect(
        brush = Brush.horizontalGradient(
            colors = listOf(Color.Black.copy(alpha = startAlpha), Color.Transparent),
            startX = edgeX,
            endX = edgeX + shadowWidthPx,
        ),
        topLeft = Offset(edgeX, 0f),
        size = Size(shadowWidthPx, height),
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPage(
    paginated: Paginated,
    pageIndex: Int,
    translateX: Float,
    palette: ReaderPalette,
    width: Float,
    height: Float,
    selection: TextRange? = null,
    fillBackground: Boolean = false,
) {
    if (fillBackground) {
        drawRect(
            color = palette.background,
            topLeft = Offset(translateX, 0f),
            size = Size(width, height),
        )
    }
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
                paginated.chapter.drawSelection(canvas.nativeCanvas, selection, isDark = palette.isDark)
                paginated.drawChapter(canvas.nativeCanvas)
            }
        }
    }
}

private fun Paginated.drawChapter(canvas: android.graphics.Canvas) {
    layout.draw(canvas)
}

@Composable
private fun ScrollReader(
    state: ReaderUiState,
    paginated: Paginated,
    palette: ReaderPalette,
    scrollFlip: MutableState<((Boolean) -> Unit)?>,
    onPastStart: () -> Unit,
    onNearEnd: () -> Unit,
    onScrollPosition: (Int, Int) -> Unit,
    onRetryChapter: (Int) -> Unit,
    selection: TextRange?,
    canSelect: Boolean,
    onSelect: (TextRange) -> Unit,
    onTap: (Offset, Int) -> Unit,
    onVisible: (Paginated, TextRange?) -> Unit,
) {
    val windowStart = (state.chapterIndex - 1).coerceAtLeast(0)
    val windowEnd = (state.chapterIndex + 1).coerceAtMost(state.chapters.lastIndex)
    val windowIndices = remember(windowStart, windowEnd, state.chapters.size) {
        if (state.chapters.isEmpty()) emptyList() else (windowStart..windowEnd).toList()
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (state.chapterIndex - windowStart).coerceAtLeast(0),
    )
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val topPaddingPx = with(density) { state.settings.verticalPaddingDp.dp.toPx() }
    val chapterGapDp = maxOf(state.settings.verticalPaddingDp, 32f).dp
    val chapterGapPx = with(density) { chapterGapDp.toPx() }
    val boundaryThresholdPx = with(density) { 24.dp.toPx() }

    var restoredVersion by remember { mutableIntStateOf(-1) }
    var restoredPosition by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    val currentState by rememberUpdatedState(state)
    val currentWindowIndices by rememberUpdatedState(windowIndices)
    val currentOnPastStart by rememberUpdatedState(onPastStart)
    val currentOnNearEnd by rememberUpdatedState(onNearEnd)
    val currentOnScrollPosition by rememberUpdatedState(onScrollPosition)

    // 仅在真正到达全书边界（或相邻章尚未加载时无法继续滚动）才触发轻量拉动切章/边界提示；
    // 正常跨章时相邻章节已连续排入 LazyColumn，手指顺着惯性直接滑过，零阻尼无停顿。
    val boundaryScroll = remember(listState, boundaryThresholdPx) {
        object : NestedScrollConnection {
            private var overscrollY = 0f

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || restoredVersion != currentState.scrollJumpVersion) {
                    return Offset.Zero
                }
                if (consumed.y != 0f) {
                    overscrollY = 0f
                }
                if (available.y > 0f && !listState.canScrollBackward) {
                    overscrollY = (overscrollY.coerceAtLeast(0f)) + available.y
                } else if (available.y < 0f && !listState.canScrollForward) {
                    overscrollY = (overscrollY.coerceAtMost(0f)) + available.y
                } else if (available.y != 0f) {
                    overscrollY = 0f
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val dragged = overscrollY
                overscrollY = 0f
                if (dragged >= boundaryThresholdPx) {
                    currentOnPastStart()
                    return Velocity(0f, available.y)
                }
                if (dragged <= -boundaryThresholdPx) {
                    currentOnNearEnd()
                    return Velocity(0f, available.y)
                }
                return Velocity.Zero
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewportPx = if (constraints.hasBoundedHeight) constraints.maxHeight.toFloat() else 0f
        val currentViewportPx by rememberUpdatedState(viewportPx)

        // 显式跳转（打开书、目录跳章、修改排版/旋转、恢复进度）时精确定位；
        // 用户自然滚过章界时不递增 scrollJumpVersion，绝不打断滚动惯性。
        LaunchedEffect(state.scrollJumpVersion, state.chapters.size, viewportPx) {
            if (viewportPx <= 0f || state.chapters.isEmpty()) return@LaunchedEffect
            if (restoredVersion == state.scrollJumpVersion) return@LaunchedEffect
            val targetIndex = state.chapterIndex.coerceIn(0, state.chapters.lastIndex)
            val targetListIndex = currentWindowIndices.indexOf(targetIndex).coerceAtLeast(0)
            val targetPaginated = state.scrollChapters[targetIndex] ?: paginated
            val chapterEnd = targetPaginated.displayText.sourceOf(targetPaginated.displayText.text.length)
            val goToBottom = state.scrollSourceOffset > chapterEnd
            val offsetPx = when {
                state.scrollSourceOffset <= 0 -> 0
                goToBottom -> {
                    val itemHeight = topPaddingPx + targetPaginated.layoutHeight + chapterGapPx
                    (itemHeight - viewportPx).toInt().coerceAtLeast(0)
                }
                else -> {
                    val displayIndex = targetPaginated.displayText.displayOf(state.scrollSourceOffset)
                    val line = targetPaginated.layout.getLineForOffset(displayIndex)
                    (targetPaginated.layout.getLineTop(line).toFloat() + topPaddingPx).toInt().coerceAtLeast(0)
                }
            }
            androidx.compose.runtime.withFrameNanos {}
            listState.scrollToItem(targetListIndex, offsetPx)
            restoredPosition = if (goToBottom) {
                null
            } else {
                targetIndex to listState.firstVisibleItemScrollOffset
            }
            restoredVersion = state.scrollJumpVersion
        }

        // 如果用户正停在上一章的加载占位处等待网络加载，加载完成后自动贴到上一章末尾而非跳回章首。
        var prevWasLoaded by remember(state.chapterIndex) {
            mutableStateOf((state.chapterIndex - 1) in state.scrollChapters)
        }
        LaunchedEffect(state.chapterIndex, state.scrollChapters, viewportPx) {
            val prevIndex = state.chapterIndex - 1
            val prevPaginated = state.scrollChapters[prevIndex]
            val nowLoaded = prevPaginated != null
            if (!prevWasLoaded && nowLoaded && viewportPx > 0f) {
                val firstChapterKey = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? Int
                val prevListIndex = currentWindowIndices.indexOf(prevIndex)
                if (firstChapterKey == prevIndex && prevListIndex >= 0 && listState.firstVisibleItemScrollOffset < 100) {
                    val itemHeight = topPaddingPx + prevPaginated!!.layoutHeight + chapterGapPx
                    androidx.compose.runtime.withFrameNanos {}
                    listState.scrollToItem(prevListIndex, (itemHeight - viewportPx).toInt().coerceAtLeast(0))
                }
            }
            prevWasLoaded = nowLoaded
        }

        // 监听连续滚动：直接在 snapshotFlow 内按行聚合并判重，不在逐像素滚动帧中分配 List<Triple>，
        // 同行滚动期间 snapshotFlow 自动抑制重复发射。
        LaunchedEffect(listState, selection == null) {
            if (selection != null) return@LaunchedEffect
            snapshotFlow {
                val latest = currentState
                if (restoredVersion != latest.scrollJumpVersion) return@snapshotFlow null
                val visibleItems = listState.layoutInfo.visibleItemsInfo
                if (visibleItems.isEmpty()) return@snapshotFlow null
                val firstOff = listState.firstVisibleItemScrollOffset
                val firstChapterKey = visibleItems[0].key as? Int ?: -1
                val matchesRestored = restoredPosition != null && restoredPosition == (firstChapterKey to firstOff)

                // 视口上 35% 作为主阅读参考线：下一章占据超过 65% 视口时立即切换页脚章号，消除滞后感
                val switchThreshold = (currentViewportPx * 0.35f).toInt().coerceAtLeast((chapterGapPx / 2f).toInt())
                var topItem = visibleItems.firstOrNull { info ->
                    val chIdx = info.key as? Int ?: -1
                    chIdx in latest.scrollChapters && info.offset + info.size > switchThreshold
                } ?: visibleItems.firstOrNull { info ->
                    val chIdx = info.key as? Int ?: -1
                    chIdx in latest.scrollChapters
                } ?: return@snapshotFlow null

                var topChapter = topItem.key as? Int ?: return@snapshotFlow null
                // 保证切换后的窗口 [chapterIndex-1..chapterIndex+1] 仍包含当前首可见章，防止首项被移除引起跳动
                if (firstChapterKey >= 0 && topChapter > firstChapterKey + 1) {
                    val safeItem = visibleItems.firstOrNull { info ->
                        val chIdx = info.key as? Int ?: -1
                        chIdx == firstChapterKey + 1 && chIdx in latest.scrollChapters
                    } ?: visibleItems.firstOrNull { info ->
                        val chIdx = info.key as? Int ?: -1
                        chIdx == firstChapterKey && chIdx in latest.scrollChapters
                    }
                    if (safeItem != null) {
                        topItem = safeItem
                        topChapter = safeItem.key as? Int ?: topChapter
                    }
                }
                val itemPaginated = latest.scrollChapters[topChapter] ?: return@snapshotFlow null
                val offsetPx = (-topItem.offset - topPaddingPx).coerceAtLeast(0f)
                val line = itemPaginated.layout.getLineForVertical(offsetPx.toInt())
                val charIndex = itemPaginated.layout.getLineStart(line)
                ScrollSample(topChapter, itemPaginated.displayText.sourceOf(charIndex), matchesRestored)
            }.collect { sample ->
                if (sample == null || sample.matchesRestored) return@collect
                restoredPosition = null
                currentOnScrollPosition(sample.chapterIndex, sample.sourceOffset)
            }
        }

        // 阅读记忆可见范围采样
        LaunchedEffect(
            paginated,
            viewportPx,
            restoredVersion,
            state.scrollJumpVersion,
            listState.isScrollInProgress,
            listState.firstVisibleItemIndex,
            listState.firstVisibleItemScrollOffset,
        ) {
            if (restoredVersion != state.scrollJumpVersion || listState.isScrollInProgress || viewportPx <= 0f) {
                onVisible(paginated, null)
                return@LaunchedEffect
            }
            val itemInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == state.chapterIndex }
            if (itemInfo == null) {
                onVisible(paginated, null)
                return@LaunchedEffect
            }
            val top = (-itemInfo.offset - topPaddingPx).coerceAtLeast(0f)
            val bottom = (viewportPx - itemInfo.offset - topPaddingPx).coerceAtMost(paginated.layoutHeight.toFloat())
            onVisible(paginated, if (bottom > top) paginated.chapter.visibleText(top, bottom) else null)
        }

        // 左右点击 / 音量键按屏滚动，平滑跨章；遇到未加载/边界时交给 ViewModel。
        DisposableEffect(paginated, listState) {
            scrollFlip.value = { forward ->
                scope.launch {
                    val latest = currentState
                    if (restoredVersion != latest.scrollJumpVersion) return@launch
                    val step = (paginated.pageHeight * 0.92f).coerceAtLeast(1f)
                    if (!forward) {
                        val firstKey = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? Int
                        val atChapterTop = firstKey == latest.chapterIndex &&
                            listState.firstVisibleItemScrollOffset <= 2
                        val prevReady = (latest.chapterIndex - 1) in latest.scrollChapters
                        if (atChapterTop && !prevReady) {
                            currentOnPastStart()
                            return@launch
                        }
                    }
                    val canScroll = if (forward) listState.canScrollForward else listState.canScrollBackward
                    if (!canScroll) {
                        if (forward) currentOnNearEnd() else currentOnPastStart()
                    } else {
                        val consumed = listState.animateScrollBy(if (forward) step else -step)
                        if (kotlin.math.abs(consumed) < 1f) {
                            if (forward) currentOnNearEnd() else currentOnPastStart()
                        }
                    }
                }
            }
            onDispose { scrollFlip.value = null }
        }

        LazyColumn(
            state = listState,
            userScrollEnabled = selection == null,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(boundaryScroll),
        ) {
            items(
                items = windowIndices,
                key = { it },
            ) { index ->
                val itemPaginated = state.scrollChapters[index]
                when {
                    itemPaginated != null -> {
                        val isCurrent = index == state.chapterIndex
                        val isLast = index == state.chapters.lastIndex
                        val itemSelection = if (isCurrent) selection else null
                        val contentHeightPx = topPaddingPx + itemPaginated.layoutHeight + chapterGapPx
                        val trailingTailDp = if (isLast && viewportPx > contentHeightPx) {
                            with(density) { (viewportPx - contentHeightPx).toDp() }
                        } else {
                            0.dp
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = state.settings.horizontalPaddingDp.dp),
                        ) {
                            Spacer(Modifier.height(state.settings.verticalPaddingDp.dp))
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (isCurrent) Modifier.testTag("Reader body") else Modifier)
                                    .height(with(density) { itemPaginated.layoutHeight.toDp() })
                                    .selectBodyText(
                                        layout = itemPaginated.chapter,
                                        top = 0f,
                                        selection = itemSelection,
                                        enabled = canSelect,
                                        onSelect = { range ->
                                            if (index != currentState.chapterIndex) {
                                                currentOnScrollPosition(index, range.start)
                                            }
                                            onSelect(range)
                                        },
                                        onTap = onTap,
                                        left = 0f,
                                        onEdge = { point, _ ->
                                            val itemOffset = listState.layoutInfo.visibleItemsInfo
                                                .firstOrNull { it.key == index }?.offset ?: 0
                                            val relativeY = point.y + topPaddingPx + itemOffset
                                            val edge = 20.dp.value * itemPaginated.chapter.density
                                            val delta = when {
                                                relativeY >= viewportPx - edge -> edge * .35f
                                                relativeY <= edge -> -edge * .35f
                                                else -> 0f
                                            }
                                            if (delta != 0f) scope.launch { listState.scrollBy(delta) }
                                        },
                                    ),
                            ) {
                                // 整章高度的 Canvas 若不裁剪，StaticLayout 会把全章每一行都录进 RenderNode
                                // （长章节可达数 MB）。在绘制阶段读 listState.layoutInfo，滚动时只触发重绘、不触发重组。
                                val viewport = if (viewportPx > 0f) viewportPx else size.height
                                val margin = viewport / 4f
                                val itemOffset = listState.layoutInfo.visibleItemsInfo
                                    .firstOrNull { it.key == index }?.offset?.toFloat() ?: 0f
                                val canvasTopInViewport = itemOffset + topPaddingPx
                                val visibleTop = (-canvasTopInViewport - margin).coerceAtLeast(0f)
                                val visibleBottom = (viewport - canvasTopInViewport + margin).coerceAtMost(size.height)
                                if (visibleBottom > visibleTop) {
                                    clipRect(top = visibleTop, bottom = visibleBottom) {
                                        drawIntoCanvas { canvas ->
                                            itemPaginated.chapter.drawSelection(canvas.nativeCanvas, itemSelection, isDark = palette.isDark)
                                            itemPaginated.drawChapter(canvas.nativeCanvas)
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(chapterGapDp + trailingTailDp))
                        }
                    }

                    index in state.scrollChapterErrors -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Spacing.lg),
                            contentAlignment = Alignment.Center,
                        ) {
                            ChapterErrorCard(
                                message = state.scrollChapterErrors[index].orEmpty(),
                                palette = palette,
                                onRetry = { onRetryChapter(index) },
                            )
                        }
                    }

                    else -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(72.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (index > state.chapterIndex) "正在加载下一章…" else "正在加载上一章…",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.secondary,
                            )
                        }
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
    visible: Boolean,
    state: ReaderUiState,
    palette: ReaderPalette,
    onBack: () -> Unit,
    onAddPreview: (() -> Unit)?,
    onToc: () -> Unit,
    onSettings: (Int) -> Unit,
    onNight: () -> Unit,
    onScrubChapter: (Int) -> Unit,
    onScrubPage: (Int) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onUndoJump: () -> Unit,
    onHide: () -> Unit,
    onReunion: (() -> Unit)?,
    onRecap: (() -> Unit)? = null,
    onMemory: (() -> Unit)? = null,
) {
    val scrim = Color.Black.copy(alpha = if (palette.isDark) 0.5f else 0.3f)
    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(Motion.FAST)),
            exit = fadeOut(tween(Motion.FAST)),
            modifier = Modifier.fillMaxSize(),
        ) {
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
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(tween(Motion.FAST)) { -it / 2 } + fadeIn(tween(Motion.FAST)),
            exit = slideOutVertically(tween(Motion.FAST)) { -it / 2 } + fadeOut(tween(Motion.FAST)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            ReaderTopBar(
                state = state,
                palette = palette,
                onBack = onBack,
                modifier = Modifier.statusBarsPadding(),
                onAddPreview = onAddPreview,
                onRecap = onRecap,
                onMemory = onMemory,
            )
        }

        AnimatedVisibility(
            visible = visible && onReunion != null,
            enter = fadeIn(tween(Motion.FAST)),
            exit = fadeOut(tween(Motion.FAST)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            onReunion?.let { openReunion ->
                TextButton(onClick = openReunion) {
                    Text(
                        "本页留意",
                        color = palette.text,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(palette.surface)
                            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(tween(Motion.FAST)) { it / 2 } + fadeIn(tween(Motion.FAST)),
            exit = slideOutVertically(tween(Motion.FAST)) { it / 2 } + fadeOut(tween(Motion.FAST)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ReaderBottomBar(
                state = state,
                palette = palette,
                onToc = onToc,
                onSettings = onSettings,
                onNight = onNight,
                onScrubChapter = onScrubChapter,
                onScrubPage = onScrubPage,
                onPrevChapter = onPrevChapter,
                onNextChapter = onNextChapter,
                onUndoJump = onUndoJump,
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
    onRecap: (() -> Unit)? = null,
    onMemory: (() -> Unit)? = null,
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
            if (onRecap != null) {
                IconButton(onClick = onRecap) {
                    Icon(Icons.Outlined.History, contentDescription = "前情回顾", tint = palette.text)
                }
            }
            if (onMemory != null) {
                IconButton(onClick = onMemory) {
                    Icon(Icons.Outlined.BookmarkBorder, contentDescription = "本书拾遗", tint = palette.text)
                }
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
    onScrubChapter: (Int) -> Unit,
    onScrubPage: (Int) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onUndoJump: () -> Unit,
) {
    val chapterCount = state.chapters.size.coerceAtLeast(1)
    val singleChapterPaged = state.chapters.size <= 1 &&
        state.settings.flipMode != FlipMode.SCROLL &&
        state.pageCount > 1
    val pageCount = state.pageCount.coerceAtLeast(1)

    var scrubbing by remember(state.chapterIndex, chapterCount, state.pageIndex, pageCount, singleChapterPaged) {
        val initial = if (singleChapterPaged) {
            state.pageIndex.toFloat() / (pageCount - 1).coerceAtLeast(1)
        } else if (chapterCount > 1) {
            state.chapterIndex.toFloat() / (chapterCount - 1)
        } else {
            0f
        }
        mutableFloatStateOf(initial.coerceIn(0f, 1f))
    }

    val scrubIndex = if (chapterCount > 1) {
        (scrubbing * (chapterCount - 1)).roundToInt().coerceIn(0, chapterCount - 1)
    } else {
        0
    }
    val scrubPage = if (singleChapterPaged) {
        (scrubbing * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1)
    } else {
        state.pageIndex
    }
    val counterText = if (singleChapterPaged) {
        "第 ${scrubPage + 1}/$pageCount 页"
    } else {
        "第 ${scrubIndex + 1}/$chapterCount 章"
    }
    val scrubTitle = if (singleChapterPaged) {
        state.chapterTitle.ifBlank { state.book?.title.orEmpty() }
    } else {
        state.chapters.getOrNull(scrubIndex)?.title.orEmpty()
    }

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
            state.jumpOrigin?.let { origin ->
                val originLabel = origin.chapterTitle.ifBlank { "第 ${origin.chapterIndex + 1} 章" }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = Spacing.sm),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Surface(
                        onClick = onUndoJump,
                        shape = RoundedCornerShape(50),
                        color = palette.background,
                        border = androidx.compose.foundation.BorderStroke(0.5.dp, palette.divider),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.History,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "回到原位置 · $originLabel",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                ChapterStepButton(
                    label = "上一章",
                    enabled = state.chapterIndex > 0,
                    palette = palette,
                    onClick = onPrevChapter,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = counterText,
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
                onValueChangeFinished = {
                    if (singleChapterPaged) onScrubPage(scrubPage) else onScrubChapter(scrubIndex)
                },
                enabled = singleChapterPaged || chapterCount > 1,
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
private fun JumpUndoPill(
    origin: JumpOrigin,
    palette: ReaderPalette,
    onUndo: () -> Unit,
    onDismiss: () -> Unit,
) {
    val originLabel = origin.chapterTitle.ifBlank { "第 ${origin.chapterIndex + 1} 章" }
    Surface(
        shape = RoundedCornerShape(50),
        color = palette.surface,
        shadowElevation = 6.dp,
        border = androidx.compose.foundation.BorderStroke(0.5.dp, palette.divider),
    ) {
        Row(
            modifier = Modifier.padding(start = Spacing.md, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onUndo)
                    .padding(horizontal = Spacing.xs, vertical = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Icon(
                    imageVector = Icons.Outlined.History,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "回到原位置 · $originLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "关闭撤回提示",
                    tint = palette.secondary,
                    modifier = Modifier.size(16.dp),
                )
            }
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
    memory: ReadingMemoryRepository,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var debouncedQuery by remember { mutableStateOf("") }
    val bookId = state.book?.id
    val currentRound = state.book?.currentRound ?: 1
    var verifiedReadKeys by remember(bookId, currentRound) { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(bookId, currentRound, state.tocOpen) {
        if (state.tocOpen && bookId != null) {
            verifiedReadKeys = memory.validReadMetas(bookId, round = currentRound)
                .mapTo(hashSetOf()) { it.chapter.memoryKey() }
        }
    }
    LaunchedEffect(query) {
        if (query.isBlank()) {
            debouncedQuery = ""
        } else {
            kotlinx.coroutines.delay(120)
            debouncedQuery = query
        }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val filtering = debouncedQuery.isNotBlank()
    val filteredEntries: List<Pair<Int, Chapter>> = remember(state.chapters, debouncedQuery) {
        if (!filtering) {
            emptyList()
        } else {
            state.chapters.mapIndexedNotNull { index, chapter ->
                if (chapter.title.contains(debouncedQuery, ignoreCase = true)) index to chapter else null
            }
        }
    }

    LaunchedEffect(Unit) {
        val target = if (!filtering) {
            state.chapterIndex.takeIf { it in state.chapters.indices } ?: -1
        } else {
            filteredEntries.indexOfFirst { it.first == state.chapterIndex }
        }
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

                val totalItems = if (!filtering) state.chapters.size else filteredEntries.size
                if (totalItems == 0) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text("没有匹配的章节", color = palette.secondary)
                    }
                } else {
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                            if (!filtering) {
                                itemsIndexed(state.chapters, key = { index, _ -> index }) { index, chapter ->
                                    TocChapterRow(
                                        index = index,
                                        chapter = chapter,
                                        currentIndex = state.chapterIndex,
                                        isRead = chapter.memoryKey() in verifiedReadKeys,
                                        palette = palette,
                                        onPick = onPick,
                                    )
                                }
                            } else {
                                itemsIndexed(filteredEntries, key = { _, (index, _) -> index }) { _, (index, chapter) ->
                                    TocChapterRow(
                                        index = index,
                                        chapter = chapter,
                                        currentIndex = state.chapterIndex,
                                        isRead = chapter.memoryKey() in verifiedReadKeys,
                                        palette = palette,
                                        onPick = onPick,
                                    )
                                }
                            }
                            item { Spacer(Modifier.navigationBarsPadding().height(80.dp)) }
                        }

                        // 长目录翻远了以后，一键回到正在读的位置
                        Surface(
                            onClick = {
                                val target = if (!filtering) {
                                    state.chapterIndex.takeIf { it in state.chapters.indices } ?: -1
                                } else {
                                    filteredEntries.indexOfFirst { it.first == state.chapterIndex }
                                }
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

@Composable
private fun TocChapterRow(
    index: Int,
    chapter: Chapter,
    currentIndex: Int,
    isRead: Boolean,
    palette: ReaderPalette,
    onPick: (Int) -> Unit,
) {
    val current = index == currentIndex
    val rowBg = if (current) palette.text else Color.Transparent
    val numColor = when {
        current -> palette.background.copy(alpha = 0.72f)
        isRead -> palette.secondary.copy(alpha = 0.65f)
        else -> palette.secondary
    }
    val titleColor = when {
        current -> palette.background
        isRead -> palette.text.copy(alpha = 0.48f)
        else -> palette.text
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .clickable { onPick(index) }
            .padding(horizontal = Spacing.xl, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "${index + 1}",
            style = MaterialTheme.typography.labelSmall,
            color = numColor,
            modifier = Modifier.width(36.dp),
        )
        Text(
            text = chapter.title,
            color = titleColor,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        when {
            current -> {
                Text(
                    text = "在读",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.background,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = Spacing.sm),
                )
            }
            isRead -> {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "已读",
                    tint = palette.secondary.copy(alpha = 0.65f),
                    modifier = Modifier.padding(start = Spacing.sm).size(16.dp),
                )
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
        // ModalBottomSheet 位于独立 Dialog Window，必须同步 screenBrightness 才能在开面板拖动时实时变暗/变亮。
        DisposableEffect(sheetView) {
            val window = (sheetView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            val initialBrightness = window?.attributes?.screenBrightness
            onDispose {
                if (window != null && initialBrightness != null) {
                    window.attributes = window.attributes.also { it.screenBrightness = initialBrightness }
                }
            }
        }
        LaunchedEffect(sheetView, state.settings.brightness) {
            val window = (sheetView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
                ?: return@LaunchedEffect
            val target = if (state.settings.brightness >= 0f) {
                state.settings.brightness
            } else {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
            if (window.attributes.screenBrightness != target) {
                window.attributes = window.attributes.also { it.screenBrightness = target }
            }
        }
        val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.48f).dp
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .padding(horizontal = Spacing.xl)
                .padding(bottom = Spacing.md)
                .navigationBarsPadding(),
        ) {
            SheetHeader(
                title = listOf("排版", "亮度与外观", "更多")[tab],
                onClose = onDismiss,
                titleColor = palette.text,
                closeContainer = palette.background,
                closeTint = palette.text,
            )
            Box(Modifier.weight(1f, fill = false).padding(vertical = Spacing.sm)) {
                when (tab) {
                    0 -> TypesettingTab(state, palette, viewModel)
                    1 -> AppearanceTab(state, palette, viewModel)
                    else -> Column(
                        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(Spacing.md),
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
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "字体",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.text,
                modifier = Modifier.width(72.dp),
            )
            Spacer(Modifier.weight(1f))
            Surface(
                shape = MaterialTheme.shapes.small,
                color = palette.background,
            ) {
                Row(
                    modifier = Modifier.padding(Spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    ReaderFont.entries.forEach { font ->
                        val isSelected = settings.font == font
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (isSelected) palette.accent else Color.Transparent,
                            contentColor = if (isSelected) palette.onAccent else palette.secondary,
                            modifier = Modifier.selectable(
                                selected = isSelected,
                                onClick = { viewModel.updateSettings { it.copy(font = font) } },
                            ),
                        ) {
                            Text(
                                text = font.label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = when (font) {
                                        ReaderFont.SONG -> PaperSerif
                                        ReaderFont.SANS -> FontFamily.SansSerif
                                    },
                                ),
                                modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                            )
                        }
                    }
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
            value = settings.lineSpacingMultiplier,
            range = 1.0f..2.4f,
            palette = palette,
            formatValue = { "%.2f".format(it) },
            onPreview = viewModel::previewLineSpacing,
            onCommit = viewModel::setLineSpacing,
        )
        CompactSlider(
            label = "段距",
            value = settings.paragraphSpacingDp,
            range = 0f..24f,
            palette = palette,
            formatValue = { "${it.toInt()}" },
            onPreview = viewModel::previewParagraphSpacing,
            onCommit = viewModel::setParagraphSpacing,
        )
        CompactSlider(
            label = "页边距",
            value = settings.horizontalPaddingDp,
            range = 8f..48f,
            palette = palette,
            formatValue = { "${it.toInt()}" },
            onPreview = viewModel::previewHorizontalPadding,
            onCommit = viewModel::setHorizontalPadding,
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
    val context = LocalContext.current
    val systemBrightness = remember(context) { readSystemBrightness(context) }
    val followingSystem = settings.brightness < 0f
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                CompactSlider(
                    label = "亮度",
                    value = if (followingSystem) systemBrightness else settings.brightness.coerceIn(MIN_READER_BRIGHTNESS, 1f),
                    range = MIN_READER_BRIGHTNESS..1f,
                    palette = palette,
                    formatValue = { draft ->
                        if (followingSystem) "自动" else "${(draft * 100).toInt()}%"
                    },
                    previewDebounceMs = 0L,
                    onPreview = viewModel::previewBrightness,
                    onCommit = viewModel::setBrightness,
                )
            }
            Surface(
                onClick = {
                    if (followingSystem) {
                        viewModel.setBrightness(systemBrightness)
                    } else {
                        viewModel.setBrightness(-1f)
                    }
                },
                shape = RoundedCornerShape(50),
                color = if (followingSystem) palette.accent else palette.background,
                contentColor = if (followingSystem) palette.onAccent else palette.text,
            ) {
                Text(
                    text = "跟随系统",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                )
            }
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
            title = "沉浸全屏",
            description = "阅读时隐藏状态栏与导航栏，呼出菜单时显示",
            titleColor = palette.text,
            descriptionColor = palette.secondary,
            trailing = {
                Switch(
                    checked = settings.fullscreen,
                    onCheckedChange = { viewModel.toggleFullscreen() },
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
        modifier = Modifier.fillMaxWidth(),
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
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    palette: ReaderPalette,
    formatValue: (Float) -> String,
    previewDebounceMs: Long = 100L,
    onPreview: (Float) -> Unit,
    onCommit: (Float) -> Unit,
) {
    var draft by remember { mutableFloatStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    val currentOnPreview by rememberUpdatedState(onPreview)
    val currentOnCommit by rememberUpdatedState(onCommit)

    LaunchedEffect(value, dragging) {
        if (!dragging) draft = value
    }

    LaunchedEffect(draft, dragging, previewDebounceMs) {
        if (dragging && previewDebounceMs > 0L) {
            kotlinx.coroutines.delay(previewDebounceMs)
            currentOnPreview(draft)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (dragging) currentOnCommit(draft)
        }
    }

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
            value = draft,
            onValueChange = { next ->
                dragging = true
                draft = next
                if (previewDebounceMs <= 0L) {
                    currentOnPreview(next)
                }
            },
            onValueChangeFinished = {
                if (dragging) {
                    dragging = false
                    currentOnCommit(draft)
                }
            },
            valueRange = range,
            thumb = {
                Box(Modifier.size(16.dp).background(palette.accent, CircleShape).padding(5.dp)
                    .background(palette.surface, CircleShape))
            },
            track = {
                val fraction = ((draft - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
                Box(Modifier.fillMaxWidth().height(4.dp).background(palette.divider, CircleShape)) {
                    Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(palette.accent, CircleShape))
                }
            },
            colors = sliderColors(palette),
            modifier = Modifier.weight(1f),
        )
        Text(
            text = formatValue(draft),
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

internal const val MIN_READER_BRIGHTNESS = 0.05f
internal const val DEFAULT_SYSTEM_BRIGHTNESS = 0.5f

/** 将系统亮度整数值归一化到阅读器安全区间 [0.05f, 1.0f]，非法或异常值回退 0.5f。 */
internal fun normalizeSystemBrightness(raw: Int?, maxScale: Int = 255): Float {
    if (raw == null || raw < 0 || maxScale <= 0) return DEFAULT_SYSTEM_BRIGHTNESS
    return (raw.toFloat() / maxScale.toFloat()).coerceIn(MIN_READER_BRIGHTNESS, 1f)
}

private fun readSystemBrightness(context: Context): Float = runCatching {
    val resId = context.resources.getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android")
    val maxScale = if (resId != 0) context.resources.getInteger(resId).takeIf { it > 0 } ?: 255 else 255
    val raw = android.provider.Settings.System.getInt(
        context.contentResolver,
        android.provider.Settings.System.SCREEN_BRIGHTNESS,
    )
    normalizeSystemBrightness(raw, maxScale)
}.getOrDefault(DEFAULT_SYSTEM_BRIGHTNESS)
