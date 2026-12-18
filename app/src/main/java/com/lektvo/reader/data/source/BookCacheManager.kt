package com.lektvo.reader.data.source

import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.data.SerialNurtureRepository
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.source.ChapterLocator
import com.lektvo.reader.domain.source.SourceChapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

data class BulkCacheResult(
    val total: Int,
    val cached: Int,
    val skipped: Int,
    val failed: Int,
    val bytes: Long,
) {
    val done: Int get() = cached + skipped + failed
}

data class TocUpdate(
    val added: Int,
    val removed: Int,
    val keptPosition: Int,
    val total: Int,
)

/**
 * 网络书的缓存与目录维护（任务 7.1 ~ 7.4）。
 *
 * 两条原则：
 * - 批量缓存按章节独立失败：一章挂了不影响其余，也不把整本标成损坏；
 * - 更新目录只动「章节目录」，缓存文件与阅读位置按地址保住。
 */
class BookCacheManager(
    private val books: BookRepository,
    private val sources: SourceRepository,
    private val cache: ChapterCache,
    private val remote: RemoteChapterSource,
    private val engine: BookSourceEngine,
    private val nurture: SerialNurtureRepository? = null,
) {
    private val refreshLocks = ConcurrentHashMap<String, Mutex>()

    /** 缓存全本：跳过已缓存，可随时取消；取消后已缓存的章节保留。 */
    suspend fun cacheAll(
        bookId: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        onFailed: (chapter: Chapter, message: String) -> Unit = { _, _ -> },
    ): BulkCacheResult {
        val book = books.find(bookId) ?: return BulkCacheResult(0, 0, 0, 0, 0)
        val chapters = books.chapters(bookId)
        var cached = 0
        var skipped = 0
        var failed = 0

        for (chapter in chapters) {
            currentCoroutineContext().ensureActive()
            val url = chapter.remoteUrl
            if (url == null || cache.exists(bookId, url)) {
                skipped++
                onProgress(cached + skipped + failed, chapters.size)
                continue
            }
            try {
                val text = remote.load(chapter)
                if (cache.write(bookId, url, text)) {
                    books.recordChapterCached(bookId, chapter.ordinal, text.length)
                    cached++
                } else {
                    failed++
                    onFailed(chapter, "写入缓存失败")
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                failed++
                onFailed(chapter, FailureMessages.describe(failure))
            }
            onProgress(cached + skipped + failed, chapters.size)
        }

        // 目录里可能有「缓存文件在但计数没记」的章（例如上次写盘后进程被杀），
        // 以文件系统为准校准一次，书架状态才不会骗人
        books.setCachedChapters(bookId, cache.count(bookId))

        return BulkCacheResult(
            total = chapters.size,
            cached = cached,
            skipped = skipped,
            failed = failed,
            bytes = cache.bytes(bookId),
        )
    }

    /** 预估缓存全本需要的空间：已知章节平均字数 × 剩余章数 × 每字约 3 字节（UTF-8 中文）。 */
    fun estimateRemainingBytes(book: com.lektvo.reader.domain.model.Book, chapters: List<Chapter>): Long {
        val known = chapters.filter { it.charCount > 0 }
        if (known.isEmpty()) return 0
        val average = known.sumOf { it.charCount } / known.size
        val remaining = (book.chapterCount - book.cachedChapters).coerceAtLeast(0)
        return remaining.toLong() * average * BYTES_PER_CHAR
    }

    /**
     * 更新目录：新增章追加、消失章移除，已缓存内容与阅读位置按地址保住。
     */
    suspend fun refreshToc(bookId: String): TocUpdate {
        val lock = refreshLocks.computeIfAbsent(bookId) { Mutex() }
        return lock.withLock {
            try {
                val book = books.find(bookId) ?: throw SourceFailure.MissingRule("书籍记录")
                val sourceId = book.sourceId ?: throw SourceFailure.MissingRule("书源绑定")
                val source = sources.bookSource(sourceId) ?: throw SourceFailure.MissingRule("书源（可能已被删除）")
                val bookUrl = book.sourceBookUrl ?: throw SourceFailure.MissingRule("书页地址")

                val oldChapters = books.chapters(bookId)
                val oldByUrl = oldChapters.associateBy { it.remoteUrl }
                val progress = books.progress(bookId)

                val tocResult = engine.toc(source, bookUrl)
                val fetched: List<SourceChapter> = tocResult.chapters
                if (book.coverUrl.isNullOrBlank() && !tocResult.coverUrl.isNullOrBlank()) {
                    books.updateCoverUrl(bookId, tocResult.coverUrl)
                }
                val newChapters = fetched.mapIndexed { index, item ->
                    val previous = oldByUrl[item.url]
                    Chapter(
                        bookId = bookId,
                        ordinal = index,
                        title = item.title,
                        byteStart = -1,
                        byteLength = -1,
                        // 已知字数随地址保留，用于进度估算与分页
                        charCount = previous?.charCount ?: 0,
                        remoteUrl = item.url,
                    )
                }
                if (newChapters.isEmpty()) throw SourceFailure.NoMatch("目录列表")

                val newUrls = newChapters.mapNotNull { it.remoteUrl }.toSet()
                val removed = oldChapters.count { it.remoteUrl != null && it.remoteUrl !in newUrls }
                val added = newChapters.count { it.remoteUrl != null && it.remoteUrl !in oldByUrl.keys }

                val cachedCount = newChapters.count { it.remoteUrl != null && cache.exists(bookId, it.remoteUrl) }
                books.applyToc(
                    bookId = bookId,
                    chapters = newChapters,
                    cachedChapters = cachedCount,
                    characterHint = progress?.let { it.chapterUrl to it.charOffset },
                )
                nurture?.recordTocCheckSuccess(
                    bookId = bookId,
                    oldChapters = oldChapters,
                    newChapters = newChapters,
                    bookCompleted = tocResult.completed,
                )

                val located = progress?.let {
                    ChapterLocator.locate(newChapters, it.chapterUrl, it.chapterOrdinal)
                } ?: 0

                TocUpdate(
                    added = added,
                    removed = removed,
                    keptPosition = located,
                    total = newChapters.size,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                nurture?.recordTocCheckFailure(bookId, e.message ?: "刷新失败")
                throw e
            }
        }
    }

    suspend fun clearBook(bookId: String) = books.clearChapterCache(bookId)

    /** 按源清理：同一源的所有书都清掉缓存，源本身保留。 */
    suspend fun clearSource(sourceId: String): Int {
        val affected = books.booksBySource(sourceId)
        affected.forEach { books.clearChapterCache(it) }
        return affected.size
    }

    fun cacheBytes(bookId: String): Long = cache.bytes(bookId)

    private companion object {
        const val BYTES_PER_CHAR = 3L
    }
}
