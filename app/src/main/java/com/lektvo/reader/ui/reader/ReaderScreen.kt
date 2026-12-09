package com.lektvo.reader.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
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

    // 退出阅读器时落盘进度（onStop / 销毁）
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

    // 独立亮度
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

    // 音量键翻页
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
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
                onScrub = { fraction ->
                    val target = (fraction * state.chapters.size).toInt()
                        .coerceIn(0, (state.chapters.size - 1).coerceAtLeast(0))
                    viewModel.jumpToChapter(target)
                },
            )
        }

        state.boundaryHint?.let { hint ->
            LaunchedEffect(hint) {
                kotlinx.coroutines.delay(1200)
                viewModel.clearBoundaryHint()
            }
            Box(
                modifier = Modifier.fillMaxSize().padding(bottom = 120.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Surface(color = palette.surface, shape = MaterialTheme.shapes.small) {
                    Text(hint, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = palette.text)
                }
            }
        }
    }
    }

    if (state.tocOpen) {
        TocDialog(state = state, palette = palette, onPick = viewModel::jumpToChapter, onDismiss = viewModel::closeToc)
    }

    if (state.settingsOpen) {
        ModalBottomSheet(onDismissRequest = viewModel::closeSettings) {
            ReaderSettingsPanel(state = state, viewModel = viewModel)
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
    val width = paginated.contentWidth + paginated.horizontalPaddingPx * 2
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
            // 覆盖模式下给滑出的那一页描一条细阴影，避免边界生硬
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
    // 裁到「本页最后一行」的下沿，而不是整页高度：否则下一页的首行会从页脚漏出一截墨迹
    val contentBottom = top + (paginated.lines.getOrNull(page.endLine)?.bottom ?: paginated.pageHeight)
    val bottom = contentBottom.coerceAtMost(height)
    // 只画「本页的版面矩形」：既避免页边界处漏出相邻页的半行，也让翻页动画有确定的裁切框。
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

    // 进入某章时把滚动位置还原到保存的字符位置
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
    onScrub: (Float) -> Unit,
) {
    var scrubbing by remember { mutableFloatStateOf(state.progressPercent) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background.copy(alpha = 0.94f)),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = palette.text)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.book?.title ?: "",
                    color = palette.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = state.chapterTitle,
                    color = palette.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            IconButton(onClick = onToc) {
                Icon(Icons.AutoMirrored.Filled.List, contentDescription = "目录", tint = palette.text)
            }
        }

        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = if (state.settings.flipMode == FlipMode.SCROLL) {
                    "第 ${state.chapterIndex + 1}/${state.chapters.size} 章 · ${(state.progressPercent * 100).toInt()}%"
                } else {
                    "第 ${state.chapterIndex + 1}/${state.chapters.size} 章 · ${state.pageIndex + 1}/${state.pageCount} 页 · ${(state.progressPercent * 100).toInt()}%"
                },
                color = palette.secondary,
                style = MaterialTheme.typography.labelSmall,
            )
            Spacer(Modifier.height(4.dp))
            Slider(
                value = scrubbing,
                onValueChange = { scrubbing = it },
                onValueChangeFinished = { onScrub(scrubbing) },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = onSettings) {
                    Icon(Icons.Filled.Settings, contentDescription = "设置", tint = palette.text)
                }
            }
        }
    }
}

@Composable
private fun TocDialog(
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
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("目录", color = palette.text, modifier = Modifier.weight(1f))
                Text(
                    text = "${(state.progressPercent * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondary,
                )
            }
        },
        text = {
            LazyColumn(state = listState, modifier = Modifier.fillMaxHeight(0.8f)) {
                itemsIndexed(state.chapters) { index, chapter ->
                    val current = index == state.chapterIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(index) }
                            .padding(vertical = 10.dp),
                    ) {
                        Text(
                            text = chapter.title,
                            color = when {
                                current -> MaterialTheme.colorScheme.primary
                                index < state.chapterIndex -> palette.text.copy(alpha = 0.45f)
                                else -> palette.text
                            },
                            style = if (current) {
                                MaterialTheme.typography.bodyMedium
                            } else {
                                MaterialTheme.typography.bodyMedium
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (current) {
                            Text("在读", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun ReaderSettingsPanel(state: ReaderUiState, viewModel: ReaderViewModel) {
    val settings = state.settings
    Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
        Text("字号 ${settings.fontSizeSp.toInt()}", style = MaterialTheme.typography.labelSmall)
        Slider(
            value = settings.fontSizeSp,
            valueRange = ReaderSettings.MIN_FONT_SIZE..ReaderSettings.MAX_FONT_SIZE,
            onValueChange = viewModel::setFontSize,
        )
        Text("行距 ${"%.2f".format(settings.lineSpacingMultiplier)}", style = MaterialTheme.typography.labelSmall)
        Slider(
            value = settings.lineSpacingMultiplier,
            valueRange = 1.0f..2.4f,
            onValueChange = viewModel::setLineSpacing,
        )
        Text("段距 ${settings.paragraphSpacingDp.toInt()}", style = MaterialTheme.typography.labelSmall)
        Slider(
            value = settings.paragraphSpacingDp,
            valueRange = 0f..24f,
            onValueChange = viewModel::setParagraphSpacing,
        )
        Text("页边距 ${settings.horizontalPaddingDp.toInt()}", style = MaterialTheme.typography.labelSmall)
        Slider(
            value = settings.horizontalPaddingDp,
            valueRange = 8f..48f,
            onValueChange = viewModel::setHorizontalPadding,
        )
        Text("首行缩进 ${settings.indentChars} 字", style = MaterialTheme.typography.labelSmall)
        Slider(
            value = settings.indentChars.toFloat(),
            valueRange = 0f..2f,
            steps = 1,
            onValueChange = { viewModel.setIndent(it.toInt()) },
        )
        Text("背景", style = MaterialTheme.typography.labelSmall)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            ReaderTheme.entries.forEach { theme ->
                FilterChip(
                    selected = settings.theme == theme,
                    onClick = { viewModel.setTheme(theme) },
                    label = { Text(theme.label) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("翻页方式", style = MaterialTheme.typography.labelSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FlipMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.flipMode == mode,
                    onClick = { viewModel.setFlipMode(mode) },
                    label = { Text(mode.label) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = settings.volumeKeyFlip,
                onClick = viewModel::toggleVolumeKeyFlip,
                label = { Text("音量键翻页") },
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (settings.brightness < 0f) "亮度 跟随系统" else "亮度 ${(settings.brightness * 100).toInt()}",
            style = MaterialTheme.typography.labelSmall,
        )
        Slider(
            value = settings.brightness.coerceAtLeast(0.05f),
            valueRange = 0.05f..1f,
            onValueChange = viewModel::setBrightness,
        )
        Spacer(Modifier.height(24.dp))
    }
}
