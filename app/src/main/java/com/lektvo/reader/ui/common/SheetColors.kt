package com.lektvo.reader.ui.common

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.lektvo.reader.domain.encoding.TextEncoding

/**
 * 底部面板的配色。书架/导入用应用主题；阅读器用自己的阅读主题，两边共用同一套面板组件。
 */
data class SheetColors(
    val container: Color,
    val content: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val tile: Color,
    val danger: Color,
    val isDark: Boolean,
)

@Composable
fun sheetColorsOf(scheme: ColorScheme = MaterialTheme.colorScheme): SheetColors = SheetColors(
    container = scheme.surfaceContainerLow,
    content = scheme.onSurface,
    muted = scheme.onSurfaceVariant,
    accent = scheme.primary,
    onAccent = scheme.onPrimary,
    tile = scheme.surfaceContainerHigh,
    danger = scheme.error,
    isDark = scheme.background.luminance() < 0.5f,
)

/** 书籍详情面板需要的全部字段（书架卡片与阅读器共用）。 */
data class BookInfo(
    val id: String,
    val title: String,
    val author: String?,
    val encoding: TextEncoding,
    val totalChars: Int,
    val chapterCount: Int,
    val createdAt: Long,
    val lastOpenedAt: Long?,
    val percent: Float,
    val started: Boolean,
    val finished: Boolean,
    val chapterLabel: String,
    val sourceFileName: String,
    val coverUrl: String? = null,
    val sourceId: String? = null,
    val sourceBookUrl: String? = null,
)
