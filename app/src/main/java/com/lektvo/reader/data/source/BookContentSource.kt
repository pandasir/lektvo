package com.lektvo.reader.data.source

import com.lektvo.reader.domain.ChapterContentSource
import com.lektvo.reader.domain.model.Chapter

/**
 * 正文来源的路由（任务 6.3，design.md D4）。
 *
 * 阅读器只认 [ChapterContentSource]：本地书走文件，网络书走「缓存优先」。
 * 这个分支只存在于这一处——阅读器、分页、进度都不知道「网络」这个概念。
 */
class BookContentSource(
    private val local: ChapterContentSource,
    private val cached: ChapterContentSource,
    private val onForgetBook: (String) -> Unit = {},
) : ChapterContentSource {

    override suspend fun load(chapter: Chapter): String =
        if (chapter.remoteUrl != null) cached.load(chapter) else local.load(chapter)

    fun forgetBook(bookId: String) = onForgetBook(bookId)
}
