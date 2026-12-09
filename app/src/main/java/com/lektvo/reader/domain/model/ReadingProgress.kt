package com.lektvo.reader.domain.model

/**
 * 阅读位置以「章 + 章内字符偏移」为唯一真相（见 design.md D7）。
 *
 * [absoluteChars] 是全书累计字符位置，只用于算百分比，可由前序章节字数推出。
 */
data class ReadingProgress(
    val bookId: String,
    val chapterOrdinal: Int,
    val charOffset: Int,
    val absoluteChars: Int,
    val updatedAt: Long,
) {
    fun percent(totalChars: Int): Float =
        if (totalChars <= 0) 0f else (absoluteChars.toFloat() / totalChars).coerceIn(0f, 1f)
}
