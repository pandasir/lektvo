package com.lektvo.reader.ui.common.theme

import androidx.compose.ui.graphics.Color

// ---- 品牌色：温润鼠尾草绿 + 陶土色点缀（沿用原有语义，补充完整的 M3 色调） ----
val Sage40 = Color(0xFF3E6656)
val Sage80 = Color(0xFFA9D4BB)
val SageContainerLight = Color(0xFFD7E8DC)
val SageContainerDark = Color(0xFF294638)

val Clay = Color(0xFF9C6B4E)
val ClayContainerLight = Color(0xFFF2DDCE)
val ClayContainerDark = Color(0xFF4A3529)

// ---- 浅色：纸感 ----
val PaperBackground = Color(0xFFF6F3EB)
val PaperSurface = Color(0xFFFCFAF4)
val PaperSurfaceLowest = Color(0xFFFFFFFF)
val PaperSurfaceLow = Color(0xFFF2EEE4)
val PaperSurfaceHigh = Color(0xFFE8E2D6)
val PaperSurfaceHighest = Color(0xFFE2DCCE)
val InkLight = Color(0xFF1B211D)
val InkMutedLight = Color(0xFF5B655E)
val OutlineLight = Color(0xFFB6B2A5)
val OutlineVariantLight = Color(0xFFDCD6C8)

// ---- 深色：墨绿夜幕 ----
val NightBackground = Color(0xFF10140F)
val NightSurface = Color(0xFF141A15)
val NightSurfaceLowest = Color(0xFF0A0D0A)
val NightSurfaceLow = Color(0xFF171E19)
val NightSurfaceHigh = Color(0xFF222A24)
val NightSurfaceHighest = Color(0xFF2A332C)
val InkDark = Color(0xFFE4EBE5)
val InkMutedDark = Color(0xFF9FA9A2)
val OutlineDark = Color(0xFF6A736C)
val OutlineVariantDark = Color(0xFF3A423C)

// 错误
val ErrorLight = Color(0xFFB3261E)
val ErrorDark = Color(0xFFF2B8B5)

/** 书籍封面的可复现配色（按标题哈希取一组，供无封面时生成渐变封面）。 */
data class CoverPalette(val start: Color, val end: Color)

val CoverPalettes = listOf(
    CoverPalette(Color(0xFF5E8C74), Color(0xFF39604E)),
    CoverPalette(Color(0xFFB07A5C), Color(0xFF7E4F38)),
    CoverPalette(Color(0xFF6E7DA6), Color(0xFF464F73)),
    CoverPalette(Color(0xFF9A7098), Color(0xFF63415F)),
    CoverPalette(Color(0xFF5C8A8F), Color(0xFF375E63)),
    CoverPalette(Color(0xFFA8925C), Color(0xFF77653A)),
    CoverPalette(Color(0xFF8A6E7A), Color(0xFF5C4450)),
    CoverPalette(Color(0xFF6F8C5C), Color(0xFF4A6339)),
)

fun coverPaletteFor(title: String): CoverPalette {
    val safe = if (title.isEmpty()) 0 else (title.hashCode().let { if (it == Int.MIN_VALUE) 0 else kotlin.math.abs(it) })
    return CoverPalettes[safe % CoverPalettes.size]
}
