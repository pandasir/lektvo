package com.lektvo.reader.ui.keepsake

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.domain.keepsake.MilestoneEventType
import com.lektvo.reader.domain.keepsake.ReadingKeepsake
import com.lektvo.reader.domain.keepsake.ReadingStatsSummary
import com.lektvo.reader.domain.keepsake.TimelineEvent
import com.lektvo.reader.ui.common.containerViewModel
import com.lektvo.reader.ui.common.formatCharCount
import com.lektvo.reader.ui.common.theme.Clay
import com.lektvo.reader.ui.common.theme.Spacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val dayFormatter = DateTimeFormatter.ofPattern("MM-dd")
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

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("我的", style = MaterialTheme.typography.displaySmall) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "设置")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = Spacing.xl, vertical = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            item(key = "stats") {
                StatsSummaryCard(state.stats)
            }

            if (state.keepsakes.isNotEmpty()) {
                item(key = "keepsakes-header") {
                    Text("完本书笺", style = MaterialTheme.typography.titleMedium)
                }
                item(key = "keepsakes-row") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        items(state.keepsakes, key = { "${it.bookId}:${it.round}" }) { keepsake ->
                            KeepsakeChipCard(
                                keepsake = keepsake,
                                onClick = { onOpenKeepsake(keepsake.bookId, keepsake.round) },
                            )
                        }
                    }
                }
            }

            item(key = "timeline-header") {
                Text("月度阅历", style = MaterialTheme.typography.titleMedium)
            }

            if (!state.loading && state.timeline.isEmpty()) {
                item(key = "timeline-empty") {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "开始阅读一本书，这里会按月记下你的初见、重逢、久别续读与读毕时刻。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(Spacing.lg),
                        )
                    }
                }
            } else {
                state.timeline.forEach { group ->
                    item(key = "month-${group.year}-${group.month}") {
                        Text(
                            text = group.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = Spacing.xs),
                        )
                    }
                    items(group.events, key = { it.id }) { event ->
                        TimelineEventRow(
                            event = event,
                            onClick = {
                                when (val dest = destinationFor(event)) {
                                    is TimelineDestination.Keepsake -> onOpenKeepsake(dest.bookId, dest.round)
                                    is TimelineDestination.BookDetails -> onOpenDetails(dest.bookId)
                                    is TimelineDestination.Reader -> onOpenBook(dest.bookId)
                                }
                            },
                        )
                    }
                }
            }

            item(key = "bottom-spacer") {
                Spacer(Modifier.height(Spacing.xl))
            }
        }
    }
}

@Composable
private fun StatsSummaryCard(stats: ReadingStatsSummary) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text("阅读统计", style = MaterialTheme.typography.titleMedium)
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
                    label = "有效时长",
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
                    value = if (stats.totalNewChars > 0) "${formatCharCount(stats.totalNewChars.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())} 字" else "—",
                    label = "累计阅读",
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
}

@Composable
private fun StatCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun KeepsakeChipCard(keepsake: ReadingKeepsake, onClick: () -> Unit) {
    val dateLabel = Instant.ofEpochMilli(keepsake.finishedAt)
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
        .format(fullDateFormatter)
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .width(172.dp)
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (keepsake.round == 1) "初读" else "第 ${keepsake.round} 轮",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    shape = RoundedCornerShape(3.dp),
                    color = Clay,
                ) {
                    Text(
                        text = keepsake.seal.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
            Text(
                text = keepsake.bookTitle,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = dateLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TimelineEventRow(event: TimelineEvent, onClick: () -> Unit) {
    val dateLabel = Instant.ofEpochMilli(event.occurredAt)
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
        .format(dayFormatter)
    val accent = when (event.type) {
        MilestoneEventType.FINISHED, MilestoneEventType.REUNION -> Clay
        else -> MaterialTheme.colorScheme.primary
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = accent.copy(alpha = 0.14f),
                ) {
                    Text(
                        text = event.type.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = event.bookTitle,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (event.round > 1) {
                        Text(
                            text = "第 ${event.round} 轮",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = event.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

internal fun formatReadingDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "—"
    val totalMinutes = (durationMs / 60_000L).toInt()
    if (totalMinutes <= 0) return "不足 1 分"
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "${hours}小时${minutes}分"
        hours > 0 -> "${hours}小时"
        else -> "${minutes}分钟"
    }
}
