package com.lektvo.reader.ui.keepsake

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.domain.keepsake.MonthlyTimelineGroup
import com.lektvo.reader.domain.keepsake.ReadingKeepsake
import com.lektvo.reader.domain.keepsake.ReadingStatsSummary
import com.lektvo.reader.domain.keepsake.TimelineEvent
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.ui.common.BookCover
import com.lektvo.reader.ui.common.EditionMotif
import com.lektvo.reader.ui.common.containerViewModel
import com.lektvo.reader.ui.common.drawEditionMotif
import com.lektvo.reader.ui.common.firstDisplayableGrapheme
import com.lektvo.reader.ui.common.formatCharCount
import com.lektvo.reader.ui.common.icons.ChevronRight
import com.lektvo.reader.ui.common.icons.ExpandMore
import com.lektvo.reader.ui.common.resolveEditionStyle
import com.lektvo.reader.ui.common.theme.Spacing
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val dotDayFormatter = DateTimeFormatter.ofPattern("MM.dd")
private val fullDateFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeScreen(
    onOpenSettings: () -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenDetails: (String) -> Unit,
    onOpenKeepsake: (String, Int) -> Unit,
    viewModel: MeViewModel = containerViewModel { MeViewModel(it) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    var showMonthPicker by remember { mutableStateOf(false) }
    var showCumulativeStats by remember { mutableStateOf(false) }
    var showAllKeepsakes by remember { mutableStateOf(false) }
    var showAllTimeline by remember { mutableStateOf(false) }

    fun openTimelineEvent(event: TimelineEvent) {
        when (val dest = destinationFor(event)) {
            is TimelineDestination.Keepsake -> onOpenKeepsake(dest.bookId, dest.round)
            is TimelineDestination.BookDetails -> onOpenDetails(dest.bookId)
            is TimelineDestination.Reader -> onOpenBook(dest.bookId)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Text(
                        text = "我的",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "设置")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = Spacing.xl, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            item(key = "month-bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { showMonthPicker = true }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = state.monthly.label,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Icon(
                            imageVector = Icons.Outlined.ExpandMore,
                            contentDescription = "切换月份",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { showCumulativeStats = true }
                            .padding(vertical = 4.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "阅读统计",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item(key = "monthly-metrics") {
                val (durationValue, durationUnit) = formatMonthlyDurationParts(state.monthly.readingDurationMs)
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MonthlyMetricBlock(
                            value = durationValue,
                            unit = durationUnit,
                            label = "阅读时长",
                            modifier = Modifier.weight(1.25f),
                        )
                        MonthlyMetricBlock(
                            value = "${state.monthly.activeDays}",
                            unit = "天",
                            label = "阅读天数",
                            modifier = Modifier.weight(1f),
                        )
                        MonthlyMetricBlock(
                            value = "${state.monthly.completedBooks}",
                            unit = "本",
                            label = "读毕书籍",
                            modifier = Modifier.weight(0.9f),
                        )
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }

            item(key = "keepsakes-section") {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "完本书笺",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        if (state.keepsakes.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { showAllKeepsakes = true }
                                    .padding(vertical = 2.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (state.keepsakes.size > state.monthly.keepsakes.size) {
                                        "全部 ${state.keepsakes.size}"
                                    } else {
                                        "全部"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Icon(
                                    imageVector = Icons.Filled.ChevronRight,
                                    contentDescription = "查看全部完本书笺",
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    val monthKeepsakes = state.monthly.keepsakes
                    when {
                        monthKeepsakes.size == 1 -> {
                            val item = monthKeepsakes.first()
                            EditionKeepsakeBanner(
                                keepsake = item,
                                coverTemplate = state.booksById[item.bookId]?.coverTemplate,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { onOpenKeepsake(item.bookId, item.round) },
                            )
                        }
                        monthKeepsakes.size > 1 -> {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                            ) {
                                items(monthKeepsakes, key = { "${it.bookId}:${it.round}" }) { item ->
                                    EditionKeepsakeBanner(
                                        keepsake = item,
                                        coverTemplate = state.booksById[item.bookId]?.coverTemplate,
                                        modifier = Modifier.width(304.dp),
                                        onClick = { onOpenKeepsake(item.bookId, item.round) },
                                    )
                                }
                            }
                        }
                        else -> {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "本月还没有完本书笺",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (state.keepsakes.isNotEmpty()) {
                                        TextButton(onClick = { showAllKeepsakes = true }) {
                                            Text("查看历月")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "timeline-header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "本月阅历",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (state.timeline.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { showAllTimeline = true }
                                .padding(vertical = 2.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "全部",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Icon(
                                imageVector = Icons.Filled.ChevronRight,
                                contentDescription = "查看全部阅历",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (!state.loading && state.monthly.events.isEmpty()) {
                item(key = "timeline-empty") {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(Spacing.lg),
                            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            Text(
                                text = if (state.timeline.isEmpty()) {
                                    "开始阅读一本书，这里会按月记下你的初见、重逢、久别续读与读毕时刻。"
                                } else {
                                    "${state.monthly.label}暂无阅读记录"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (state.timeline.isNotEmpty()) {
                                Text(
                                    text = "切换上方月份可回看其他月份，或点右上「阅读统计」查看累计记录。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            } else {
                items(state.monthly.events, key = { it.id }) { event ->
                    TimelineEventRow(
                        event = event,
                        book = state.booksById[event.bookId],
                        onClick = { openTimelineEvent(event) },
                    )
                }
            }

            item(key = "bottom-spacer") {
                Spacer(Modifier.height(Spacing.xl))
            }
        }
    }

    if (showMonthPicker) {
        MonthPickerSheet(
            selected = state.selectedMonth,
            availableMonths = state.availableMonths,
            onSelect = { ym ->
                viewModel.selectMonth(ym)
                showMonthPicker = false
            },
            onStep = { delta -> viewModel.stepMonth(delta) },
            onDismiss = { showMonthPicker = false },
        )
    }

    if (showCumulativeStats) {
        CumulativeStatsSheet(
            stats = state.stats,
            keepsakes = state.keepsakes,
            onOpenKeepsake = { bookId, round ->
                showCumulativeStats = false
                onOpenKeepsake(bookId, round)
            },
            onDismiss = { showCumulativeStats = false },
        )
    }

    if (showAllKeepsakes) {
        AllKeepsakesSheet(
            keepsakes = state.keepsakes,
            booksById = state.booksById,
            onOpenKeepsake = { bookId, round ->
                showAllKeepsakes = false
                onOpenKeepsake(bookId, round)
            },
            onDismiss = { showAllKeepsakes = false },
        )
    }

    if (showAllTimeline) {
        AllTimelineSheet(
            groups = state.timeline,
            booksById = state.booksById,
            onEventClick = { event ->
                showAllTimeline = false
                openTimelineEvent(event)
            },
            onDismiss = { showAllTimeline = false },
        )
    }
}

@Composable
private fun MonthlyMetricBlock(
    value: String,
    unit: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = value,
                fontSize = 32.sp,
                lineHeight = 36.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.8).sp,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = unit,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 5.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EditionKeepsakeBanner(
    keepsake: ReadingKeepsake,
    coverTemplate: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = remember(keepsake.bookTitle, coverTemplate) {
        resolveEditionStyle(keepsake.bookTitle, coverTemplate)
    }
    val leadGlyph = remember(keepsake.bookTitle) { firstDisplayableGrapheme(keepsake.bookTitle) }
    val roundLabel = if (keepsake.round <= 1) "初读" else "第 ${keepsake.round} 轮"
    val dateLabel = remember(keepsake.finishedAt) {
        Instant.ofEpochMilli(keepsake.finishedAt)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .format(fullDateFormatter)
    }
    val companionText = keepsake.companionDays?.takeIf { it > 0 }?.let { "相伴 $it 天" } ?: dateLabel

    Box(
        modifier = modifier
            .height(148.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(style.background)
            .clickable(onClick = onClick),
    ) {
        // 右侧装饰装帧图形（与封面同源）
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxWidth(0.54f)
                .fillMaxHeight()
                .clearAndSetSemantics {},
        ) {
            if (style.motif == EditionMotif.GLYPH && leadGlyph != null) {
                Text(
                    text = leadGlyph,
                    color = style.accent.copy(alpha = 0.9f),
                    fontSize = 112.sp,
                    lineHeight = 112.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 10.dp),
                )
            } else {
                val effective = if (style.motif == EditionMotif.GLYPH) EditionMotif.RINGS else style.motif
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawEditionMotif(effective, style.accent)
                }
            }
        }

        // 左侧标题、作者与轮次摘要
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.68f)
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = keepsake.bookTitle,
                    color = style.ink,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                keepsake.bookAuthor?.takeIf { it.isNotBlank() }?.let { author ->
                    Text(
                        text = author,
                        color = style.ink.copy(alpha = 0.78f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = "$roundLabel  /  $companionText",
                color = style.ink.copy(alpha = 0.86f),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TimelineEventRow(
    event: TimelineEvent,
    book: Book?,
    onClick: () -> Unit,
) {
    val dateLabel = remember(event.occurredAt) {
        Instant.ofEpochMilli(event.occurredAt)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .format(dotDayFormatter)
    }
    val subtitle = buildString {
        append(event.type.label)
        if (event.detail.isNotBlank()) {
            append("  ·  ")
            append(event.detail)
        } else if (event.round > 1) {
            append("  ·  第 ${event.round} 轮")
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = dateLabel,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(42.dp),
        )
        BookCover(
            title = book?.title ?: event.bookTitle,
            author = book?.author,
            bookId = book?.id ?: event.bookId,
            coverUrl = book?.coverUrl,
            mode = book?.coverMode,
            template = book?.coverTemplate,
            corner = 3.dp,
            modifier = Modifier.size(width = 34.dp, height = 49.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = event.bookTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Filled.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MonthPickerSheet(
    selected: YearMonth,
    availableMonths: List<YearMonth>,
    onSelect: (YearMonth) -> Unit,
    onStep: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("选择月份", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    TextButton(onClick = { onStep(-1) }) { Text("上一月") }
                    TextButton(onClick = { onStep(1) }) { Text("下一月") }
                }
            }
            Text(
                text = "当前：${selected.year} 年 ${selected.monthValue} 月",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(thickness = 0.5.dp)
            LazyColumn(
                modifier = Modifier.fillMaxWidth().height(260.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(availableMonths, key = { it.toString() }) { ym ->
                    val isCurrent = ym == selected
                    Surface(
                        onClick = { onSelect(ym) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.lg, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${ym.year} 年 ${ym.monthValue} 月",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.surface
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            if (isCurrent) {
                                Text(
                                    text = "当前",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(Spacing.md))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CumulativeStatsSheet(
    stats: ReadingStatsSummary,
    keepsakes: List<ReadingKeepsake>,
    onOpenKeepsake: (String, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Spacing.xl, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            Text("累计阅读统计", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        StatCell(
                            value = if (stats.completedRounds > stats.completedBooks) {
                                "${stats.completedBooks} 本 / ${stats.completedRounds} 轮"
                            } else {
                                "${stats.completedBooks} 本"
                            },
                            label = "已读毕",
                            modifier = Modifier.weight(1f),
                        )
                        StatCell(
                            value = formatReadingDuration(stats.totalReadingDurationMs),
                            label = "累计时长",
                            modifier = Modifier.weight(1f),
                        )
                        StatCell(
                            value = "${stats.activeDays} 天",
                            label = "阅读天数",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        StatCell(
                            value = if (stats.totalNewChars > 0) {
                                "${formatCharCount(stats.totalNewChars.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())} 字"
                            } else "—",
                            label = "累计字数",
                            modifier = Modifier.weight(1f),
                        )
                        StatCell(
                            value = "${stats.totalAnnotations}",
                            label = "眉批",
                            modifier = Modifier.weight(1f),
                        )
                        StatCell(
                            value = "${stats.totalClues}",
                            label = "留意",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            if (keepsakes.isNotEmpty()) {
                Text(
                    text = "全部读毕轮次（${keepsakes.size} 份）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(200.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(keepsakes, key = { "${it.bookId}:${it.round}" }) { item ->
                        val dateLabel = Instant.ofEpochMilli(item.finishedAt)
                            .atZone(ZoneId.systemDefault())
                            .toLocalDate()
                            .format(fullDateFormatter)
                        Surface(
                            onClick = { onOpenKeepsake(item.bookId, item.round) },
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Spacing.md, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.bookTitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${if (item.round <= 1) "初读" else "第 ${item.round} 轮"} · $dateLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Filled.ChevronRight,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(Spacing.md))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllKeepsakesSheet(
    keepsakes: List<ReadingKeepsake>,
    booksById: Map<String, Book>,
    onOpenKeepsake: (String, Int) -> Unit,
    onDismiss: () -> Unit,
) {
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
            Text(
                text = "全部完本书笺（${keepsakes.size}）",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            LazyColumn(
                modifier = Modifier.fillMaxWidth().height(420.dp),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                items(keepsakes, key = { "${it.bookId}:${it.round}" }) { item ->
                    EditionKeepsakeBanner(
                        keepsake = item,
                        coverTemplate = booksById[item.bookId]?.coverTemplate,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onOpenKeepsake(item.bookId, item.round) },
                    )
                }
            }
            Spacer(Modifier.height(Spacing.md))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllTimelineSheet(
    groups: List<MonthlyTimelineGroup>,
    booksById: Map<String, Book>,
    onEventClick: (TimelineEvent) -> Unit,
    onDismiss: () -> Unit,
) {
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
            Text("全部阅历", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            LazyColumn(
                modifier = Modifier.fillMaxWidth().height(460.dp),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                groups.forEach { group ->
                    item(key = "all-month-${group.year}-${group.month}") {
                        Text(
                            text = "${group.year} 年 ${group.month} 月",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = Spacing.sm),
                        )
                    }
                    items(group.events, key = { "all-${it.id}" }) { event ->
                        TimelineEventRow(
                            event = event,
                            book = booksById[event.bookId],
                            onClick = { onEventClick(event) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(Spacing.md))
        }
    }
}

@Composable
private fun StatCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 将当月有效阅读时长拆为「主数字 + 单位」以匹配大号统计排版，不丢弃分钟级精度。 */
internal fun formatMonthlyDurationParts(durationMs: Long): Pair<String, String> {
    if (durationMs <= 0L) return "0" to "分钟"
    val totalMinutes = (durationMs / 60_000L).toInt()
    if (totalMinutes <= 0) return "<1" to "分钟"
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "$hours" to "小时 $minutes 分"
        hours > 0 -> "$hours" to "小时"
        else -> "$minutes" to "分钟"
    }
}

internal fun formatReadingDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "—"
    val totalMinutes = (durationMs / 60_000L).toInt()
    if (totalMinutes <= 0) return "不足 1 分"
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "$hours 小时 $minutes 分"
        hours > 0 -> "$hours 小时"
        else -> "$minutes 分钟"
    }
}
