package com.lektvo.reader.ui.import

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChevronRight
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.importer.ImportFailure
import com.lektvo.reader.data.importer.ImportStage
import com.lektvo.reader.domain.chapter.ChapterRules
import com.lektvo.reader.domain.encoding.EncodingConfidence
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.ui.common.BookCover
import com.lektvo.reader.ui.common.SectionLabel
import com.lektvo.reader.ui.common.containerViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(
    onCommitted: (String) -> Unit,
    onCancel: () -> Unit,
    viewModel: ImportViewModel = containerViewModel { ImportViewModel(it) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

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
                title = {
                    Text(
                        text = if (state.preview == null) "导入 TXT" else "确认目录",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    TextButton(onClick = viewModel::cancel) { Text("取消") }
                },
                actions = {
                    if (state.preview != null) {
                        TextButton(enabled = !state.busy, onClick = viewModel::confirm) {
                            Text("完成", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            val preview = state.preview
            when {
                state.busy && preview == null -> WorkingBlock(state)
                preview == null && state.failure == null && state.duplicateTitle == null -> WaitingBlock { picker.launch(arrayOf("*/*")) }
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
        AlertDialog(
            onDismissRequest = viewModel::dismissChapterText,
            title = { Text(text.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Text(
                    text = text.text.trim().ifEmpty { "（本章内容为空）" },
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = { TextButton(onClick = viewModel::dismissChapterText) { Text("关闭") } },
        )
    }
}

@Composable
private fun WaitingBlock(onRepick: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(18.dp))
            Text(
                text = "等待选择文件…",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onRepick) { Text("重新选择文件") }
        }
    }
}

@Composable
private fun WorkingBlock(state: ImportUiState) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(80.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.MenuBook,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
        Spacer(Modifier.height(22.dp))
        Text(stageText(state.stage), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            text = state.fileName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(24.dp))
        if (state.stage == ImportStage.SCANNING) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun PreviewContent(state: ImportUiState, viewModel: ImportViewModel) {
    val preview = state.preview ?: return
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BookCover(
                    title = state.title.ifBlank { preview.title },
                    modifier = Modifier.size(width = 66.dp, height = 92.dp),
                    corner = 14.dp,
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    OutlinedTextField(
                        value = state.title,
                        onValueChange = viewModel::updateTitle,
                        label = { Text("书名") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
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
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(Icons.Filled.MenuBook, "${preview.chapters.size}", "章", Modifier.weight(1f))
                StatTile(Icons.Filled.TextFields, formatChars(preview.totalChars), "字", Modifier.weight(1f))
                StatTile(Icons.Filled.Storage, formatSize(preview.byteSize), "", Modifier.weight(1f))
            }
        }

        if (preview.confidence == EncodingConfidence.LOW) {
            item {
                NoticeRow(
                    icon = Icons.Filled.Warning,
                    text = "编码可能不正确，正文出现乱码时可切换编码",
                    container = MaterialTheme.colorScheme.errorContainer,
                    content = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
        if (preview.usedFallback) {
            item {
                NoticeRow(
                    icon = Icons.Filled.Info,
                    text = "未找到可靠章节标题，已按每 ${ChapterRules.FALLBACK_CHARS_PER_CHAPTER} 字切分",
                    container = MaterialTheme.colorScheme.secondaryContainer,
                    content = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    FieldRow(
                        label = "文本编码",
                        value = preview.encoding.displayName,
                        onPick = viewModel::changeEncoding,
                        options = TextEncoding.manualList.map { it.displayName },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    RuleFieldRow(
                        currentRuleId = state.ruleId ?: preview.chosenRuleId,
                        onPick = viewModel::changeRule,
                    )
                }
            }
        }

        item {
            CustomRegexRow(
                value = state.customRegex,
                error = state.customRegexError,
                onValueChange = { viewModel.applyCustomRegex(it) },
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionLabel("章节", color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "· ${preview.chapters.size}",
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
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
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
                    Spacer(Modifier.width(10.dp))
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
private fun StatTile(icon: ImageVector, value: String, unit: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = MaterialTheme.typography.titleLarge)
                if (unit.isNotEmpty()) {
                    Spacer(Modifier.width(2.dp))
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
private fun NoticeRow(icon: ImageVector, text: String, container: androidx.compose.ui.graphics.Color, content: androidx.compose.ui.graphics.Color) {
    Surface(shape = RoundedCornerShape(16.dp), color = container, modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, color = content)
        }
    }
}

@Composable
private fun FieldRow(label: String, value: String, onPick: (TextEncoding) -> Unit, options: List<String>) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { open = true }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("分章规则", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(180.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun CustomRegexRow(value: String, error: String?, onValueChange: (String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var text by remember(value) { mutableStateOf(value) }
    if (!editing) {
        TextButton(onClick = { editing = true }) { Text("使用自定义正则分章") }
        return
    }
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
            TextButton(onClick = { onValueChange(text) }) { Text("应用") }
            TextButton(onClick = { editing = false }) { Text("收起") }
        }
    }
}

private fun formatChars(chars: Int): String =
    if (chars >= 10_000) "${chars / 10_000}.${(chars % 10_000) / 1_000}万" else chars.toString()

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
