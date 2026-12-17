package com.lektvo.reader.ui.settings

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.AlertDialog
import com.lektvo.reader.R
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.AppearanceMode
import com.lektvo.reader.ui.common.SegmentedPills
import com.lektvo.reader.ui.common.containerViewModel
import com.lektvo.reader.ui.common.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onSources: () -> Unit,
    onBack: (() -> Unit)? = null,
    viewModel: SettingsViewModel = containerViewModel { SettingsViewModel(it) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    var licenseOpen by remember { mutableStateOf(false) }
    if (licenseOpen) {
        val resources = LocalContext.current.resources
        val license = remember { resources.openRawResource(R.raw.source_han_serif_license).bufferedReader().use { it.readText() } }
        AlertDialog(onDismissRequest = { licenseOpen = false }, title = { Text("思源宋体许可") },
            text = { Text(license, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { licenseOpen = false }) { Text("关闭") } })
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("设置", style = MaterialTheme.typography.displaySmall) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.xl, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.xl),
        ) {
            SettingsGroup(title = "外观") {
                Text(
                    text = "书架与导入界面的明暗模式。阅读器始终使用自己的阅读主题。",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Spacing.md))
                SegmentedPills(
                    options = AppearanceMode.entries,
                    selected = state.appearance,
                    onSelect = viewModel::setAppearance,
                    label = { it.label },
                    fillWidth = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            SettingsGroup(title = "内容来源") {
                TextButton(onClick = onSources, modifier = Modifier.fillMaxWidth()) {
                    Text("书源与订阅源管理", modifier = Modifier.weight(1f))
                    Text("管理")
                }
            }
            SettingsGroup(title = "书库") {
                InfoRow("书籍", "${state.bookCount} 本")
                InfoRow("占用空间", formatBytes(state.storageBytes))
                InfoRow("可用空间", formatBytes(state.freeBytes))
            }

            SettingsGroup(title = "关于") {
                TextButton(onClick = { licenseOpen = true }) { Text("思源宋体许可") }
                InfoRow("版本", state.versionName.ifBlank { "—" })
                Spacer(Modifier.height(Spacing.sm))
                Text(
                    text = "默认纯本地：不联网、不申请多余权限，导入的副本保存在应用私有目录，卸载即删除。\n只有你导入书源并启用后，应用才会访问对应站点。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(Spacing.xxl))
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(bottom = Spacing.sm),
        )
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(Spacing.lg)) { content() }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.1f GB".format(bytes / 1024.0 / 1024.0 / 1024.0)
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
    bytes >= 1024L -> "${bytes / 1024} KB"
    else -> "$bytes B"
}
