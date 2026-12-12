package com.lektvo.reader.ui.reader

import androidx.compose.ui.graphics.Color
import com.lektvo.reader.domain.reader.ReaderTheme

data class ReaderPalette(
    val background: Color,
    val text: Color,
    val secondary: Color,
    val surface: Color,
    val accent: Color,
    val isDark: Boolean,
)

fun ReaderTheme.palette(): ReaderPalette = when (this) {
    ReaderTheme.PAPER -> ReaderPalette(
        background = Color(0xFFF6EFE1),
        text = Color(ReaderTheme.PAPER.textArgb),
        secondary = Color(0xFF7A6A55),
        surface = Color(0xFFEFE6D5),
        accent = Color(0xFF9A6B43),
        isDark = false,
    )

    ReaderTheme.WHITE -> ReaderPalette(
        background = Color(0xFFFFFFFF),
        text = Color(ReaderTheme.WHITE.textArgb),
        secondary = Color(0xFF6B6B6B),
        surface = Color(0xFFF4F4F2),
        accent = Color(0xFF3E6656),
        isDark = false,
    )

    ReaderTheme.GREEN -> ReaderPalette(
        background = Color(0xFFCCE8CF),
        text = Color(ReaderTheme.GREEN.textArgb),
        secondary = Color(0xFF5B6E56),
        surface = Color(0xFFC1DFC5),
        accent = Color(0xFF3F7A4B),
        isDark = false,
    )

    ReaderTheme.WARM_GRAY -> ReaderPalette(
        background = Color(0xFFE7E3DC),
        text = Color(ReaderTheme.WARM_GRAY.textArgb),
        secondary = Color(0xFF6E6A64),
        surface = Color(0xFFDED9D0),
        accent = Color(0xFF74695A),
        isDark = false,
    )

    ReaderTheme.BLACK -> ReaderPalette(
        background = Color(0xFF000000),
        text = Color(ReaderTheme.BLACK.textArgb),
        secondary = Color(0xFF8A908A),
        surface = Color(0xFF161A16),
        accent = Color(0xFF8FBFA6),
        isDark = true,
    )
}
