package com.lektvo.reader.ui.bookshelf

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterAltOff
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.ShelfViewMode
import com.lektvo.reader.ui.common.BookCover
import com.lektvo.reader.ui.common.BookDetailSheet
import com.lektvo.reader.ui.common.CircleIconButton
import com.lektvo.reader.ui.common.EmptyState
import com.lektvo.reader.ui.common.ThinProgress
import com.lektvo.reader.ui.common.containerViewModel
import com.lektvo.reader.ui.common.sheetColorsOf
import com.lektvo.reader.ui.common.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelfScreen(
    onOpenBook: (String) -> Unit,
    onImport: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSources: () -> Unit = {},
    onManageCache: (String) -> Unit = {},
    onOpenSearch: () -> Unit = {},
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
                ShelfEvent.OpenSettings -> onOpenSettings()
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            if (!state.selectionMode && !state.searchActive && !state.isEmptyShelf) {
                ExtendedFloatingActionButton(
                    onClick = viewModel::requestImport,
                    shape = RoundedCornerShape(50),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("导入 TXT", style = MaterialTheme.typography.labelLarge) },
                )
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                state.selectionMode -> SelectionTopBar(
                    count = state.selected.size,
                    onClose = viewModel::exitSelection,
                    onSelectAll = viewModel::selectAll,
                    onDelete = viewModel::requestDeleteSelected,
                )
                state.searchActive -> SearchTopBar(
                    query = state.query,
                    onQueryChange = viewModel::setQuery,
                    onClose = viewModel::closeSearch,
                )
                else -> ShelfHeader(
                    total = state.totalBooks,
                    reading = state.counts[ShelfFilter.READING] ?: 0,
                    viewMode = state.viewMode,
                    onSearch = viewModel::toggleSearch,
                    onToggleView = {
                        viewModel.setViewMode(
                            if (state.viewMode == ShelfViewMode.GRID) ShelfViewMode.LIST else ShelfViewMode.GRID,
                        )
                    },
                    onSelectMode = { viewModel.beginSelection() },
                    onSettings = viewModel::requestSettings,
                    onOpenSources = onOpenSources,
                    onOpenSearch = onOpenSearch,
                )
            }

            if (!state.selectionMode) {
                if (state.searchActive) {
                    SearchSummary(count = state.items.size, query = state.query)
                } else {
                    FilterRow(state = state, viewModel = viewModel)
                }
            }

            ShelfContent(state = state, viewModel = viewModel, onImport = onImport)
        }
    }

    state.detail?.let { card ->
        BookDetailSheet(
            info = card.toInfo(),
            colors = sheetColorsOf(),
            onDismiss = viewModel::closeDetail,
            onRead = { viewModel.closeDetail(); viewModel.open(card.id) },
            onReadFromStart = { viewModel.closeDetail(); viewModel.openFromStart(card.id) },
            onEdit = { viewModel.startEdit(card) },
            onDelete = { viewModel.startDelete(card) },
            onManageCache = if (card.isRemote) {
                { viewModel.closeDetail(); onManageCache(card.id) }
            } else {
                null
            },
        )
    }

    state.editing?.let { card ->
        EditBookDialog(card = card, onDismiss = viewModel::cancelEdit, onSave = viewModel::saveEdit)
    }

    state.deleting?.let { card ->
        DeleteConfirmDialog(
            title = "删除《${card.title}》？",
            message = "将同时删除本地副本与阅读进度，源文件不受影响。",
            onConfirm = viewModel::confirmDelete,
            onDismiss = viewModel::cancelDelete,
        )
    }

    if (state.confirmDeleteSelected) {
        DeleteConfirmDialog(
            title = "删除选中的 ${state.selected.size} 本书？",
            message = "将同时删除它们的本地副本与阅读进度，源文件不受影响。",
            onConfirm = viewModel::confirmDeleteSelected,
            onDismiss = viewModel::cancelDeleteSelected,
        )
    }
}

// ---------------------------------------------------------------- 顶栏

@Composable
private fun ShelfHeader(
    total: Int,
    reading: Int,
    viewMode: ShelfViewMode,
    onSearch: () -> Unit,
    onToggleView: () -> Unit,
    onSelectMode: () -> Unit,
    onSettings: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenSearch: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.xl, end = Spacing.md, top = Spacing.md, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("书架", style = MaterialTheme.typography.displaySmall)
            Spacer(Modifier.height(Spacing.xxs))
            Text(
                text = if (total == 0) "本地书库" else "$total 本 · 在读 $reading 本",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        CircleIconButton(
            icon = Icons.Filled.Search,
            contentDescription = "搜索",
            onClick = onSearch,
        )
        Spacer(Modifier.width(Spacing.sm))
        CircleIconButton(
            icon = if (viewMode == ShelfViewMode.GRID) Icons.AutoMirrored.Filled.List else Icons.Filled.GridView,
            contentDescription = "切换视图",
            onClick = onToggleView,
        )
        Spacer(Modifier.width(Spacing.sm))
        Box {
            CircleIconButton(
                icon = Icons.Filled.MoreVert,
                contentDescription = "更多",
                onClick = { menuOpen = true },
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("多选") },
                    leadingIcon = { Icon(Icons.Filled.Checklist, contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        onSelectMode()
                    },
                )
                DropdownMenuItem(
                    text = { Text("搜书") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        onOpenSearch()
                    },
                )
                DropdownMenuItem(
                    text = { Text("书源") },
                    leadingIcon = { Icon(Icons.Filled.Cloud, contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        onOpenSources()
                    },
                )
                DropdownMenuItem(
                    text = { Text("设置") },
                    leadingIcon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        onSettings()
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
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
        TextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f),
            placeholder = { Text("搜索书名或作者") },
            singleLine = true,
            shape = RoundedCornerShape(50),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "清空")
                    }
                }
            },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun SearchSummary(count: Int, query: String) {
    Text(
        text = if (query.isBlank()) "全部 $count 本" else "找到 $count 本",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.sm),
    )
}

@Composable
private fun SelectionTopBar(
    count: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.sm, end = Spacing.sm, top = Spacing.sm, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.Filled.Close, contentDescription = "退出多选")
        }
        Text(
            text = if (count == 0) "选择书籍" else "已选 $count 本",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onSelectAll) { Text("全选") }
        IconButton(onClick = onDelete, enabled = count > 0) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = "删除所选",
                tint = if (count > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
            )
        }
    }
}

// ---------------------------------------------------------------- 筛选

@Composable
private fun FilterRow(state: BookshelfUiState, viewModel: BookshelfViewModel) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        ShelfFilter.entries.forEach { filter ->
            val count = state.counts[filter] ?: 0
            FilterChip(
                selected = state.filter == filter,
                onClick = { viewModel.setFilter(filter) },
                label = { Text("${filter.label} $count") },
                shape = RoundedCornerShape(50),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
        }
        Box {
            Surface(
                onClick = { menuOpen = true },
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.SwapVert, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(Spacing.xs))
                    Text(state.sort.label, style = MaterialTheme.typography.labelMedium)
                }
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                ShelfSort.entries.forEach { sort ->
                    DropdownMenuItem(
                        text = { Text(sort.label) },
                        leadingIcon = {
                            if (sort == state.sort) {
                                Icon(Icons.Filled.Check, contentDescription = null)
                            } else {
                                Spacer(Modifier.size(24.dp))
                            }
                        },
                        onClick = {
                            viewModel.setSort(sort)
                            menuOpen = false
                        },
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 内容

@Composable
private fun ShelfContent(
    state: BookshelfUiState,
    viewModel: BookshelfViewModel,
    onImport: () -> Unit,
) {
    when {
        state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }

        state.isEmptyShelf && !state.searchActive -> EmptyState(
            icon = Icons.Filled.AutoStories,
            title = "书架还是空的",
            description = "导入本地的 TXT 文件开始阅读。\n原文件不会被修改，副本保存在应用内。联网书源需要在「书源」里单独导入。",
            actionLabel = "导入第一本书",
            onAction = onImport,
            modifier = Modifier.fillMaxSize(),
        )

        state.items.isEmpty() && state.searchActive -> EmptyState(
            icon = Icons.Filled.Search,
            title = "没有找到「${state.query}」",
            description = "换个关键词试试，或检查书名与作者是否记错。",
            secondaryActionLabel = "退出搜索",
            onSecondaryAction = viewModel::closeSearch,
            modifier = Modifier.fillMaxSize(),
        )

        state.items.isEmpty() -> EmptyState(
            icon = Icons.Filled.FilterAltOff,
            title = "没有符合条件的书",
            description = "当前筛选下没有书籍。",
            secondaryActionLabel = "清除筛选",
            onSecondaryAction = viewModel::clearFilters,
            modifier = Modifier.fillMaxSize(),
        )

        state.viewMode == ShelfViewMode.GRID -> BookGrid(state, viewModel)
        else -> BookList(state, viewModel)
    }
}

@Composable
private fun BookGrid(state: BookshelfUiState, viewModel: BookshelfViewModel) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.sm, bottom = 112.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.xl),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (state.showContinueCard) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                val card = state.continueCard!!
                ContinueCard(card = card, onClick = { viewModel.open(card.id) })
            }
        }
        items(state.items, key = { it.id }) { card ->
            BookGridCard(
                card = card,
                selectionMode = state.selectionMode,
                selected = card.id in state.selected,
                onClick = {
                    if (state.selectionMode) viewModel.toggleSelection(card.id) else viewModel.open(card.id)
                },
                onLongClick = { viewModel.beginSelection(card.id) },
                onMenu = { viewModel.openDetail(card) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookGridCard(
    card: ShelfCard,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMenu: () -> Unit,
) {
    Column(
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f),
        ) {
            BookCover(
                title = card.title,
                modifier = Modifier.fillMaxSize(),
                corner = 12.dp,
            )
            if (selectionMode) {
                SelectionOverlay(selected = selected, corner = 12.dp)
            } else {
                CircleIconButton(
                    icon = Icons.Filled.MoreVert,
                    contentDescription = "更多",
                    onClick = onMenu,
                    size = 26.dp,
                    container = Color.Black.copy(alpha = 0.28f),
                    tint = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.xs),
                )
            }
            if (card.started) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color.Black.copy(alpha = 0.30f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(card.percent.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(Color.White.copy(alpha = 0.92f)),
                    )
                }
                if (card.isRemote) {
                    Surface(
                        modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.xs),
                        shape = RoundedCornerShape(6.dp),
                        color = Color.Black.copy(alpha = 0.48f),
                        contentColor = Color.White,
                    ) {
                        Text(
                            text = "源",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                }
                if (card.finished || card.percent >= 0.005f) {
                    Surface(
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = Spacing.sm, bottom = 10.dp),
                        shape = RoundedCornerShape(8.dp),
                        color = Color.Black.copy(alpha = 0.45f),
                        contentColor = Color.White,
                    ) {
                        Text(
                            text = if (card.finished) "读完" else "${(card.percent * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = card.title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = Spacing.xxs),
        )
        Text(
            text = listOfNotNull(
                card.author?.takeIf { it.isNotBlank() },
                card.chapterLabel,
                if (card.isRemote) "网络书" else null,
                card.cacheState.label.takeIf { it.isNotBlank() },
            ).joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = Spacing.xxs),
        )
    }
}

@Composable
private fun SelectionOverlay(selected: Boolean, corner: androidx.compose.ui.unit.Dp) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(corner))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
                else Color.Black.copy(alpha = 0.18f),
            )
            .border(
                width = if (selected) 3.dp else 0.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                shape = RoundedCornerShape(corner),
            ),
    ) {
        Surface(
            shape = CircleShape,
            color = if (selected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.42f),
            contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White,
            modifier = Modifier.align(Alignment.TopStart).padding(Spacing.sm).size(24.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (selected) {
                    Icon(Icons.Filled.Check, contentDescription = "已选", modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun BookList(state: BookshelfUiState, viewModel: BookshelfViewModel) {
    LazyColumn(
        contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.sm, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (state.showContinueCard) {
            item {
                val card = state.continueCard!!
                ContinueCard(card = card, onClick = { viewModel.open(card.id) })
            }
        }
        items(state.items, key = { it.id }) { card ->
            BookListCard(
                card = card,
                selectionMode = state.selectionMode,
                selected = card.id in state.selected,
                onClick = {
                    if (state.selectionMode) viewModel.toggleSelection(card.id) else viewModel.open(card.id)
                },
                onLongClick = { viewModel.beginSelection(card.id) },
                onMenu = { viewModel.openDetail(card) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookListCard(
    card: ShelfCard,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMenu: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(
            modifier = Modifier.padding(start = Spacing.md, end = Spacing.xs, top = Spacing.md, bottom = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCover(
                title = card.title,
                modifier = Modifier.size(width = 52.dp, height = 72.dp),
                corner = 10.dp,
            )
            Spacer(Modifier.width(Spacing.lg))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Spacing.xxs))
                Text(
                    text = card.author ?: "未知作者",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Spacing.sm))
                if (card.started) {
                    ThinProgress(
                        progress = card.percent,
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        track = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                    Spacer(Modifier.height(Spacing.xs))
                }
                Text(
                    text = buildList {
                        add(
                            if (card.started) {
                                "${card.chapterLabel} · ${(card.percent * 100).toInt()}%"
                            } else {
                                card.chapterLabel
                            },
                        )
                        if (card.isRemote) add("网络书")
                        card.cacheState.label.takeIf { it.isNotBlank() }?.let { add(it) }
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (selectionMode) {
                Surface(
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.outline,
                    border = if (selected) null else androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.size(24.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (selected) Icon(Icons.Filled.Check, contentDescription = "已选", modifier = Modifier.size(16.dp))
                    }
                }
                Spacer(Modifier.width(Spacing.md))
            } else {
                IconButton(onClick = onMenu) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "更多")
                }
            }
        }
    }
}

@Composable
private fun ContinueCard(card: ShelfCard, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCover(
                title = card.title,
                modifier = Modifier.size(width = 60.dp, height = 84.dp),
                corner = 12.dp,
            )
            Spacer(Modifier.width(Spacing.lg))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "继续阅读",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(Spacing.xxs))
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Spacing.xxs))
                Text(
                    text = listOfNotNull(card.author?.takeIf { it.isNotBlank() }, card.chapterLabel)
                        .joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Spacing.sm))
                ThinProgress(
                    progress = card.percent,
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    track = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            }
            Spacer(Modifier.width(Spacing.md))
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "继续阅读", modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 对话框

@Composable
private fun EditBookDialog(card: ShelfCard, onDismiss: () -> Unit, onSave: (String, String?) -> Unit) {
    var title by remember(card.id) { mutableStateOf(card.title) }
    var author by remember(card.id) { mutableStateOf(card.author.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑书籍信息") },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("书名") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
                Spacer(Modifier.height(Spacing.md))
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it },
                    label = { Text("作者") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank(), onClick = { onSave(title, author) }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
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
