package com.lektvo.reader.ui.bookshelf

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterAltOff
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.ShelfViewMode
import com.lektvo.reader.domain.model.BookCacheState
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
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                state.selectionMode -> SelectionTopBar(
                    count = state.selected.size,
                    allSelected = state.items.isNotEmpty() && state.selected.size >= state.items.size,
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

                else -> ShelfHeader(
                    total = state.totalBooks,
                    reading = state.counts[ShelfFilter.READING] ?: 0,
                    viewMode = state.viewMode,
                    onImport = viewModel::requestImport,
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

            if (!state.selectionMode && !state.isEmptyShelf) {
                if (state.searchActive) {
                    SearchSummary(count = state.items.size, query = state.query)
                } else {
                    FilterRow(state = state, viewModel = viewModel)
                }
            }

            ShelfContent(
                state = state,
                viewModel = viewModel,
                onImport = onImport,
                onOpenSources = onOpenSources,
            )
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
        EditBookDialog(
            card = card,
            onDismiss = viewModel::cancelEdit,
            onSave = viewModel::saveEdit,
            onPickCover = { uri -> viewModel.setCustomCover(card.id, uri) },
            onClearCover = { viewModel.clearCover(card.id) },
        )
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
    onImport: () -> Unit,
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
            .padding(start = Spacing.xl, end = Spacing.lg, top = Spacing.md, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "书架",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(Spacing.xxs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (total > 0) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = if (total == 0) "本地书库 · 离线优先" else "共 $total 本 · 在读 $reading 本",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(Spacing.sm))
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeaderPillAction(
                    icon = Icons.Filled.Search,
                    contentDescription = "搜索",
                    onClick = onSearch,
                )
                HeaderPillAction(
                    icon = if (viewMode == ShelfViewMode.GRID) Icons.AutoMirrored.Filled.List else Icons.Filled.GridView,
                    contentDescription = "切换视图",
                    onClick = onToggleView,
                )
                HeaderPillAction(
                    icon = Icons.Filled.Add,
                    contentDescription = "导入 TXT",
                    onClick = onImport,
                )
                Box {
                    HeaderPillAction(
                        icon = Icons.Filled.MoreVert,
                        contentDescription = "更多",
                        onClick = { menuOpen = true },
                    )
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("批量管理") },
                            leadingIcon = { Icon(Icons.Filled.Checklist, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onSelectMode()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("书源搜书") },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onOpenSearch()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("书源与订阅") },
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
    }
}

@Composable
private fun HeaderPillAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(19.dp),
        )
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

// ---------------------------------------------------------------- 筛选与排序

@Composable
private fun FilterRow(state: BookshelfUiState, viewModel: BookshelfViewModel) {
    var menuOpen by remember { mutableStateOf(false) }
    val displayFilters = remember {
        listOf(ShelfFilter.ALL, ShelfFilter.READING, ShelfFilter.UNSTARTED, ShelfFilter.FINISHED)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.sm, bottom = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            displayFilters.forEach { filter ->
                val selected = state.filter == filter
                val count = state.counts[filter] ?: 0
                Surface(
                    onClick = { viewModel.setFilter(filter) },
                    shape = RoundedCornerShape(50),
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    contentColor = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = filter.label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                        )
                        Text(
                            text = "$count",
                            style = MaterialTheme.typography.labelSmall,
                            color = (if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                                .copy(alpha = if (selected) 0.90f else 0.72f),
                        )
                    }
                }
            }
        }

        Box {
            Surface(
                onClick = { menuOpen = true },
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.SwapVert, contentDescription = null, modifier = Modifier.size(14.dp))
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
    onOpenSources: () -> Unit,
) {
    when {
        state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }

        state.isEmptyShelf && !state.searchActive -> EmptyState(
            icon = Icons.Filled.AutoStories,
            title = "书架还是空的",
            description = "导入本地 TXT 文件即可开始沉浸阅读。\n原文件不会被修改，副本安全保存在应用内。\n联网书源可在「书源与订阅」中按需导入。",
            actionLabel = "导入第一本书",
            onAction = onImport,
            secondaryActionLabel = "管理联网书源",
            onSecondaryAction = onOpenSources,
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
        contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.xs, bottom = Spacing.xxl),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.xl),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (state.showContinueCard) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                val card = state.continueCard!!
                Column {
                    ContinueCard(card = card, onClick = { viewModel.open(card.id) })
                    Spacer(Modifier.height(Spacing.xl))
                    ShelfSectionHeader(count = state.items.size)
                }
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

@Composable
private fun ShelfSectionHeader(count: Int) {
    Text(
        text = "全部藏书 ($count)",
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.xxs),
    )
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
    val coverCorner = 10.dp
    val coverShape = bookCoverShape(coverCorner)

    Column(
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.71f),
        ) {
            BookCover(
                title = card.title,
                modifier = Modifier.fillMaxSize(),
                corner = coverCorner,
                elevation = 6.dp,
                bookId = card.id,
                coverUrl = card.coverUrl,
                sourceId = card.sourceId,
                sourceBookUrl = card.sourceBookUrl,
            )

            // 封面上的叠加元素裁切到与精装书相同的形状
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(coverShape),
            ) {
                // 左上角：网络书来源与缓存状态色点（未读也显示，与右上角菜单彻底分离）
                if (card.isRemote && !selectionMode) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = 11.dp, top = 6.dp),
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xFF10140F).copy(alpha = 0.58f),
                        contentColor = Color.White,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(cacheDotColor(card.cacheState)),
                            )
                            Text(
                                text = "源",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    lineHeight = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    }
                }

                // 右上角：更多菜单按钮
                if (!selectionMode) {
                    CircleIconButton(
                        icon = Icons.Filled.MoreVert,
                        contentDescription = "更多",
                        onClick = onMenu,
                        size = 24.dp,
                        container = Color(0xFF10140F).copy(alpha = 0.34f),
                        tint = Color.White,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp),
                    )
                }

                // 底部：柔和渐变遮罩 + 百分比 + 细进度条（仅在已开始阅读时展示）
                if (card.started) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color(0xFF0C100D).copy(alpha = 0.64f),
                                    ),
                                ),
                            )
                            .padding(start = 12.dp, end = 8.dp, top = 16.dp, bottom = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (card.finished || card.percent >= 0.005f) {
                            Text(
                                text = if (card.finished) "已读完" else "${(card.percent * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    lineHeight = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = Color.White.copy(alpha = 0.94f),
                                modifier = Modifier.align(Alignment.End),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.28f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(card.percent.coerceIn(0f, 1f))
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White.copy(alpha = 0.95f)),
                            )
                        }
                    }
                }

                if (selectionMode) {
                    SelectionOverlay(selected = selected, shape = coverShape)
                }
            }
        }

        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = card.title,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                lineHeight = 18.sp,
            ),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = Spacing.xxs),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = gridMetaText(card),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = Spacing.xxs),
        )
    }
}

private fun gridMetaText(card: ShelfCard): String {
    val author = card.author?.takeIf { it.isNotBlank() }
    return when {
        !card.started -> listOfNotNull(
            author,
            card.chapterLabel,
            if (card.isRemote) card.cacheState.label.takeIf { it.isNotBlank() } else null,
        ).joinToString(" · ")

        card.isRemote -> listOfNotNull(
            card.chapterLabel,
            card.cacheState.label.takeIf { it.isNotBlank() },
        ).joinToString(" · ")

        else -> author ?: card.chapterLabel
    }
}

@Composable
private fun SelectionOverlay(selected: Boolean, shape: Shape) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                else Color(0xFF10140F).copy(alpha = 0.22f),
            )
            .border(
                width = if (selected) 2.5.dp else 0.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                shape = shape,
            ),
    ) {
        Surface(
            shape = CircleShape,
            color = if (selected) MaterialTheme.colorScheme.primary else Color(0xFF10140F).copy(alpha = 0.38f),
            contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White,
            border = if (selected) null else BorderStroke(1.5.dp, Color.White.copy(alpha = 0.85f)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 11.dp, top = 7.dp)
                .size(22.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (selected) {
                    Icon(Icons.Filled.Check, contentDescription = "已选", modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
private fun BookList(state: BookshelfUiState, viewModel: BookshelfViewModel) {
    LazyColumn(
        contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.xs, bottom = Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (state.showContinueCard) {
            item {
                val card = state.continueCard!!
                Column {
                    ContinueCard(card = card, onClick = { viewModel.open(card.id) })
                    Spacer(Modifier.height(Spacing.xl))
                    ShelfSectionHeader(count = state.items.size)
                    Spacer(Modifier.height(Spacing.xs))
                }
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
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            },
        ),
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
                modifier = Modifier.size(width = 52.dp, height = 74.dp),
                corner = 8.dp,
                elevation = 4.dp,
                bookId = card.id,
                coverUrl = card.coverUrl,
                sourceId = card.sourceId,
                sourceBookUrl = card.sourceBookUrl,
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = card.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    SourceTagPill(card = card)
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = listOfNotNull(
                        card.author?.takeIf { it.isNotBlank() } ?: "未知作者",
                        card.chapterLabel,
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (card.started) {
                    Spacer(Modifier.height(9.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        ThinProgress(
                            progress = card.percent,
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.primary,
                            track = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                        Text(
                            text = if (card.finished) "100%" else "${(card.percent * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (selectionMode) {
                Surface(
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.outline,
                    border = if (selected) null else BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.size(22.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (selected) {
                            Icon(Icons.Filled.Check, contentDescription = "已选", modifier = Modifier.size(14.dp))
                        }
                    }
                }
                Spacer(Modifier.width(Spacing.md))
            } else {
                IconButton(onClick = onMenu) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = "更多",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceTagPill(card: ShelfCard) {
    val (bg, fg, text) = if (!card.isRemote) {
        Triple(
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "本地",
        )
    } else {
        when (card.cacheState) {
            BookCacheState.FULL -> Triple(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.onPrimaryContainer,
                card.cacheState.label,
            )

            BookCacheState.PARTIAL -> Triple(
                MaterialTheme.colorScheme.secondaryContainer,
                MaterialTheme.colorScheme.onSecondaryContainer,
                card.cacheState.label,
            )

            BookCacheState.SOURCE_MISSING -> Triple(
                MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                MaterialTheme.colorScheme.error,
                card.cacheState.label,
            )

            else -> Triple(
                MaterialTheme.colorScheme.surfaceContainerHigh,
                MaterialTheme.colorScheme.onSurfaceVariant,
                card.cacheState.label.ifBlank { "网络书" },
            )
        }
    }

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bg,
        contentColor = fg,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (card.isRemote) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(cacheDotColor(card.cacheState)),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
    }
}

@Composable
private fun ContinueCard(card: ShelfCard, onClick: () -> Unit) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val shape = RoundedCornerShape(24.dp)

    // 浅色下用深邃鼠尾草绿形成反色主视觉；深色下用抬升的松烟绿保持克制层次
    val bgStart = if (isDark) Color(0xFF233A30) else Color(0xFF315748)
    val bgEnd = if (isDark) Color(0xFF172720) else Color(0xFF1E3A2F)
    val borderColor = if (isDark) Color(0xFFA9D4BB).copy(alpha = 0.22f) else Color.White.copy(alpha = 0.14f)
    val titleColor = Color(0xFFF7F4EC)
    val mutedColor = Color(0xFFD2E2D8).copy(alpha = 0.84f)
    val accentColor = Color(0xFFB4DFC5)
    val ribbonTop = if (isDark) Color(0xFFD6A47E) else Color(0xFFC9936B)
    val ribbonBottom = if (isDark) Color(0xFFB6815B) else Color(0xFFA66F49)
    val ctaBg = if (isDark) Color(0xFFA9D4BB) else Color(0xFFF6F3EB)
    val ctaFg = if (isDark) Color(0xFF0F281D) else Color(0xFF1F3D31)

    val relativeTime = remember(card.lastOpenedAt) { formatRelativeTime(card.lastOpenedAt) }
    val pct = (card.percent * 100).toInt().coerceIn(0, 100)

    Surface(
        onClick = onClick,
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 10.dp,
                shape = shape,
                ambientColor = Color(0xFF13261E).copy(alpha = 0.26f),
                spotColor = Color(0xFF13261E).copy(alpha = 0.34f),
            )
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(bgStart, bgEnd),
                    start = Offset(0f, 0f),
                    end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
                ),
            ),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // 背景柔光装饰
            Canvas(modifier = Modifier.matchParentSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(size.width * 0.92f, size.height * 0.08f),
                        radius = size.minDimension * 0.95f,
                    ),
                    radius = size.minDimension * 0.95f,
                    center = Offset(size.width * 0.92f, size.height * 0.08f),
                )
                drawCircle(
                    color = Color.Black.copy(alpha = 0.12f),
                    radius = size.minDimension * 0.65f,
                    center = Offset(size.width * 0.05f, size.height * 1.05f),
                )
            }

            // 右上角丝带书签装饰（燕尾切口）
            Canvas(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 20.dp)
                    .size(width = 20.dp, height = 32.dp),
            ) {
                val w = size.width
                val h = size.height
                val notch = 7.dp.toPx()
                val ribbonPath = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(w, 0f)
                    lineTo(w, h)
                    lineTo(w * 0.5f, h - notch)
                    lineTo(0f, h)
                    close()
                }
                drawPath(
                    path = ribbonPath,
                    brush = Brush.verticalGradient(listOf(ribbonTop, ribbonBottom)),
                )
                // 顶部折痕暗线
                drawLine(
                    color = Color.Black.copy(alpha = 0.18f),
                    start = Offset(0f, 1.dp.toPx()),
                    end = Offset(w, 1.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BookCover(
                    title = card.title,
                    modifier = Modifier.size(width = 78.dp, height = 112.dp),
                    corner = 10.dp,
                    elevation = 10.dp,
                    bookId = card.id,
                    coverUrl = card.coverUrl,
                    sourceId = card.sourceId,
                    sourceBookUrl = card.sourceBookUrl,
                )
                Spacer(Modifier.width(Spacing.lg))
                Column(modifier = Modifier.weight(1f)) {
                    // 顶部眉标：为右上角书签留出间距
                    Row(
                        modifier = Modifier.padding(end = 28.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(ribbonTop),
                        )
                        Text(
                            text = "最近在读",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = accentColor,
                        )
                        if (relativeTime != null) {
                            Text(
                                text = "· $relativeTime",
                                style = MaterialTheme.typography.labelSmall,
                                color = mutedColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = card.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = 24.dp),
                    )

                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = listOfNotNull(
                            card.author?.takeIf { it.isNotBlank() },
                            card.chapterLabel,
                            if (card.isRemote) card.cacheState.label.takeIf { it.isNotBlank() } else null,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = mutedColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Spacer(Modifier.height(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        ThinProgress(
                            progress = card.percent,
                            modifier = Modifier.weight(1f),
                            color = titleColor.copy(alpha = 0.92f),
                            track = Color.White.copy(alpha = 0.18f),
                            height = 4.dp,
                        )
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = accentColor,
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (card.chapterCount > 0) "共 ${card.chapterCount} 章" else "轻触续读",
                            style = MaterialTheme.typography.labelSmall,
                            color = mutedColor.copy(alpha = 0.78f),
                            maxLines = 1,
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = ctaBg,
                            contentColor = ctaFg,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "继续阅读",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun bookCoverShape(corner: Dp): Shape {
    val spineCorner = (corner * 0.4f).coerceAtLeast(3.dp)
    return RoundedCornerShape(
        topStart = spineCorner,
        bottomStart = spineCorner,
        topEnd = corner,
        bottomEnd = corner,
    )
}

private fun cacheDotColor(state: BookCacheState): Color = when (state) {
    BookCacheState.FULL -> Color(0xFF8CE0B0)
    BookCacheState.PARTIAL -> Color(0xFFF0C475)
    BookCacheState.SOURCE_MISSING -> Color(0xFFF28B82)
    else -> Color(0xFFCBD2CD)
}

private fun formatRelativeTime(timestamp: Long?): String? {
    if (timestamp == null || timestamp <= 0L) return null
    val diffMs = (System.currentTimeMillis() - timestamp).coerceAtLeast(0L)
    val minutes = diffMs / 60_000L
    val hours = minutes / 60L
    val days = hours / 24L
    return when {
        minutes < 2 -> "刚刚"
        minutes < 60 -> "${minutes}分钟前"
        hours < 24 -> "${hours}小时前"
        days == 1L -> "昨天"
        days < 7 -> "${days}天前"
        days < 30 -> "${days / 7}周前"
        else -> "${days / 30}个月前"
    }
}

// ---------------------------------------------------------------- 对话框

@Composable
private fun EditBookDialog(
    card: ShelfCard,
    onDismiss: () -> Unit,
    onSave: (String, String?) -> Unit,
    onPickCover: (android.net.Uri) -> Unit,
    onClearCover: () -> Unit,
) {
    var title by remember(card.id) { mutableStateOf(card.title) }
    var author by remember(card.id) { mutableStateOf(card.author.orEmpty()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onPickCover(uri)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑书籍信息") },
        text = {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    BookCover(
                        title = title.ifBlank { card.title },
                        modifier = Modifier.size(width = 54.dp, height = 76.dp),
                        corner = 8.dp,
                        elevation = 4.dp,
                        bookId = card.id,
                        coverUrl = card.coverUrl,
                        sourceId = card.sourceId,
                        sourceBookUrl = card.sourceBookUrl,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Surface(
                            onClick = { picker.launch("image/*") },
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ) {
                            Text(
                                text = "从相册选封面",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = Spacing.md, vertical = 6.dp),
                            )
                        }
                        TextButton(
                            onClick = onClearCover,
                            contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = 0.dp),
                        ) {
                            Text(
                                text = "恢复默认封面",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(Spacing.lg))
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
