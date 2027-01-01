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
        accent = Color(0xFF2B2620),
        onAccent = Color(0xFFF7F2E7),
        divider = Color(0xFF2B2620).copy(alpha = 0.12f),
        danger = Color(0xFFD93025),
        isDark = false,
    )

    ReaderTheme.WHITE -> ReaderPalette(
        background = Color(0xFFFFFFFF),
        text = Color(ReaderTheme.WHITE.textArgb),
        secondary = Color(0xFF67676B),
        surface = Color(0xFFFFFFFF),
        accent = Color(0xFF121214),
        onAccent = Color.White,
        divider = Color(0xFFE5E5E8),
        danger = Color(0xFFD93025),
        isDark = false,
    )

    ReaderTheme.GREEN -> ReaderPalette(
        background = Color(0xFFCCE8CF),
        text = Color(ReaderTheme.GREEN.textArgb),
        secondary = Color(0xFF5B6E56),
        surface = Color(0xFFC1DFC5),
        accent = Color(0xFF22301F),
        onAccent = Color(0xFFE8F5E9),
        divider = Color(0xFF22301F).copy(alpha = 0.12f),
        danger = Color(0xFFA3271F),
        isDark = false,
    )

    ReaderTheme.WARM_GRAY -> ReaderPalette(
        background = Color(0xFFE7E3DC),
        text = Color(ReaderTheme.WARM_GRAY.textArgb),
        secondary = Color(0xFF6E6A64),
        surface = Color(0xFFDED9D0),
        accent = Color(0xFF2A2A28),
        onAccent = Color(0xFFF4F1EC),
        divider = Color(0xFF2A2A28).copy(alpha = 0.12f),
        danger = Color(0xFFD93025),
        isDark = false,
    )

    ReaderTheme.NIGHT -> ReaderPalette(
        background = Color(0xFF101011),
        text = Color(ReaderTheme.NIGHT.textArgb),
        secondary = Color(0xFF8C8C92),
        surface = Color(0xFF1F1F22),
        accent = Color(0xFFF2F2F3),
        onAccent = Color(0xFF121214),
        divider = Color(0xFFCBCBCD).copy(alpha = 0.14f),
        danger = Color(0xFFF28B82),
        isDark = true,
    )

    ReaderTheme.BLACK -> ReaderPalette(
        background = Color(0xFF000000),
        text = Color(ReaderTheme.BLACK.textArgb),
        secondary = Color(0xFF8A8A90),
        surface = Color(0xFF141416),
        accent = Color(0xFFF2F2F3),
        onAccent = Color(0xFF121214),
        divider = Color(0xFFB9BDB6).copy(alpha = 0.14f),
        danger = Color(0xFFF28B82),
        isDark = true,
    )
}
