package com.lektvo.reader.data

import com.lektvo.reader.domain.ChapterContentSource
import com.lektvo.reader.domain.encoding.EncodingDetector
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Chapter
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 本地书正文读取（design.md D9 的唯一实现）：按章节索引 seek 出这一段字节，再按书的编码解码。
 *
 * 只读这一段，不碰整本书。
 */
class LocalTxtSource(
    private val files: BookFiles,
    private val books: BookRepository,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ChapterContentSource {

    private val encodingCache = ConcurrentHashMap<String, TextEncoding>()

    override suspend fun load(chapter: Chapter): String =
        loadFrom(files.sourceFile(chapter.bookId), chapter)

    /** 供导入预览页读取 staging 文件中的章节。 */
    suspend fun loadFrom(file: File, chapter: Chapter, encoding: TextEncoding? = null): String =
        withContext(io) {
            val charset = encoding ?: encodingOf(chapter.bookId)
            readSlice(file, chapter.byteStart, chapter.byteLength, charset)
        }

    suspend fun encodingOf(bookId: String): TextEncoding =
        encodingCache[bookId] ?: (books.find(bookId)?.encoding ?: TextEncoding.UTF8).also {
            encodingCache[bookId] = it
        }

    fun forgetBook(bookId: String) {
        encodingCache.remove(bookId)
    }

    private fun readSlice(file: File, byteStart: Long, byteLength: Long, encoding: TextEncoding): String {
        if (!file.exists()) return ""
        val length = byteLength.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        if (length == 0) return ""
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(byteStart)
            val bytes = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = raf.read(bytes, read, length - read)
                if (n <= 0) break
                read += n
            }
            val slice = if (read == length) bytes else bytes.copyOf(read)
            return EncodingDetector.decodeAll(slice, encoding)
        }
    }
}
