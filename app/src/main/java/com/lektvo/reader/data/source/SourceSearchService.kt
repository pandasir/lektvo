package com.lektvo.reader.data.source

import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.source.BookSource
import com.lektvo.reader.domain.source.SourceBook
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.security.MessageDigest

data class SearchHit(
    val book: SourceBook,
    val sourceId: String,
    val sourceName: String,
    val needsScript: Boolean,
)

data class SearchFailure(val sourceId: String, val sourceName: String, val reason: String)

data class SearchOutcome(
    val hits: List<SearchHit>,
    val failures: List<SearchFailure>,
    val usedSources: Int,
    val enabledSources: Int,
) {
    val truncated: Boolean get() = enabledSources > usedSources
}

/**
 * 多源搜索与加入书架（任务 10.1 ~ 10.3）。
 *
 * 三条硬约束（design.md D5）：
 * 1. 只用**启用**的源，且最多 30 个——3900 条全并行不是慢，是必挂；
 * 2. 单源失败只记一条失败原因，不影响其它源（真实源里三成是坏的）；
 * 3. 加入书架按 (源, 书页地址) 去重，重复点不会产生两本一样的书。
 */
class SourceSearchService(
    private val books: BookRepository,
    private val sources: SourceRepository,
    private val engine: BookSourceEngine,
) {

    suspend fun search(
        query: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): SearchOutcome {
        val keyword = query.trim()
        if (keyword.isEmpty()) return SearchOutcome(emptyList(), emptyList(), 0, 0)

        val allEnabled = sources.enabledBookSources()
        val selected: List<BookSource> = allEnabled.take(MAX_SOURCES)
        if (selected.isEmpty()) return SearchOutcome(emptyList(), emptyList(), 0, 0)

        val total = selected.size
        var done = 0
        val hits = mutableListOf<SearchHit>()
        val failures = mutableListOf<SearchFailure>()

        val seenKeys = mutableSetOf<String>()

        coroutineScope {
            selected.map { source ->
                async {
                    try {
                        val list = engine.search(source, keyword)
                        synchronized(this@SourceSearchService) {
                            list.forEach { book ->
                                val key = "${source.url}|${book.bookUrl}"
                                if (seenKeys.add(key)) {
                                    hits += SearchHit(book, source.url, source.name, source.needsScript)
                                }
                            }
                            done++
                            onProgress(done, total)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        synchronized(this@SourceSearchService) {
                            failures += SearchFailure(
                                sourceId = source.url,
                                sourceName = source.name,
                                reason = FailureMessages.describe(error),
                            )
                            done++
                            onProgress(done, total)
                        }
                    }
                }
            }.awaitAll()
        }

        return SearchOutcome(
            hits = hits,
            failures = failures,
            usedSources = total,
            enabledSources = allEnabled.size,
        )
    }

    /**
     * 加入书架：抓目录 → 入库为网络书。已存在则直接返回已有 id（不重复建书）。
     */
    suspend fun addToShelf(hit: SearchHit): String {
        books.findIdBySourceBook(hit.sourceId, hit.book.bookUrl)?.let { return it }

        val source = sources.bookSource(hit.sourceId)
            ?: throw SourceFailure.MissingRule("书源（可能已被删除）")
        val toc = engine.toc(source, hit.book.bookUrl)
        if (toc.chapters.isEmpty()) throw SourceFailure.NoMatch("目录列表")

        val bookId = bookIdOf(hit.sourceId, hit.book.bookUrl)
        val book = Book(
            id = bookId,
            title = hit.book.name,
            author = hit.book.author,
            sourceFileName = "",
            encoding = TextEncoding.UTF8,
            totalChars = 0,
            chapterCount = toc.chapters.size,
            createdAt = System.currentTimeMillis(),
            lastOpenedAt = null,
            sourceId = hit.sourceId,
            sourceBookUrl = hit.book.bookUrl,
            cachedChapters = 0,
            coverUrl = toc.coverUrl ?: hit.book.coverUrl,
        )
        val chapters = toc.chapters.map { chapter ->
            Chapter(
                bookId = bookId,
                ordinal = chapter.order,
                title = chapter.title,
                byteStart = -1,
                byteLength = -1,
                charCount = 0,
                remoteUrl = chapter.url,
            )
        }
        books.insertRemoteBook(book, chapters)
        return bookId
    }

    /** 书 id：源 + 书页地址的哈希，稳定且不与本地书的「内容哈希」冲突。 */
    private fun bookIdOf(sourceId: String, bookUrl: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("$sourceId|$bookUrl".toByteArray())
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val MAX_SOURCES = 30
    }
}
