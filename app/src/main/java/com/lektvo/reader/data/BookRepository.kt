package com.lektvo.reader.data

import androidx.room.withTransaction
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.db.toDomain
import com.lektvo.reader.data.db.toEntity
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.model.ReadingProgress
import com.lektvo.reader.domain.model.ShelfItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class BookRepository(
    private val db: LektvoDatabase,
    private val files: BookFiles,
    private val onBeforeDelete: ((String) -> Unit)? = null,
) {
    private val bookDao get() = db.bookDao()
    private val chapterDao get() = db.chapterDao()
    private val progressDao get() = db.progressDao()

    fun observeShelf(): Flow<List<ShelfItem>> =
        combine(bookDao.observeAll(), progressDao.observeAll()) { books, progresses ->
            val byBook = progresses.associateBy { it.bookId }
            books.map { entity ->
                val domain = entity.toDomain()
                ShelfItem(domain, byBook[domain.id]?.toDomain())
            }
        }

    fun search(query: String): Flow<List<ShelfItem>> =
        combine(bookDao.search(query), progressDao.observeAll()) { books, progresses ->
            val byBook = progresses.associateBy { it.bookId }
            books.map { entity ->
                val domain = entity.toDomain()
                ShelfItem(domain, byBook[domain.id]?.toDomain())
            }
        }

    fun observeBook(id: String): Flow<Book?> = bookDao.observeBook(id).map { it?.toDomain() }

    fun observeShelfItem(id: String): Flow<ShelfItem?> =
        combine(bookDao.observeBook(id), progressDao.observe(id)) { book, progress ->
            book?.let { ShelfItem(it.toDomain(), progress?.toDomain()) }
        }

    suspend fun find(bookId: String): Book? = bookDao.findById(bookId)?.toDomain()

    suspend fun exists(bookId: String): Boolean = bookDao.findById(bookId) != null

    suspend fun count(): Int = bookDao.count()

    suspend fun updateMeta(bookId: String, title: String, author: String?) {
        bookDao.updateMeta(bookId, title, author)
    }

    suspend fun editDetails(id: String, title: String, author: String?, intro: String?) =
        bookDao.editDetails(id, title.trim(), author?.trim()?.ifEmpty { null }, intro?.trim()?.ifEmpty { null })

    suspend fun setCoverMode(id: String, mode: String?, template: String? = null) =
        bookDao.setCoverMode(id, mode, template)

    suspend fun updateCoverUrl(bookId: String, coverUrl: String?) {
        bookDao.updateCoverUrl(bookId, coverUrl)
    }

    suspend fun touch(bookId: String, timestamp: Long = System.currentTimeMillis()) {
        bookDao.touch(bookId, timestamp)
    }

    /**
     * 书籍与章节索引在同一个事务里写入：要么整本书都在，要么都不在。
     */
    suspend fun insertBook(book: Book, chapters: List<Chapter>) {
        db.withTransaction {
            bookDao.insert(book.toEntity())
            chapterDao.insertAll(chapters.map { it.toEntity() })
        }
    }

    /**
     * 网络书入库：章节来自源站目录，没有文件偏移，统一记为 -1（见 design.md D2）。
     */
    suspend fun insertRemoteBook(
        book: Book,
        chapters: List<Chapter>,
        chapterIndex: Int? = null,
        charOffset: Int = 0,
    ) {
        require(book.sourceId != null) { "network book needs sourceId" }
        val initialChapter = chapterIndex?.let { chapters[it] }
        val saved = book.copy(
            cachedChapters = 0,
            lastOpenedAt = if (initialChapter != null) System.currentTimeMillis() else book.lastOpenedAt,
        )
        db.withTransaction {
            if (bookDao.insert(saved.toEntity()) == -1L) {
                val existing = bookDao.findById(book.id)
                check(existing?.sourceId == book.sourceId && existing?.sourceBookUrl == book.sourceBookUrl)
                return@withTransaction
            }
            chapterDao.insertAll(chapters.map { it.copy(byteStart = -1, byteLength = -1).toEntity() })
            if (chapterIndex != null) {
                saveProgress(book.id, chapterIndex, charOffset, initialChapter?.remoteUrl)
            }
        }
    }

    /**
     * 记录一章已缓存：写入真实字数、缓存计数 +1，并重算全书字数估算。
     *
     * 估算口径（specs/reading-progress「网络书的进度百分比与字数估算」）：
     * 已知章节用真实字数，未知章节按已知章节的平均字数补，随缓存推进收敛到真实值。
     */
    suspend fun recordChapterCached(bookId: String, ordinal: Int, charCount: Int) {
        db.withTransaction {
            val prevChapter = chapterDao.find(bookId, ordinal) ?: return@withTransaction
            val book = bookDao.findById(bookId) ?: return@withTransaction
            chapterDao.updateCharCount(bookId, ordinal, charCount)

            val knownChars = chapterDao.knownChars(bookId)
            val knownCount = chapterDao.knownCount(bookId)
            val shouldIncrement = prevChapter.charCount <= 0 || book.cachedChapters < knownCount
            if (shouldIncrement && book.cachedChapters < book.chapterCount) {
                val updatedCached = (book.cachedChapters + 1).coerceAtMost(book.chapterCount)
                bookDao.updateCachedChapters(bookId, updatedCached)
            }
            if (knownCount <= 0) return@withTransaction
            val average = knownChars / knownCount
            val unknown = (book.chapterCount - knownCount).coerceAtLeast(0)
            bookDao.updateTotalChars(bookId, knownChars + unknown * average)
        }
    }

    /** 更新「已缓存章节数」，书架据此区分未缓存 / 部分缓存 / 可离线。 */
    suspend fun setCachedChapters(bookId: String, count: Int) {
        bookDao.updateCachedChapters(bookId, count)
    }

    suspend fun findIdBySourceBook(sourceId: String, bookUrl: String): String? =
        bookDao.findBySourceBook(sourceId, bookUrl)?.id

    suspend fun booksBySource(sourceId: String): List<String> =
        bookDao.listBySource(sourceId).map { it.id }

    /**
     * 目录更新：替换章节索引但**不动缓存文件**，并按地址把阅读位置映射到新目录（任务 7.3）。
     */
    suspend fun applyToc(
        bookId: String,
        chapters: List<Chapter>,
        cachedChapters: Int,
        characterHint: Pair<String?, Int>?,
    ) {
        db.withTransaction {
            val previous = progressDao.find(bookId)
            chapterDao.deleteByBook(bookId)
            chapterDao.insertAll(chapters.map { it.toEntity() })

            val knownChars = chapterDao.knownChars(bookId)
            val knownCount = chapterDao.knownCount(bookId)
            val average = if (knownCount > 0) knownChars / knownCount else 0
            val unknown = (chapters.size - knownCount).coerceAtLeast(0)
            val estimatedTotal = knownChars + unknown * average

            val existing = bookDao.findById(bookId)
            existing?.let {
                bookDao.update(
                    it.copy(
                        chapterCount = chapters.size,
                        totalChars = estimatedTotal,
                        cachedChapters = cachedChapters,
                    ),
                )
            }

            if (previous != null) {
                val index = com.lektvo.reader.domain.source.ChapterLocator.locate(
                    chapters = chapters,
                    chapterUrl = previous.chapterUrl,
                    savedOrdinal = previous.chapterOrdinal,
                )
                val offset = characterHint?.second ?: previous.charOffset
                val before = estimatedCharsBefore(bookId, existing?.sourceId != null, index)
                progressDao.upsert(
                    previous.copy(
                        chapterOrdinal = index,
                        charOffset = offset,
                        absoluteChars = before + offset,
                        chapterUrl = chapters.getOrNull(index)?.remoteUrl,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    /** 清空某本书的章节缓存，源记录与书目本身保留。 */
    suspend fun clearChapterCache(bookId: String) {
        files.chaptersDir(bookId).deleteRecursively()
        bookDao.updateCachedChapters(bookId, 0)
    }

    /**
     * 重新扫描后整体替换章节索引。
     */
    suspend fun replaceChapters(bookId: String, chapters: List<Chapter>, totalChars: Int) {
        db.withTransaction {
            chapterDao.deleteByBook(bookId)
            chapterDao.insertAll(chapters.map { it.toEntity() })
            bookDao.findById(bookId)?.let { existing ->
                bookDao.update(
                    existing.copy(
                        totalChars = totalChars,
                        chapterCount = chapters.size,
                        encoding = existing.encoding,
                    ),
                )
            }
            progressDao.delete(bookId)
        }
    }

    suspend fun delete(bookId: String) {
        onBeforeDelete?.invoke(bookId)
        db.withTransaction {
            progressDao.delete(bookId)
            chapterDao.deleteByBook(bookId)
            bookDao.delete(bookId)
        }
        files.deleteBook(bookId)
    }

    suspend fun chapters(bookId: String): List<Chapter> =
        chapterDao.listByBook(bookId).map { it.toDomain() }

    fun observeChapters(bookId: String): Flow<List<Chapter>> =
        chapterDao.observeByBook(bookId).map { list -> list.map { it.toDomain() } }

    suspend fun chapter(bookId: String, ordinal: Int): Chapter? =
        chapterDao.find(bookId, ordinal)?.toDomain()

    suspend fun chapterByMemoryKey(bookId: String, chapterKey: String): Chapter? = when {
        chapterKey.startsWith("url:") ->
            chapterDao.findByRemoteUrl(bookId, chapterKey.removePrefix("url:"))?.toDomain()
        chapterKey.startsWith("txt:") ->
            chapterKey.removePrefix("txt:").toLongOrNull()?.let { byteStart ->
                chapterDao.findByByteStart(bookId, byteStart)?.toDomain()
            }
        else -> null
    }

    suspend fun progress(bookId: String): ReadingProgress? = progressDao.find(bookId)?.toDomain()

    /**
     * 保存进度时同时折算全书绝对字符位置，书架百分比查询就不必再连表。
     * [chapterUrl] 只对网络书有意义：目录刷新后靠它把位置映射回原章（design.md D10）。
     */
    suspend fun saveProgress(
        bookId: String,
        chapterOrdinal: Int,
        charOffset: Int,
        chapterUrl: String? = null,
    ) = db.withTransaction {
        val book = bookDao.findById(bookId) ?: return@withTransaction
        val before = estimatedCharsBefore(bookId, book.sourceId != null, chapterOrdinal)
        progressDao.upsert(
            ReadingProgress(
                bookId = bookId,
                chapterOrdinal = chapterOrdinal,
                charOffset = charOffset,
                absoluteChars = before + charOffset,
                updatedAt = System.currentTimeMillis(),
                chapterUrl = chapterUrl,
            ).toEntity(),
        )
    }

    /**
     * 计算第 [ordinal] 章之前的累计字数：
     * 本地书直接累加实际字数；网络书未缓存章按已知章均字数补齐，与 [recordChapterCached] 全书估算口径一致。
     */
    private suspend fun estimatedCharsBefore(bookId: String, isRemote: Boolean, ordinal: Int): Int {
        val knownBefore = chapterDao.charsBefore(bookId, ordinal)
        if (!isRemote) return knownBefore
        val unknownBefore = chapterDao.unknownCountBefore(bookId, ordinal)
        if (unknownBefore <= 0) return knownBefore
        val knownCount = chapterDao.knownCount(bookId)
        if (knownCount <= 0) return knownBefore
        val average = chapterDao.knownChars(bookId) / knownCount
        return (knownBefore.toLong() + unknownBefore.toLong() * average.toLong())
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
    }
}
