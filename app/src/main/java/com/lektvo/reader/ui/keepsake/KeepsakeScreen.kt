package com.lektvo.reader.ui.keepsake

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.keepsake.KeepsakeExportResult
import com.lektvo.reader.domain.keepsake.KeepsakeCardModel
import com.lektvo.reader.domain.keepsake.buildKeepsakeCardModel
import com.lektvo.reader.ui.common.EditionMotif
import com.lektvo.reader.ui.common.LocalAppContainer
import com.lektvo.reader.ui.common.drawEditionMotif
import com.lektvo.reader.ui.common.firstDisplayableGrapheme
import com.lektvo.reader.ui.common.icons.CloudDownload
import com.lektvo.reader.ui.common.icons.MoreHoriz
import com.lektvo.reader.ui.common.resolveEditionStyle
import com.lektvo.reader.ui.common.theme.PaperSerif
import com.lektvo.reader.ui.common.theme.Spacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeepsakeScreen(
    bookId: String,
    initialRound: Int,
    onBack: () -> Unit,
    onOpenBook: () -> Unit,
    onExportImage: ((KeepsakeCardModel, Boolean) -> Unit)? = null,
) {
    val app = LocalAppContainer.current
    val book by remember(bookId) { app.books.observeBook(bookId) }
        .collectAsStateWithLifecycle(initialValue = null)
    val keepsakes by remember(bookId) { app.readingKeepsake.observeKeepsakes(bookId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    var selectedRound by rememberSaveable(bookId, initialRound) { mutableIntStateOf(initialRound) }
    val active = keepsakes.firstOrNull { it.round == selectedRound } ?: keepsakes.firstOrNull()
    val roundMemories by remember(bookId, active?.round) {
        app.readingMemory.observeRound(bookId, active?.round ?: initialRound)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    var reflectionDraft by rememberSaveable(bookId, active?.round) {
        mutableStateOf(active?.reflection.orEmpty())
    }
    LaunchedEffect(active?.round, active?.reflection) {
        if (active != null && reflectionDraft.isEmpty() && active.reflection.isNotEmpty()) {
            reflectionDraft = active.reflection
        }
    }

    var hideReflection by rememberSaveable { mutableStateOf(false) }
    var showEditReflectionSheet by remember { mutableStateOf(false) }
    var showRoundMemoriesSheet by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var confirmReread by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun launchExport(model: KeepsakeCardModel) {
        exportJob?.cancel()
        exportJob = scope.launch {
            try {
                when (val result = app.keepsakeExporter.export(model)) {
                    is KeepsakeExportResult.Success -> {
                        snackbar.showSnackbar("书笺图片已保存")
                    }
                    KeepsakeExportResult.Cancelled -> {
                        snackbar.showSnackbar("已取消导出")
                    }
                    is KeepsakeExportResult.OutOfSpace -> {
                        val action = snackbar.showSnackbar(
                            message = result.message,
                            actionLabel = "重试",
                            duration = SnackbarDuration.Long,
                        )
                        if (action == SnackbarResult.ActionPerformed) launchExport(model)
                    }
                    is KeepsakeExportResult.Failure -> {
                        val action = snackbar.showSnackbar(
                            message = "导出失败：${result.message}",
                            actionLabel = "重试",
                            duration = SnackbarDuration.Long,
                        )
                        if (action == SnackbarResult.ActionPerformed) launchExport(model)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                exportJob = null
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        topBar = {
            CenterAlignedTopAppBar(
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Text(
                        text = "完本书笺",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                actions = {
                    if (active != null) {
                        Box {
                            IconButton(onClick = { showOverflowMenu = true }) {
                                Icon(Icons.Outlined.MoreHoriz, contentDescription = "更多操作")
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(if (hideReflection) "在书笺显示读后感" else "在书笺隐藏读后感") },
                                    onClick = {
                                        hideReflection = !hideReflection
                                        showOverflowMenu = false
                                    },
                                )
                                if (roundMemories.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("本轮拾遗（${roundMemories.size} 条）") },
                                        onClick = {
                                            showOverflowMenu = false
                                            showRoundMemoriesSheet = true
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("开始新一轮重读") },
                                    onClick = {
                                        showOverflowMenu = false
                                        confirmReread = true
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (active != null) {
                val modelForExport = buildKeepsakeCardModel(
                    keepsake = active.copy(reflection = reflectionDraft),
                    hideReflection = hideReflection,
                    coverTemplate = book?.coverTemplate,
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = Spacing.xl, vertical = Spacing.md),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        TextButton(onClick = { showEditReflectionSheet = true }) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (reflectionDraft.isBlank()) "写读后感" else "编辑感想")
                        }
                        val exporting = exportJob != null
                        Button(
                            onClick = {
                                if (exporting) {
                                    exportJob?.cancel()
                                    exportJob = null
                                    scope.launch { snackbar.showSnackbar("已取消导出") }
                                } else {
                                    if (reflectionDraft != active.reflection) {
                                        scope.launch {
                                            app.readingKeepsake.updateReflection(bookId, active.round, reflectionDraft)
                                        }
                                    }
                                    if (onExportImage != null) {
                                        onExportImage(modelForExport, hideReflection)
                                    } else {
                                        launchExport(modelForExport)
                                    }
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.onBackground,
                                contentColor = MaterialTheme.colorScheme.background,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CloudDownload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (exporting) "导出中，点击取消" else "保存图片",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        if (active == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(Spacing.xl),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("暂无这一轮的完本书笺", style = MaterialTheme.typography.bodyLarge)
            }
            return@Scaffold
        }

        val previewModel = remember(active, reflectionDraft, hideReflection, book?.coverTemplate) {
            buildKeepsakeCardModel(
                keepsake = active.copy(reflection = reflectionDraft),
                hideReflection = hideReflection,
                coverTemplate = book?.coverTemplate,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.xl, vertical = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            if (keepsakes.size > 1) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    items(keepsakes, key = { it.round }) { item ->
                        FilterChip(
                            selected = item.round == active.round,
                            onClick = {
                                selectedRound = item.round
                                reflectionDraft = item.reflection
                            },
                            label = {
                                Text(if (item.round == 1) "初读" else "第 ${item.round} 轮")
                            },
                        )
                    }
                }
            }

            KeepsakePaperCard(model = previewModel)

            if (hideReflection && reflectionDraft.isNotBlank()) {
                Text(
                    text = "当前已隐藏读后感，导出图片与预览均不含感想内容；点下方「编辑感想」仍可修改。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            Spacer(Modifier.height(Spacing.sm))
        }

        if (showEditReflectionSheet) {
            EditReflectionSheet(
                initialText = reflectionDraft,
                hideReflection = hideReflection,
                onToggleHideReflection = { hideReflection = it },
                onSave = { updatedText ->
                    reflectionDraft = updatedText
                    showEditReflectionSheet = false
                    scope.launch {
                        val saved = app.readingKeepsake.updateReflection(bookId, active.round, updatedText)
                        snackbar.showSnackbar(if (saved) "感想已保存" else "保存失败，请重试")
                    }
                },
                onDismiss = { showEditReflectionSheet = false },
            )
        }

        if (showRoundMemoriesSheet) {
            ModalBottomSheet(
                onDismissRequest = { showRoundMemoriesSheet = false },
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = Spacing.xl, vertical = Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Text(
                        text = "${previewModel.roundLabel}拾遗（${roundMemories.size} 条）",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "本轮眉批与留意仅在应用内回顾，不会写入导出的完本书笺图片。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().height(340.dp),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        items(roundMemories, key = { it.id }) { item ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "${if (item.kind == "clue") "留意" else "眉批"} · ${item.anchor.chapterTitle}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "“${item.anchor.excerpt}”",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = PaperSerif,
                                )
                                if (item.note.isNotBlank()) {
                                    Text(item.note, style = MaterialTheme.typography.bodyMedium)
                                }
                                HorizontalDivider(thickness = 0.5.dp)
                            }
                        }
                    }
                    Spacer(Modifier.height(Spacing.md))
                }
            }
        }
    }

    if (confirmReread && active != null) {
        AlertDialog(
            onDismissRequest = { confirmReread = false },
            title = { Text("开启新一轮重读？") },
            text = { Text("初读与历史轮次的书笺、感想和拾遗会完整保留，新轮次将从第一章独立记录。") },
            dismissButton = { TextButton(onClick = { confirmReread = false }) { Text("取消") } },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReread = false
                        scope.launch {
                            app.readingKeepsake.startReread(bookId)
                            onOpenBook()
                        }
                    },
                ) { Text("开始重读") }
            },
        )
    }
}

/**
 * Edition + Mono 装帧书笺海报预览（与 KeepsakeImageExporter.renderBitmap 共用配色、图形、可见字段与感想截断规则）。
 * 书笺本身保持纸质印制品配色（顶部书籍装帧色 + 下半纯白纸面），不随系统夜间模式反色变形。
 */
@Composable
fun KeepsakePaperCard(
    model: KeepsakeCardModel,
    modifier: Modifier = Modifier,
) {
    val style = remember(model.bookTitle, model.coverTemplate) {
        resolveEditionStyle(model.bookTitle, model.coverTemplate)
    }
    val leadGlyph = remember(model.bookTitle) { firstDisplayableGrapheme(model.bookTitle) }
    val paperBg = Color.White
    val paperInk = Color(0xFF121214)
    val paperMuted = Color(0xFF6E6E73)
    val paperRule = Color(0xFFE5E5E8)

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = paperBg,
        border = BorderStroke(0.5.dp, paperRule),
        shadowElevation = 4.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 上半装帧封面海报区
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(style.background),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Lektvo",
                            color = style.ink,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = (-0.4).sp,
                        )
                        if (model.finishedDate.isNotBlank()) {
                            Text(
                                text = model.finishedDate,
                                color = style.ink,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    HorizontalDivider(
                        thickness = 1.dp,
                        color = style.ink.copy(alpha = 0.7f),
                    )

                    Text(
                        text = model.bookTitle,
                        color = style.ink,
                        fontSize = 26.sp,
                        lineHeight = 33.sp,
                        fontWeight = FontWeight.Bold,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = model.bookAuthor.orEmpty(),
                            color = style.ink.copy(alpha = 0.82f),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = model.roundLabel,
                            color = style.ink.copy(alpha = 0.88f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                // 装帧装饰图案区
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(144.dp)
                        .clip(RoundedCornerShape(0.dp))
                        .clearAndSetSemantics {},
                ) {
                    if (style.motif == EditionMotif.GLYPH && leadGlyph != null) {
                        Text(
                            text = leadGlyph,
                            color = style.accent,
                            fontSize = 132.sp,
                            lineHeight = 132.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 16.dp),
                        )
                    } else {
                        val effective = if (style.motif == EditionMotif.GLYPH) EditionMotif.RINGS else style.motif
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawEditionMotif(effective, style.accent)
                        }
                    }
                }
            }

            // 下半白底内容区
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(paperBg)
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                model.displayReflection?.takeIf { it.isNotBlank() }?.let { note ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "读后感",
                            color = paperInk,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = note,
                            color = paperInk,
                            fontFamily = PaperSerif,
                            fontSize = 16.sp,
                            lineHeight = 25.sp,
                        )
                    }
                    HorizontalDivider(thickness = 0.75.dp, color = paperRule)
                }

                val metrics = model.metricFields
                if (metrics.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        metrics.chunked(3).forEach { rowFields ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                rowFields.forEach { field ->
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = field.label,
                                            color = paperMuted,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                        )
                                        Text(
                                            text = field.value,
                                            color = paperInk,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                repeat(3 - rowFields.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = Color(0xFFF0F0F3))
                }

                // 底部阅读起止日期
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (model.startedDate != null) {
                        Text(
                            text = model.startedDate,
                            color = paperMuted,
                            fontSize = 12.sp,
                        )
                        Text(
                            text = "→",
                            color = paperInk,
                            fontSize = 14.sp,
                        )
                        Text(
                            text = model.finishedDate,
                            color = paperMuted,
                            fontSize = 12.sp,
                        )
                    } else {
                        Text(
                            text = model.roundLabel,
                            color = paperMuted,
                            fontSize = 12.sp,
                        )
                        Text(
                            text = model.finishedDate,
                            color = paperMuted,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditReflectionSheet(
    initialText: String,
    hideReflection: Boolean,
    onToggleHideReflection: (Boolean) -> Unit,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(initialText) { mutableStateOf(initialText) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Spacing.xl, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text("编辑读后感", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("写下这一轮读毕时的心情或想法…") },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("在书笺中隐藏读后感", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "开启后预览与导出的图片都不包含感想，已写内容仍会保留",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = hideReflection, onCheckedChange = onToggleHideReflection)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(Modifier.width(Spacing.sm))
                Button(onClick = { onSave(draft) }) { Text("保存感想") }
            }
            Spacer(Modifier.height(Spacing.md))
        }
    }
}
