package com.lektvo.reader.ui.common.theme

import androidx.compose.ui.graphics.Color

// ---- Edition + Mono 中性界面色（见 redesign-edition-mono-ui/design.md） ----
val MonoWhite = Color(0xFFFFFFFF)
val MonoInkLight = Color(0xFF121214)
val MonoInkMutedLight = Color(0xFF67676B)
val MonoOutlineLight = Color(0xFFC8C8CE)
val MonoDividerLight = Color(0xFFE5E5E8)
val MonoSurfaceLowestLight = Color(0xFFFFFFFF)
val MonoSurfaceLowLight = Color(0xFFF6F6F8)
val MonoSurfaceLight = Color(0xFFF2F2F5)
val MonoSurfaceHighLight = Color(0xFFEEEEF1)
val MonoSurfaceHighestLight = Color(0xFFE5E5EA)

val MonoBgDark = Color(0xFF0E0E10)
val MonoSurfaceLowestDark = Color(0xFF0A0A0C)
val MonoSurfaceLowDark = Color(0xFF161619)
val MonoSurfaceDark = Color(0xFF19191D)
val MonoSurfaceHighDark = Color(0xFF222227)
val MonoSurfaceHighestDark = Color(0xFF2B2B32)
val MonoInkDark = Color(0xFFF2F2F3)
val MonoInkMutedDark = Color(0xFFA8A8AE)
val MonoOutlineDark = Color(0xFF52525B)
val MonoDividerDark = Color(0xFF26262C)

// 书色与局部点缀（仅用于书籍装帧、局部高亮与状态提示，不全局染色）
val EditionPoppy = Color(0xFFFF593D)
val EditionPoppyDark = Color(0xFFFF735C)

// 兼容既有引用别名
val Sage40 = MonoInkLight
val Sage80 = MonoInkDark
val SageContainerLight = MonoSurfaceHighLight
val SageContainerDark = MonoSurfaceHighDark

val Clay = EditionPoppy
val ClayContainerLight = Color(0xFFFFE3DC)
val ClayContainerDark = Color(0xFF3A231E)

val PaperBackground = MonoWhite
val PaperSurface = MonoWhite
val PaperSurfaceLowest = MonoSurfaceLowestLight
val PaperSurfaceLow = MonoSurfaceLowLight
val PaperSurfaceHigh = MonoSurfaceHighLight
val PaperSurfaceHighest = MonoSurfaceHighestLight
val InkLight = MonoInkLight
val InkMutedLight = MonoInkMutedLight
val OutlineLight = MonoOutlineLight
val OutlineVariantLight = MonoDividerLight

val NightBackground = MonoBgDark
val NightSurface = MonoSurfaceDark
val NightSurfaceLowest = MonoSurfaceLowestDark
val NightSurfaceLow = MonoSurfaceLowDark
val NightSurfaceHigh = MonoSurfaceHighDark
val NightSurfaceHighest = MonoSurfaceHighestDark
val InkDark = MonoInkDark
val InkMutedDark = MonoInkMutedDark
val OutlineDark = MonoOutlineDark
val OutlineVariantDark = MonoDividerDark

// 错误色
val ErrorLight = Color(0xFFD93025)
val ErrorDark = Color(0xFFF28B82)

/** 书籍封面的可复现配色（兼容保留）。 */
data class CoverPalette(val start: Color, val end: Color)

val CoverPalettes = listOf(
    CoverPalette(Color(0xFFFF593D), Color(0xFFD9442B)),
    CoverPalette(Color(0xFF2454E8), Color(0xFF1A3EB8)),
    CoverPalette(Color(0xFFC7EA46), Color(0xFFA9CC2E)),
    CoverPalette(Color(0xFFB8A9F5), Color(0xFF9382DB)),
    CoverPalette(Color(0xFFFFB238), Color(0xFFE0941F)),
    CoverPalette(Color(0xFF0E4D45), Color(0xFF093630)),
    CoverPalette(Color(0xFF2E7D6B), Color(0xFF1E594B)),
    CoverPalette(Color(0xFF3A3A44), Color(0xFF222229)),
)

fun coverPaletteFor(title: String): CoverPalette {
    val safe = if (title.isEmpty()) 0 else (title.hashCode().let { if (it == Int.MIN_VALUE) 0 else kotlin.math.abs(it) })
    return CoverPalettes[safe % CoverPalettes.size]
}
