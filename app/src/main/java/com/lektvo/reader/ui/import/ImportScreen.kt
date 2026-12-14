package com.lektvo.reader.ui.import

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.importer.ImportFailure
import com.lektvo.reader.data.importer.ImportStage
import com.lektvo.reader.domain.chapter.ChapterRules
import com.lektvo.reader.domain.encoding.EncodingConfidence
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.ui.common.BookCover
import com.lektvo.reader.ui.common.SheetHeader
import com.lektvo.reader.ui.common.containerViewModel
import com.lektvo.reader.ui.common.formatCharCount
import com.lektvo.reader.ui.common.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(
    onCommitted: (String) -> Unit,
    onCancel: () -> Unit,
    viewModel: ImportViewModel = containerViewModel { ImportViewModel(it) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    androidx.activity.compose.BackHandler(state.chapterText == null) { viewModel.cancel() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) onCancel() else viewModel.import(uri)
    }
    LaunchedEffect(Unit) {
        if (state.preview == null && state.failure == null) {
            picker.launch(arrayOf("*/*"))
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is ImportEvent.Committed -> onCommitted(event.bookId)
                ImportEvent.Cancelled -> onCancel()
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("导入书籍", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = viewModel::cancel) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
        bottomBar = {
            if (state.preview != null) {
                ImportBottomBar(
                    busy = state.busy,
                    onCancel = viewModel::cancel,
                    onConfirm = viewModel::confirm,
                )
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            val preview = state.preview
            when {
                state.busy && preview == null -> ImportProgress(state)
                preview == null && state.failure == null && state.duplicateTitle == null ->
                    WaitingBlock { picker.launch(arrayOf("*/*")) }
                preview != null -> PreviewContent(state, viewModel)
            }
            if (state.busy && preview != null) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
        }
    }

    state.failure?.let { failure ->
        AlertDialog(
            onDismissRequest = { viewModel.clearFailure(); onCancel() },
            title = { Text("导入失败") },
            text = { Text(failureText(failure)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearFailure()
                    picker.launch(arrayOf("*/*"))
                }) { Text("重新选择") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.clearFailure(); onCancel() }) { Text("返回") }
            },
        )
    }
    state.duplicateTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { viewModel.clearFailure(); onCancel() },
            title = { Text("这本书已在书架") },
            text = { Text("《$title》的内容与已有书籍完全一致，没有重复导入。") },
            confirmButton = { TextButton(onClick = { viewModel.clearFailure(); onCancel() }) { Text("好") } },
        )
    }
    state.chapterText?.let { text ->
        ChapterPreviewSheet(text = text, onDismiss = viewModel::dismissChapterText)
    }
}

// ---------------------------------------------------------------- 进度

@Composable
private fun WaitingBlock(onRepick: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(Spacing.xl))
            Text(
                text = "等待选择文件…",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(Spacing.sm))
            TextButton(onClick = onRepick) { Text("重新选择文件") }
        }
    }
}

@Composable
private fun ImportProgress(state: ImportUiState) {
    val steps = listOf(
        ImportStage.COPYING to "复制文件",
        ImportStage.DETECTING to "识别编码",
        ImportStage.SCANNING to "切分章节",
    )
    val currentIndex = steps.indexOfFirst { it.first == state.stage }.coerceAtLeast(0)

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = Spacing.xxxl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(80.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.MenuBook,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
        Spacer(Modifier.height(Spacing.xl))
        Text(stageText(state.stage), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = state.fileName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Spacing.xxl))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            steps.forEachIndexed { index, (_, label) ->
                StepRow(
                    label = label,
                    done = index < currentIndex,
                    active = index == currentIndex,
                )
            }
        }

        Spacer(Modifier.height(Spacing.xl))
        if (state.stage == ImportStage.SCANNING) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun StepRow(label: String, done: Boolean, active: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            shape = CircleShape,
            color = when {
                done -> MaterialTheme.colorScheme.primary
                active -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            },
            contentColor = when {
                done -> MaterialTheme.colorScheme.onPrimary
                active -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(24.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (done) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                } else {
                    Text(
                        text = if (active) "…" else "",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
        Spacer(Modifier.width(Spacing.md))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (active || done) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------- 预览

@Composable
private fun PreviewContent(state: ImportUiState, viewModel: ImportViewModel) {
    val preview = state.preview ?: return
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Spacing.xl, end = Spacing.xl, top = Spacing.sm, bottom = Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BookCover(
                    title = state.title.ifBlank { preview.title },
                    modifier = Modifier.size(width = 72.dp, height = 100.dp),
                    corner = 14.dp,
                )
                Spacer(Modifier.width(Spacing.lg))
                Column(modifier = Modifier.weight(1f)) {
                    OutlinedTextField(
                        value = state.title,
                        onValueChange = viewModel::updateTitle,
                        label = { Text("书名") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    OutlinedTextField(
                        value = state.author,
                        onValueChange = viewModel::updateAuthor,
                        label = { Text("作者") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                StatTile(Icons.Filled.MenuBook, "${preview.chapters.size}", "章", Modifier.weight(1f))
                StatTile(Icons.Filled.TextFields, formatCharCount(preview.totalChars), "字", Modifier.weight(1f))
                StatTile(Icons.Filled.Storage, formatSize(preview.byteSize), "", Modifier.weight(1f))
            }
        }

        if (preview.confidence == EncodingConfidence.LOW) {
            item {
                NoticeRow(
                    icon = Icons.Filled.Warning,
                    text = "编码可能不正确，正文出现乱码时可在下方切换编码",
                    container = MaterialTheme.colorScheme.errorContainer,
                    content = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
        if (preview.usedFallback || state.message != null) {
            item {
                NoticeRow(
                    icon = Icons.Filled.Info,
                    text = state.message
                        ?: "未找到可靠的章节标题，已按每 ${ChapterRules.FALLBACK_CHARS_PER_CHAPTER} 字切分",
                    container = MaterialTheme.colorScheme.secondaryContainer,
                    content = MaterialTheme.colorScheme.onSecondaryContainer,
                    onDismiss = if (state.message != null) viewModel::dismissMessage else null,
                )
            }
        }

        item {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(vertical = Spacing.xs)) {
                    Text(
                        "更改编码或分章规则后会重新扫描，请核对下方目录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(Spacing.lg),
                    )
                    FieldRow(
                        label = "文本编码",
                        value = preview.encoding.displayName,
                        onPick = viewModel::changeEncoding,
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = Spacing.lg),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    RuleFieldRow(
                        currentRuleId = state.ruleId ?: preview.chosenRuleId,
                        onPick = viewModel::changeRule,
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = Spacing.lg),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    CustomRegexRow(
                        value = state.customRegex,
                        error = state.customRegexError,
                        onApply = { viewModel.applyCustomRegex(it) },
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("章节", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(Spacing.sm))
                Text(
                    text = "${preview.chapters.size} 章",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "点开可核对分章与编码",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        itemsIndexed(preview.chapters) { index, chapter ->
            Surface(
                onClick = { viewModel.openChapter(index) },
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${index + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(30.dp),
                    )
                    Text(
                        text = chapter.title,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(Spacing.sm))
                    Text(
                        text = "${chapter.charCount} 字",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportBottomBar(busy: Boolean, onCancel: () -> Unit, onConfirm: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.xl, vertical = Spacing.md)
                .navigationBarsPadding(),
        ) {
            Surface(
                onClick = onConfirm,
                enabled = !busy,
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier.padding(vertical = Spacing.lg),
                    contentAlignment = Alignment.Center,
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text("加入书架", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            TextButton(
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("取消") }
        }
    }
}

@Composable
private fun StatTile(icon: ImageVector, value: String, unit: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md)) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.height(Spacing.sm))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = MaterialTheme.typography.titleLarge)
                if (unit.isNotEmpty()) {
                    Spacer(Modifier.width(Spacing.xxs))
                    Text(
                        unit,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun NoticeRow(
    icon: ImageVector,
    text: String,
    container: Color,
    content: Color,
    onDismiss: (() -> Unit)? = null,
) {
    Surface(shape = RoundedCornerShape(16.dp), color = container, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = Spacing.lg, end = Spacing.sm, top = Spacing.md, bottom = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.md))
            Text(text, style = MaterialTheme.typography.labelMedium, color = content, modifier = Modifier.weight(1f))
            if (onDismiss != null) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "知道了", tint = content, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun FieldRow(label: String, value: String, onPick: (TextEncoding) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { open = true }
                .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(Spacing.xs))
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            TextEncoding.manualList.forEach { encoding ->
                DropdownMenuItem(
                    text = { Text(encoding.displayName) },
                    onClick = {
                        open = false
                        onPick(encoding)
                    },
                )
            }
        }
    }
}

@Composable
private fun RuleFieldRow(currentRuleId: String, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = remember(currentRuleId) {
        ChapterRules.byId(currentRuleId)?.displayName
            ?: if (currentRuleId == ChapterRules.FALLBACK_ID) "自动切分（未识别标题）" else "自定义正则"
    }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { open = true }
                .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("分章规则", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.width(180.dp),
            )
            Spacer(Modifier.width(Spacing.xs))
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ChapterRules.DEFAULT.forEach { rule ->
                DropdownMenuItem(
                    text = { Text(rule.displayName) },
                    onClick = {
                        open = false
                        onPick(rule.id)
                    },
                )
            }
        }
    }
}

@Composable
private fun CustomRegexRow(value: String, error: String?, onApply: (String) -> Unit) {
    var expanded by remember { mutableStateOf(value.isNotBlank()) }
    var text by remember(value) { mutableStateOf(value) }
    Column(modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("自定义正则", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                text = if (expanded) "收起" else "展开",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("章节标题正则") },
                    isError = error != null,
                    supportingText = { error?.let { Text(it) } },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row {
                    TextButton(onClick = { onApply(text) }) { Text("应用") }
                    TextButton(onClick = { expanded = false }) { Text("收起") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChapterPreviewSheet(text: ChapterText, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.xl)
                .padding(bottom = Spacing.xl)
                .navigationBarsPadding(),
        ) {
            SheetHeader(title = text.title, subtitle = "正文预览", onClose = onDismiss)
            Spacer(Modifier.height(Spacing.lg))
            Text(
                text = text.text.trim().ifEmpty { "（本章内容为空）" },
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontFamily = FontFamily.Serif,
                    lineHeight = 26.sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            )
        }
    }
}

private fun formatSize(bytes: Long): String =
    if (bytes >= 1024 * 1024) "%.1fMB".format(bytes / 1024.0 / 1024.0)
    else "${(bytes / 1024).coerceAtLeast(1)}KB"

private fun stageText(stage: ImportStage?): String = when (stage) {
    ImportStage.COPYING -> "正在复制文件"
    ImportStage.DETECTING -> "正在识别编码"
    ImportStage.SCANNING -> "正在切分章节"
    null -> "准备中"
}

private fun failureText(failure: ImportFailure): String = when (failure) {
    ImportFailure.EMPTY_FILE -> "文件内容为空，无法导入。"
    ImportFailure.NOT_TEXT -> "无法识别为文本文件，请确认选择的是 TXT 小说。"
    ImportFailure.OUT_OF_SPACE -> "设备剩余空间不足，无法保存这本书的副本。"
    ImportFailure.UNREADABLE -> "无法读取该文件，请重新选择。"
}
