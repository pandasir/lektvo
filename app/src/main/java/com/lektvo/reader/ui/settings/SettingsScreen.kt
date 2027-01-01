package com.lektvo.reader.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.R
import com.lektvo.reader.data.AppearanceMode
import com.lektvo.reader.domain.assistant.AssistantProviderKind
import com.lektvo.reader.domain.assistant.partitionAssistantModels
import com.lektvo.reader.domain.reader.LayoutPreset
import com.lektvo.reader.domain.reader.ReaderFont
import com.lektvo.reader.domain.reader.ReaderSettings
import com.lektvo.reader.domain.reader.ReaderTheme
import com.lektvo.reader.ui.common.SegmentedPills
import com.lektvo.reader.ui.common.containerViewModel
import com.lektvo.reader.ui.common.icons.AutoStories
import com.lektvo.reader.ui.common.icons.BookmarkBorder
import com.lektvo.reader.ui.common.icons.ChevronRight
import com.lektvo.reader.ui.common.icons.DarkMode
import com.lektvo.reader.ui.common.icons.LibraryBooks
import com.lektvo.reader.ui.common.icons.RssFeed
import com.lektvo.reader.ui.common.icons.Schedule
import com.lektvo.reader.ui.common.icons.Storage
import com.lektvo.reader.ui.common.theme.PaperSerif
import com.lektvo.reader.ui.common.theme.Spacing
import com.lektvo.reader.ui.reader.palette
import kotlin.math.roundToInt

private enum class ActiveSettingsSheet {
    NONE,
    APPEARANCE,
    TYPOGRAPHY,
    STORAGE,
    NURTURE,
    ASSISTANT,
    ABOUT,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onSources: () -> Unit,
    onRssSources: () -> Unit = onSources,
    onMemory: () -> Unit = {},
    onBack: (() -> Unit)? = null,
    viewModel: SettingsViewModel = containerViewModel { SettingsViewModel(it) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeSheet by remember { mutableStateOf(ActiveSettingsSheet.NONE) }
    var licenseOpen by remember { mutableStateOf(false) }
    var confirmAssistantOpen by remember { mutableStateOf(false) }
    var modelPickerOpen by remember { mutableStateOf(false) }
    var endpointDraft by remember { mutableStateOf(state.assistantConfig.endpoint) }
    var modelDraft by remember { mutableStateOf(state.assistantConfig.modelName) }
    var apiKeyDraft by remember { mutableStateOf("") }

    val currentModelsCacheKey = viewModel.modelsCacheKey(state.assistantConfig.providerKind, endpointDraft)
    val hasValidCachedModels = state.assistantModels.isNotEmpty() &&
        state.assistantModelsCacheKey == currentModelsCacheKey

    LaunchedEffect(state.assistantConfig.endpoint, state.assistantConfig.modelName) {
        endpointDraft = state.assistantConfig.endpoint
        modelDraft = state.assistantConfig.modelName
    }

    LaunchedEffect(state.assistantStatusSeq) {
        val msg = state.assistantStatusMessage
        if (state.assistantStatusSeq > 0L && !msg.isNullOrBlank() && !state.assistantStatusTransient) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }

    if (licenseOpen) {
        val resources = LocalContext.current.resources
        val license = remember {
            resources.openRawResource(R.raw.source_han_serif_license).bufferedReader().use { it.readText() }
        }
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
                        viewModel.confirmAndEnableAssistant()
                    },
                ) { Text("确认启用") }
            },
            dismissButton = {
                TextButton(onClick = { confirmAssistantOpen = false }) { Text("暂不启用") }
            },
        )
    }

    if (modelPickerOpen && state.assistantConfig.providerKind != AssistantProviderKind.ON_DEVICE) {
        AssistantModelPickerSheet(
            models = if (hasValidCachedModels) state.assistantModels else emptyList(),
            selectedModel = modelDraft.trim(),
            fetching = state.assistantFetchingModels,
            onRefresh = { viewModel.fetchAssistantModels(endpointDraft, apiKeyDraft) },
            onSelect = { selected ->
                modelDraft = selected
                modelPickerOpen = false
            },
            onDismiss = { modelPickerOpen = false },
        )
    }

    when (activeSheet) {
        ActiveSettingsSheet.APPEARANCE -> {
            ModalBottomSheet(onDismissRequest = { activeSheet = ActiveSettingsSheet.NONE }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = Spacing.xl, vertical = Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Text("应用外观", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "控制书架、搜书、拾遗与我的明暗外观。阅读器独立保存自己的阅读主题。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SegmentedPills(
                        options = AppearanceMode.entries,
                        selected = state.appearance,
                        onSelect = viewModel::setAppearance,
                        label = { it.label },
                        fillWidth = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(Spacing.md))
                }
            }
        }

        ActiveSettingsSheet.TYPOGRAPHY -> {
            TypographyPreviewSheet(
                settings = state.readerSettings,
                onUpdate = viewModel::updateReaderSettings,
                onDismiss = { activeSheet = ActiveSettingsSheet.NONE },
            )
        }

        ActiveSettingsSheet.STORAGE -> {
            ModalBottomSheet(onDismissRequest = { activeSheet = ActiveSettingsSheet.NONE }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = Spacing.xl, vertical = Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Text("书库存储", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(Spacing.xs))
                    InfoRow("藏书数量", "${state.bookCount} 本")
                    InfoRow("占用空间", formatBytes(state.storageBytes))
                    InfoRow("可用空间", formatBytes(state.freeBytes))
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = "本地导入的 TXT 与网络书缓存保存在应用私有存储目录，不改动原文件，卸载时自动清除。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Spacing.md))
                }
            }
        }

        ActiveSettingsSheet.NURTURE -> {
            ModalBottomSheet(onDismissRequest = { activeSheet = ActiveSettingsSheet.NONE }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = Spacing.xl, vertical = Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Text("养书检查", style = MaterialTheme.typography.titleLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("后台定时检查更新", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "仅在开启后按周期检查已设定养书计划的网络书目录，达标时发送通知提醒。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(Spacing.md))
                        Switch(
                            checked = state.nurtureScheduledCheck,
                            onCheckedChange = viewModel::setNurtureScheduledCheck,
                        )
                    }
                    Spacer(Modifier.height(Spacing.md))
                }
            }
        }

        ActiveSettingsSheet.ASSISTANT -> {
            ModalBottomSheet(
                onDismissRequest = { activeSheet = ActiveSettingsSheet.NONE },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = Spacing.xl, vertical = Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Text("书童（可选）", style = MaterialTheme.typography.titleLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("启用书童", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = if (state.assistantConfig.isReadyForRequests()) {
                                    "已启用，仅使用已读正文片段"
                                } else {
                                    "默认关闭，关闭时仍可离线回顾"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.assistantConfig.isReadyForRequests(),
                            onCheckedChange = { wantEnable ->
                                if (wantEnable) {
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

                    state.assistantStatusMessage?.let { msg ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                            )
                        }
                    }

                    SegmentedPills(
                        options = AssistantProviderKind.entries,
                        selected = state.assistantConfig.providerKind,
                        onSelect = viewModel::setAssistantProvider,
                        label = { it.label },
                        fillWidth = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val disclosure = state.assistantConfig.disclosure()
                    Text(
                        text = "${disclosure.location} · 接收方：${disclosure.recipient}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (state.assistantConfig.providerKind != AssistantProviderKind.ON_DEVICE) {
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
                        OutlinedTextField(
                            value = modelDraft,
                            onValueChange = { modelDraft = it },
                            label = { Text("模型名称") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            OutlinedButton(
                                onClick = { viewModel.saveAssistantEndpoint(endpointDraft, modelDraft) },
                            ) { Text("保存地址") }
                            OutlinedButton(
                                enabled = !state.assistantFetchingModels,
                                onClick = {
                                    if (hasValidCachedModels) {
                                        modelPickerOpen = true
                                    } else {
                                        viewModel.fetchAssistantModels(endpointDraft, apiKeyDraft) {
                                            modelPickerOpen = true
                                        }
                                    }
                                },
                            ) {
                                Text(
                                    when {
                                        state.assistantFetchingModels -> "正在获取…"
                                        hasValidCachedModels -> "选择模型（${state.assistantModels.size}）"
                                        else -> "获取模型"
                                    },
                                )
                            }
                        }
                        OutlinedTextField(
                            value = apiKeyDraft,
                            onValueChange = { apiKeyDraft = it },
                            label = {
                                Text(
                                    if (state.assistantHasApiKey) "API 密钥（已安全保存，留空不改）"
                                    else "API 密钥（可选）",
                                )
                            },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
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

                    OutlinedButton(
                        onClick = { viewModel.testAssistantConnection(endpointDraft, modelDraft, apiKeyDraft) },
                        enabled = !state.assistantTesting,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (state.assistantTesting) "正在检测…" else "检测服务可用性")
                    }
                    TextButton(
                        onClick = viewModel::disableAndClearAssistantRecords,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("停用并清理全部书童记录")
                    }
                    Spacer(Modifier.height(Spacing.md))
                }
            }
        }

        ActiveSettingsSheet.ABOUT -> {
            ModalBottomSheet(onDismissRequest = { activeSheet = ActiveSettingsSheet.NONE }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = Spacing.xl, vertical = Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Text("关于 Lektvo", style = MaterialTheme.typography.titleLarge)
                    InfoRow("版本", state.versionName.ifBlank { "—" })
                    InfoRow("许可协议", "MITNC-1.0")
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        text = "默认纯本地离线：不内置任何书源，不收集阅读数据，导入的副本保存在应用私有目录。\n仅在你导入书源或显式启用书童后，才会按需访问对应服务。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = { licenseOpen = true },
                        modifier = Modifier.align(Alignment.Start),
                    ) { Text("查看思源宋体许可（SIL OFL 1.1）") }
                    Spacer(Modifier.height(Spacing.md))
                }
            }
        }

        ActiveSettingsSheet.NONE -> Unit
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.navigationBarsPadding(),
            )
        },
        topBar = {
            Column {
                CenterAlignedTopAppBar(
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                    title = {
                        Text(
                            text = "设置",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    navigationIcon = {
                        if (onBack != null) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                            }
                        }
                    },
                )
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = Spacing.xxl),
        ) {
            SettingsSectionTitle("外观")
            SettingsEntryRow(
                icon = Icons.Outlined.DarkMode,
                title = "应用外观",
                value = state.appearance.label,
                onClick = { activeSheet = ActiveSettingsSheet.APPEARANCE },
                showDivider = true,
            )
            SettingsEntryRow(
                icon = Icons.Outlined.AutoStories,
                title = "阅读排版",
                value = state.readerSettings.preset?.label ?: "自定义",
                onClick = { activeSheet = ActiveSettingsSheet.TYPOGRAPHY },
                showDivider = true,
            )

            Spacer(Modifier.height(Spacing.md))
            SettingsSectionTitle("内容与存储")
            SettingsEntryRow(
                icon = Icons.Outlined.LibraryBooks,
                title = "书源管理",
                value = "${state.bookSourceEnabled} 个已启用",
                onClick = onSources,
                showDivider = true,
            )
            SettingsEntryRow(
                icon = Icons.Outlined.RssFeed,
                title = "订阅源管理",
                value = "${state.rssSourceEnabled} 个已启用",
                onClick = onRssSources,
                showDivider = true,
            )
            SettingsEntryRow(
                icon = Icons.Filled.Storage,
                title = "书库存储",
                value = formatBytes(state.storageBytes),
                onClick = { activeSheet = ActiveSettingsSheet.STORAGE },
                showDivider = true,
            )

            Spacer(Modifier.height(Spacing.md))
            SettingsSectionTitle("阅读功能")
            SettingsEntryRow(
                icon = Icons.Outlined.BookmarkBorder,
                title = "拾遗与阅读记录",
                value = null,
                onClick = onMemory,
                showDivider = true,
            )
            SettingsEntryRow(
                icon = Icons.Outlined.Schedule,
                title = "养书检查",
                value = if (state.nurtureScheduledCheck) "每天" else "未开启",
                onClick = { activeSheet = ActiveSettingsSheet.NURTURE },
                showDivider = true,
            )
            SettingsEntryRow(
                icon = Icons.Filled.Star,
                title = "书童",
                value = if (state.assistantConfig.isReadyForRequests()) "已启用" else "未启用",
                onClick = { activeSheet = ActiveSettingsSheet.ASSISTANT },
                showDivider = true,
            )

            Spacer(Modifier.height(Spacing.lg))
            SettingsEntryRow(
                icon = null,
                title = "关于 Lektvo",
                value = state.versionName.takeIf { it.isNotBlank() }?.let { "v$it" },
                onClick = { activeSheet = ActiveSettingsSheet.ABOUT },
                showDivider = false,
            )
        }
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(
            start = Spacing.xl,
            end = Spacing.xl,
            top = Spacing.lg,
            bottom = Spacing.xs,
        ),
    )
}

@Composable
private fun SettingsEntryRow(
    icon: ImageVector?,
    title: String,
    value: String?,
    onClick: () -> Unit,
    showDivider: Boolean,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = Spacing.xl, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(21.dp),
                )
                Spacer(Modifier.width(Spacing.lg))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (!value.isNullOrBlank()) {
                Spacer(Modifier.width(Spacing.sm))
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(Spacing.xs))
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        if (showDivider) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.padding(
                    start = if (icon != null) Spacing.xl + 21.dp + Spacing.lg else Spacing.xl,
                    end = Spacing.xl,
                ),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TypographyPreviewSheet(
    settings: ReaderSettings,
    onUpdate: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = settings.theme.palette()
    val sampleFont = if (settings.font == ReaderFont.SONG) PaperSerif else FontFamily.SansSerif
    val indent = "\u3000".repeat(settings.indentChars)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.xl, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text("阅读排版", style = MaterialTheme.typography.titleLarge)

            // 样例预览区：复用相同阅读偏好，不触发任何阅读会话或已读记录
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = palette.background,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
            ) {
                Column(
                    modifier = Modifier.padding(
                        horizontal = settings.horizontalPaddingDp.coerceIn(12f, 32f).dp,
                        vertical = Spacing.lg,
                    ),
                    verticalArrangement = Arrangement.spacedBy(settings.paragraphSpacingDp.coerceIn(2f, 20f).dp),
                ) {
                    Text(
                        text = "${indent}那年江水涨得很快，渡口的木阶一夜之间没了七级。沈砚坐在最上面一级，拿一方小印，慢条斯理地替人盖着船票。",
                        color = palette.text,
                        fontFamily = sampleFont,
                        fontSize = settings.fontSizeSp.sp,
                        lineHeight = (settings.fontSizeSp * settings.lineSpacingMultiplier).sp,
                    )
                    Text(
                        text = "${indent}林舟问他，江上这么大的雾，明早还有船么？",
                        color = palette.text,
                        fontFamily = sampleFont,
                        fontSize = settings.fontSizeSp.sp,
                        lineHeight = (settings.fontSizeSp * settings.lineSpacingMultiplier).sp,
                    )
                }
            }

            // 预设
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                LayoutPreset.entries.forEach { preset ->
                    val selected = settings.preset == preset
                    Surface(
                        onClick = { onUpdate { preset.applyTo(it) } },
                        shape = MaterialTheme.shapes.small,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(preset.label, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                val isCustom = settings.preset == null
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (isCustom) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = if (isCustom) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("自定义", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // 字体
            SegmentedPills(
                options = ReaderFont.entries,
                selected = settings.font,
                onSelect = { f -> onUpdate { it.copy(font = f) } },
                label = { it.label },
                fillWidth = true,
                modifier = Modifier.fillMaxWidth(),
            )

            // 主题色板
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ReaderTheme.entries.forEach { theme ->
                    val p = theme.palette()
                    val selected = settings.theme == theme
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .clickable {
                                onUpdate {
                                    if (theme != ReaderTheme.NIGHT && theme != ReaderTheme.BLACK) {
                                        it.copy(theme = theme, lastLight = theme)
                                    } else {
                                        it.copy(theme = theme)
                                    }
                                }
                            }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(p.background)
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape,
                                ),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(theme.label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // 字号
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Text("字号", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(48.dp))
                OutlinedButton(
                    onClick = {
                        onUpdate {
                            it.copy(fontSizeSp = (it.fontSizeSp - 1f).coerceAtLeast(ReaderSettings.MIN_FONT_SIZE))
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("－") }
                Text(
                    text = "${settings.fontSizeSp.roundToInt()}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = Spacing.sm),
                )
                OutlinedButton(
                    onClick = {
                        onUpdate {
                            it.copy(fontSizeSp = (it.fontSizeSp + 1f).coerceAtMost(ReaderSettings.MAX_FONT_SIZE))
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("＋") }
                TextButton(onClick = { onUpdate { LayoutPreset.COMFORT.applyTo(it).copy(indentChars = 2) } }) {
                    Text("重置")
                }
            }

            // 行距 / 段距 / 页边距 / 缩进
            SliderParamRow(
                label = "行距",
                valueText = "%.1f".format(settings.lineSpacingMultiplier),
                value = settings.lineSpacingMultiplier,
                valueRange = 1.2f..2.2f,
                onValueChange = { v ->
                    val stepped = (v * 10f).roundToInt() / 10f
                    onUpdate { it.copy(lineSpacingMultiplier = stepped) }
                },
            )
            SliderParamRow(
                label = "段距",
                valueText = "${settings.paragraphSpacingDp.roundToInt()}",
                value = settings.paragraphSpacingDp,
                valueRange = 0f..24f,
                onValueChange = { v -> onUpdate { it.copy(paragraphSpacingDp = v.roundToInt().toFloat()) } },
            )
            SliderParamRow(
                label = "页边距",
                valueText = "${settings.horizontalPaddingDp.roundToInt()}",
                value = settings.horizontalPaddingDp,
                valueRange = 12f..36f,
                onValueChange = { v -> onUpdate { it.copy(horizontalPaddingDp = v.roundToInt().toFloat()) } },
            )
            SliderParamRow(
                label = "缩进",
                valueText = "${settings.indentChars} 字",
                value = settings.indentChars.toFloat(),
                valueRange = 0f..4f,
                onValueChange = { v -> onUpdate { it.copy(indentChars = v.roundToInt()) } },
            )

            Spacer(Modifier.height(Spacing.md))
        }
    }
}

@Composable
private fun SliderParamRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(52.dp),
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.width(44.dp),
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.xs),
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssistantModelPickerSheet(
    models: List<String>,
    selectedModel: String,
    fetching: Boolean,
    onRefresh: () -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    var otherExpanded by remember { mutableStateOf(false) }
    val partitioned = remember(models) { partitionAssistantModels(models) }
    val trimmedQuery = query.trim()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.xl)
                .padding(bottom = Spacing.xl),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "选择模型",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = !fetching,
                    onClick = onRefresh,
                ) {
                    Text(if (fetching) "刷新中…" else "刷新")
                }
            }
            Spacer(Modifier.height(Spacing.sm))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("搜索模型名称…") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "清空搜索")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Spacing.md))

            if (trimmedQuery.isNotEmpty()) {
                val filteredChat = remember(partitioned, trimmedQuery) {
                    partitioned.chatModels.filter { it.contains(trimmedQuery, ignoreCase = true) }
                }
                val filteredOther = remember(partitioned, trimmedQuery) {
                    partitioned.otherModels.filter { it.contains(trimmedQuery, ignoreCase = true) }
                }
                if (filteredChat.isEmpty() && filteredOther.isEmpty()) {
                    Text(
                        text = "未找到匹配的模型，可关闭后手动输入模型名称",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = Spacing.lg),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp),
                    ) {
                        items(filteredChat, key = { "chat:$it" }) { model ->
                            ModelPickerRow(
                                model = model,
                                selected = model == selectedModel,
                                onClick = { onSelect(model) },
                            )
                        }
                        if (filteredOther.isNotEmpty()) {
                            item(key = "search-other-header") {
                                if (filteredChat.isNotEmpty()) {
                                    HorizontalDivider(modifier = Modifier.padding(vertical = Spacing.xs))
                                }
                                Text(
                                    text = "其他模型（非对话）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = Spacing.xs),
                                )
                            }
                            items(filteredOther, key = { "other:$it" }) { model ->
                                ModelPickerRow(
                                    model = model,
                                    selected = model == selectedModel,
                                    onClick = { onSelect(model) },
                                )
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                ) {
                    if (partitioned.chatModels.isEmpty() && partitioned.otherModels.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                text = if (fetching) "正在获取模型列表…" else "暂无可用模型，请点击刷新或手动输入",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = Spacing.lg),
                            )
                        }
                    } else {
                        items(partitioned.chatModels, key = { "chat:$it" }) { model ->
                            ModelPickerRow(
                                model = model,
                                selected = model == selectedModel,
                                onClick = { onSelect(model) },
                            )
                        }
                        if (partitioned.otherModels.isNotEmpty()) {
                            item(key = "other-toggle") {
                                if (partitioned.chatModels.isNotEmpty()) {
                                    HorizontalDivider(modifier = Modifier.padding(vertical = Spacing.xs))
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { otherExpanded = !otherExpanded }
                                        .padding(vertical = Spacing.md),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "其他模型（非对话 · ${partitioned.otherModels.size} 个）",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = if (otherExpanded) "收起" else "展开",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            if (otherExpanded) {
                                items(partitioned.otherModels, key = { "other:$it" }) { model ->
                                    ModelPickerRow(
                                        model = model,
                                        selected = model == selectedModel,
                                        onClick = { onSelect(model) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelPickerRow(
    model: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = model,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = "已选择",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.1f GB".format(bytes / 1024.0 / 1024.0 / 1024.0)
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
    bytes >= 1024L -> "${bytes / 1024} KB"
    else -> "$bytes B"
}
