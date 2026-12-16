package com.lektvo.reader.ui.memory

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.db.ReadingMemoryEntity
import com.lektvo.reader.ui.common.LocalAppContainer
import com.lektvo.reader.ui.reader.MemoryEditor
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalMemoryScreen(onBack: () -> Unit, onOpenBook: (String) -> Unit) {
    val app = LocalAppContainer.current
    val records by app.readingMemory.observeAll().collectAsStateWithLifecycle(emptyList())
    val books by app.books.observeShelf().collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("全部") }
    var editor by remember { mutableStateOf<ReadingMemoryEntity?>(null) }
    val names = remember(books) { books.associate { it.book.id to it.book.title } }
    val visible = records.filter { record ->
        val matchesQuery = query.isBlank() || record.keywords.contains(query, true) || record.note.contains(query, true) || record.anchor.excerpt.contains(query, true)
        val matchesFilter = filter == "全部" || (filter == "留意" && record.kind == "clue" && record.archivedAt == null) || (filter == "眉批" && record.kind == "note") || (filter == "已揭晓" && record.archivedAt != null)
        matchesQuery && matchesFilter
    }
    Scaffold(topBar = { TopAppBar(title = { Text("拾遗") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回") } }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(horizontal = 20.dp)) {
            OutlinedTextField(value = query, onValueChange = { value -> query = value }, modifier = Modifier.fillMaxWidth(), label = { Text("搜索关键词、眉批或原文") }, singleLine = true)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("全部", "留意", "眉批", "已揭晓").forEach { item -> FilterChip(filter == item, { filter = item }, label = { Text(item) }) }
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp)) {
                items(visible, key = { it.id }) { record ->
                    ListItem(
                        headlineContent = { Text(record.keywords.ifBlank { "眉批" }) },
                        supportingContent = { Text((names[record.bookId] ?: "未知书籍") + " · " + record.anchor.chapterTitle + " · " + record.note.ifBlank { record.anchor.excerpt }) },
                        trailingContent = { TextButton(onClick = { editor = record }) { Text("编辑") } },
                        leadingContent = { TextButton(onClick = { onOpenBook(record.bookId) }) { Text("打开") } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    HorizontalDivider()
                }
                if (visible.isEmpty()) item { Text("暂无匹配的拾遗记录", Modifier.padding(vertical = 24.dp)) }
            }
        }
    }
    editor?.let { record -> MemoryEditor(record, { editor = null }) { updated -> scope.launch { app.readingMemory.save(updated, editing = true); editor = null } } }
}
