package com.lektvo.reader.ui.memory

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.db.ReadingMemoryEntity
import com.lektvo.reader.ui.common.LocalAppContainer
import com.lektvo.reader.ui.common.lektvoFilterChipColors
import com.lektvo.reader.ui.reader.MemoryEditor

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GlobalMemoryScreen(onBack: () -> Unit, onOpenBook: (String) -> Unit) {
    val app = LocalAppContainer.current
    val records by app.readingMemory.observeAll().collectAsStateWithLifecycle(emptyList())
    val books by app.books.observeShelf().collectAsStateWithLifecycle(emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    var debouncedQuery by remember { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (query.isBlank()) {
            debouncedQuery = ""
        } else {
            kotlinx.coroutines.delay(120)
            debouncedQuery = query
        }
    }
    var filter by rememberSaveable { mutableStateOf("全部") }
    var editor by remember { mutableStateOf<ReadingMemoryEntity?>(null) }
    val names = remember(books) { books.associate { it.book.id to it.book.title } }
    val visible = remember(records, debouncedQuery, filter) {
        records.filter { record ->
            val matchesQuery = debouncedQuery.isBlank() ||
                record.keywords.contains(debouncedQuery, true) ||
                record.note.contains(debouncedQuery, true) ||
                record.anchor.excerpt.contains(debouncedQuery, true)
            val matchesFilter = filter == "全部" ||
                (filter == "留意" && record.kind == "clue" && record.archivedAt == null) ||
                (filter == "眉批" && record.kind == "note") ||
                (filter == "已揭晓" && record.archivedAt != null)
            matchesQuery && matchesFilter
        }
    }
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp)) {
            Row(Modifier.heightIn(min = 76.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("拾遗", Modifier.weight(1f), style = MaterialTheme.typography.displaySmall)
                if (records.isNotEmpty()) {
                    Text(
                        "${records.size} 条",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { value -> query = value },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("搜索关键词、眉批或原文") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                shape = MaterialTheme.shapes.medium,
                singleLine = true,
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("全部", "留意", "眉批", "已揭晓").forEach { item ->
                    FilterChip(
                        selected = filter == item,
                        onClick = { filter = item },
                        label = { Text(item) },
                        colors = lektvoFilterChipColors(),
                    )
                }
            }
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(visible, key = { it.id }) { record ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth().clickable { onOpenBook(record.bookId) },
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = record.keywords.replace("\n", "、").ifBlank { "眉批" },
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = { editor = record },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                ) { Text("编辑") }
                            }
                            Text(
                                text = "${names[record.bookId] ?: "未知书籍"} · ${record.anchor.chapterTitle}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = record.note.ifBlank { "“${record.anchor.excerpt}”" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (visible.isEmpty()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.BookmarkBorder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = if (records.isEmpty()) "还没有拾遗记录" else "暂无匹配的拾遗记录",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = if (records.isEmpty()) {
                                        "在阅读器中长按正文，可记下「留意」线索或「眉批」想法；日后重逢时可一键回看原文。"
                                    } else {
                                        "试试更换关键词或切换上方筛选分类。"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    editor?.let { record ->
        MemoryEditor(record, { editor = null }) { updated ->
            app.readingMemory.save(updated, editing = true)
        }
    }
}
