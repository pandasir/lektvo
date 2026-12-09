package com.lektvo.reader.ui.reader

import androidx.compose.ui.graphics.Color
import com.lektvo.reader.domain.reader.ReaderTheme

data class ReaderPalette(
    val background: Color,
    val text: Color,
    val secondary: Color,
    val surface: Color,
    val isDark: Boolean,
)

fun ReaderTheme.palette(): ReaderPalette = when (this) {
    ReaderTheme.PAPER -> ReaderPalette(
        background = Color(0xFFF6EFE1),
        text = Color(ReaderTheme.PAPER.textArgb),
        secondary = Color(0xFF7A6A55),
        surface = Color(0xFFEDE3D0),
        isDark = false,
    )

    ReaderTheme.WHITE -> ReaderPalette(
        background = Color(0xFFFFFFFF),
        text = Color(ReaderTheme.WHITE.textArgb),
        secondary = Color(0xFF6B6B6B),
        surface = Color(0xFFF2F2F2),
        isDark = false,
    )

    ReaderTheme.GREEN -> ReaderPalette(
        background = Color(0xFFCCE8CF),
        text = Color(ReaderTheme.GREEN.textArgb),
        secondary = Color(0xFF5B6E56),
        surface = Color(0xFFBFDEC3),
        isDark = false,
    )

    ReaderTheme.WARM_GRAY -> ReaderPalette(
        background = Color(0xFFE7E3DC),
        text = Color(ReaderTheme.WARM_GRAY.textArgb),
        secondary = Color(0xFF6E6A64),
        surface = Color(0xFFDCD7CF),
        isDark = false,
    )

    ReaderTheme.BLACK -> ReaderPalette(
        background = Color(0xFF000000),
        text = Color(ReaderTheme.BLACK.textArgb),
        secondary = Color(0xFF767B74),
        surface = Color(0xFF121212),
        isDark = true,
    )
}
