package com.lektvo.reader.domain.reader

/** 五套配色（见 specs/reader-pagination「排版参数与配色主题」）。 */
/**
 * 配色主题。[textArgb] 是正文颜色，分页排版时直接写进 Paint —— 否则纯黑主题会出现
 * 「黑底黑字」看不见内容的问题。
 */
enum class ReaderTheme(val label: String, val textArgb: Int) {
    PAPER("羊皮纸", 0xFF2B2620.toInt()),
    WHITE("纯白", 0xFF141416.toInt()),
    GREEN("护眼", 0xFF22301F.toInt()),
    WARM_GRAY("暖灰", 0xFF2A2A28.toInt()),
    NIGHT("夜间", 0xFFCBCBCD.toInt()),
    BLACK("纯黑", 0xFFB9BDB6.toInt()),
}

enum class ReaderFont(val label: String) { SONG("宋体"), SANS("黑体") }

enum class LayoutPreset(val label: String, val size: Float, val leading: Float, val gap: Float, val margin: Float) {
    COMPACT("紧凑", 17f, 1.4f, 6f, 18f),
    COMFORT("舒适", 19f, 1.6f, 8f, 24f),
    RELAXED("宽松", 21f, 1.8f, 12f, 28f);

    fun applyTo(settings: ReaderSettings) = settings.copy(
        fontSizeSp = size, lineSpacingMultiplier = leading, paragraphSpacingDp = gap, horizontalPaddingDp = margin,
    )
}

enum class FlipMode(val label: String) {
    COVER("覆盖"),
    SLIDE("滑动"),
    SCROLL("上下滚动"),
    NONE("无动画"),
}

/**
 * 阅读器排版偏好。全部可持久化，且参与分页缓存 key（[configHash]）。
 */
data class ReaderSettings(
    val fontSizeSp: Float = 19f,
    val lineSpacingMultiplier: Float = 1.6f,
    val paragraphSpacingDp: Float = 8f,
    val horizontalPaddingDp: Float = 24f,
    val verticalPaddingDp: Float = 16f,
    val indentChars: Int = 2,
    val theme: ReaderTheme = ReaderTheme.WHITE,
    val flipMode: FlipMode = FlipMode.COVER,
    val volumeKeyFlip: Boolean = true,
    val brightness: Float = -1f,
    /** 阅读时保持屏幕常亮。 */
    val keepScreenOn: Boolean = true,
    /** 是否显示页眉（章节名）与页脚（时间 / 电量 / 页码）。只影响可视区域高度，不进缓存 key。 */
    val pageInfo: Boolean = true,
    /** 是否启用沉浸全屏（隐藏系统状态栏与导航栏）。只影响可视区域高度，不进缓存 key。 */
    val fullscreen: Boolean = false,
    val font: ReaderFont = ReaderFont.SONG,
    val lastLight: ReaderTheme = ReaderTheme.WHITE,
) {
    val preset get() = LayoutPreset.entries.find { it.applyTo(this) == this }

    fun toggleNight() = when (theme) {
        ReaderTheme.NIGHT, ReaderTheme.BLACK -> copy(theme = lastLight)
        else -> copy(theme = ReaderTheme.NIGHT, lastLight = theme)
    }

    fun configHash(): Int {
        var result = fontSizeSp.hashCode()
        result = 31 * result + lineSpacingMultiplier.hashCode()
        result = 31 * result + paragraphSpacingDp.hashCode()
        result = 31 * result + horizontalPaddingDp.hashCode()
        result = 31 * result + verticalPaddingDp.hashCode()
        result = 31 * result + indentChars
        // 主题决定正文颜色，换主题必须重新排版，否则颜色不会变
        result = 31 * result + theme.ordinal
        return 31 * result + font.ordinal
    }

    companion object {
        const val MIN_FONT_SIZE = 14f
        const val MAX_FONT_SIZE = 30f
    }
}
