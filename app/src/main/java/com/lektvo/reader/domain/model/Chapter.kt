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
)
