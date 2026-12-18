package com.lektvo.reader.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.R
import com.lektvo.reader.data.AppearanceMode
import com.lektvo.reader.domain.assistant.AssistantProviderKind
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
    var confirmAssistantOpen by remember { mutableStateOf(false) }
    var assistantConfigOpen by remember { mutableStateOf(false) }
    var endpointDraft by remember { mutableStateOf(state.assistantConfig.endpoint) }
    var modelDraft by remember { mutableStateOf(state.assistantConfig.modelName) }
    var apiKeyDraft by remember { mutableStateOf("") }

    val showAssistantConfig = assistantConfigOpen ||
        state.assistantConfig.isReadyForRequests() ||
        state.assistantConfig.providerKind != AssistantProviderKind.ON_DEVICE ||
        state.assistantConfig.endpoint.isNotBlank()

    LaunchedEffect(state.assistantConfig.endpoint, state.assistantConfig.modelName) {
        endpointDraft = state.assistantConfig.endpoint
        modelDraft = state.assistantConfig.modelName
    }

    if (licenseOpen) {
        val resources = LocalContext.current.resources
        val license = remember { resources.openRawResource(R.raw.source_han_serif_license).bufferedReader().use { it.readText() } }
        AlertDialog(
            onDismissRequest = { licenseOpen = false },
            title = { Text("思源宋体许可") },
            text = { Text(license, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { licenseOpen = false }) { Text("关闭") } },
        )
    }

    if (confirmAssistantOpen) {
        val pendingConfig = state.assistantConfig.copy(
            endpoint = endpointDraft.trim(),
            modelName = modelDraft.trim(),
        )
        val disclosure = pendingConfig.disclosure()
        AlertDialog(
            onDismissRequest = { confirmAssistantOpen = false },
            title = { Text("确认启用书童") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text("处理位置：${disclosure.location}")
                    Text("接收方：${disclosure.recipient}")
                    Text("发送范围：${disclosure.sendScope}")
                    Text("绝不发送：${disclosure.excludedScope}")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmAssistantOpen = false
                        assistantConfigOpen = true
                        viewModel.confirmAndEnableAssistant()
                    },
                ) { Text("确认启用") }
            },
            dismissButton = {
                TextButton(onClick = { confirmAssistantOpen = false }) { Text("暂不启用") }
            },
        )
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

            SettingsGroup(title = "书童（可选）") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("启用书童", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = if (state.assistantConfig.isReadyForRequests()) "已启用，仅使用已读正文片段" else "默认关闭，关闭时仍可离线回顾",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.assistantConfig.isReadyForRequests(),
                        onCheckedChange = { wantEnable ->
                            if (wantEnable) {
                                assistantConfigOpen = true
                                val needsEndpoint = state.assistantConfig.providerKind != AssistantProviderKind.ON_DEVICE
                                if (needsEndpoint && endpointDraft.trim().isEmpty()) {
                                    viewModel.reportAssistantNotice("请先填写并保存服务地址，再开启书童")
                                } else {
                                    if (needsEndpoint && (
                                            endpointDraft.trim() != state.assistantConfig.endpoint.trim() ||
                                                modelDraft.trim() != state.assistantConfig.modelName.trim()
                                        )
                                    ) {
                                        viewModel.saveAssistantEndpoint(endpointDraft, modelDraft)
                                    }
                                    confirmAssistantOpen = true
                                }
                            } else {
                                viewModel.disableAssistant()
                            }
                        },
                    )
                }
                if (!showAssistantConfig) {
                    TextButton(
                        onClick = { assistantConfigOpen = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("配置服务方与接口", modifier = Modifier.weight(1f))
                        Text("展开")
                    }
                }
                if (showAssistantConfig) {
                    Spacer(Modifier.height(Spacing.md))
                    SegmentedPills(
                        options = AssistantProviderKind.entries,
                        selected = state.assistantConfig.providerKind,
                        onSelect = { kind ->
                            assistantConfigOpen = true
                            viewModel.setAssistantProvider(kind)
                        },
                        label = { it.label },
                        fillWidth = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    val disclosure = state.assistantConfig.disclosure()
                    Text(
                        text = "${disclosure.location} · 接收方：${disclosure.recipient}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.assistantConfig.providerKind != AssistantProviderKind.ON_DEVICE) {
                        Spacer(Modifier.height(Spacing.md))
                        OutlinedTextField(
                            value = endpointDraft,
                            onValueChange = { endpointDraft = it },
                            label = { Text("接口地址（OpenAI 兼容）") },
                            placeholder = {
                                Text(
                                    if (state.assistantConfig.providerKind == AssistantProviderKind.LAN) {
                                        "http://192.168.1.10:11434/v1"
                                    } else {
                                        "https://api.example.com/v1"
                                    },
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(Spacing.sm))
                        OutlinedTextField(
                            value = modelDraft,
                            onValueChange = { modelDraft = it },
                            label = { Text("模型名称") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(Spacing.sm))
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            OutlinedButton(
                                onClick = {
                                    assistantConfigOpen = true
                                    viewModel.saveAssistantEndpoint(endpointDraft, modelDraft)
                                },
                            ) {
                                Text("保存地址")
                            }
                        }
                        Spacer(Modifier.height(Spacing.sm))
                        OutlinedTextField(
                            value = apiKeyDraft,
                            onValueChange = { apiKeyDraft = it },
                            label = { Text(if (state.assistantHasApiKey) "API 密钥（已安全保存，留空不改）" else "API 密钥（可选）") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(Spacing.sm))
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            OutlinedButton(
                                enabled = apiKeyDraft.isNotBlank(),
                                onClick = {
                                    viewModel.saveAssistantApiKey(apiKeyDraft)
                                    apiKeyDraft = ""
                                },
                            ) { Text("保存密钥") }
                            if (state.assistantHasApiKey) {
                                TextButton(onClick = { viewModel.clearAssistantApiKey() }) { Text("清除密钥") }
                            }
                        }
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    OutlinedButton(
                        onClick = { viewModel.testAssistantConnection(endpointDraft, modelDraft) },
                        enabled = !state.assistantTesting,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (state.assistantTesting) "正在检测…" else "检测服务可用性")
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    TextButton(
                        onClick = viewModel::disableAndClearAssistantRecords,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("停用并清理全部书童记录")
                    }
                }
                state.assistantStatusMessage?.let { msg ->
                    Spacer(Modifier.height(Spacing.sm))
                    Text(msg, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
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
                    text = "默认纯本地：不联网、不申请多余权限，导入的副本保存在应用私有目录，卸载即删除。\n只有你导入书源或主动确认启用书童后，应用才会访问对应服务。",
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
