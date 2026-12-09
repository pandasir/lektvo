package com.lektvo.reader.domain.model

import com.lektvo.reader.domain.encoding.TextEncoding

/**
 * 一本已入库的书。纯领域模型，不依赖 Room / Android UI（见 design.md D1）。
 *
 * [id] 是文件内容 sha256 的前 16 位十六进制，同时也是私有目录名。
 */
data class Book(
    val id: String,
    val title: String,
    val author: String?,
    val sourceFileName: String,
    val encoding: TextEncoding,
    val totalChars: Int,
    val chapterCount: Int,
    val createdAt: Long,
    val lastOpenedAt: Long?,
)
