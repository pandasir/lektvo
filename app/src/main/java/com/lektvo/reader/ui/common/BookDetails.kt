package com.lektvo.reader.ui.common

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.List
import com.lektvo.reader.ui.common.icons.AutoStories
import com.lektvo.reader.ui.common.icons.BookmarkBorder
import com.lektvo.reader.ui.common.icons.History
import com.lektvo.reader.ui.common.icons.MoreHoriz
import com.lektvo.reader.ui.common.icons.Schedule
import com.lektvo.reader.ui.common.icons.Verified
import com.lektvo.reader.ui.common.icons.WorkspacePremium
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

fun formatCharCount(chars: Int): String = when {
    chars >= 100_000_000 -> "%.1f亿".format(chars / 100_000_000.0)
    chars >= 10_000 -> "%.1f万".format(chars / 10_000.0)
    else -> chars.toString()
}

private enum class Action(val label: String) {
    TOC("目录"), MEMORY("拾遗册"), SEAL("藏书印"), EDIT("编辑信息"), COVER("更换封面"), RESTART("从头阅读"), REREAD("开始重读"), DELETE("删除书籍")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalCoroutinesApi::class)
@Composable
fun BookDetails(id: String, onBack: () -> Unit, onRead: (Int?) -> Unit, onCache: () -> Unit, onDelete: () -> Unit,
                onResumeMemory: () -> Unit, onRelinkMemory: (String) -> Unit, onRecap: () -> Unit = {},
                onOpenKeepsake: (Int) -> Unit = {}, openMemory: Boolean = false, onMemoryOpened: () -> Unit = {}) {
    val app = LocalAppContainer.current
    val details by remember(id) {
        val itemAndSources = app.books.observeShelfItem(id).flatMapLatest { item ->
            if (item == null || !item.book.isRemote) {
                flowOf(item to emptySet<String>())
            } else {
                app.sources.observeEnabledUrls(SourceKind.BOOK).map { urls -> item to urls }
            }
        }
        combine(
            itemAndSources,
            app.readingKeepsake.observeCompletedRoundCounts(),
        ) { (item, sources), rounds ->
            item?.toCard(sources, rounds[id] ?: 0)
        }
    }.collectAsStateWithLifecycle(initialValue = null)
    val keepsakes by remember(id) { app.readingKeepsake.observeKeepsakes(id) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val card = details ?: return
    var currentChapterTitle by remember(id, card.ordinal, card.chapterCount) { mutableStateOf<String?>(null) }
    LaunchedEffect(id, card.ordinal, card.chapterCount, card.started) {
        currentChapterTitle = if (card.started) app.books.chapter(id, card.ordinal)?.title else null
    }
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var action by rememberSaveable { mutableStateOf<Action?>(null) }
    LaunchedEffect(openMemory) {
        if (openMemory) {
            action = Action.MEMORY
            onMemoryOpened()
        }
    }
    var showNurture by remember { mutableStateOf(false) }
    var passage by remember(id) { mutableStateOf<ReadingMemoryRepository.Passage?>(null) }
    var tint by remember(id, card.title, card.coverTemplate) {
        mutableStateOf(resolveEditionStyle(card.title, card.coverTemplate).background)
    }
    val colors = MaterialTheme.colorScheme
    val night = colors.background.luminance() < 0.4f
    val headerTint = remember(tint, night) {
        if (night) lerp(Color(0xFF19191D), tint, 0.22f)
        else lerp(Color.White, tint, 0.18f)
    }
    com.lektvo.reader.ui.common.theme.SystemBarContrast(statusBarBackground = headerTint)
    val snackbar = remember { SnackbarHostState() }
    val scrollState = rememberScrollState()
    val showTopScrim by remember { derivedStateOf { scrollState.value > 160 } }
    val topBarColor by animateColorAsState(
        targetValue = if (showTopScrim) colors.surface.copy(alpha = 0.94f) else Color.Transparent,
        label = "detailsTopBarScrim",
    )
    val currentRoundFinished = remember(keepsakes, card.currentRound) {
        keepsakes.any { it.round == card.currentRound }
    }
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
        Box(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.fillMaxSize().verticalScroll(scrollState)) {
                Box(Modifier.fillMaxWidth().background(headerTint)) {
                    JacketImage(card, Modifier.align(Alignment.Center).statusBarsPadding().padding(top = 56.dp, bottom = 28.dp)
                        .size(136.dp, 198.dp)) { tint = it }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(card.title, style = MaterialTheme.typography.headlineMedium)
                    card.author?.let { Text("$it  著", color = colors.onSurfaceVariant) }
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceEvenly) {
                        Stat("${card.chapterCount} 章", "全书目录")
                        if (card.totalChars > 0) Stat("约 ${formatCharCount(card.totalChars)} 字", "篇幅")
                        Stat(if (card.isRemote) "网络" else "本地 TXT", "来源")
                    }
                    HorizontalDivider()
                    card.intro?.takeIf { it.isNotBlank() }?.let {
                        Text("简介", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge)
                        Text(it, Modifier.fillMaxWidth(), lineHeight = 27.sp)
                        HorizontalDivider()
                    }
                    // 目录与当前阅读进度放在首屏核心位置
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            DetailActionRow(
                                icon = Icons.AutoMirrored.Outlined.List,
                                title = "目录",
                                trailing = "共 ${card.chapterCount} 章",
                                onClick = { action = Action.TOC },
                            )
                            if (card.started) {
                                Text(
                                    "读至  ${currentChapterTitle ?: card.chapterLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.primary,
                                    modifier = Modifier.fillMaxWidth().padding(start = 48.dp, end = 16.dp, bottom = 12.dp),
                                )
                            }
                            if (card.isRemote) {
                                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.4f))
                                DetailActionRow(
                                    icon = Icons.Outlined.AutoStories,
                                    title = "缓存与目录",
                                    trailing = card.cacheState.label,
                                    onClick = onCache,
                                )
                            }
                        }
                    }
                    // 阅读记忆与养书功能卡片组
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            DetailActionRow(
                                icon = Icons.Outlined.BookmarkBorder,
                                title = "拾遗册",
                                trailing = "留意与眉批",
                                onClick = { action = Action.MEMORY },
                            )
                            if (card.started) {
                                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.4f))
                                DetailActionRow(
                                    icon = Icons.Outlined.History,
                                    title = "前情回顾",
                                    onClick = onRecap,
                                )
                            }
                            if (card.isRemote) {
                                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.4f))
                                DetailActionRow(
                                    icon = Icons.Outlined.Schedule,
                                    title = "养书计划",
                                    onClick = { showNurture = true },
                                )
                            }
                            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.4f))
                            val sealSummary = when {
                                card.hideCoverSeal -> "已隐藏"
                                card.coverSeal != null -> card.coverSeal.label
                                else -> "未印"
                            }
                            DetailActionRow(
                                icon = Icons.Outlined.Verified,
                                title = "藏书印",
                                trailing = sealSummary,
                                onClick = { action = Action.SEAL },
                            )
                            if (keepsakes.isNotEmpty()) {
                                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.4f))
                                DetailActionRow(
                                    icon = Icons.Outlined.WorkspacePremium,
                                    title = "完本书笺",
                                    trailing = "共 ${keepsakes.size} 轮",
                                    onClick = { onOpenKeepsake(keepsakes.first().round) },
                                )
                            }
                            if (card.started && !currentRoundFinished && (card.finished || card.percent >= 0.9f)) {
                                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.4f))
                                DetailActionRow(
                                    icon = Icons.Outlined.WorkspacePremium,
                                    title = "确认本轮读毕并留存书笺",
                                    onClick = {
                                        scope.launch {
                                            val created = app.readingKeepsake.confirmFinished(id)
                                            if (created != null) onOpenKeepsake(created.round)
                                        }
                                    },
                                )
                            }
                        }
                    }
                    if (!card.isRemote) {
                        Text("${card.sourceFileName} · ${card.encoding.displayName}", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            // 顶部返回与更多按钮固定悬浮，滚动后显示浅底遮罩防止与状态栏和正文重叠
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(topBarColor)
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                Arrangement.SpaceBetween,
            ) {
                CircleIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回",
                    onClick = onBack,
                    container = colors.surface.copy(alpha = 0.72f),
                )
                Box {
                    CircleIconButton(
                        icon = Icons.Outlined.MoreHoriz,
                        contentDescription = "管理书籍",
                        onClick = { menu = true },
                        container = colors.surface.copy(alpha = 0.72f),
                    )
                    DropdownMenu(menu, { menu = false }) {
                        Action.entries.filter { it != Action.TOC }.forEach { item ->
                            DropdownMenuItem({ Text(item.label) }, { menu = false; action = item })
                        }
                        if (card.started && !currentRoundFinished) {
                            DropdownMenuItem(
                                text = { Text("确认本轮读毕并留存书笺") },
                                onClick = {
                                    menu = false
                                    scope.launch {
                                        val created = app.readingKeepsake.confirmFinished(id)
                                        if (created != null) onOpenKeepsake(created.round)
                                    }
                                },
                            )
                        }
                    }
                }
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
        Action.MEMORY -> MemoryBook(app.readingMemory, id, card.chapterCount, dismiss,
            open = { anchor -> app.readingMemory.passage(id, anchor)?.let { passage = it; true } ?: false },
            relink = { onRelinkMemory(it.id) })
        Action.TOC -> {
            val chapters by remember(id) { app.books.observeChapters(id) }
                .collectAsStateWithLifecycle(initialValue = emptyList())
            ModalBottomSheet(onDismissRequest = dismiss) {
                DetailContents(card, chapters) { dismiss(); onRead(it) }
            }
        }
        Action.EDIT -> EditDetails(card, dismiss) { title, author, intro ->
            scope.launch { app.books.editDetails(id, title, author, intro); dismiss() }
        }
        Action.COVER -> ModalBottomSheet(onDismissRequest = dismiss) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                    TextButton(onClick = { dismiss(); picker.launch("image/*") }) { Text("从相册选封面") }
                    TextButton(onClick = { scope.launch { app.covers.selectCover(id, null, true); dismiss() } }) { Text("恢复自动") }
                    TextButton(onClick = { scope.launch { app.covers.clearCover(id); dismiss() } }) { Text("使用装帧") }
                }
                Text(
                    "新版杂志装帧",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(EditionStyle.entries) { style ->
                        Column(
                            Modifier.clickable {
                                scope.launch { app.covers.selectCover(id, style.name); dismiss() }
                            }.padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            BookCover(card.title, Modifier.size(84.dp, 122.dp), author = card.author, template = style.name, mode = "generated")
                            Text(style.label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
                Text(
                    "经典水墨封套",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(Jacket.entries) { jacket ->
                        Column(
                            Modifier.clickable {
                                scope.launch { app.covers.selectCover(id, jacket.name); dismiss() }
                            }.padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            BookCover(card.title, Modifier.size(84.dp, 122.dp), author = card.author, template = jacket.name, mode = "generated")
                            Text(jacket.label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 6.dp))
                        }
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
                        app.nurtureCoordinator.onBookDeleted(id)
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
        MemoryPassage(
            initial = opened,
            memory = app.readingMemory,
            returnLabel = "回到拾遗册",
            close = { passage = null },
            bookTitle = card.title,
        ) { target, offset ->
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
                    colors = lektvoFilterChipColors(),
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
private fun DetailActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    trailing: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 6.dp),
            )
        }
        Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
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
