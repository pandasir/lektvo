package com.lektvo.reader.data.source

import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.domain.model.Chapter

/** 网络正文来源的抽象：唯一目的是让「缓存优先」可以脱离网络单独测试。 */
interface RemoteChapterSource {
    suspend fun load(chapter: Chapter): String
}

/**
 * 网络章正文：按书的 `sourceId` 取回书源规则，再走四段引擎的正文抓取。
 *
 * 这里不做缓存——缓存由 [CachedChapterSource] 包在外面，
 * 这样「抓取」与「存不存」可以分别测试（任务 6.2 要求缓存命中时零请求）。
 */
class NetChapterSource(
    private val books: BookRepository,
    private val sources: SourceRepository,
    private val engine: BookSourceEngine,
) : RemoteChapterSource {

    override suspend fun load(chapter: Chapter): String {
        val url = chapter.remoteUrl ?: throw IllegalArgumentException("本地章不走网络：${chapter.title}")
        val book = books.find(chapter.bookId) ?: throw SourceFailure.MissingRule("书籍记录")
        val sourceId = book.sourceId ?: throw SourceFailure.MissingRule("书源绑定")
        val source = sources.bookSource(sourceId) ?: throw SourceFailure.MissingRule("书源（可能已被删除）")
        if (source.needsScript) throw SourceFailure.ScriptRequired()
        return engine.content(source, url)
    }
}
