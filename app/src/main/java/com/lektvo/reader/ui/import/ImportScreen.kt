package com.lektvo.reader.ui.import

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.importer.ImportFailure
import com.lektvo.reader.data.importer.ImportStage
import com.lektvo.reader.domain.chapter.ChapterRules
import com.lektvo.reader.domain.encoding.EncodingConfidence
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.ui.common.containerViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(
    onCommitted: (String) -> Unit,
    onCancel: () -> Unit,
    viewModel: ImportViewModel = containerViewModel { ImportViewModel(it) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // SAF 选文件：进入本页即拉起系统选择器，取消则直接回到书架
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
        topBar = {
            TopAppBar(
                title = { Text(if (state.preview == null) "导入 TXT" else "确认目录") },
                navigationIcon = {
                    TextButton(onClick = viewModel::cancel) { Text("取消") }
                },
                actions = {
                    if (state.preview != null) {
                        TextButton(
                            enabled = !state.busy,
                            onClick = viewModel::confirm,
                        ) { Text("完成") }
                    }
                },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            val preview = state.preview
            when {
                state.busy && preview == null -> WorkingBlock(state)
                preview == null && state.failure == null && state.duplicateTitle == null ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = "等待选择文件…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { picker.launch(arrayOf("*/*")) }) {
                                Text("重新选择文件")
                            }
                        }
                    }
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
private fun WorkingBlock(state: ImportUiState) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stageText(state.stage), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        Text(
            text = state.fileName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        if (state.stage == ImportStage.SCANNING) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(
                progress = { state.progress },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PreviewContent(state: ImportUiState, viewModel: ImportViewModel) {
    val preview = state.preview ?: return
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = state.title,
            onValueChange = viewModel::updateTitle,
            label = { Text("书名") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = state.author,
            onValueChange = viewModel::updateAuthor,
            label = { Text("作者") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${preview.chapters.size} 章 · ${preview.totalChars} 字",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "· ${(preview.byteSize / 1024).coerceAtLeast(1)}KB",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (preview.confidence == EncodingConfidence.LOW) {
            Text(
                text = "编码可能不正确，正文出现乱码可切换编码",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (preview.usedFallback) {
            Text(
                text = "未找到可靠章节标题，已按每 ${ChapterRules.FALLBACK_CHARS_PER_CHAPTER} 字切分",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EncodingPicker(current = preview.encoding, onPick = viewModel::changeEncoding)
            RulePicker(
                currentRuleId = state.ruleId ?: preview.chosenRuleId,
                onPick = viewModel::changeRule,
            )
        }

        Spacer(Modifier.height(8.dp))
        CustomRegexRow(
            value = state.customRegex,
            error = state.customRegexError,
            onValueChange = { viewModel.applyCustomRegex(it) },
        )

        Spacer(Modifier.height(8.dp))
        Text(
            text = "点开任意一章可确认分章与编码是否正确",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Divider(modifier = Modifier.padding(vertical = 6.dp))

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            itemsIndexed(preview.chapters) { index, chapter ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.openChapter(index) }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = chapter.title,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${chapter.charCount} 字",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun EncodingPicker(current: TextEncoding, onPick: (TextEncoding) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = { open = true },
            label = { Text("编码：${current.displayName}") },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
        )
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
private fun RulePicker(currentRuleId: String, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = remember(currentRuleId) {
        ChapterRules.byId(currentRuleId)?.displayName
            ?: if (currentRuleId == ChapterRules.FALLBACK_ID) "自动切分（未识别标题）" else "自定义正则"
    }
    Box {
        AssistChip(
            onClick = { open = true },
            label = { Text("规则：$label", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
        )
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
            modifier = Modifier.fillMaxWidth(),
        )
        Row {
            TextButton(onClick = { onValueChange(text) }) { Text("应用") }
            TextButton(onClick = { editing = false }) { Text("收起") }
        }
    }
}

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
