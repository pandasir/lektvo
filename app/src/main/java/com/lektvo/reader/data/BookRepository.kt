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

    suspend fun find(bookId: String): Book? = bookDao.findById(bookId)?.toDomain()

    suspend fun exists(bookId: String): Boolean = bookDao.findById(bookId) != null

    suspend fun count(): Int = bookDao.count()

    suspend fun updateMeta(bookId: String, title: String, author: String?) {
        bookDao.updateMeta(bookId, title, author)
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
     * 重新扫描后整体替换章节索引。
     */
    suspend fun replaceChapters(bookId: String, chapters: List<Chapter>, totalChars: Int) {
        db.withTransaction {
            chapterDao.deleteByBook(bookId)
            chapterDao.insertAll(chapters.map { it.toEntity() })
            bookDao.findById(bookId)?.let { existing ->
                bookDao.insert(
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

    suspend fun progress(bookId: String): ReadingProgress? = progressDao.find(bookId)?.toDomain()

    /** 保存进度时同时折算全书绝对字符位置，书架百分比查询就不必再连表。 */
    suspend fun saveProgress(bookId: String, chapterOrdinal: Int, charOffset: Int) {
        val before = chapterDao.charsBefore(bookId, chapterOrdinal)
        progressDao.upsert(
            ReadingProgress(
                bookId = bookId,
                chapterOrdinal = chapterOrdinal,
                charOffset = charOffset,
                absoluteChars = before + charOffset,
                updatedAt = System.currentTimeMillis(),
            ).toEntity(),
        )
    }
}
