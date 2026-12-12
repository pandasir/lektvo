package com.lektvo.reader.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lektvo.reader.ui.common.theme.Spacing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 书籍详情面板：书架的更多菜单与阅读器「详情」共用。
 * 信息区可滚动，操作区固定在底部 —— 主操作永远看得见，不用先滚到底。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookDetailSheet(
    info: BookInfo,
    colors: SheetColors,
    onDismiss: () -> Unit,
    onRead: (() -> Unit)?,
    onReadFromStart: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onManageCache: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val maxContentHeight = (LocalConfiguration.current.screenHeightDp * 0.74f).dp
    val actionsReserve = if (onRead != null) 150.dp else 88.dp

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.container,
        contentColor = colors.content,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = Spacing.lg),
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = maxContentHeight - actionsReserve)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.xl),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BookCover(
                        title = info.title,
                        modifier = Modifier.size(width = 66.dp, height = 92.dp),
                        corner = 10.dp,
                        bookId = info.id,
                        coverUrl = info.coverUrl,
                        sourceId = info.sourceId,
                        sourceBookUrl = info.sourceBookUrl,
                    )
                    Spacer(Modifier.width(Spacing.lg))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = info.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.content,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(Spacing.xxs))
                        Text(
                            text = info.author ?: "未知作者",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(Spacing.sm))
                        Text(
                            text = info.chapterLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accent,
                        )
                    }
                }

                Spacer(Modifier.height(Spacing.xl))

                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    DetailTile("${info.chapterCount}", "章节", colors, Modifier.weight(1f))
                    DetailTile(formatCharCount(info.totalChars), "字数", colors, Modifier.weight(1f))
                    DetailTile(
                        if (info.finished) "100%" else if (info.started) "${(info.percent * 100).toInt()}%" else "未读",
                        "进度",
                        colors,
                        Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(Spacing.lg))

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.tile,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(vertical = Spacing.xs)) {
                        DetailRow("文本编码", info.encoding.displayName, colors)
                        DetailRow("源文件", info.sourceFileName, colors)
                        DetailRow("导入时间", formatDate(info.createdAt), colors)
                        DetailRow("最近阅读", info.lastOpenedAt?.let(::formatDate) ?: "从未打开", colors)
                    }
                }

                Spacer(Modifier.height(Spacing.lg))
            }

            Column(modifier = Modifier.padding(horizontal = Spacing.xl)) {
                if (onRead != null) {
                    Surface(
                        onClick = onRead,
                        shape = RoundedCornerShape(50),
                        color = colors.accent,
                        contentColor = colors.onAccent,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = Spacing.md),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(Spacing.sm))
                            Text(
                                text = when {
                                    info.finished -> "再读一遍"
                                    info.started -> "继续阅读"
                                    else -> "开始阅读"
                                },
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }

                    Spacer(Modifier.height(Spacing.sm))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    if (info.started) {
                        DetailTextAction(
                            icon = Icons.Filled.Replay,
                            label = "从头阅读",
                            colors = colors,
                            onClick = onReadFromStart,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (onEdit != null) {
                        DetailTextAction(
                            icon = Icons.Filled.Edit,
                            label = "编辑信息",
                            colors = colors,
                            onClick = onEdit,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (onManageCache != null) {
                        DetailTextAction(
                            icon = Icons.Filled.Storage,
                            label = "缓存管理",
                            colors = colors,
                            onClick = onManageCache,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (onDelete != null) {
                        DetailTextAction(
                            icon = Icons.Filled.Delete,
                            label = "删除",
                            colors = colors,
                            onClick = onDelete,
                            danger = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailTile(value: String, label: String, colors: SheetColors, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = colors.tile,
    ) {
        Column(
            modifier = Modifier.padding(vertical = Spacing.md, horizontal = Spacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = colors.content,
                maxLines = 1,
            )
            Spacer(Modifier.height(Spacing.xxs))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
            )
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String, colors: SheetColors) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            modifier = Modifier.width(76.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DetailTextAction(
    icon: ImageVector,
    label: String,
    colors: SheetColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
) {
    val tint = if (danger) colors.danger else colors.content
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = colors.tile,
        contentColor = tint,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(vertical = Spacing.md),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.xs))
            Text(text = label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

fun formatCharCount(chars: Int): String = when {
    chars >= 100_000_000 -> "%.1f亿".format(chars / 100_000_000.0)
    chars >= 10_000 -> "%.1f万".format(chars / 10_000.0)
    else -> chars.toString()
}

fun formatDate(timestamp: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(timestamp))
