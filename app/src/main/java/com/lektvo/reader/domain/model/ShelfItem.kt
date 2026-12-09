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
        get() = progress?.percent(book.totalChars) ?: 0f

    val finished: Boolean
        get() = progress != null && progress.chapterOrdinal >= book.chapterCount - 1 &&
            progress.absoluteChars >= book.totalChars - 1
}
