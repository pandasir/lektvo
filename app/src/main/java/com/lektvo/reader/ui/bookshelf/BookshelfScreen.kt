package com.lektvo.reader.ui.bookshelf

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.ShelfViewMode
import com.lektvo.reader.ui.common.containerViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelfScreen(
    onOpenBook: (String) -> Unit,
    onImport: () -> Unit,
    viewModel: BookshelfViewModel = containerViewModel { BookshelfViewModel(it) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is ShelfEvent.OpenBook -> onOpenBook(event.bookId)
                ShelfEvent.OpenImport -> onImport()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("书架", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "${state.items.size} 本",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        viewModel.setViewMode(
                            if (state.viewMode == ShelfViewMode.GRID) ShelfViewMode.LIST else ShelfViewMode.GRID,
                        )
                    }) {
                        Icon(
                            imageVector = if (state.viewMode == ShelfViewMode.GRID) {
                                Icons.AutoMirrored.Filled.List
                            } else {
                                Icons.Filled.GridView
                            },
                            contentDescription = "切换视图",
                        )
                    }
                    IconButton(onClick = viewModel::toggleSearch) {
                        Icon(Icons.Filled.Search, contentDescription = "搜索")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = viewModel::requestImport,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("导入 TXT") },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (state.searchActive) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::setQuery,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    placeholder = { Text("搜索书名或作者") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = viewModel::toggleSearch) {
                            Icon(Icons.Filled.Close, contentDescription = "关闭搜索")
                        }
                    },
                )
            }
            FilterRow(state = state, viewModel = viewModel)

            when {
                state.isEmpty && !state.emptyBecauseFilter -> EmptyShelf(onImport)
                state.isEmpty -> EmptyFilterHint()
                state.viewMode == ShelfViewMode.GRID -> BookGrid(state, viewModel)
                else -> BookList(state, viewModel)
            }
        }
    }

    state.editing?.let { card ->
        EditBookDialog(card = card, onDismiss = viewModel::cancelEdit, onSave = viewModel::saveEdit)
    }
    state.deleting?.let { card ->
        AlertDialog(
            onDismissRequest = viewModel::cancelDelete,
            title = { Text("删除《${card.title}》？") },
            text = { Text("将同时删除本地副本与阅读进度，源文件不受影响。") },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDelete) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = viewModel::cancelDelete) { Text("取消") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterRow(state: BookshelfUiState, viewModel: BookshelfViewModel) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShelfFilter.entries.forEach { filter ->
            FilterChip(
                selected = state.filter == filter,
                onClick = { viewModel.setFilter(filter) },
                label = { Text(filter.label) },
                modifier = Modifier.padding(end = 6.dp),
            )
        }
        Spacer(Modifier.width(4.dp))
        Box {
            AssistChip(
                onClick = { menuOpen = true },
                label = { Text(state.sort.label) },
                colors = AssistChipDefaults.assistChipColors(),
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                ShelfSort.entries.forEach { sort ->
                    DropdownMenuItem(
                        text = { Text(sort.label) },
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

@Composable
private fun BookGrid(state: BookshelfUiState, viewModel: BookshelfViewModel) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(state.items, key = { it.id }) { card ->
            BookGridCard(
                card = card,
                onClick = { viewModel.open(card.id) },
                onLongClick = { viewModel.startEdit(card) },
            )
        }
    }
}

@Composable
private fun BookGridCard(card: ShelfCard, onClick: () -> Unit, onLongClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(2.dp),
    ) {
        CoverPlaceholder(title = card.title, modifier = Modifier.fillMaxWidth().aspectRatio(0.72f))
        Spacer(Modifier.height(6.dp))
        Text(
            text = card.title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = card.chapterLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        if (card.started && !card.finished) {
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { card.percent },
                modifier = Modifier.fillMaxWidth().height(2.dp),
            )
        }
        TextButton(onClick = onLongClick, modifier = Modifier.height(28.dp)) {
            Text("更多", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun BookList(state: BookshelfUiState, viewModel: BookshelfViewModel) {
    LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(state.items, key = { it.id }) { card ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().clickable { viewModel.open(card.id) },
            ) {
                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CoverPlaceholder(
                        title = card.title,
                        modifier = Modifier.size(width = 44.dp, height = 60.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(card.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = card.author ?: "未知作者",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = card.chapterLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { viewModel.startEdit(card) }) { Text("编辑") }
                    TextButton(onClick = { viewModel.startDelete(card) }) { Text("删除") }
                }
            }
        }
    }
}

@Composable
fun CoverPlaceholder(title: String, modifier: Modifier = Modifier) {
    val palette = listOf(
        Color(0xFF5E7C6B),
        Color(0xFF8A6E5A),
        Color(0xFF6B7280),
        Color(0xFF7A6B8A),
        Color(0xFF5C7570),
        Color(0xFF8A7A52),
    )
    val color = palette[(title.hashCode().absoluteValue) % palette.size]
    Box(
        modifier = modifier.clip(RoundedCornerShape(8.dp)).background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title.take(1),
            style = MaterialTheme.typography.headlineMedium,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
    }
}

private val Int.absoluteValue: Int get() = if (this == Int.MIN_VALUE) 0 else kotlin.math.abs(this)

@Composable
private fun EmptyShelf(onImport: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("书架还是空的", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            text = "导入本地的 TXT 文件开始阅读。\n原文件不会被修改，副本保存在应用内。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        TextButton(onClick = onImport) { Text("导入 TXT") }
    }
}

@Composable
private fun EmptyFilterHint() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = "没有符合条件的书",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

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
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it },
                    label = { Text("作者") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank(),
                onClick = { onSave(title, author) },
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
