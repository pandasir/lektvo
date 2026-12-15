package com.lektvo.reader.data

import com.lektvo.reader.domain.ChapterContentSource
import com.lektvo.reader.domain.encoding.EncodingDetector
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Chapter
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.charset.Charset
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
            readTextSlice(file, chapter.byteStart, chapter.byteLength, charset)
        }

    suspend fun encodingOf(bookId: String): TextEncoding =
        encodingCache[bookId] ?: (books.find(bookId)?.encoding ?: TextEncoding.UTF8).also {
            encodingCache[bookId] = it
        }

    fun forgetBook(bookId: String) {
        encodingCache.remove(bookId)
    }
}

/**
 * 按章节字节区间流式解码，避免先把整章读成 byte[] 再解码（大章节可省掉一份等量内存）。
 * 读取范围严格限制在 byteLength 内，不会越过章界。
 */
internal fun readTextSlice(file: File, byteStart: Long, byteLength: Long, encoding: TextEncoding): String {
    if (!file.exists()) return ""
    val length = byteLength.coerceAtLeast(0L)
    if (length == 0L) return ""
    RandomAccessFile(file, "r").use { raf ->
        raf.seek(byteStart)
        val limited = object : InputStream() {
            private var remaining = length

            override fun read(): Int {
                if (remaining <= 0L) return -1
                val byte = raf.read()
                if (byte < 0) {
                    remaining = 0L
                    return -1
                }
                remaining--
                return byte
            }

            override fun read(buffer: ByteArray, offset: Int, count: Int): Int {
                if (count == 0) return 0
                if (remaining <= 0L) return -1
                val toRead = minOf(count.toLong(), remaining).toInt()
                val read = raf.read(buffer, offset, toRead)
                if (read > 0) remaining -= read
                return read
            }
        }
        val charset = Charset.forName(encoding.charsetName)
        val text = limited.reader(charset).use { it.readText() }
        return EncodingDetector.stripBomChar(text)
    }
}
