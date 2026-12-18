package com.lektvo.reader.ui.keepsake

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.keepsake.KeepsakeExportResult
import com.lektvo.reader.domain.keepsake.KeepsakeCardModel
import com.lektvo.reader.domain.keepsake.buildKeepsakeCardModel
import com.lektvo.reader.ui.common.LocalAppContainer
import com.lektvo.reader.ui.common.theme.Clay
import com.lektvo.reader.ui.common.theme.Spacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KeepsakeScreen(
    bookId: String,
    initialRound: Int,
    onBack: () -> Unit,
    onOpenBook: () -> Unit,
    onExportImage: ((KeepsakeCardModel, Boolean) -> Unit)? = null,
) {
    val app = LocalAppContainer.current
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
    var showPreviewDialog by remember { mutableStateOf(false) }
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
                        showPreviewDialog = false
                        snackbar.showSnackbar("书笺图片已导出")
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
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("完本书笺", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    if (active != null) {
                        TextButton(onClick = { confirmReread = true }) { Text("开始重读") }
                    }
                },
            )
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

        val previewModel = remember(active, reflectionDraft, hideReflection) {
            buildKeepsakeCardModel(
                keepsake = active.copy(reflection = reflectionDraft),
                hideReflection = hideReflection,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = Spacing.xl, vertical = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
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

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Text("读后感", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = reflectionDraft,
                        onValueChange = { reflectionDraft = it },
                        placeholder = { Text("写下这一轮读毕时的心情或想法…") },
                        minLines = 3,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val saved = app.readingKeepsake.updateReflection(bookId, active.round, reflectionDraft)
                                    snackbar.showSnackbar(if (saved) "感想已保存" else "保存失败，请重试")
                                }
                            },
                        ) {
                            Text("保存感想")
                        }
                        OutlinedButton(onClick = { showPreviewDialog = true }) {
                            Text("预览与导出")
                        }
                    }
                }
            }

            if (roundMemories.isNotEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(Spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Text(
                            text = "${previewModel.roundLabel}拾遗（${roundMemories.size} 条）",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        roundMemories.take(10).forEach { item ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${if (item.kind == "clue") "留意" else "眉批"} · ${item.anchor.chapterTitle}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "“${item.anchor.excerpt}”",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (item.note.isNotBlank()) {
                                    Text(item.note, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(Spacing.lg))
        }

        if (showPreviewDialog) {
            KeepsakeExportPreviewDialog(
                model = previewModel,
                hideReflection = hideReflection,
                exporting = exportJob != null,
                onToggleHideReflection = { hideReflection = it },
                onDismiss = {
                    val wasExporting = exportJob != null
                    exportJob?.cancel()
                    exportJob = null
                    showPreviewDialog = false
                    if (wasExporting) {
                        scope.launch { snackbar.showSnackbar("已取消导出") }
                    }
                },
                onExport = {
                    val draft = reflectionDraft
                    val savedModel = buildKeepsakeCardModel(
                        keepsake = active.copy(reflection = draft),
                        hideReflection = hideReflection,
                    )
                    if (draft != active.reflection) {
                        scope.launch {
                            app.readingKeepsake.updateReflection(bookId, active.round, draft)
                        }
                    }
                    if (onExportImage != null) {
                        onExportImage(savedModel, hideReflection)
                        showPreviewDialog = false
                    } else {
                        launchExport(savedModel)
                    }
                },
            )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KeepsakePaperCard(
    model: KeepsakeCardModel,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = model.roundLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = model.bookTitle,
                        fontFamily = FontFamily.Serif,
                        fontSize = 24.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    model.bookAuthor?.let { author ->
                        Text(
                            text = "$author  著",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = Clay,
                ) {
                    Text(
                        text = model.sealLabel,
                        color = Color.White,
                        fontFamily = FontFamily.Serif,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp)

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                model.fields.forEach { field ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = field.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = field.value,
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
            }

            model.reflection?.let { note ->
                HorizontalDivider(thickness = 0.5.dp)
                Text(
                    text = note,
                    fontFamily = FontFamily.Serif,
                    style = MaterialTheme.typography.bodyLarge,
                    lineHeight = 26.sp,
                )
            }
        }
    }
}

@Composable
private fun KeepsakeExportPreviewDialog(
    model: KeepsakeCardModel,
    hideReflection: Boolean,
    exporting: Boolean,
    onToggleHideReflection: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onExport: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("书笺预览") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                KeepsakePaperCard(model = model)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("导出时隐藏读后感", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = hideReflection,
                        enabled = !exporting,
                        onCheckedChange = onToggleHideReflection,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (exporting) "取消导出" else "取消")
            }
        },
        confirmButton = {
            Button(onClick = onExport, enabled = !exporting) {
                Text(if (exporting) "导出中…" else "导出图片")
            }
        },
    )
}
