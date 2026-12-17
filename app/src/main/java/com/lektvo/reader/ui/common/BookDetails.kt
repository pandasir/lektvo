package com.lektvo.reader.ui.common

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.domain.keepsake.BookSeal
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.source.SourceKind
import com.lektvo.reader.ui.bookshelf.JacketImage
import com.lektvo.reader.ui.bookshelf.ShelfCard
import com.lektvo.reader.ui.bookshelf.ShelfProjection.toCard
import com.lektvo.reader.ui.common.theme.Sage40
import com.lektvo.reader.data.ReadingMemoryRepository
import com.lektvo.reader.ui.reader.MemoryBook
import com.lektvo.reader.ui.reader.MemoryPassage
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

fun formatCharCount(chars: Int): String = when {
    chars >= 100_000_000 -> "%.1f亿".format(chars / 100_000_000.0)
    chars >= 10_000 -> "%.1f万".format(chars / 10_000.0)
    else -> chars.toString()
}

private enum class Action(val label: String) {
    TOC("目录"), MEMORY("拾遗册"), SEAL("藏书印"), EDIT("编辑信息"), COVER("更换封面"), RESTART("从头阅读"), REREAD("开始重读"), DELETE("删除书籍")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookDetails(id: String, onBack: () -> Unit, onRead: (Int?) -> Unit, onCache: () -> Unit, onDelete: () -> Unit,
                onResumeMemory: () -> Unit, onRelinkMemory: (String) -> Unit, onRecap: () -> Unit = {},
                onOpenKeepsake: (Int) -> Unit = {}) {
    val app = LocalAppContainer.current
    val details by remember(id) {
        combine(
            app.books.observeShelf(),
            app.sources.observeEnabled(SourceKind.BOOK),
            app.readingKeepsake.observeCompletedRoundCounts(),
        ) { items, sources, rounds ->
            items.find { it.book.id == id }?.toCard(sources.map { it.url }.toSet(), rounds[id] ?: 0)
        }
    }.collectAsStateWithLifecycle(initialValue = null)
    val keepsakes by remember(id) { app.readingKeepsake.observeKeepsakes(id) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val chapters by remember(id) { app.books.observeChapters(id) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val card = details ?: return
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var action by rememberSaveable { mutableStateOf<Action?>(null) }
    var showNurture by remember { mutableStateOf(false) }
    var passage by remember(id) { mutableStateOf<ReadingMemoryRepository.Passage?>(null) }
    var tint by remember { mutableStateOf(Sage40) }
    val colors = MaterialTheme.colorScheme
    val snackbar = remember { SnackbarHostState() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            if (!app.covers.saveCustomCover(id, uri, app.appContext.contentResolver)) snackbar.showSnackbar("无法保存这张封面")
        }
    }
    Scaffold(contentWindowInsets = WindowInsets(0), snackbarHost = { SnackbarHost(snackbar) }, bottomBar = {
        Button(onClick = { onRead(null) }, modifier = Modifier.navigationBarsPadding().fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 12.dp).heightIn(min = 52.dp), shape = MaterialTheme.shapes.medium) {
            Text(if (card.started) "继续阅读" else "开始阅读", fontSize = 16.sp)
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth()) {
                PaperScene(true, tint, Modifier.matchParentSize())
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp), Arrangement.SpaceBetween) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreHoriz, "管理书籍") }
                        DropdownMenu(menu, { menu = false }) {
                            Action.entries.filter { it != Action.TOC }.forEach { item ->
                                DropdownMenuItem({ Text(item.label) }, { menu = false; action = item })
                            }
                        }
                    }
                }
                JacketImage(card, Modifier.align(Alignment.Center).statusBarsPadding().padding(top = 52.dp, bottom = 36.dp)
                    .size(140.dp, 204.dp)) { tint = it }
            }
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(card.title, style = MaterialTheme.typography.headlineMedium)
                card.author?.let { Text("$it  著", color = colors.onSurfaceVariant) }
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.SpaceEvenly) {
                    Stat("${card.chapterCount} 章", "全书目录")
                    if (card.totalChars > 0) Stat("约 ${formatCharCount(card.totalChars)}字", "篇幅")
                    Stat(if (card.isRemote) "网络" else "本地 TXT", "来源")
                }
                HorizontalDivider()
                card.intro?.takeIf { it.isNotBlank() }?.let {
                    Text("简介", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge)
                    Text(it, Modifier.fillMaxWidth(), lineHeight = 27.sp)
                    HorizontalDivider()
                }
                TextButton(onClick = { action = Action.MEMORY }, modifier = Modifier.fillMaxWidth()) {
                    Text("拾遗册")
                }
                if (card.started) TextButton(onClick = onRecap, modifier = Modifier.fillMaxWidth()) { Text("前情回顾") }
                if (card.isRemote) TextButton(onClick = { showNurture = true }, modifier = Modifier.fillMaxWidth()) { Text("养书计划") }
                TextButton(onClick = { action = Action.SEAL }, modifier = Modifier.fillMaxWidth()) {
                    val sealSummary = when {
                        card.hideCoverSeal -> "已隐藏封面印记"
                        card.coverSeal != null -> "当前印记：${card.coverSeal.label}"
                        else -> "未印"
                    }
                    Text("藏书印 · $sealSummary")
                }
                if (keepsakes.isNotEmpty()) {
                    TextButton(
                        onClick = { onOpenKeepsake(keepsakes.first().round) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("完本书笺（共 ${keepsakes.size} 轮）")
                    }
                } else if (card.started) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                val created = app.readingKeepsake.confirmFinished(id)
                                if (created != null) onOpenKeepsake(created.round)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("确认本轮读毕并留存书笺")
                    }
                }
                Row(Modifier.fillMaxWidth().clickable { action = Action.TOC }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Outlined.List, null, tint = colors.primary)
                    Text("目录", Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleMedium)
                    Text("共 ${card.chapterCount} 章  ›", color = colors.onSurfaceVariant)
                }
                if (card.started) Text("读至    ${chapters.getOrNull(card.ordinal)?.title ?: card.chapterLabel}", Modifier.fillMaxWidth(), color = colors.primary)
                if (card.isRemote) TextButton(onClick = onCache) { Text("${card.cacheState.label} · 更新目录与管理缓存") }
                else Text("${card.sourceFileName} · ${card.encoding.displayName}", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (showNurture) {
        NurturePlanSheet(
            bookId = id,
            bookTitle = card.title,
            onDismiss = { showNurture = false },
            onRead = { onRead(null) },
            onRecap = onRecap,
        )
    }
    val dismiss = { action = null }
    when (action) {
        Action.MEMORY -> MemoryBook(app.readingMemory, id, chapters.size, dismiss,
            open = { anchor -> app.readingMemory.passage(id, anchor)?.let { passage = it; true } ?: false },
            relink = { onRelinkMemory(it.id) })
        Action.TOC -> ModalBottomSheet(onDismissRequest = dismiss) {
            DetailContents(card, chapters) { dismiss(); onRead(it) }
        }
        Action.EDIT -> EditDetails(card, dismiss) { title, author, intro ->
            scope.launch { app.books.editDetails(id, title, author, intro); dismiss() }
        }
        Action.COVER -> ModalBottomSheet(onDismissRequest = dismiss) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                TextButton(onClick = { dismiss(); picker.launch("image/*") }) { Text("从相册选封面") }
                TextButton(onClick = { scope.launch { app.covers.selectCover(id, null, true); dismiss() } }) { Text("恢复自动") }
                TextButton(onClick = { scope.launch { app.covers.clearCover(id); dismiss() } }) { Text("使用装帧") }
            }
            LazyRow(contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(Jacket.entries) { jacket ->
                    Column(Modifier.clickable {
                        scope.launch { app.covers.selectCover(id, jacket.name); dismiss() }
                    }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        BookCover(card.title, Modifier.size(88.dp, 128.dp), author = card.author, template = jacket.name)
                        Text(jacket.label, Modifier.padding(12.dp))
                    }
                }
            }
        }
        Action.SEAL -> ModalBottomSheet(onDismissRequest = dismiss) {
            SealPickerSheet(
                card = card,
                onSelectManual = { seal ->
                    scope.launch { app.readingKeepsake.setManualSeal(id, seal) }
                },
                onToggleHide = { hide ->
                    scope.launch { app.readingKeepsake.setHideCoverSeal(id, hide) }
                },
            )
        }
        Action.RESTART -> LaunchedEffect(Unit) { dismiss(); onRead(0) }
        Action.REREAD -> AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("开始新一轮重读？") },
            text = { Text("将保留第 ${card.currentRound} 轮的书笺、感想与拾遗记录，并从第一章开启第 ${card.currentRound + 1} 轮独立阅读。") },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        app.readingKeepsake.startReread(id)
                        dismiss()
                        onRead(0)
                    }
                }) { Text("开始重读") }
            },
        )
        Action.DELETE -> AlertDialog(onDismissRequest = dismiss, title = { Text("删除《${card.title}》？") },
            text = { Text("将同时删除本地副本、缓存、阅读进度、已读历史与拾遗记录。") }, dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        app.contentSource.forgetBook(id)
                        app.covers.evict(id)
                        app.books.delete(id)
                        onDelete()
                    }
                }) { Text("删除", color = colors.error) }
            })
        null -> Unit
    }
    passage?.let { opened ->
        MemoryPassage(opened, app.readingMemory, "回到拾遗册", { passage = null }) { target, offset ->
            app.readingMemory.commitPosition(id, target, offset)
            passage = null
            dismiss()
            onResumeMemory()
        }
    }
}

@Composable
private fun SealPickerSheet(
    card: ShelfCard,
    onSelectManual: (BookSeal?) -> Unit,
    onToggleHide: (Boolean) -> Unit,
) {
    val autoSeal = BookSeal.forCompletedRounds(card.completedRounds)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("藏书印", style = MaterialTheme.typography.titleLarge)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            JacketImage(card, Modifier.size(72.dp, 105.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(card.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (autoSeal != null) "自动印：${autoSeal.label}（已读毕 ${card.completedRounds} 轮）" else "读毕后自动加盖读毕 / 重温 / 三阅印",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val options: List<Pair<String, BookSeal?>> = listOf(
                "自动" to null,
                BookSeal.TREASURED.label to BookSeal.TREASURED,
                BookSeal.FOLLOWING.label to BookSeal.FOLLOWING,
            )
            options.forEach { (label, value) ->
                FilterChip(
                    selected = card.manualSeal == value,
                    onClick = { onSelectManual(value) },
                    label = { Text(label) },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text("在封面显示藏书印", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "关闭后，生成封面、网络封面与自选封面均隐藏印记",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = !card.hideCoverSeal,
                onCheckedChange = { show -> onToggleHide(!show) },
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DetailContents(card: ShelfCard, chapters: List<Chapter>, onPick: (Int) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val matches = remember(query, chapters) { chapters.filter { it.title.contains(query, true) } }
    LaunchedEffect(query, chapters) {
        if (matches.isNotEmpty()) list.scrollToItem(if (query.isBlank()) card.ordinal.coerceIn(matches.indices) else 0)
    }
    Column(Modifier.padding(horizontal = 20.dp)) {
        Text("目录 · ${(card.percent * 100).toInt()}%", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(query, { query = it }, label = { Text("搜索章节名") }, modifier = Modifier.fillMaxWidth())
        LazyColumn(state = list) {
            items(matches, key = { it.ordinal }) { chapter ->
                val color = when {
                    chapter.ordinal == card.ordinal -> MaterialTheme.colorScheme.primary
                    chapter.ordinal < card.ordinal -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                }
                Text(chapter.title, Modifier.fillMaxWidth().clickable { onPick(chapter.ordinal) }.padding(vertical = 15.dp), color = color)
            }
        }
    }
}

@Composable
private fun EditDetails(card: ShelfCard, dismiss: () -> Unit, save: (String, String, String) -> Unit) {
    var title by rememberSaveable { mutableStateOf(card.title) }
    var author by rememberSaveable { mutableStateOf(card.author.orEmpty()) }
    var intro by rememberSaveable { mutableStateOf(card.intro.orEmpty()) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("编辑信息") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            OutlinedTextField(title, { title = it }, label = { Text("书名") })
            OutlinedTextField(author, { author = it }, label = { Text("作者") })
            OutlinedTextField(intro, { intro = it }, label = { Text("简介") })
        }
    }, dismissButton = { TextButton(onClick = dismiss) { Text("取消") } }, confirmButton = {
        TextButton(onClick = { save(title, author, intro) }, enabled = title.isNotBlank()) { Text("保存") }
    })
}
