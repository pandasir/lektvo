package com.lektvo.reader.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.ReadingMemoryRepository
import com.lektvo.reader.data.db.ReadingMemoryEntity
import com.lektvo.reader.data.db.TextAnchor
import com.lektvo.reader.data.keywordList
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.memory.memoryKey
import com.lektvo.reader.ui.common.icons.MoreHoriz
import com.lektvo.reader.ui.common.lektvoFilterChipColors
import com.lektvo.reader.ui.common.theme.PaperSerif
import com.lektvo.reader.ui.common.theme.Spacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
internal fun MemoryDialog(
    title: String,
    close: () -> Unit,
    expandHeight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .then(if (expandHeight) Modifier.fillMaxHeight(0.78f) else Modifier.heightIn(max = 640.dp)),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 2.dp,
        ) {
            Column(Modifier.imePadding().padding(horizontal = 20.dp, vertical = 16.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = close) { Text("关闭") }
                }
                Spacer(Modifier.height(8.dp))
                content()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemoryEditor(initial: ReadingMemoryEntity, close: () -> Unit, save: suspend (ReadingMemoryEntity) -> Unit) {
    val scope = rememberCoroutineScope()
    var keywords by remember(initial.id) { mutableStateOf(initial.keywordList().joinToString("、")) }
    var category by remember(initial.id) { mutableStateOf(initial.category) }
    var note by remember(initial.id) { mutableStateOf(initial.note) }
    var reminders by remember(initial.id) { mutableStateOf(initial.reminders) }
    var interval by remember(initial.id) { mutableStateOf(initial.interval.toString()) }
    var error by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val clue = initial.kind == "clue"
    val terms = keywords.split('、', '，', ',', '\n').map(String::trim).filter(String::isNotEmpty).distinct()
    val chapterInterval = interval.toIntOrNull()?.takeIf { it > 0 }
    MemoryDialog(if (clue) "留意此处" else "眉批", { if (!saving) close() }, expandHeight = false) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "“${initial.anchor.excerpt}”",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
            if (clue) {
                OutlinedTextField(keywords, { keywords = it }, Modifier.fillMaxWidth(), label = { Text("关键词，用顿号分隔") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("人物", "物品", "地点", "伏笔", "其他").forEach { type ->
                        FilterChip(
                            selected = category == type,
                            onClick = {
                                if (type == "人物" && interval == "1") interval = "10"
                                category = type
                            },
                            label = { Text(type) },
                            colors = lektvoFilterChipColors(),
                        )
                    }
                }
            }
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (clue) "猜想（选填）" else "眉批") },
                minLines = if (clue) 2 else 3,
            )
            if (clue) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("再次出现时提醒", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(reminders, { reminders = it })
                }
                if (reminders) {
                    OutlinedTextField(
                        interval,
                        { interval = it.filter(Char::isDigit) },
                        Modifier.fillMaxWidth(),
                        label = { Text("最少间隔章数") },
                        singleLine = true,
                    )
                }
            }
            if (error) Text("保存失败，请重试", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                saving = true
                scope.launch {
                    try {
                        save(initial.copy(keywords = terms.joinToString("\n"), category = category, note = note,
                            reminders = reminders, interval = chapterInterval ?: 1, updatedAt = System.currentTimeMillis()))
                        close()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        error = true
                    } finally {
                        saving = false
                    }
                }
            },
            enabled = !saving && if (clue) terms.isNotEmpty() && (!reminders || chapterInterval != null) else note.isNotBlank(),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(if (saving) "保存中" else if (error) "重试保存" else "记下此处")
        }
    }
}

@Composable
internal fun MemorySearch(
    memory: ReadingMemoryRepository,
    chapter: Chapter,
    before: Int,
    initial: String,
    close: () -> Unit,
    open: (TextAnchor) -> Unit,
    addClue: () -> Unit,
) {
    var query by remember { mutableStateOf(initial) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    val matches = remember(query) { mutableStateListOf<ReadingMemoryRepository.Match>() }
    var incomplete by remember(query) { mutableStateOf(false) }
    var searching by remember(query) { mutableStateOf(query.isNotBlank()) }
    val records by remember(chapter.bookId) { memory.observe(chapter.bookId) }.collectAsStateWithLifecycle(emptyList())

    LaunchedEffect(query) {
        searching = query.isNotBlank()
        try {
            memory.search(chapter, before, query).collect { batch ->
                incomplete = incomplete || batch.incomplete
                matches.addAll(batch.matches)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            incomplete = true
        } finally {
            searching = false
        }
    }

    if (!showAll) {
        // 图 05 / 27：底部紧凑人物回溯浮页，保留上方原句可视区
        Dialog(
            onDismissRequest = close,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    tonalElevation = 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = Spacing.xl, vertical = Spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = query.trim().ifBlank { "回溯" },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.width(Spacing.sm))
                            Text(
                                text = if (searching) "查找中 · 已核实 ${matches.size} 处" else "已读原文 · ${matches.size} 处",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = close) { Text("关闭") }
                        }

                        if (incomplete) {
                            Text(
                                text = "部分已读章节缓存缺失，仅统计本机可查片段",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

                        if (!searching && matches.isEmpty()) {
                            Text(
                                text = "本轮已读正文中暂未找到更早的出处，可以先加入留意以便日后重逢提醒。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = Spacing.md),
                            )
                        } else if (matches.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                CompactMatchRow(label = "最近一次", match = matches.first(), open = open)
                                if (!searching && matches.size > 1) {
                                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                                    CompactMatchRow(label = "最早查到", match = matches.last(), open = open)
                                }
                            }
                        }

                        Spacer(Modifier.height(Spacing.xs))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        ) {
                            OutlinedButton(
                                onClick = addClue,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                            ) { Text("＋ 加入留意") }
                            Button(
                                onClick = { showAll = true },
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.weight(1.25f).heightIn(min = 46.dp),
                            ) {
                                Text(if (matches.isEmpty()) "修改关键词" else "查看全部 ${matches.size} 处")
                            }
                        }
                    }
                }
            }
        }
    } else {
        // 图 17：全部出处列表，支持改词、查看相关眉批与逐条回看
        MemoryDialog("全部出处", close, expandHeight = true) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("回溯关键词") },
                singleLine = true,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = (if (searching) "正在查找 · " else "") + "已核实 ${matches.size} 处",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showAll = false }) { Text("收起概览") }
            }
            if (incomplete) {
                Text(
                    text = "仅统计本机可查片段",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!searching && matches.isEmpty()) {
                Text(
                    text = "本轮已读正文中暂未找到更早的出现记录，可以先加入留意以便日后重逢提醒。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                LazyColumn(Modifier.weight(1f)) {
                    val relatedNotes = records.filter { note ->
                        note.kind == "note" && matches.any { hit ->
                            note.anchor.chapterKey == hit.anchor.chapterKey &&
                                note.anchor.fingerprint == hit.anchor.fingerprint &&
                                note.anchor.start <= hit.anchor.start &&
                                note.anchor.endExclusive >= hit.anchor.endExclusive
                        }
                    }
                    if (relatedNotes.isNotEmpty()) {
                        items(relatedNotes, key = { it.id }) { note ->
                            Text(
                                text = "相关眉批 · ${note.note}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 6.dp),
                            )
                        }
                    }
                    items(matches) { match ->
                        CompactMatchRow(label = null, match = match, open = open)
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = addClue,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
            ) { Text("＋ 加入留意") }
        }
    }
}

@Composable
private fun CompactMatchRow(
    label: String?,
    match: ReadingMemoryRepository.Match,
    open: (TextAnchor) -> Unit,
) {
    Surface(
        onClick = { open(match.anchor) },
        color = androidx.compose.ui.graphics.Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!label.isNullOrBlank()) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = match.chapter.title.ifBlank { "第 ${match.chapter.ordinal + 1} 章" },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                text = match.snippet.trim(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                maxLines = 2,
            )
        }
    }
}

private enum class MemoryFilter(val label: String) { ALL("全部"), CLUE("留意"), NOTE("眉批"), ARCHIVED("已揭晓") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemoryBook(memory: ReadingMemoryRepository, bookId: String, chapterCount: Int, close: () -> Unit,
                        open: suspend (TextAnchor) -> Boolean, relink: ((ReadingMemoryEntity) -> Unit)? = null,
                        showing: Boolean = true) {
    val records by remember(bookId) { memory.observe(bookId) }.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var filter by rememberSaveable { mutableStateOf(MemoryFilter.ALL) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var editor by remember { mutableStateOf<ReadingMemoryEntity?>(null) }
    var delete by remember { mutableStateOf<ReadingMemoryEntity?>(null) }
    var unresolved by rememberSaveable { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var supplement by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf("1") }
    var last by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun update(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { action() } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "操作失败，请重试" }
            finally { busy = false }
        }
    }
    if (!showing) return
    MemoryDialog("拾遗册", close, expandHeight = records.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MemoryFilter.entries.forEach { item ->
                FilterChip(
                    selected = filter == item,
                    onClick = { filter = item; category = null },
                    label = { Text(item.label) },
                    colors = lektvoFilterChipColors(),
                )
            }
        }
        if (filter == MemoryFilter.CLUE) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            records.map { it.category }.filter(String::isNotBlank).distinct().forEach { type ->
                FilterChip(
                    selected = category == type,
                    onClick = { category = if (category == type) null else type },
                    label = { Text(type) },
                    colors = lektvoFilterChipColors(),
                )
            }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        val visible = records.filter { record ->
            when (filter) {
                MemoryFilter.ALL -> true
                MemoryFilter.CLUE -> record.kind == "clue" && record.archivedAt == null && (category == null || category == record.category)
                MemoryFilter.NOTE -> record.kind == "note"
                MemoryFilter.ARCHIVED -> record.archivedAt != null
            }
        }
        LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 420.dp), state = listState) {
            if (visible.isEmpty()) {
                item {
                    Text(
                        if (records.isEmpty()) "暂无记录，可在阅读器中长按正文添加留意或眉批。" else "当前分类下暂无记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 20.dp),
                    )
                }
            }
            items(visible, key = { it.id }) { record ->
                MemoryRecord(record)
                if (unresolved == record.id) Text("待重新定位 · 原文或已读范围不可用")
                FlowRow {
                    TextButton(onClick = { update { unresolved = if (open(record.anchor)) null else record.id } }) { Text("回看原文") }
                    TextButton(onClick = { editor = record }) { Text("编辑") }
                    if (record.kind == "clue" && record.archivedAt == null) {
                        TextButton(onClick = { update { memory.archive(record) } }) { Text("已经揭晓") }
                    }
                    if (relink != null && unresolved == record.id) {
                        TextButton(onClick = { unresolved = null; relink(record) }) { Text("重新关联") }
                    }
                    TextButton(onClick = { delete = record }) { Text("删除") }
                }
                HorizontalDivider()
            }
        }
        FlowRow {
            TextButton(onClick = { supplement = true }, enabled = !busy && chapterCount > 0) { Text("补录读过的章节") }
            TextButton(onClick = { update { memory.withdraw(bookId); message = "已撤回补录" } }, enabled = !busy) { Text("撤回补录") }
        }
    }
    editor?.let { item -> MemoryEditor(item, { editor = null }) { memory.save(it, editing = true) } }
    delete?.let { item ->
        AlertDialog(onDismissRequest = { delete = null }, title = { Text("删除这条拾遗记录？") },
            confirmButton = { TextButton(onClick = { update { memory.delete(item); delete = null } }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { delete = null }) { Text("取消") } })
    }
    if (supplement) {
        val range = first.toIntOrNull()?.let { start -> last.toIntOrNull()?.let { start..it } }
        AlertDialog(onDismissRequest = { supplement = false }, title = { Text("确认补录读过的章节") },
            text = { Column {
                Text("只填写完整读过的连续章节，跳过的章节可留空。")
                OutlinedTextField(first, { first = it.filter(Char::isDigit) }, label = { Text("起始章") })
                OutlinedTextField(last, { last = it.filter(Char::isDigit) }, label = { Text("结束章（最多 " + chapterCount + " 章）") })
            } },
            confirmButton = { TextButton(enabled = range != null && range.first in 1..chapterCount && range.last in range.first..chapterCount,
                onClick = { range?.let { selected -> supplement = false; update {
                    val count = memory.supplement(bookId, selected.first - 1, selected.last - 1)
                    message = "已补录 " + count + " 章可用正文"
                } } }) { Text("确认补录") } },
            dismissButton = { TextButton(onClick = { supplement = false }) { Text("取消") } })
    }
}

@Composable
private fun MemoryRecord(record: ReadingMemoryEntity, chapterDistance: Int? = null) {
    val title = if (record.kind == "note") "眉批" else record.keywordList().joinToString("、")
    Text(listOfNotNull(title, chapterDistance?.let { it.toString() + " 章前" }, record.category.takeIf(String::isNotBlank),
        "已揭晓".takeIf { record.archivedAt != null }).joinToString(" · "), style = MaterialTheme.typography.titleMedium)
    Text(record.anchor.chapterTitle + " · " + DateFormat.getDateInstance().format(Date(record.createdAt)))
    Text("“" + record.anchor.excerpt + "”", style = MaterialTheme.typography.bodyLarge)
    if (record.note.isNotBlank()) Text(record.note)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemoryReunion(records: List<ReadingMemoryEntity>, chapters: List<Chapter>, current: Int,
                           memory: ReadingMemoryRepository, close: () -> Unit, open: suspend (TextAnchor) -> Boolean) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    val hidden = remember { mutableStateListOf<String>() }
    MemoryDialog("重逢", close) {
        message?.let { Text(it) }
        LazyColumn(Modifier.weight(1f)) {
            items(records.filter { it.id !in hidden }, key = { it.id }) { record ->
                val origin = chapters.firstOrNull { it.memoryKey() == record.anchor.chapterKey }
                MemoryRecord(record, origin?.let { current - it.ordinal })
                FlowRow {
                    TextButton(onClick = { scope.launch { if (!open(record.anchor)) message = "原文暂不可回看" } }) { Text("回看原文") }
                    TextButton(onClick = { scope.launch {
                        try { memory.archive(record); hidden.add(record.id); if (hidden.size == records.size) close() }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { message = "保存失败，请重试" }
                    } }) { Text("已经揭晓") }
                    TextButton(onClick = close) { Text("继续留意") }
                }
                HorizontalDivider()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemoryPassage(
    initial: ReadingMemoryRepository.Passage,
    memory: ReadingMemoryRepository,
    returnLabel: String,
    close: () -> Unit,
    bookTitle: String? = null,
    allowCommit: Boolean = true,
    resume: (suspend (ReadingMemoryRepository.Passage, Int) -> Unit)? = null,
) {
    val stack = remember(initial) { mutableStateListOf(initial) }
    val current = stack.last()
    val scope = rememberCoroutineScope()
    var message by remember(current) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }
    val paragraphs = remember(current) {
        val parts = mutableListOf<Pair<Int, String>>()
        var offset = current.range.start
        current.text.splitToSequence('\n').forEach { line ->
            parts.add(offset to line)
            offset += line.length + 1
        }
        parts
    }
    val initialItem = remember(current) { paragraphs.indexOfLast { it.first <= current.offset }.coerceAtLeast(0) }
    val scroll = key(current) { rememberLazyListState(initialItem) }

    Dialog(
        onDismissRequest = {
            if (!busy) {
                if (stack.size > 1) stack.removeAt(stack.lastIndex) else close()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                CenterAlignedTopAppBar(
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                    navigationIcon = {
                        IconButton(
                            enabled = !busy,
                            onClick = {
                                if (stack.size > 1) stack.removeAt(stack.lastIndex) else close()
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    title = {
                        Text(
                            text = "正在回看",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    actions = {
                        if (resume != null) {
                            Box {
                                IconButton(enabled = !busy, onClick = { moreOpen = true }) {
                                    Icon(Icons.Outlined.MoreHoriz, contentDescription = "更多操作")
                                }
                                DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (allowCommit) "从这里继续读" else "旧轮记录仅支持浏览",
                                                color = if (allowCommit) MaterialTheme.colorScheme.onSurface
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        },
                                        enabled = allowCommit && !busy,
                                        onClick = {
                                            moreOpen = false
                                            busy = true
                                            scope.launch {
                                                try {
                                                    val index = scroll.firstVisibleItemIndex.coerceIn(0, paragraphs.lastIndex.coerceAtLeast(0))
                                                    val offset = if (index == initialItem) current.offset else paragraphs[index].first
                                                    resume(current, offset.coerceIn(current.range.start, (current.range.end - 1).coerceAtLeast(current.range.start)))
                                                } catch (cancelled: CancellationException) {
                                                    throw cancelled
                                                } catch (_: Exception) {
                                                    message = "当前记录已失效或非活动轮次，未能切换阅读位置"
                                                } finally {
                                                    busy = false
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.xl),
                    state = scroll,
                    contentPadding = PaddingValues(vertical = Spacing.lg),
                ) {
                    item(key = "chapter-header") {
                        val crumb = listOfNotNull(
                            bookTitle?.takeIf { it.isNotBlank() },
                            "第 ${current.chapter.ordinal + 1} 章",
                        ).joinToString("  /  ")
                        Text(
                            text = crumb,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(Spacing.sm))
                        Text(
                            text = current.chapter.title.ifBlank { "第 ${current.chapter.ordinal + 1} 章" },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(Spacing.lg))
                        message?.let { notice ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = Spacing.md),
                            ) {
                                Text(
                                    text = notice,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                                )
                            }
                        }
                    }

                    items(paragraphs.size, key = { idx -> "${current.chapter.ordinal}:$idx" }) { idx ->
                        val (_, text) = paragraphs[idx]
                        if (text.isNotBlank()) {
                            val isAnchorLine = idx == initialItem
                            val lineMod = if (isAnchorLine) {
                                Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.extraSmall)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .padding(horizontal = Spacing.sm, vertical = 6.dp)
                            } else {
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 5.dp)
                            }
                            Text(
                                text = "\u3000\u3000${text.trimStart()}",
                                fontFamily = PaperSerif,
                                fontSize = 18.sp,
                                lineHeight = 30.sp,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = lineMod,
                            )
                        }
                    }
                }

                // 底部上一章 / 下一章 与 主返回按钮（如「回到第 128 章」）
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = Spacing.xl, vertical = Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                busy = true
                                scope.launch {
                                    try {
                                        val prev = memory.adjacent(current, forward = false)
                                        if (prev == null) message = "前面是未读区间或原文缺失，无法继续回看"
                                        else stack.add(prev)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        message = "原文暂不可回看"
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                        ) { Text("‹ 上一章") }
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                busy = true
                                scope.launch {
                                    try {
                                        val next = memory.adjacent(current, forward = true)
                                        if (next == null) message = "后面是未读区间、超出选区边界或原文缺失"
                                        else stack.add(next)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        message = "原文暂不可回看"
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                        ) { Text("下一章 ›") }
                    }
                    Button(
                        enabled = !busy,
                        onClick = close,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(returnLabel, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}
