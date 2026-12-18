package com.lektvo.reader.ui.bookshelf

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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

    // 系统返回键先退搜索 / 多选，而不是直接退出应用
    BackHandler(enabled = state.searchActive || state.selectionMode) {
        when {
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
        contentWindowInsets = WindowInsets.statusBars,
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            val singleRemote = state.singleSelectedRemoteBook
            var nurtureTarget by remember { mutableStateOf<ShelfCard?>(null) }
            when {
                state.selectionMode -> SelectionTopBar(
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

                state.searchActive -> SearchTopBar(
                    query = state.query,
                    onQueryChange = viewModel::setQuery,
                    onClose = viewModel::closeSearch,
                )

            else -> ShelfHeader(viewModel, onOpenSources)
            }
            if (state.searchActive) SearchSummary(state.items.size, state.query)
            when {
                state.loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                state.isEmptyShelf && !state.searchActive -> EmptyState(
                    icon = Icons.Filled.AutoStories,
                    title = "书架还是空的",
                    description = "导入本地 TXT 开始阅读，原文件会保留在原处。",
                    actionLabel = "导入第一本书",
                    onAction = onImport,
                    secondaryActionLabel = "管理联网书源",
                    onSecondaryAction = onOpenSources,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> Library(state, viewModel, onDetails, onOpenRecap, onManageNurture = { nurtureTarget = it })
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
private fun ShelfHeader(vm: BookshelfViewModel, sources: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(start = 20.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("书架", style = MaterialTheme.typography.displaySmall)
        Text("藏", Modifier.padding(start = 8.dp).background(Clay, RoundedCornerShape(2.dp)).padding(2.dp),
            color = Color.White, fontFamily = PaperSerif, fontSize = 11.sp, lineHeight = 12.sp)
        Spacer(Modifier.weight(1f))
        IconButton(onClick = vm::toggleSearch) { Icon(Icons.Outlined.Search, "搜索书架") }
        IconButton(onClick = vm::requestImport) { Icon(Icons.Outlined.Add, "导入 TXT") }
        Box {
            IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreHoriz, "更多") }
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
private fun ContinueReading(state: BookshelfUiState, vm: BookshelfViewModel, onOpenRecap: (String) -> Unit) {
    if (state.reading.isEmpty()) return
    val pager = rememberPagerState(initialPage = state.reading.indexOf(state.continueCard).coerceIn(0, state.reading.lastIndex)) {
        state.reading.size
    }
    LaunchedEffect(pager.settledPage, state.reading) {
        state.reading.getOrNull(pager.settledPage)?.let { vm.focus(it.id) }
    }
    HorizontalPager(pager, key = { state.reading.getOrNull(it)?.id ?: "empty-$it" }) { index ->
        val card = state.reading.getOrNull(index) ?: return@HorizontalPager
        var tint by remember(card.id) { mutableStateOf(Sage40) }
        var chapter by remember(card) { mutableStateOf(card.chapterLabel) }
        LaunchedEffect(card) { chapter = vm.chapterName(card) }
        Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { vm.open(card.id) }) {
            PaperScene(false, tint, Modifier.matchParentSize())
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                JacketImage(card, Modifier.width(96.dp).aspectRatio(144f / 210)) { tint = it }
                Column(Modifier.padding(start = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(card.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    card.author?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1) }
                    Text(chapter, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = { vm.open(card.id) },
                            shape = MaterialTheme.shapes.small,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text("继续阅读", fontSize = 13.sp, maxLines = 1, softWrap = false)
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.padding(start = 4.dp).size(14.dp))
                        }
                        Surface(
                            onClick = { onOpenRecap(card.id) },
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                        ) {
                            Text(
                                "前情回顾",
                                fontSize = 13.sp,
                                maxLines = 1,
                                softWrap = false,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                            )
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
) {
    val grid = state.viewMode == ShelfViewMode.GRID
    LazyVerticalGrid(GridCells.Fixed(if (grid) 3 else 1), contentPadding = PaddingValues(20.dp, 4.dp, 20.dp, 20.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.showContinueCard) item("reading", span = { GridItemSpan(maxLineSpan) }) { ContinueReading(state, vm, onOpenRecap) }
        if (state.filter == ShelfFilter.ALL && !state.selectionMode && !state.searchActive && state.reachedNurtureCount > 0) {
            item("nurture-summary", span = { GridItemSpan(maxLineSpan) }) {
                Surface(
                    modifier = Modifier.fillMaxWidth().clickable { vm.setFilter(ShelfFilter.NURTURING) },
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
        if (!state.selectionMode && !state.searchActive) item("filters", span = { GridItemSpan(maxLineSpan) }) { Filters(state, vm) }
        if (state.filter == ShelfFilter.NURTURING) {
            item("nurture-toolbar", span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (state.items.isEmpty()) "暂无养书计划" else "共 ${state.items.size} 本在养",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = vm::refreshNurturePlans, enabled = !state.nurtureRefreshing && state.items.isNotEmpty()) {
                        Text(if (state.nurtureRefreshing) "刷新中…" else "刷新全部")
                    }
                }
            }
            if (state.items.isEmpty()) {
                item("nurture-empty", span = { GridItemSpan(maxLineSpan) }) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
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
                item("nurture-reached-header", span = { GridItemSpan(maxLineSpan) }) {
                    Text("已经养好", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                items(reached, key = { "nr-${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { card ->
                    NurtureRow(card, state.nurturePlans[card.id]!!, vm, onOpenRecap, onManageNurture)
                }
            }
            if (active.isNotEmpty()) {
                item("nurture-active-header", span = { GridItemSpan(maxLineSpan) }) {
                    Text("继续养着", style = MaterialTheme.typography.titleMedium)
                }
                items(active, key = { "na-${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { card ->
                    NurtureRow(card, state.nurturePlans[card.id]!!, vm, onOpenRecap, onManageNurture)
                }
            }
            return@LazyVerticalGrid
        }
        if (state.items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            TextButton(onClick = { vm.clearFilters(); vm.closeSearch() }) { Text("没有符合条件的书 · 清除筛选") }
        }
        items(state.items, key = { it.id }) { card ->
            val selected = card.id in state.selected
            val modifier = Modifier.fillMaxWidth().combinedClickable(
                onClick = { if (state.selectionMode) vm.toggleSelection(card.id) else vm.open(card.id) },
                onLongClick = { vm.beginSelection(card.id) },
            )
            val action: @Composable () -> Unit = {
                if (state.selectionMode) Checkbox(selected, { vm.toggleSelection(card.id) })
                else IconButton(onClick = { details(card.id) }) { Icon(Icons.Outlined.MoreHoriz, "${card.title}详情", Modifier.size(18.dp)) }
            }
            if (grid) {
                Column(modifier) {
                    JacketImage(card, Modifier.fillMaxWidth().aspectRatio(144f / 210))
                    Box(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(top = 6.dp)) { Caption(card, true) }
                        Box(Modifier.align(Alignment.TopEnd).offset(x = 13.dp, y = (-8).dp)) { action() }
                    }
                }
            } else {
                Row(modifier, verticalAlignment = Alignment.CenterVertically) {
                    JacketImage(card, Modifier.size(62.dp, 90.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Caption(card, false) }
                    action()
                }
            }
        }
    }
}

@Composable
private fun Caption(card: ShelfCard, grid: Boolean) {
    Text(card.title, Modifier.padding(end = if (grid) 23.dp else 0.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
        fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    val progress = when {
        !card.started || card.finished -> card.chapterLabel
        card.percent < .01f -> "在读"
        else -> "${(card.percent * 100).toInt()}%"
    }
    val meta = listOfNotNull(card.author, progress).joinToString(" · ")
    val origin = when {
        !card.isRemote -> "本地"
        grid -> card.cacheState.label
        else -> "网络 · ${card.cacheState.label}"
    }
    val status = if (card.started && !card.finished) "$origin · ${card.chapterLabel}" else origin
    Text(
        meta,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Text(
        status,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun NurtureRow(
    card: ShelfCard,
    plan: com.lektvo.reader.domain.nurture.BookNurturePlan,
    vm: BookshelfViewModel,
    onOpenRecap: (String) -> Unit,
    onManageNurture: (ShelfCard) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable { onManageNurture(card) },
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(card.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                val summary = when {
                    plan.startLost -> "需重新定位"
                    plan.isReached -> "已攒 ${plan.accumulatedChapters} 章"
                    plan.targetKind == com.lektvo.reader.domain.nurture.NurtureTargetKind.CHAPTERS ->
                        "${plan.accumulatedChapters} / ${plan.targetValue} 章"
                    else -> "已攒 ${plan.accumulatedChapters} 章"
                }
                Text(
                    summary,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (plan.isReached) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            plan.lastError?.let {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "上次检查失败",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = { vm.refreshNurtureBook(card.id) }) {
                        Text("重试")
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (plan.isReached) {
                    TextButton(onClick = { onOpenRecap(card.id) }) { Text("前情回顾") }
                    TextButton(onClick = { vm.open(card.id) }) { Text("开始阅读") }
                }
                TextButton(onClick = { onManageNurture(card) }) { Text("管理目标") }
            }
        }
    }
}
