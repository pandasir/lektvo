package com.lektvo.reader.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.domain.reader.FlipMode
import com.lektvo.reader.domain.reader.Paginated
import com.lektvo.reader.domain.reader.ReaderSettings
import com.lektvo.reader.domain.reader.ReaderTheme
import com.lektvo.reader.ui.common.CircleIconButton
import com.lektvo.reader.ui.common.SegmentedPills
import com.lektvo.reader.ui.common.containerViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    bookId: String,
    onBack: () -> Unit,
    viewModel: ReaderViewModel = containerViewModel { ReaderViewModel(it, bookId) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val palette = state.settings.theme.palette()
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) viewModel.onStop()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onStop()
        }
    }

    DisposableEffect(state.settings.brightness) {
        val window = (view.context as? android.app.Activity)?.window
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

    DisposableEffect(state.settings.volumeKeyFlip) {
        if (state.settings.volumeKeyFlip) {
            VolumeKeys.onVolumeDown = { scope.launch { viewModel.nextPage() } }
            VolumeKeys.onVolumeUp = { scope.launch { viewModel.prevPage() } }
        }
        onDispose {
            VolumeKeys.onVolumeDown = null
            VolumeKeys.onVolumeUp = null
        }
    }

    BackHandler {
        when {
            state.settingsOpen -> viewModel.closeSettings()
            state.tocOpen -> viewModel.closeToc()
            state.controlsVisible -> viewModel.hideControls()
            else -> onBack()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val third = size.width / 3f
                        when {
                            offset.x < third -> scope.launch { viewModel.prevPage() }
                            offset.x > size.width - third -> scope.launch { viewModel.nextPage() }
                            else -> viewModel.toggleControls()
                        }
                    }
                },
        ) {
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
            if (paginated != null) {
                if (state.settings.flipMode == FlipMode.SCROLL) {
                    ScrollReader(
                        state = state,
                        paginated = paginated,
                        palette = palette,
                        onNearEnd = { viewModel.nextPage() },
                        onScrollTo = viewModel::onScrollTo,
                    )
                } else {
                    PagedReader(
                        state = state,
                        paginated = paginated,
                        palette = palette,
                        onNext = { viewModel.nextPage() },
                        onPrev = { viewModel.prevPage() },
                    )
                }
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("正在排版…", color = palette.text)
                }
            }

            if (state.controlsVisible) {
                ReaderControls(
                    state = state,
                    palette = palette,
                    onBack = onBack,
                    onToc = viewModel::openToc,
                    onSettings = viewModel::openSettings,
                    onCycleTheme = {
                        val next = ReaderTheme.entries[(state.settings.theme.ordinal + 1) % ReaderTheme.entries.size]
                        viewModel.setTheme(next)
                    },
                    onScrub = { fraction ->
                        val target = (fraction * state.chapters.size).toInt()
                            .coerceIn(0, (state.chapters.size - 1).coerceAtLeast(0))
                        viewModel.jumpToChapter(target)
                    },
                    onHide = viewModel::hideControls,
                )
            }

            state.boundaryHint?.let { hint ->
                LaunchedEffect(hint) {
                    kotlinx.coroutines.delay(1200)
                    viewModel.clearBoundaryHint()
                }
                Box(
                    modifier = Modifier.fillMaxSize().padding(bottom = 140.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Surface(color = palette.surface, shape = RoundedCornerShape(50)) {
                        Text(
                            hint,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            color = palette.text,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }

    if (state.tocOpen) {
        TocSheet(state = state, palette = palette, onPick = viewModel::jumpToChapter, onDismiss = viewModel::closeToc)
    }

    if (state.settingsOpen) {
        ModalBottomSheet(
            onDismissRequest = viewModel::closeSettings,
            containerColor = palette.surface,
            contentColor = palette.text,
        ) {
            ReaderSettingsPanel(state = state, palette = palette, viewModel = viewModel)
        }
    }
}

@Composable
private fun PagedReader(
    state: ReaderUiState,
    paginated: Paginated,
    palette: ReaderPalette,
    onNext: () -> Boolean,
    onPrev: () -> Boolean,
) {
    val scope = rememberCoroutineScope()
    val animatable = remember { Animatable(0f) }
    var outgoing by remember { mutableStateOf<Pair<Paginated, Int>?>(null) }
    var direction by remember { mutableIntStateOf(0) }
    var animating by remember { mutableStateOf(false) }

    fun flip(forward: Boolean) {
        if (!animating) {
            outgoing = paginated to state.pageIndex
            direction = if (forward) 1 else -1
            val advanced = if (forward) onNext() else onPrev()
            if (!advanced) {
                outgoing = null
                return
            }
            animating = true
            scope.launch {
                animatable.snapTo(0f)
                animatable.animateTo(
                    targetValue = direction.toFloat(),
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                )
                animatable.snapTo(0f)
                outgoing = null
                animating = false
            }
        }
    }

    val cover = state.settings.flipMode == FlipMode.COVER
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(state.settings.flipMode) {
                detectHorizontalDragGestures(
                    onDragEnd = { },
                ) { _, dragAmount ->
                    if (!animating) {
                        if (dragAmount < -30f) flip(true) else if (dragAmount > 30f) flip(false)
                    }
                }
            },
    ) {
        val progress = animatable.value
        val offset = progress * size.width

        if (!cover && outgoing != null) {
            val (outPaginated, outPage) = outgoing!!
            drawPage(outPaginated, outPage, offset, palette, size.width, size.height)
        }
        drawPage(paginated, state.pageIndex, if (cover && outgoing != null) 0f else (offset - direction * 0f), palette, size.width, size.height)
        if (cover && outgoing != null) {
            val (outPaginated, outPage) = outgoing!!
            val slide = if (progress >= 0f) -progress * size.width else size.width * (1f + progress)
            drawPage(outPaginated, outPage, -progress * size.width * direction, palette, size.width, size.height)
            drawRect(
                color = Color.Black.copy(alpha = 0.06f),
                topLeft = Offset(if (direction > 0) slide else slide + size.width, 0f),
                size = androidx.compose.ui.geometry.Size(4f, size.height),
            )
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
) {
    val page = paginated.pages.getOrNull(pageIndex) ?: return
    val left = paginated.horizontalPaddingPx + translateX
    val right = (width - paginated.horizontalPaddingPx + translateX).coerceAtLeast(left + 1f)
    val top = paginated.verticalPaddingPx
    val contentBottom = top + (paginated.lines.getOrNull(page.endLine)?.bottom ?: paginated.pageHeight)
    val bottom = contentBottom.coerceAtMost(height)
    clipRect(left = left, top = top, right = right, bottom = bottom) {
        translate(left = left, top = top - page.top) {
            drawIntoCanvas { canvas -> paginated.layout.draw(canvas.nativeCanvas) }
        }
    }
}

@Composable
private fun ScrollReader(
    state: ReaderUiState,
    paginated: Paginated,
    palette: ReaderPalette,
    onNearEnd: () -> Unit,
    onScrollTo: (Int) -> Unit,
) {
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    var restoredFor by remember { mutableIntStateOf(-1) }

    LaunchedEffect(state.chapterIndex, paginated) {
        if (restoredFor != state.chapterIndex) {
            val displayIndex = paginated.displayText.displayOf(state.scrollSourceOffset)
            val line = paginated.layout.getLineForOffset(displayIndex)
            val topPx = paginated.layout.getLineTop(line).toFloat()
            scrollState.scrollTo((topPx + paginated.verticalPaddingPx).toInt())
            restoredFor = state.chapterIndex
        }
    }

    LaunchedEffect(scrollState.value, paginated) {
        val offsetPx = (scrollState.value - paginated.verticalPaddingPx).coerceAtLeast(0f)
        val line = paginated.layout.getLineForVertical(offsetPx.toInt())
        val charIndex = paginated.layout.getLineStart(line)
        onScrollTo(paginated.displayText.sourceOf(charIndex))
    }

    LaunchedEffect(scrollState.value, scrollState.maxValue, scrollState.isScrollInProgress) {
        if (!scrollState.isScrollInProgress && scrollState.maxValue > 0 &&
            scrollState.value >= scrollState.maxValue - 4
        ) {
            onNearEnd()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(
                horizontal = state.settings.horizontalPaddingDp.dp,
                vertical = state.settings.verticalPaddingDp.dp,
            ),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(with(density) { (paginated.layoutHeight + paginated.verticalPaddingPx * 2).toDp() }),
        ) {
            drawIntoCanvas { canvas -> paginated.layout.draw(canvas.nativeCanvas) }
        }
    }
}

@Composable
private fun ReaderControls(
    state: ReaderUiState,
    palette: ReaderPalette,
    onBack: () -> Unit,
    onToc: () -> Unit,
    onSettings: () -> Unit,
    onCycleTheme: () -> Unit,
    onScrub: (Float) -> Unit,
    onHide: () -> Unit,
) {
    val scrim = Color.Black.copy(alpha = if (palette.isDark) 0.5f else 0.32f)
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
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            ReaderTopBar(state = state, palette = palette, onBack = onBack, onToc = onToc)
            ReaderBottomBar(
                state = state,
                palette = palette,
                onToc = onToc,
                onSettings = onSettings,
                onCycleTheme = onCycleTheme,
                onScrub = onScrub,
            )
        }
    }
}

@Composable
private fun ReaderTopBar(
    state: ReaderUiState,
    palette: ReaderPalette,
    onBack: () -> Unit,
    onToc: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = palette.surface,
        shadowElevation = 10.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "返回",
                onClick = onBack,
                container = palette.background,
                tint = palette.text,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.book?.title ?: "",
                    color = palette.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = state.chapterTitle,
                    color = palette.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            CircleIconButton(
                icon = Icons.AutoMirrored.Filled.List,
                contentDescription = "目录",
                onClick = onToc,
                container = palette.background,
                tint = palette.text,
            )
        }
    }
}

@Composable
private fun ReaderBottomBar(
    state: ReaderUiState,
    palette: ReaderPalette,
    onToc: () -> Unit,
    onSettings: () -> Unit,
    onCycleTheme: () -> Unit,
    onScrub: (Float) -> Unit,
) {
    var scrubbing by remember { mutableFloatStateOf(state.progressPercent) }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = palette.surface,
        shadowElevation = 10.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (state.settings.flipMode == FlipMode.SCROLL) {
                        "第 ${state.chapterIndex + 1}/${state.chapters.size} 章"
                    } else {
                        "第 ${state.chapterIndex + 1}/${state.chapters.size} 章 · ${state.pageIndex + 1}/${state.pageCount} 页"
                    },
                    color = palette.secondary,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${(scrubbing * 100).toInt()}%",
                    color = palette.accent,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            Spacer(Modifier.height(4.dp))
            Slider(
                value = scrubbing,
                onValueChange = { scrubbing = it },
                onValueChangeFinished = { onScrub(scrubbing) },
                colors = SliderDefaults.colors(
                    thumbColor = palette.accent,
                    activeTrackColor = palette.accent,
                    inactiveTrackColor = palette.text.copy(alpha = 0.16f),
                ),
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ReaderActionButton(
                    icon = Icons.AutoMirrored.Filled.List,
                    label = "目录",
                    palette = palette,
                    onClick = onToc,
                    modifier = Modifier.weight(1f),
                )
                ReaderActionButton(
                    icon = Icons.Filled.Settings,
                    label = "排版",
                    palette = palette,
                    onClick = onSettings,
                    modifier = Modifier.weight(1f),
                )
                ReaderActionButton(
                    icon = Icons.Filled.Palette,
                    label = "主题",
                    palette = palette,
                    onClick = onCycleTheme,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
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
        shape = RoundedCornerShape(16.dp),
        color = palette.background,
        contentColor = palette.text,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, contentDescription = label, tint = palette.accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = palette.text)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TocSheet(
    state: ReaderUiState,
    palette: ReaderPalette,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(state.chapterIndex) {
        if (state.chapters.isNotEmpty()) {
            listState.scrollToItem(state.chapterIndex.coerceIn(0, state.chapters.lastIndex))
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        contentColor = palette.text,
    ) {
        Column(modifier = Modifier.fillMaxHeight(0.85f)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("目录", color = palette.text, style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "共 ${state.chapters.size} 章 · 已读 ${(state.progressPercent * 100).toInt()}%",
                        color = palette.secondary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
                itemsIndexed(state.chapters) { index, chapter ->
                    val current = index == state.chapterIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(index) }
                            .padding(horizontal = 22.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (current) palette.accent else palette.secondary,
                            modifier = Modifier.width(32.dp),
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
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.navigationBarsPadding().height(12.dp)) }
            }
        }
    }
}

@Composable
private fun ReaderSettingsPanel(state: ReaderUiState, palette: ReaderPalette, viewModel: ReaderViewModel) {
    val settings = state.settings
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 28.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("主题与设置", color = palette.text, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            CircleIconButton(
                icon = Icons.Filled.Close,
                contentDescription = "关闭",
                onClick = viewModel::closeSettings,
                container = palette.background,
                tint = palette.text,
            )
        }
        Spacer(Modifier.height(6.dp))

        SettingSlider("字号", "${settings.fontSizeSp.toInt()}sp", settings.fontSizeSp, ReaderSettings.MIN_FONT_SIZE..ReaderSettings.MAX_FONT_SIZE, palette, viewModel::setFontSize)
        SettingSlider("行距", "%.2f".format(settings.lineSpacingMultiplier), settings.lineSpacingMultiplier, 1.0f..2.4f, palette, viewModel::setLineSpacing)
        SettingSlider("段距", "${settings.paragraphSpacingDp.toInt()}dp", settings.paragraphSpacingDp, 0f..24f, palette, viewModel::setParagraphSpacing)
        SettingSlider("页边距", "${settings.horizontalPaddingDp.toInt()}dp", settings.horizontalPaddingDp, 8f..48f, palette, viewModel::setHorizontalPadding)

        Spacer(Modifier.height(14.dp))
        SectionText("首行缩进", palette)
        Spacer(Modifier.height(8.dp))
        SegmentedPills(
            options = listOf(0, 1, 2),
            selected = settings.indentChars,
            onSelect = viewModel::setIndent,
            label = { "$it 字" },
            container = palette.background,
            selectedContainer = palette.accent,
            contentColor = palette.text,
            selectedContentColor = if (palette.isDark) Color(0xFF10231A) else Color.White,
        )

        Spacer(Modifier.height(18.dp))
        SectionText("阅读背景", palette)
        Spacer(Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ReaderTheme.entries.forEach { theme ->
                ThemeSwatch(theme = theme, selected = settings.theme == theme, palette = palette, onClick = { viewModel.setTheme(theme) })
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionText("翻页方式", palette)
        Spacer(Modifier.height(8.dp))
        SegmentedPills(
            options = FlipMode.entries,
            selected = settings.flipMode,
            onSelect = viewModel::setFlipMode,
            label = { it.label },
            container = palette.background,
            selectedContainer = palette.accent,
            contentColor = palette.text,
            selectedContentColor = if (palette.isDark) Color(0xFF10231A) else Color.White,
        )

        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("音量键翻页", color = palette.text, style = MaterialTheme.typography.bodyMedium)
                Text("用音量键上下翻页", color = palette.secondary, style = MaterialTheme.typography.labelSmall)
            }
            Switch(
                checked = settings.volumeKeyFlip,
                onCheckedChange = { viewModel.toggleVolumeKeyFlip() },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.background,
                    checkedTrackColor = palette.accent,
                ),
            )
        }

        Spacer(Modifier.height(10.dp))
        SettingSlider(
            label = "亮度",
            valueText = if (settings.brightness < 0f) "跟随系统" else "${(settings.brightness * 100).toInt()}%",
            value = settings.brightness.coerceAtLeast(0.05f),
            range = 0.05f..1f,
            palette = palette,
            onChange = viewModel::setBrightness,
        )
    }
}

@Composable
private fun SettingSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    palette: ReaderPalette,
    onChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = palette.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(valueText, color = palette.secondary, style = MaterialTheme.typography.labelMedium)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = palette.accent,
                activeTrackColor = palette.accent,
                inactiveTrackColor = palette.text.copy(alpha = 0.16f),
            ),
        )
    }
}

@Composable
private fun SectionText(text: String, palette: ReaderPalette) {
    Text(text, color = palette.text, style = MaterialTheme.typography.titleMedium)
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
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            theme.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) palette.accent else palette.secondary,
        )
    }
}
