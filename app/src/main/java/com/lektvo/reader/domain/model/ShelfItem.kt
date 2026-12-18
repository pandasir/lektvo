package com.lektvo.reader.domain.model

/**
 * 书架上一行所需的全部信息。
 */
data class ShelfItem(
    val book: Book,
    val progress: ReadingProgress?,
) {
    val started: Boolean get() = progress != null

    val percent: Float
        get() {
            val current = progress ?: return 0f
            if (book.totalChars > 0) return current.percent(book.totalChars)
            if (book.chapterCount > 0) {
                return (current.chapterOrdinal.toFloat() / book.chapterCount.toFloat()).coerceIn(0f, 1f)
            }
            return 0f
        }

    val finished: Boolean
        get() = progress != null &&
            book.chapterCount > 0 &&
            book.totalChars > 0 &&
            progress.chapterOrdinal >= book.chapterCount - 1 &&
            progress.absoluteChars >= book.totalChars - 1
}
