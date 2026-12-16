package com.lektvo.reader.ui.recap

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.ReadingMemoryRepository
import com.lektvo.reader.data.db.ReadingMemoryEntity
import com.lektvo.reader.ui.common.LocalAppContainer
import com.lektvo.reader.ui.reader.MemoryEditor
import com.lektvo.reader.domain.memory.memoryKey
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadingRecapScreen(bookId: String, onBack: () -> Unit, onContinue: () -> Unit, onOpen: (String, Int) -> Unit, onOpenMemory: () -> Unit) {
    val app = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    var recap by remember(bookId) { mutableStateOf<ReadingMemoryRepository.ReadingRecap?>(null) }
    var editor by remember { mutableStateOf<ReadingMemoryEntity?>(null) }
    LaunchedEffect(bookId) { recap = app.readingMemory.recap(bookId) }
    Scaffold(topBar = { TopAppBar(title = { Text("前情回顾") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回") } }) }) { pad ->
        val value = recap
        LazyColumn(Modifier.fillMaxSize().padding(pad).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 18.dp)) {
            if (value == null) {
                item { Text("暂无有效阅读会话，先继续阅读即可生成回顾。") }
                item { Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text("继续阅读") } }
                item { OutlinedButton(onClick = onOpenMemory, modifier = Modifier.fillMaxWidth()) { Text("去拾遗册补录") } }
            }
            else {
                item { Text(if (value.daysAway == 0L) "最近读过" else "相隔 " + value.daysAway + " 天", style = MaterialTheme.typography.titleLarge) }
                item { Text("有效阅读 " + (value.session?.durationMs?.div(60_000) ?: 0) + " 分钟 · 新读约 " + (value.session?.newChars ?: 0) + " 字") }
                if (value.segments.isEmpty()) item { Text("原文缓存暂不可用，已跳过缺失片段。") }
                items(value.segments, key = { it.chapter.memoryKey() }) { segment ->
                    Card(onClick = { onOpen(segment.chapter.bookId, segment.chapter.ordinal) }) { Column(Modifier.padding(14.dp)) { Text(segment.chapter.title, style = MaterialTheme.typography.titleMedium); Text(segment.text.take(140)) } }
                }
                if (value.memories.isNotEmpty()) {
                    item { Text("还在留意", style = MaterialTheme.typography.titleMedium) }
                    items(value.memories, key = { it.id }) { record ->
                        ListItem(headlineContent = { Text(record.keywords.ifBlank { "眉批" }) }, supportingContent = { Text(record.note.ifBlank { record.anchor.excerpt }) }, trailingContent = { TextButton(onClick = { editor = record }) { Text("编辑") } })
                    }
                }
                item { Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text("继续阅读") } }
            }
        }
    }
    editor?.let { record -> MemoryEditor(record, { editor = null }) { updated -> scope.launch { app.readingMemory.save(updated, editing = true); editor = null } } }
}
