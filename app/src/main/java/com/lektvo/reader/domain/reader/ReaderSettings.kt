package com.lektvo.reader.domain.reader

/** 五套配色（见 specs/reader-pagination「排版参数与配色主题」）。 */
/**
 * 配色主题。[textArgb] 是正文颜色，分页排版时直接写进 Paint —— 否则纯黑主题会出现
 * 「黑底黑字」看不见内容的问题。
 */
enum class ReaderTheme(val label: String, val textArgb: Int) {
    PAPER("羊皮纸", 0xFF2B2620.toInt()),
    WHITE("纯白", 0xFF1A1A1A.toInt()),
    GREEN("护眼", 0xFF22301F.toInt()),
    WARM_GRAY("暖灰", 0xFF2A2A28.toInt()),
    BLACK("纯黑", 0xFFB9BDB6.toInt()),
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
    val lineSpacingMultiplier: Float = 1.55f,
    val paragraphSpacingDp: Float = 8f,
    val horizontalPaddingDp: Float = 20f,
    val verticalPaddingDp: Float = 16f,
    val indentChars: Int = 2,
    val theme: ReaderTheme = ReaderTheme.PAPER,
    val flipMode: FlipMode = FlipMode.COVER,
    val volumeKeyFlip: Boolean = true,
    val brightness: Float = -1f,
    /** 阅读时保持屏幕常亮。 */
    val keepScreenOn: Boolean = true,
    /** 是否显示页眉（章节名）与页脚（时间 / 电量 / 页码）。只影响可视区域高度，不进缓存 key。 */
    val pageInfo: Boolean = true,
) {
    fun configHash(): Int {
        var result = fontSizeSp.hashCode()
        result = 31 * result + lineSpacingMultiplier.hashCode()
        result = 31 * result + paragraphSpacingDp.hashCode()
        result = 31 * result + horizontalPaddingDp.hashCode()
        result = 31 * result + verticalPaddingDp.hashCode()
        result = 31 * result + indentChars
        // 主题决定正文颜色，换主题必须重新排版，否则颜色不会变
        result = 31 * result + theme.ordinal
        return result
    }

    companion object {
        const val MIN_FONT_SIZE = 14f
        const val MAX_FONT_SIZE = 30f
    }
}
