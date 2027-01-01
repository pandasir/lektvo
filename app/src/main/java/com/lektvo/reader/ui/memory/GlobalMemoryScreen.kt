package com.lektvo.reader.ui.memory

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.ReadingMemoryRepository
import com.lektvo.reader.data.db.ReadingMemoryEntity
import com.lektvo.reader.ui.common.BookCover
import com.lektvo.reader.ui.common.LocalAppContainer
import com.lektvo.reader.ui.common.icons.BookmarkBorder
import com.lektvo.reader.ui.common.icons.ChevronRight
import com.lektvo.reader.ui.common.lektvoFilterChipColors
import com.lektvo.reader.ui.common.resolveEditionStyle
import com.lektvo.reader.ui.reader.MemoryEditor
import com.lektvo.reader.ui.reader.MemoryPassage
import kotlinx.coroutines.launch

private data class MemoryGroupKey(val bookId: String, val round: Int)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GlobalMemoryScreen(onBack: () -> Unit, onOpenBook: (String) -> Unit) {
    val app = LocalAppContainer.current
    val scope = rememberCoroutineScope()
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
    var lookbackPassage by remember { mutableStateOf<ReadingMemoryRepository.Passage?>(null) }
    var lookbackBookId by remember { mutableStateOf<String?>(null) }
    var unresolvedRecordId by rememberSaveable { mutableStateOf<String?>(null) }

    val bookMap = remember(books) { books.associate { it.book.id to it.book } }

    // 先按关键词与分类筛选，再按 (bookId, round) 归组（见 design.md Decision 5）
    val grouped = remember(records, debouncedQuery, filter, bookMap) {
        val visible = records.filter { record ->
            val bookTitle = bookMap[record.bookId]?.title.orEmpty()
            val matchesQuery = debouncedQuery.isBlank() ||
                bookTitle.contains(debouncedQuery, true) ||
                record.keywords.contains(debouncedQuery, true) ||
                record.note.contains(debouncedQuery, true) ||
                record.anchor.excerpt.contains(debouncedQuery, true)
            val matchesFilter = filter == "全部" ||
                (filter == "留意" && record.kind == "clue" && record.archivedAt == null) ||
                (filter == "眉批" && record.kind == "note") ||
                (filter == "已揭晓" && record.archivedAt != null)
            matchesQuery && matchesFilter
        }
        visible.groupBy { MemoryGroupKey(it.bookId, it.round) }
            .entries
            .sortedByDescending { entry -> entry.value.maxOfOrNull { it.updatedAt } ?: 0L }
    }

    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            Row(Modifier.heightIn(min = 68.dp), verticalAlignment = Alignment.CenterVertically) {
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
                placeholder = { Text("搜索书名、关键词、眉批或原文") },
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
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (grouped.isEmpty()) {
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
                                    tint = MaterialTheme.colorScheme.onSurface,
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

                grouped.forEach { (groupKey, groupRecords) ->
                    val book = bookMap[groupKey.bookId]
                    val bookTitle = book?.title ?: "未知书籍"
                    val accentColor = resolveEditionStyle(bookTitle, book?.coverTemplate).background

                    item(key = "hdr-${groupKey.bookId}-${groupKey.round}") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenBook(groupKey.bookId) }
                                .padding(top = 8.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BookCover(
                                title = bookTitle,
                                modifier = Modifier.size(38.dp, 54.dp),
                                corner = 4.dp,
                                bookId = book?.id,
                                coverUrl = book?.coverUrl,
                                sourceId = book?.sourceId,
                                sourceBookUrl = book?.sourceBookUrl,
                                author = book?.author,
                                template = book?.coverTemplate,
                                mode = book?.coverMode,
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = bookTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val subtitle = buildString {
                                    append("第 ${groupKey.round} 轮  ·  ${groupRecords.size} 条")
                                    if (book != null && !book.author.isNullOrBlank()) {
                                        append("  ·  ${book.author}")
                                    }
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                Icons.Filled.ChevronRight,
                                contentDescription = "打开书籍",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    items(groupRecords, key = { it.id }) { record ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min)
                                    .clickable {
                                        scope.launch {
                                            val opened = app.readingMemory.passage(
                                                bookId = record.bookId,
                                                anchor = record.anchor,
                                                round = record.round,
                                            )
                                            if (opened != null) {
                                                unresolvedRecordId = null
                                                lookbackBookId = record.bookId
                                                lookbackPassage = opened
                                            } else {
                                                unresolvedRecordId = record.id
                                            }
                                        }
                                    }
                                    .padding(vertical = 8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .fillMaxHeight()
                                        .background(accentColor, RoundedCornerShape(2.dp)),
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(start = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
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
                                        text = record.note.ifBlank { "“${record.anchor.excerpt}”" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val kindLabel = when {
                                        record.archivedAt != null -> "已揭晓"
                                        record.kind == "note" -> "眉批"
                                        else -> "留意"
                                    }
                                    Text(
                                        text = "$kindLabel  /  ${record.anchor.chapterTitle.ifBlank { "第 ${record.anchor.chapterOrdinal + 1} 章" }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (unresolvedRecordId == record.id) {
                                        Text(
                                            text = "待重新定位 · 对应原文缓存缺失或已修订，保留原摘录",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }

    lookbackPassage?.let { opened ->
        val targetBookId = lookbackBookId ?: opened.chapter.bookId
        val targetBook = bookMap[targetBookId]
        val isCurrentRound = targetBook == null || opened.round == targetBook.currentRound
        MemoryPassage(
            initial = opened,
            memory = app.readingMemory,
            returnLabel = "返回拾遗册",
            close = { lookbackPassage = null },
            bookTitle = targetBook?.title,
            allowCommit = isCurrentRound,
        ) { target, offset ->
            app.readingMemory.commitPosition(targetBookId, target, offset)
            lookbackPassage = null
            onOpenBook(targetBookId)
        }
    }

    editor?.let { record ->
        MemoryEditor(record, { editor = null }) { updated ->
            app.readingMemory.save(updated, editing = true)
        }
    }
}
