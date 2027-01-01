package com.lektvo.reader.ui.bookshelf

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import com.lektvo.reader.ui.common.icons.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.ShelfViewMode
import com.lektvo.reader.ui.common.*
import com.lektvo.reader.ui.common.theme.*

@Composable
fun BookshelfScreen(
    onOpenBook: (String) -> Unit,
    onOpenRecap: (String) -> Unit = {},
    onImport: () -> Unit,
    onOpenSources: () -> Unit = {},
    onDetails: (String) -> Unit,
    viewModel: BookshelfViewModel = containerViewModel { BookshelfViewModel(it) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    val night = MaterialTheme.colorScheme.background.luminance() < 0.4f
    val activeContinue = if (state.showContinueCard) state.continueCard else null
    val activeBannerColor = remember(activeContinue?.id, activeContinue?.title, activeContinue?.coverTemplate, night) {
        if (activeContinue == null) {
            null
        } else if (night) {
            Color(0xFF19191D)
        } else {
            resolveEditionStyle(activeContinue.title, activeContinue.coverTemplate).background
        }
    }
    var quickRecapBookId by remember { mutableStateOf<String?>(null) }

    // 切换筛选、搜索、多选或离开在读书时自动收起原位短摘
    LaunchedEffect(state.showContinueCard, activeContinue?.id, activeContinue?.currentRound) {
        if (!state.showContinueCard || quickRecapBookId != activeContinue?.id) {
            quickRecapBookId = null
        }
    }

    val showingQuickRecap = quickRecapBookId != null && quickRecapBookId == activeContinue?.id
    val topBarSurfaceColor = when {
        state.selectionMode || state.searchActive || activeBannerColor == null || showingQuickRecap ->
            MaterialTheme.colorScheme.background
        else -> activeBannerColor
    }
    SystemBarContrast(statusBarBackground = topBarSurfaceColor)

    // 系统返回键先退原位短摘 / 搜索 / 多选，而不是直接退出应用
    BackHandler(enabled = showingQuickRecap || state.searchActive || state.selectionMode) {
        when {
            showingQuickRecap -> quickRecapBookId = null
            state.searchActive -> viewModel.closeSearch()
            state.selectionMode -> viewModel.exitSelection()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is ShelfEvent.OpenBook -> onOpenBook(event.bookId)
                ShelfEvent.OpenImport -> onImport()
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            val singleRemote = state.singleSelectedRemoteBook
            var nurtureTarget by remember { mutableStateOf<ShelfCard?>(null) }
            when {
                state.selectionMode -> Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow).statusBarsPadding()) {
                    SelectionTopBar(
                        count = state.selected.size,
                        allSelected = state.items.isNotEmpty() && state.selected.size >= state.items.size,
                        canNurture = singleRemote != null,
                        onNurture = {
                            singleRemote?.let {
                                nurtureTarget = it
                                viewModel.exitSelection()
                            }
                        },
                        onClose = viewModel::exitSelection,
                        onToggleSelectAll = {
                            if (state.items.isNotEmpty() && state.selected.size >= state.items.size) {
                                viewModel.beginSelection()
                            } else {
                                viewModel.selectAll()
                            }
                        },
                        onDelete = viewModel::requestDeleteSelected,
                    )
                }

                state.searchActive -> Box(Modifier.background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
                    SearchTopBar(
                        query = state.query,
                        onQueryChange = viewModel::setQuery,
                        onClose = viewModel::closeSearch,
                    )
                }

                else -> {
                    val headerTint = if (activeBannerColor != null && !showingQuickRecap) {
                        if (night) Color(0xFFF2F2F3) else foregroundOnBookColor(activeBannerColor)
                    } else {
                        MaterialTheme.colorScheme.onBackground
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(topBarSurfaceColor)
                            .statusBarsPadding(),
                    ) {
                        ShelfHeader(viewModel, onOpenSources, contentColor = headerTint)
                    }
                }
            }
            if (state.searchActive) SearchSummary(state.items.size, state.query)
            when {
                state.loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                state.isEmptyShelf && !state.searchActive -> EmptyShelfGuide(
                    onImport = onImport,
                    onOpenSources = onOpenSources,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> Library(
                    state = state,
                    vm = viewModel,
                    details = onDetails,
                    onOpenRecap = onOpenRecap,
                    onManageNurture = { nurtureTarget = it },
                    quickRecapBookId = quickRecapBookId,
                    onToggleQuickRecap = { id ->
                        quickRecapBookId = if (quickRecapBookId == id) null else id
                    },
                )
            }
            nurtureTarget?.let { target ->
                com.lektvo.reader.ui.common.NurturePlanSheet(
                    bookId = target.id,
                    bookTitle = target.title,
                    onDismiss = { nurtureTarget = null },
                    onRead = { viewModel.open(target.id) },
                    onRecap = { onOpenRecap(target.id) },
                )
            }
        }
    }

    if (state.confirmDeleteSelected) {
        DeleteConfirmDialog(
            title = "删除选中的 ${state.selected.size} 本书？",
            message = "将同时删除所选版本的本地副本、缓存、阅读进度、已读历史、拾遗记录与养书计划。",
            onConfirm = viewModel::confirmDeleteSelected,
            onDismiss = viewModel::cancelDeleteSelected,
        )
    }
}

@Composable
private fun SearchTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.sm, end = Spacing.lg, top = Spacing.sm, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "退出搜索")
        }
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        ) {
            TextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("搜索书架中的书名或作者") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                leadingIcon = {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Filled.Close, contentDescription = "清空")
                        }
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
            )
        }
    }
}

@Composable
private fun SearchSummary(count: Int, query: String) {
    Text(
        text = if (query.isBlank()) "共 $count 本书" else "找到 $count 本书",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.sm),
    )
}

@Composable
private fun SelectionTopBar(
    count: Int,
    allSelected: Boolean,
    canNurture: Boolean,
    onNurture: () -> Unit,
    onClose: () -> Unit,
    onToggleSelectAll: () -> Unit,
    onDelete: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(start = Spacing.sm, end = Spacing.sm, top = Spacing.sm, bottom = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = "退出多选")
            }
            Text(
                text = if (count == 0) "选择书籍" else "已选 $count 本",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.weight(1f),
            )
            if (canNurture) {
                TextButton(onClick = onNurture) {
                    Text("养书")
                }
            }
            TextButton(onClick = onToggleSelectAll) {
                Text(if (allSelected) "取消全选" else "全选")
            }
            IconButton(onClick = onDelete, enabled = count > 0) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "删除所选",
                    tint = if (count > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
}

@Composable
private fun DeleteConfirmDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EmptyShelfGuide(
    onImport: () -> Unit,
    onOpenSources: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.xxl, vertical = Spacing.xxxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // 三册离线装帧示意封面（仅视觉示意，不计作藏书）
        Box(
            modifier = Modifier
                .size(width = 230.dp, height = 166.dp),
            contentAlignment = Alignment.Center,
        ) {
            EditionCoverArt(
                title = "深空",
                author = null,
                style = EditionStyle.COBALT,
                compact = true,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(width = 86.dp, height = 126.dp)
                    .clip(RoundedCornerShape(6.dp)),
            )
            EditionCoverArt(
                title = "剑来",
                author = null,
                style = EditionStyle.LIME,
                compact = true,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(width = 86.dp, height = 126.dp)
                    .clip(RoundedCornerShape(6.dp)),
            )
            EditionCoverArt(
                title = "阅",
                author = "Lektvo",
                style = EditionStyle.POPPY,
                compact = false,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(width = 104.dp, height = 152.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
        }
        Spacer(Modifier.height(Spacing.xxxl))
        Text("导入第一本书", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = "从设备选择 TXT，原文件会保留在原处。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.xxl))
        Button(
            onClick = onImport,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp),
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.sm))
            Text("导入 TXT", style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.height(Spacing.md))
        TextButton(onClick = onOpenSources) {
            Text("管理书源", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun ShelfHeader(
    vm: BookshelfViewModel,
    sources: () -> Unit,
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Lektvo",
            fontSize = 27.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-1.1).sp,
            color = contentColor,
        )
        Spacer(Modifier.weight(1f))
        IconButton(onClick = vm::toggleSearch) { Icon(Icons.Outlined.Search, "搜索书架", tint = contentColor) }
        IconButton(onClick = vm::requestImport) { Icon(Icons.Outlined.Add, "导入 TXT", tint = contentColor) }
        Box {
            IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreHoriz, "更多", tint = contentColor) }
            DropdownMenu(open, { open = false }) {
                DropdownMenuItem({ Text("批量管理") }, { open = false; vm.beginSelection() })
                DropdownMenuItem({ Text("书源与订阅") }, { open = false; sources() })
            }
        }
    }
}

@Composable
private fun Filters(state: BookshelfUiState, vm: BookshelfViewModel) {
    var sorting by remember { mutableStateOf(false) }
    val grid = state.viewMode == ShelfViewMode.GRID
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            listOf(ShelfFilter.ALL, ShelfFilter.READING, ShelfFilter.NURTURING, ShelfFilter.UNSTARTED, ShelfFilter.FINISHED).forEach { filter ->
                val chosen = state.filter == filter
                Box(
                    Modifier
                        .selectable(chosen) { vm.setFilter(filter) }
                        .heightIn(min = 44.dp)
                        .padding(horizontal = 6.dp),
                ) {
                    Text(
                        filter.label,
                        Modifier.align(Alignment.Center),
                        fontSize = 14.sp,
                        maxLines = 1,
                        fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal,
                        color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (chosen) Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 2.dp)
                            .size(18.dp, 3.dp)
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
        Box {
            IconButton(onClick = { sorting = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, "排序，${state.sort.label}") }
            DropdownMenu(sorting, { sorting = false }) {
                ShelfSort.entries.forEach { sort ->
                    DropdownMenuItem({ Text(sort.label) }, { vm.setSort(sort); sorting = false },
                        trailingIcon = { if (sort == state.sort) Icon(Icons.Filled.Check, "已选") })
                }
            }
        }
        IconButton(onClick = { vm.setViewMode(if (grid) ShelfViewMode.LIST else ShelfViewMode.GRID) }) {
            Icon(if (grid) Icons.AutoMirrored.Outlined.List else Icons.Outlined.GridView, "切换视图")
        }
    }
}

@Composable
internal fun JacketImage(card: ShelfCard, modifier: Modifier, onTint: ((Color) -> Unit)? = null) {
    BookCover(card.title, modifier, bookId = card.id, author = card.author, template = card.coverTemplate,
        mode = card.coverMode, coverUrl = card.coverUrl, sourceId = card.sourceId,
        sourceBookUrl = card.sourceBookUrl, seal = card.coverSeal, onTint = onTint)
}

@Composable
private fun ContinueReading(
    state: BookshelfUiState,
    vm: BookshelfViewModel,
    onOpenRecap: (String) -> Unit,
    quickRecapBookId: String?,
    onToggleQuickRecap: (String) -> Unit,
) {
    if (state.reading.isEmpty()) return
    val night = MaterialTheme.colorScheme.background.luminance() < 0.4f
    val pager = rememberPagerState(initialPage = state.reading.indexOf(state.continueCard).coerceIn(0, state.reading.lastIndex)) {
        state.reading.size
    }
    LaunchedEffect(pager.settledPage, state.reading) {
        state.reading.getOrNull(pager.settledPage)?.let { vm.focus(it.id) }
    }
    HorizontalPager(
        state = pager,
        key = { state.reading.getOrNull(it)?.id ?: "empty-$it" },
    ) { index ->
        val card = state.reading.getOrNull(index) ?: return@HorizontalPager
        val style = remember(card.title, card.coverTemplate) { resolveEditionStyle(card.title, card.coverTemplate) }
        val leadGlyph = remember(card.title) { firstDisplayableGrapheme(card.title) }
        val showingRecap = quickRecapBookId == card.id
        var chapter by remember(card.id, card.ordinal) { mutableStateOf(card.chapterLabel) }
        LaunchedEffect(card.id, card.ordinal) { chapter = vm.chapterName(card) }

        var recapData by remember(card.id, card.currentRound) {
            mutableStateOf<com.lektvo.reader.data.ReadingMemoryRepository.ReadingRecap?>(null)
        }
        var recapLoaded by remember(card.id, card.currentRound) { mutableStateOf(false) }
        LaunchedEffect(showingRecap, card.id, card.currentRound) {
            if (showingRecap && !recapLoaded) {
                recapData = vm.loadQuickRecap(card.id, card.currentRound)
                recapLoaded = true
            }
        }

        val bannerBg = when {
            showingRecap -> MaterialTheme.colorScheme.background
            night -> Color(0xFF19191D)
            else -> style.background
        }
        val fgColor = when {
            showingRecap -> MaterialTheme.colorScheme.onBackground
            night -> Color(0xFFF2F2F3)
            else -> foregroundOnBookColor(style.background)
        }
        val subFgColor = fgColor.copy(alpha = 0.72f)
        val btnBg = if (showingRecap || !night) {
            if (fgColor == Color.White && !showingRecap) Color.White else Color(0xFF121214)
        } else {
            Color(0xFFF2F2F3)
        }
        val btnInk = if (btnBg == Color(0xFF121214)) Color.White else Color(0xFF121214)

        val daysAwayLabel = remember(card.lastSessionEndedAt) {
            val ended = card.lastSessionEndedAt ?: return@remember null
            val days = com.lektvo.reader.domain.memory.daysSinceReading(ended, System.currentTimeMillis())
            if (days <= 0L) "最近读过" else "$days 天前"
        }
        val pctLabel = "${(card.percent * 100).toInt()}%"
        val metaSummary = listOfNotNull(pctLabel, daysAwayLabel).joinToString("  /  ")
        val continueBtnLabel = "续读${card.chapterLabel}"

        // 正反两面共享同一容器高度（min = 256.dp），固定底部操作行位置，切换短摘时不推动下方书目
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 256.dp)
                .background(bannerBg),
        ) {
            if (!showingRecap) {
                // 封面正面：右侧大字或几何装饰（裁切仅作用于装饰层，读屏跳过）
                if (leadGlyph != null) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clearAndSetSemantics {},
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Text(
                            text = leadGlyph,
                            color = if (night) style.darkAccent else fgColor,
                            fontSize = 158.sp,
                            lineHeight = 158.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.offset(x = 12.dp, y = (-16).dp),
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 256.dp)
                        .clickable { vm.open(card.id) }
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(0.64f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (state.reading.size > 1) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                repeat(state.reading.size.coerceAtMost(6)) { dot ->
                                    val activeDot = dot == index
                                    Box(
                                        Modifier
                                            .size(width = if (activeDot) 18.dp else 6.dp, height = 3.dp)
                                            .background(
                                                if (activeDot) fgColor else fgColor.copy(alpha = 0.32f),
                                                RoundedCornerShape(2.dp),
                                            ),
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                        Text(
                            text = card.title,
                            fontSize = 32.sp,
                            lineHeight = 38.sp,
                            fontWeight = FontWeight.Bold,
                            color = fgColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!card.author.isNullOrBlank()) {
                            Text(
                                text = card.author,
                                style = MaterialTheme.typography.bodyMedium,
                                color = subFgColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = chapter,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = fgColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = metaSummary,
                            style = MaterialTheme.typography.labelMedium,
                            color = subFgColor,
                            maxLines = 1,
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = { vm.open(card.id) },
                            colors = ButtonDefaults.buttonColors(containerColor = btnBg, contentColor = btnInk),
                            shape = MaterialTheme.shapes.small,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1.12f).heightIn(min = 46.dp),
                        ) {
                            Text(continueBtnLabel, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        TextButton(
                            onClick = { onToggleQuickRecap(card.id) },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                            modifier = Modifier.weight(0.98f).heightIn(min = 46.dp),
                        ) {
                            Icon(Icons.Outlined.History, contentDescription = null, tint = fgColor, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("前情回顾", color = fgColor, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            } else {
                // 封面背面：原位「上次读到」短摘（图 02）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 256.dp)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = listOfNotNull(card.title, daysAwayLabel).joinToString("  |  "),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = { onOpenRecap(card.id) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text("完整回顾 ↗", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        val snippet = remember(recapData) {
                            val raw = recapData?.segments?.firstOrNull()?.text.orEmpty().trim()
                            if (raw.length <= 72) raw else raw.take(72).trimEnd() + "……"
                        }
                        val clue = recapData?.memories?.firstOrNull { it.kind == "clue" && it.archivedAt == null }
                        if (!recapLoaded) {
                            Text(
                                text = "正在读取上次停读片段…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (snippet.isNotBlank()) {
                            Text(
                                text = snippet,
                                fontFamily = PaperSerif,
                                fontSize = 18.sp,
                                lineHeight = 28.sp,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenRecap(card.id) },
                            )
                        } else {
                            Text(
                                text = "暂无可核实的已读片段，可直接续读或进入完整回顾补录历史章节。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clickable { onOpenRecap(card.id) },
                            )
                        }
                        if (clue != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { onOpenRecap(card.id) },
                            ) {
                                Icon(
                                    Icons.Outlined.BookmarkBorder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "还在留意  ${clue.keywords.replace('\n', '、')} ›",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = { vm.open(card.id) },
                            shape = MaterialTheme.shapes.small,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1.12f).heightIn(min = 46.dp),
                        ) {
                            Text(continueBtnLabel, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        TextButton(
                            onClick = { onToggleQuickRecap(card.id) },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                            modifier = Modifier.weight(0.98f).heightIn(min = 46.dp),
                        ) {
                            Icon(Icons.Outlined.AutoStories, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("返回封面", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Library(
    state: BookshelfUiState,
    vm: BookshelfViewModel,
    details: (String) -> Unit,
    onOpenRecap: (String) -> Unit,
    onManageNurture: (ShelfCard) -> Unit,
    quickRecapBookId: String?,
    onToggleQuickRecap: (String) -> Unit,
) {
    val grid = state.viewMode == ShelfViewMode.GRID && !state.searchActive
    val gridRows = remember(state.items, grid) { if (grid) state.items.chunked(3) else emptyList() }
    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (state.showContinueCard) {
            item("reading") {
                ContinueReading(state, vm, onOpenRecap, quickRecapBookId, onToggleQuickRecap)
            }
        }
        if (state.filter == ShelfFilter.ALL && !state.selectionMode && !state.searchActive && state.reachedNurtureCount > 0) {
            item("nurture-summary") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                        .clickable { vm.setFilter(ShelfFilter.NURTURING) },
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${state.reachedNurtureCount} 本书已养好", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Text("查看 ›", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (!state.selectionMode && !state.searchActive) {
            item("filters") {
                Box(Modifier.padding(horizontal = 18.dp)) { Filters(state, vm) }
            }
        }
        if (state.filter == ShelfFilter.NURTURING) {
            item("nurture-toolbar") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (state.items.isEmpty()) "暂无养书计划" else "${state.items.size} 本在养",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    TextButton(onClick = vm::refreshNurturePlans, enabled = !state.nurtureRefreshing && state.items.isNotEmpty()) {
                        Text(if (state.nurtureRefreshing) "刷新中…" else "刷新全部")
                    }
                }
            }
            if (state.items.isEmpty()) {
                item("nurture-empty") {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("还没有正在养的书", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "在网络连载书的「书籍详情」或阅读器「更多」里设置养书目标，攒够章数后再一口气续读。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            val reached = state.items.filter { state.nurturePlans[it.id]?.isReached == true }
            val active = state.items.filter { state.nurturePlans[it.id]?.isReached != true }
            if (reached.isNotEmpty()) {
                item("nurture-reached-header") {
                    Text(
                        "已经养好",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 18.dp),
                    )
                }
                items(reached, key = { "nr-${it.id}" }) { card ->
                    Box(Modifier.padding(horizontal = 18.dp)) {
                        NurtureRow(card, state.nurturePlans[card.id]!!, vm, onOpenRecap, onManageNurture)
                    }
                }
            }
            if (active.isNotEmpty()) {
                item("nurture-active-header") {
                    Text(
                        "继续养着",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 18.dp),
                    )
                }
                items(active, key = { "na-${it.id}" }) { card ->
                    Box(Modifier.padding(horizontal = 18.dp)) {
                        NurtureRow(card, state.nurturePlans[card.id]!!, vm, onOpenRecap, onManageNurture)
                    }
                }
            }
            return@LazyColumn
        }
        if (state.items.isEmpty()) item {
            TextButton(
                onClick = { vm.clearFilters(); vm.closeSearch() },
                modifier = Modifier.padding(horizontal = 18.dp),
            ) { Text("没有符合条件的书 · 清除筛选") }
        }
        if (grid) {
            items(gridRows, key = { row -> "row-${row.first().id}" }) { row ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    row.forEach { card ->
                        val selected = card.id in state.selected
                        val modifier = Modifier.weight(1f).combinedClickable(
                            onClick = { if (state.selectionMode) vm.toggleSelection(card.id) else vm.open(card.id) },
                            onLongClick = { vm.beginSelection(card.id) },
                        )
                        Column(modifier) {
                            JacketImage(card, Modifier.fillMaxWidth().aspectRatio(100f / 145f))
                            Box(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(top = 6.dp)) { Caption(card, true) }
                                Box(Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-6).dp)) {
                                    if (state.selectionMode) {
                                        Checkbox(selected, { vm.toggleSelection(card.id) })
                                    } else {
                                        IconButton(onClick = { details(card.id) }) {
                                            Icon(Icons.Outlined.MoreHoriz, "${card.title}详情", Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        } else {
            items(state.items, key = { it.id }) { card ->
                val selected = card.id in state.selected
                val modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .combinedClickable(
                        onClick = { if (state.selectionMode) vm.toggleSelection(card.id) else vm.open(card.id) },
                        onLongClick = { vm.beginSelection(card.id) },
                    )
                Column(modifier) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        JacketImage(card, Modifier.size(64.dp, 92.dp))
                        Column(Modifier.weight(1f).padding(start = 14.dp, end = 6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = card.title,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                if (state.selectionMode) {
                                    Checkbox(selected, { vm.toggleSelection(card.id) })
                                } else {
                                    IconButton(onClick = { details(card.id) }) {
                                        Icon(Icons.Outlined.MoreHoriz, "${card.title}详情", Modifier.size(18.dp))
                                    }
                                }
                            }
                            Caption(card, false)
                        }
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Caption(card: ShelfCard, grid: Boolean) {
    val origin = when {
        !card.isRemote -> "本地"
        else -> card.cacheState.label
    }
    if (grid) {
        Text(
            text = card.title,
            modifier = Modifier.padding(end = 24.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.SemiBold,
        )
        val progress = when {
            !card.started -> "未读"
            card.finished -> "已读完"
            card.percent < .01f -> "在读"
            else -> "${(card.percent * 100).toInt()}%"
        }
        val meta = listOfNotNull(card.author?.takeIf { it.isNotBlank() }, progress).joinToString(" · ")
        val status = if (card.started && !card.finished) "$origin · ${card.chapterLabel}" else origin
        Text(
            text = meta,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = status,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    } else {
        val subtitle = listOfNotNull(card.author?.takeIf { it.isNotBlank() }, origin).joinToString(" · ")
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(10.dp))
        if (card.started && !card.finished) {
            val pctText = if (card.percent < 0.01f) "在读" else "${(card.percent * 100).toInt()}%"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = card.chapterLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = pctText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.height(6.dp))
            ThinProgress(
                progress = card.percent,
                height = 2.5.dp,
                color = MaterialTheme.colorScheme.onSurface,
                track = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Text(
                text = card.chapterLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NurtureRow(
    card: ShelfCard,
    plan: com.lektvo.reader.domain.nurture.BookNurturePlan,
    vm: BookshelfViewModel,
    onOpenRecap: (String) -> Unit,
    onManageNurture: (ShelfCard) -> Unit,
) {
    val kind = plan.targetKind
    val ratio: Float? = when (kind) {
        com.lektvo.reader.domain.nurture.NurtureTargetKind.CHAPTERS ->
            if (plan.targetValue > 0L) (plan.accumulatedChapters.toFloat() / plan.targetValue.toFloat()).coerceIn(0f, 1f) else null
        com.lektvo.reader.domain.nurture.NurtureTargetKind.CHARS ->
            if (plan.targetValue > 0L) (plan.accumulatedChars.toFloat() / plan.targetValue.toFloat()).coerceIn(0f, 1f) else null
        else -> null
    }
    val primaryNum = when {
        plan.startLost -> "需重新定位"
        kind == com.lektvo.reader.domain.nurture.NurtureTargetKind.CHAPTERS -> "${plan.accumulatedChapters}"
        kind == com.lektvo.reader.domain.nurture.NurtureTargetKind.DATE ->
            com.lektvo.reader.domain.nurture.NurtureProgressCalculator.localDateFromEpochDay(plan.targetValue).toString()
        kind == com.lektvo.reader.domain.nurture.NurtureTargetKind.CHARS -> "${plan.accumulatedChars / 10000} 万字"
        kind == com.lektvo.reader.domain.nurture.NurtureTargetKind.DURATION -> "${plan.accumulatedChapters} 章"
        else -> "${plan.accumulatedChapters} 章"
    }
    val targetSuffix = when {
        plan.startLost -> ""
        kind == com.lektvo.reader.domain.nurture.NurtureTargetKind.CHAPTERS -> " / ${plan.targetValue} 章"
        kind == com.lektvo.reader.domain.nurture.NurtureTargetKind.DATE -> " 目标日期 · 已攒 ${plan.accumulatedChapters} 章"
        kind == com.lektvo.reader.domain.nurture.NurtureTargetKind.CHARS -> " / ${plan.targetValue / 10000} 万字"
        kind == com.lektvo.reader.domain.nurture.NurtureTargetKind.DURATION -> " · 目标 ${plan.targetValue} 分钟"
        kind == com.lektvo.reader.domain.nurture.NurtureTargetKind.VOLUME_END -> " · 目标：${plan.targetVolumeName ?: "本卷结束"}"
        else -> " · 目标：全书完结"
    }
    val estimateText = when {
        plan.startLost -> "起始章节已不在目录中，请重新指定养书起点"
        plan.isReached -> "已达养书目标，可以回顾前情或开始续读"
        kind == com.lektvo.reader.domain.nurture.NurtureTargetKind.CHAPTERS ->
            "已攒 ${plan.accumulatedChapters} 章，距目标还差 ${plan.remainingChapters()} 章"
        else -> "已攒 ${plan.accumulatedChapters} 章"
    }
    val checkedAtText = (plan.lastSuccessAt ?: plan.lastCheckedAt)?.let { ts ->
        val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
        "上次检查 ${fmt.format(java.util.Date(ts))}"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onManageNurture(card) }
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            JacketImage(card, Modifier.size(64.dp, 92.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = primaryNum,
                        fontSize = if (kind == com.lektvo.reader.domain.nurture.NurtureTargetKind.CHAPTERS) 28.sp else 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (targetSuffix.isNotEmpty()) {
                        Text(
                            text = targetSuffix,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }
                }
                if (ratio != null) {
                    ThinProgress(
                        progress = ratio,
                        height = 3.dp,
                        color = if (plan.isReached) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
                        track = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        Text(
            text = estimateText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        plan.lastError?.let { reason ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "上次检查失败：$reason",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { vm.refreshNurtureBook(card.id) }) { Text("重试") }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = { onManageNurture(card) },
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.weight(1f),
            ) { Text("修改目标") }
            if (plan.isReached) {
                OutlinedButton(
                    onClick = { onOpenRecap(card.id) },
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.weight(1f),
                ) { Text("前情回顾") }
            }
            Button(
                onClick = { vm.open(card.id) },
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.weight(1f),
            ) { Text(if (plan.isReached) "开始阅读" else "提前开读") }
        }

        if (checkedAtText != null) {
            Text(
                text = checkedAtText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
    }
}
