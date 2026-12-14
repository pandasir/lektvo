package com.lektvo.reader.ui.reader

import androidx.compose.ui.graphics.Color
import com.lektvo.reader.domain.reader.ReaderTheme

/**
 * 阅读器配色：正文颜色来自 [ReaderTheme.textArgb]（排版时写进 Paint），
 * 其余角色（次要文字、面板底色、强调色）在这里成组定义，保证面板与正文同调。
 */
data class ReaderPalette(
    val background: Color,
    val text: Color,
    val secondary: Color,
    val surface: Color,
    val accent: Color,
    val onAccent: Color,
    val divider: Color,
    val danger: Color,
    val isDark: Boolean,
)

fun ReaderTheme.palette(): ReaderPalette = when (this) {
    ReaderTheme.PAPER -> ReaderPalette(
        background = Color(0xFFF7F2E7),
        text = Color(ReaderTheme.PAPER.textArgb),
        secondary = Color(0xFF7A6A55),
        surface = Color(0xFFFFFDF8),
        accent = Color(0xFF30594B),
        onAccent = Color.White,
        divider = Color(0xFF2B2620).copy(alpha = 0.12f),
        danger = Color(0xFFB3261E),
        isDark = false,
    )

    ReaderTheme.WHITE -> ReaderPalette(
        background = Color(0xFFFFFFFF),
        text = Color(ReaderTheme.WHITE.textArgb),
        secondary = Color(0xFF6B6B6B),
        surface = Color(0xFFF4F4F2),
        accent = Color(0xFF3E6656),
        onAccent = Color.White,
        divider = Color(0xFF1A1A1A).copy(alpha = 0.10f),
        danger = Color(0xFFB3261E),
        isDark = false,
    )

    ReaderTheme.GREEN -> ReaderPalette(
        background = Color(0xFFCCE8CF),
        text = Color(ReaderTheme.GREEN.textArgb),
        secondary = Color(0xFF5B6E56),
        surface = Color(0xFFC1DFC5),
        accent = Color(0xFF3F7A4B),
        onAccent = Color.White,
        divider = Color(0xFF22301F).copy(alpha = 0.12f),
        danger = Color(0xFFA3271F),
        isDark = false,
    )

    ReaderTheme.WARM_GRAY -> ReaderPalette(
        background = Color(0xFFE7E3DC),
        text = Color(ReaderTheme.WARM_GRAY.textArgb),
        secondary = Color(0xFF6E6A64),
        surface = Color(0xFFDED9D0),
        accent = Color(0xFF74695A),
        onAccent = Color.White,
        divider = Color(0xFF2A2A28).copy(alpha = 0.12f),
        danger = Color(0xFFB3261E),
        isDark = false,
    )

    ReaderTheme.NIGHT -> ReaderTheme.BLACK.palette().copy(
        background = Color(0xFF141715), text = Color(textArgb), surface = Color(0xFF222A24),
    )
    ReaderTheme.BLACK -> ReaderPalette(
        background = Color(0xFF000000),
        text = Color(ReaderTheme.BLACK.textArgb),
        secondary = Color(0xFF8A908A),
        surface = Color(0xFF161A16),
        accent = Color(0xFF8FBFA6),
        onAccent = Color(0xFF10231A),
        divider = Color(0xFFB9BDB6).copy(alpha = 0.14f),
        danger = Color(0xFFF2B8B5),
        isDark = true,
    )
}
