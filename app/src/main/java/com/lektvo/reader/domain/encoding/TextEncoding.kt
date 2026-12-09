package com.lektvo.reader.domain.encoding

/**
 * 可识别、可手动切换的文本编码集合（见 design.md D3）。
 *
 * [charsetName] 是交给 java.nio 的名字；[displayName] 用于 UI 展示。
 */
enum class TextEncoding(
    val charsetName: String,
    val displayName: String,
    val bomBytes: ByteArray = ByteArray(0),
) {
    UTF8("UTF-8", "UTF-8"),
    UTF8_BOM("UTF-8", "UTF-8 (BOM)", byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())),
    UTF16LE("UTF-16LE", "UTF-16 LE", byteArrayOf(0xFF.toByte(), 0xFE.toByte())),
    UTF16BE("UTF-16BE", "UTF-16 BE", byteArrayOf(0xFE.toByte(), 0xFF.toByte())),
    GBK("GBK", "GBK"),
    GB18030("GB18030", "GB18030"),
    ;

    val hasBom: Boolean get() = bomBytes.isNotEmpty()

    companion object {
        /** 供 UI 手动切换使用的列表（与注册顺序一致）。 */
        val manualList: List<TextEncoding> get() = entries.toList()
    }
}
