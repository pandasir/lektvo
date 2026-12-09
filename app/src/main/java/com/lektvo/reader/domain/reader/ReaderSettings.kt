package com.lektvo.reader.domain.reader

/** 五套配色（见 specs/reader-pagination「排版参数与配色主题」）。 */
enum class ReaderTheme(val label: String) {
    PAPER("羊皮纸"),
    WHITE("纯白"),
    GREEN("护眼"),
    WARM_GRAY("暖灰"),
    BLACK("纯黑"),
}

enum class FlipMode(val label: String) {
    COVER("覆盖"),
    SLIDE("滑动"),
    SCROLL("上下滚动"),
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
) {
    fun configHash(): Int {
        var result = fontSizeSp.hashCode()
        result = 31 * result + lineSpacingMultiplier.hashCode()
        result = 31 * result + paragraphSpacingDp.hashCode()
        result = 31 * result + horizontalPaddingDp.hashCode()
        result = 31 * result + verticalPaddingDp.hashCode()
        result = 31 * result + indentChars
        return result
    }

    companion object {
        const val MIN_FONT_SIZE = 14f
        const val MAX_FONT_SIZE = 30f
    }
}
