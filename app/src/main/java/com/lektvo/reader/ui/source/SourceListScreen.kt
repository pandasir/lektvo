package com.lektvo.reader.ui.source

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import com.lektvo.reader.ui.common.icons.BugReport
import com.lektvo.reader.ui.common.icons.CloudDownload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.domain.source.Source
import com.lektvo.reader.domain.source.SourceKind
import com.lektvo.reader.ui.common.SegmentedPills
import com.lektvo.reader.ui.common.containerViewModel
import com.lektvo.reader.ui.common.theme.Spacing

/**
 * 源管理（任务 5.1 / 5.2 / 5.4）。
 *
 * 关键取舍：3900 条源逐条启用不现实，所以列表必须支持「按分组批量启用」，
 * 并在超过搜索上限时明确提示——不然用户会以为搜索坏了。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceListScreen(
    onBack: () -> Unit,
    onImport: () -> Unit,
    onDebug: (sourceUrl: String, name: String) -> Unit,
    onOpenFeed: (sourceUrl: String, name: String) -> Unit = { _, _ -> },
    onSearch: () -> Unit = {},
    initialKind: SourceKind = SourceKind.BOOK,
    viewModel: SourceListViewModel = containerViewModel(key = "sources-${initialKind.name}") {
        SourceListViewModel(it, initialKind)
    },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("书源", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = onSearch) {
                        Icon(Icons.Filled.Search, contentDescription = "搜书")
                    }
                    IconButton(onClick = onImport) {
                        Icon(Icons.Filled.CloudDownload, contentDescription = "导入源")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Column(modifier = Modifier.padding(horizontal = Spacing.xl)) {
                SegmentedPills(
                    options = SourceKind.entries,
                    selected = state.kind,
                    onSelect = viewModel::setKind,
                    label = { it.label },
                    fillWidth = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Spacing.sm))
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text(
                    text = "共 ${state.total} 个 · 已启用 ${state.enabled} 个" +
                        if (state.overSearchLimit) "（超过 ${SourceSearchLimit.MAX_SOURCES} 个，搜索只取前 ${SourceSearchLimit.MAX_SOURCES} 个）" else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (state.overSearchLimit) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Spacing.sm))
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::setQuery,
                    placeholder = { Text("搜索源名称") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Spacing.sm))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    item {
                        FilterChip(
                            selected = state.groupFilter == null,
                            onClick = { viewModel.setGroup(null) },
                            label = { Text("全部") },
                        )
                    }
                    items(state.groups) { group ->
                        FilterChip(
                            selected = state.groupFilter == group,
                            onClick = { viewModel.setGroup(group) },
                            label = { Text(group, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
                state.groupFilter?.let { group ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "分组「$group」",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { viewModel.setGroupEnabled(group, true) }) { Text("全部启用") }
                        TextButton(onClick = { viewModel.setGroupEnabled(group, false) }) { Text("全部停用") }
                    }
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(
                    start = Spacing.xl, end = Spacing.xl, top = Spacing.sm, bottom = Spacing.xxxl,
                ),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                items(state.sources, key = { it.url }) { source ->
                    SourceRow(
                        source = source,
                        onToggle = { viewModel.toggleEnabled(source) },
                        onClick = { viewModel.openDetail(source) },
                    )
                }
                if (state.sources.isEmpty()) {
                    item {
                        Text(
                            text = if (state.total == 0) "还没有导入任何${state.kind.label}，点右上角导入。" else "没有匹配的源",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = Spacing.xl),
                        )
                    }
                }
            }
        }
    }

    state.detail?.let { source ->
        SourceDetailSheet(
            source = source,
            kind = state.kind,
            onDismiss = viewModel::closeDetail,
            onToggle = { viewModel.toggleEnabled(source) },
            onDelete = { viewModel.requestDelete(source) },
            onDebug = {
                viewModel.closeDetail()
                onDebug(source.url, source.name)
            },
            onOpenFeed = if (state.kind == SourceKind.RSS) {
                { viewModel.closeDetail(); onOpenFeed(source.url, source.name) }
            } else {
                null
            },
        )
    }

    state.confirmDelete?.let { source ->
        AlertDialog(
            onDismissRequest = viewModel::cancelDelete,
            title = { Text("删除这个${state.kind.label}？") },
            text = { Text("「${source.name}」会被移除，已导入的书与阅读进度不受影响。") },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDelete) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = viewModel::cancelDelete) { Text("取消") } },
        )
    }
}

@Composable
private fun SourceRow(source: Source, onToggle: () -> Unit, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = source.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = listOfNotNull(
                        source.group,
                        if (source.needsScript) "需脚本" else null,
                    ).joinToString(" · ").ifEmpty { "无分组" },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (source.needsScript) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (source.needsScript) {
                Icon(
                    Icons.Filled.Warning,
                    contentDescription = "需要脚本",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(Spacing.sm))
            }
            Switch(checked = source.enabled, onCheckedChange = { onToggle() })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourceDetailSheet(
    source: Source,
    kind: SourceKind,
    onDismiss: () -> Unit,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    onDebug: () -> Unit,
    onOpenFeed: (() -> Unit)? = null,
) {
    val ruleJson = source.ruleJson
    val clipboard = LocalClipboardManager.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.xl)
                .padding(bottom = Spacing.xxl),
        ) {
            Text(source.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = source.url,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Spacing.md))

            if (source.needsScript) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "该源的规则包含脚本，本应用不执行脚本，抓取可能失败或内容不完整。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(Spacing.md),
                    )
                }
                Spacer(Modifier.height(Spacing.md))
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("规则原文", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { clipboard.setText(AnnotatedString(ruleJson)) }) { Text("复制") }
            }
            Spacer(Modifier.height(Spacing.sm))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = ruleJson,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(Spacing.md).height(180.dp),
                )
            }
            Spacer(Modifier.height(Spacing.lg))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                if (onOpenFeed != null) {
                    TextButton(onClick = onOpenFeed) { Text("打开订阅") }
                }
                TextButton(onClick = onDebug) {
                    Icon(Icons.Filled.BugReport, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.xs))
                    Text("测试规则")
                }
                TextButton(onClick = onToggle) { Text(if (source.enabled) "停用" else "启用") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
