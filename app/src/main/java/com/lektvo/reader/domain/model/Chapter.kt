package com.lektvo.reader.domain.model

/**
 * 章节索引项：只记位置，不记正文（见 design.md D2）。
 */
data class Chapter(
    val bookId: String,
    val ordinal: Int,
    val title: String,
    val byteStart: Long,
    val byteLength: Long,
    val charCount: Int,
    /**
     * 网络章的源站地址，也是章节身份（见 design.md D3 / D10）。本地 TXT 为 null，
     * 此时 [byteStart] / [byteLength] 是文件偏移；网络章的这两个字段无意义，保留 -1。
     */
    val remoteUrl: String? = null,
) {
    val isRemote: Boolean get() = remoteUrl != null
}
