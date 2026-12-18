package com.lektvo.reader.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.lektvo.reader.domain.nurture.TocClassifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.domain.nurture.BookNurturePlan
import com.lektvo.reader.domain.nurture.NurturePlanStatus
import com.lektvo.reader.domain.nurture.NurtureProgressCalculator
import com.lektvo.reader.domain.nurture.NurtureTargetKind
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NurturePlanSheet(
    bookId: String,
    bookTitle: String,
    onDismiss: () -> Unit,
    onRead: () -> Unit = {},
    onRecap: () -> Unit = {},
) {
    val app = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val plan by remember(bookId) { app.serialNurture.observeLatestPlan(bookId) }
        .collectAsStateWithLifecycle(initialValue = null)
    val chapters by remember(bookId) { app.books.observeChapters(bookId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val activePlan = plan?.takeIf { it.isActiveOrReached }
    var insights by remember(bookId) { mutableStateOf<com.lektvo.reader.data.SerialNurtureRepository.NurtureInsights?>(null) }
    var availability by remember(bookId) { mutableStateOf<Map<NurtureTargetKind, String?>>(emptyMap()) }
    var permissionNotice by remember { mutableStateOf<String?>(null) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        permissionNotice = if (granted) null else "未授予通知权限，达标后仍可在书架查看提示"
    }
    LaunchedEffect(bookId, activePlan?.updatedAt, chapters.size) {
        insights = app.serialNurture.insights(bookId)
        val book = app.books.find(bookId)
        val source = book?.sourceId?.let { app.sources.bookSource(it) }
        val hasCompletionSignal = !source?.bookInfo?.kind.isNullOrBlank()
        availability = app.serialNurture.availableTargets(bookId, hasCompletionSignal = hasCompletionSignal)
    }
    var targetKind by remember(activePlan?.planRound, activePlan?.targetKind) {
        mutableStateOf(activePlan?.targetKind ?: NurtureTargetKind.CHAPTERS)
    }
    var chapterInput by remember(activePlan?.planRound, activePlan?.targetValue) {
        val defaultChapters = if (activePlan?.targetKind == NurtureTargetKind.CHAPTERS) {
            activePlan.targetValue.toString()
        } else {
            "50"
        }
        mutableStateOf(defaultChapters)
    }
    var dateDaysInput by remember(activePlan?.planRound, activePlan?.targetValue) {
        val today = NurtureProgressCalculator.todayEpochDay(System.currentTimeMillis())
        val defaultDays = if (activePlan?.targetKind == NurtureTargetKind.DATE) {
            (activePlan.targetValue - today).coerceAtLeast(1L).toString()
        } else {
            "7"
        }
        mutableStateOf(defaultDays)
    }
    var charsInput by remember(activePlan?.planRound, activePlan?.targetValue) {
        val defaultChars = if (activePlan?.targetKind == NurtureTargetKind.CHARS) {
            activePlan.targetValue.toString()
        } else {
            "100000"
        }
        mutableStateOf(defaultChars)
    }
    var durationMinutesInput by remember(activePlan?.planRound, activePlan?.targetValue) {
        val defaultMinutes = if (activePlan?.targetKind == NurtureTargetKind.DURATION) {
            activePlan.targetValue.toString()
        } else {
            "180"
        }
        mutableStateOf(defaultMinutes)
    }
    var volumeNameInput by remember(activePlan?.planRound, activePlan?.targetVolumeName) {
        mutableStateOf(activePlan?.targetVolumeName.orEmpty())
    }
    var reminderEnabled by remember(activePlan?.planRound, activePlan?.reminderEnabled) {
        mutableStateOf(activePlan?.reminderEnabled ?: false)
    }
    val scheduledCheckEnabled by app.settings.nurtureScheduledCheck.collectAsStateWithLifecycle(initialValue = false)
    var refreshing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var pickingRelocate by remember { mutableStateOf(false) }
    var relocateQuery by remember(bookId) { mutableStateOf("") }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("养书计划", style = MaterialTheme.typography.titleLarge)
                    Text(bookTitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (activePlan != null) {
                    TextButton(
                        enabled = !refreshing,
                        onClick = {
                            scope.launch {
                                refreshing = true
                                errorMessage = null
                                runCatching { app.cacheManager.refreshToc(bookId) }
                                    .onFailure { errorMessage = it.message ?: "刷新失败" }
                                refreshing = false
                            }
                        },
                    ) {
                        if (refreshing) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text("刷新目录")
                        }
                    }
                }
            }

            if (activePlan != null) {
                PlanStatusCard(
                    plan = activePlan,
                    insights = insights,
                    onRelocate = { pickingRelocate = !pickingRelocate },
                    onRecap = { onDismiss(); onRecap() },
                    onRead = { onDismiss(); onRead() },
                )
            }

            if (pickingRelocate && chapters.isNotEmpty()) {
                Text("选择新的起点章节（共 ${chapters.size} 章）", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = relocateQuery,
                    onValueChange = { relocateQuery = it },
                    label = { Text("按章名或序号筛选") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val filteredChapters = remember(chapters, relocateQuery) {
                    val q = relocateQuery.trim()
                    if (q.isEmpty()) chapters
                    else chapters.filter {
                        it.title.contains(q, ignoreCase = true) || "${it.ordinal + 1}".contains(q)
                    }
                }
                val relocateListState = rememberLazyListState()
                LaunchedEffect(pickingRelocate, relocateQuery, activePlan?.startOrdinal) {
                    if (relocateQuery.isBlank() && filteredChapters.isNotEmpty()) {
                        val hint = (activePlan?.startOrdinal ?: 0).coerceIn(0, filteredChapters.lastIndex)
                        relocateListState.scrollToItem(hint)
                    }
                }
                LazyColumn(
                    state = relocateListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(filteredChapters, key = { it.ordinal }) { chapter ->
                        TextButton(
                            onClick = {
                                scope.launch {
                                    app.serialNurture.relocateStart(bookId, chapter.ordinal)
                                    pickingRelocate = false
                                    relocateQuery = ""
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("${chapter.ordinal + 1}. ${chapter.title}", Modifier.fillMaxWidth())
                        }
                    }
                }
                HorizontalDivider()
            }

            Text("设置目标", style = MaterialTheme.typography.titleSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NurtureTargetKind.entries.forEach { kind ->
                    val reason = availability[kind]
                    FilterChip(
                        selected = targetKind == kind,
                        enabled = reason == null || targetKind == kind,
                        onClick = { targetKind = kind; errorMessage = null },
                        label = { Text(kind.label) },
                        colors = lektvoFilterChipColors(),
                    )
                }
            }
            val unavailableSummary = availability[targetKind]
                ?: availability.entries.firstOrNull { it.value != null }?.let { (k, msg) -> "${k.label}暂不可用：$msg" }
            unavailableSummary?.let { unavailable ->
                Text(unavailable, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            when (targetKind) {
                NurtureTargetKind.CHAPTERS -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(10, 30, 50, 100).forEach { preset ->
                            FilterChip(
                                selected = chapterInput == preset.toString(),
                                onClick = { chapterInput = preset.toString(); errorMessage = null },
                                label = { Text("$preset 章") },
                                colors = lektvoFilterChipColors(),
                            )
                        }
                    }
                    OutlinedTextField(
                        value = chapterInput,
                        onValueChange = { chapterInput = it.filter(Char::isDigit); errorMessage = null },
                        label = { Text("目标章节数（正整数）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                NurtureTargetKind.DATE -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(7 to "一周后", 30 to "一个月后").forEach { (days, label) ->
                            FilterChip(
                                selected = dateDaysInput == days.toString(),
                                onClick = { dateDaysInput = days.toString(); errorMessage = null },
                                label = { Text(label) },
                                colors = lektvoFilterChipColors(),
                            )
                        }
                    }
                    OutlinedTextField(
                        value = dateDaysInput,
                        onValueChange = { dateDaysInput = it.filter(Char::isDigit); errorMessage = null },
                        label = { Text("几天后提醒（正整数）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                NurtureTargetKind.CHARS -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(50_000L to "5 万字", 100_000L to "10 万字", 200_000L to "20 万字").forEach { (v, label) ->
                            FilterChip(
                                selected = charsInput == v.toString(),
                                onClick = { charsInput = v.toString(); errorMessage = null },
                                label = { Text(label) },
                                colors = lektvoFilterChipColors(),
                            )
                        }
                    }
                    OutlinedTextField(
                        value = charsInput,
                        onValueChange = { charsInput = it.filter(Char::isDigit); errorMessage = null },
                        label = { Text("目标字数（正整数）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                NurtureTargetKind.DURATION -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(60L to "1 小时", 180L to "3 小时", 300L to "5 小时").forEach { (mins, label) ->
                            FilterChip(
                                selected = durationMinutesInput == mins.toString(),
                                onClick = { durationMinutesInput = mins.toString(); errorMessage = null },
                                label = { Text(label) },
                                colors = lektvoFilterChipColors(),
                            )
                        }
                    }
                    OutlinedTextField(
                        value = durationMinutesInput,
                        onValueChange = { durationMinutesInput = it.filter(Char::isDigit); errorMessage = null },
                        label = { Text("目标阅读分钟数（正整数）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                NurtureTargetKind.VOLUME_END -> {
                    val detectedVolumes = remember(chapters) {
                        chapters.filter { TocClassifier.isVolumeTitle(it.title) }
                            .map { it.title.trim() }
                            .distinct()
                            .takeLast(6)
                    }
                    if (detectedVolumes.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            detectedVolumes.forEach { vol ->
                                FilterChip(
                                    selected = volumeNameInput.trim() == vol,
                                    onClick = { volumeNameInput = vol; errorMessage = null },
                                    label = { Text(vol) },
                                    colors = lektvoFilterChipColors(),
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = volumeNameInput,
                        onValueChange = { volumeNameInput = it; errorMessage = null },
                        label = { Text("目标卷名关键词（必填，如：第一卷）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                NurtureTargetKind.COMPLETION -> {
                    Text(
                        "将在书源明确标记全书完结时达标。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("每轮达标时提醒", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "每轮最多通知一次，通知受限时仍可在书架查看",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = reminderEnabled,
                    onCheckedChange = { want ->
                        reminderEnabled = want
                        if (want && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS,
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!granted) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        } else if (!want) {
                            permissionNotice = null
                        }
                    },
                )
            }
            permissionNotice?.let { notice ->
                Text(notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("后台定时检查更新", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "默认关闭；开启后仅在联网时按需检查目录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = scheduledCheckEnabled,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            app.settings.setNurtureScheduledCheck(enabled)
                            app.nurtureCoordinator.setScheduledCheckEnabled(enabled)
                        }
                    },
                )
            }

            errorMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            val parsedValue = when (targetKind) {
                NurtureTargetKind.CHAPTERS -> chapterInput.toLongOrNull()
                NurtureTargetKind.DATE -> dateDaysInput.toLongOrNull()?.takeIf { it > 0L }?.let { days ->
                    NurtureProgressCalculator.todayEpochDay(System.currentTimeMillis()) + days
                }
                NurtureTargetKind.CHARS -> charsInput.toLongOrNull()
                NurtureTargetKind.DURATION -> durationMinutesInput.toLongOrNull()
                NurtureTargetKind.VOLUME_END, NurtureTargetKind.COMPLETION -> 1L
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val value = parsedValue
                        if (value == null || value <= 0L) {
                            errorMessage = "请输入有效的正整数目标"
                            return@Button
                        }
                        if (targetKind == NurtureTargetKind.VOLUME_END && volumeNameInput.isBlank()) {
                            errorMessage = "请填写目标卷名关键词"
                            return@Button
                        }
                        scope.launch {
                            runCatching {
                                app.serialNurture.startOrEditPlan(
                                    bookId = bookId,
                                    targetKind = targetKind,
                                    targetValue = value,
                                    targetVolumeName = volumeNameInput.trim().takeIf { targetKind == NurtureTargetKind.VOLUME_END && it.isNotEmpty() },
                                    reminderEnabled = reminderEnabled,
                                )
                            }.onSuccess {
                                onDismiss()
                            }.onFailure {
                                errorMessage = it.message ?: "保存失败"
                            }
                        }
                    },
                ) {
                    Text(if (activePlan == null) "开始养书" else "保存目标")
                }

                if (activePlan?.isReached == true) {
                    OutlinedButton(
                        onClick = {
                            val value = parsedValue
                            if (value == null || value <= 0L) {
                                errorMessage = "请输入有效的正整数目标"
                                return@OutlinedButton
                            }
                            if (targetKind == NurtureTargetKind.VOLUME_END && volumeNameInput.isBlank()) {
                                errorMessage = "请填写目标卷名关键词"
                                return@OutlinedButton
                            }
                            scope.launch {
                                runCatching {
                                    app.serialNurture.startNewRound(
                                        bookId = bookId,
                                        targetKind = targetKind,
                                        targetValue = value,
                                        targetVolumeName = volumeNameInput.trim().takeIf { targetKind == NurtureTargetKind.VOLUME_END && it.isNotEmpty() },
                                        reminderEnabled = reminderEnabled,
                                    )
                                }.onSuccess {
                                    onDismiss()
                                }.onFailure {
                                    errorMessage = it.message ?: "开启新一轮失败"
                                }
                            }
                        },
                    ) {
                        Text("开启新一轮")
                    }
                }
            }

            if (activePlan != null) {
                TextButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        scope.launch {
                            app.serialNurture.dismissPlan(bookId)
                            onDismiss()
                        }
                    },
                ) {
                    Text("解除养书计划（保留阅读进度与缓存）", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun PlanStatusCard(
    plan: BookNurturePlan,
    insights: com.lektvo.reader.data.SerialNurtureRepository.NurtureInsights?,
    onRelocate: () -> Unit,
    onRecap: () -> Unit,
    onRead: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val statusText = when {
            plan.startLost -> "起点章节已不在目录中"
            plan.status == NurturePlanStatus.REACHED -> "已经养好 · 已攒 ${plan.accumulatedChapters} 章"
            plan.targetKind == NurtureTargetKind.CHAPTERS ->
                "${plan.accumulatedChapters} / ${plan.targetValue} 章 · 还差 ${plan.remainingChapters()} 章"
            plan.targetKind == NurtureTargetKind.DATE -> {
                val date = NurtureProgressCalculator.localDateFromEpochDay(plan.targetValue)
                "目标日期 $date · 已攒 ${plan.accumulatedChapters} 章"
            }
            else -> "已攒 ${plan.accumulatedChapters} 章"
        }
        Text(statusText, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)

        if (plan.startChapterTitle.isNotBlank()) {
            Text(
                "第 ${plan.planRound} 轮 · 起点：${plan.startChapterTitle}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        plan.lastSuccessAt?.let { ts ->
            val formatted = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
            Text("上次检查：$formatted", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        insights?.readableDuration?.let { duration ->
            val cpm = insights.speed.charsPerMinute?.toInt() ?: 0
            val basis = if (duration.isEstimatedChars) "按均字数与近期 $cpm 字/分估算" else "按近期 $cpm 字/分估算"
            Text(
                "预计可读：${duration.formatLabel()}（$basis）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        insights?.trend?.takeIf { it.updateDaysIn30d > 0 || it.hasReliableTrend }?.let { trend ->
            val parts = buildList {
                if (trend.updateDaysIn30d > 0) add("近30天更新 ${trend.updateDaysIn30d} 天（+${trend.totalAddedIn30d} 章）")
                trend.dailyAverage?.let { avg -> add("日均 %.1f 章".format(avg)) }
                trend.estimatedDaysRemaining?.let { days -> add("预计还需 $days 天") }
            }
            if (parts.isNotEmpty()) {
                Text(
                    parts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        plan.lastError?.let { err ->
            Text("上次检查失败：$err", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (plan.startLost) {
                OutlinedButton(onClick = onRelocate) { Text("重新定位起点") }
            }
            if (plan.isReached) {
                OutlinedButton(onClick = onRecap) { Text("前情回顾") }
                Button(onClick = onRead) { Text("开始阅读") }
            }
        }
        HorizontalDivider()
    }
}
