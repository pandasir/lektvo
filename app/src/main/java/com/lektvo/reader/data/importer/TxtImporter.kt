package com.lektvo.reader.data.importer

import com.lektvo.reader.data.BookFiles
import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.data.readTextSlice
import com.lektvo.reader.domain.chapter.ChapterRule
import com.lektvo.reader.domain.chapter.ChapterRules
import com.lektvo.reader.domain.chapter.ChapterScanner
import com.lektvo.reader.domain.chapter.ScanResult
import com.lektvo.reader.domain.encoding.EncodingDetector
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.import.BookNameParser
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * 本地 TXT 的导入流水线（见 design.md D8）。
 *
 * 复制到 staging -> 编码识别 -> 流式分章 -> 目录预览（可换编码/换规则重扫）-> 提交入库。
 *
 * 任何一步取消或失败都只清理 staging 目录；正式目录只在 [commit] 里通过原子 rename 出现。
 */
class TxtImporter(
    private val files: BookFiles,
    private val books: BookRepository,
    private val scanner: ChapterScanner = ChapterScanner(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {

    companion object {
        private const val SAMPLE_BYTES = 64 * 1024
        private const val COPY_BUFFER = 64 * 1024
    }

    suspend fun prepare(
        fileName: String,
        expectedSize: Long?,
        open: () -> InputStream,
        onStage: (ImportStage, Float) -> Unit = { _, _ -> },
    ): PrepareOutcome = withContext(io) {
        val stagingId = UUID.randomUUID().toString()
        val target = files.stagingSourceFile(stagingId, "source.txt")
        val digest = MessageDigest.getInstance("SHA-256")
        var written = 0L

        if (expectedSize != null && expectedSize > 0L && expectedSize > files.freeBytes()) {
            throw ImportException(ImportFailure.OUT_OF_SPACE)
        }

        try {
            open().use { input ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(COPY_BUFFER)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                        written += read
                        onStage(
                            ImportStage.COPYING,
                            if (expectedSize != null && expectedSize > 0) {
                                (written.toFloat() / expectedSize).coerceIn(0f, 1f)
                            } else {
                                0f
                            },
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            files.stagingDir(stagingId).deleteRecursively()
            throw e
        } catch (e: ImportException) {
            files.stagingDir(stagingId).deleteRecursively()
            throw e
        } catch (e: IOException) {
            files.stagingDir(stagingId).deleteRecursively()
            val msg = e.message.orEmpty()
            val outOfSpace = msg.contains("ENOSPC", ignoreCase = true) ||
                msg.contains("No space left", ignoreCase = true) ||
                files.freeBytes() < COPY_BUFFER.toLong()
            throw ImportException(if (outOfSpace) ImportFailure.OUT_OF_SPACE else ImportFailure.UNREADABLE, e)
        } catch (e: Exception) {
            files.stagingDir(stagingId).deleteRecursively()
            throw ImportException(ImportFailure.UNREADABLE, e)
        }

        if (written == 0L) {
            files.stagingDir(stagingId).deleteRecursively()
            throw ImportException(ImportFailure.EMPTY_FILE)
        }

        val bookId = digest.digest().joinToString("") { "%02x".format(it) }.take(16)

        val existing = books.find(bookId)
        if (existing != null) {
            files.stagingDir(stagingId).deleteRecursively()
            return@withContext PrepareOutcome.Duplicate(existing.id, existing.title)
        }

        onStage(ImportStage.DETECTING, 1f)
        val detection = detectEncoding(target)

        onStage(ImportStage.SCANNING, 0f)
        val scan = scan(target, detection.best)

        val parsed = BookNameParser.parse(fileName)
        onStage(ImportStage.SCANNING, 1f)

        PrepareOutcome.Ready(
            ImportPreview(
                stagingId = stagingId,
                bookId = bookId,
                fileName = fileName,
                title = parsed.title,
                author = parsed.author,
                encoding = detection.best,
                confidence = detection.confidence,
                chapters = scan.chapters,
                totalChars = scan.totalChars,
                chosenRuleId = scan.chosenRuleId,
                ruleStats = scan.ruleStats,
                usedFallback = scan.usedFallback,
                byteSize = written,
            ),
        )
    }

    /** 预览页里换编码或换规则后重扫，不重新拷贝文件。 */
    suspend fun rescan(
        preview: ImportPreview,
        encoding: TextEncoding = preview.encoding,
        rule: ChapterRule? = null,
    ): ImportPreview = withContext(io) {
        val file = stagingFile(preview)
        val scan = if (rule == null) {
            scan(file, encoding)
        } else {
            ChapterScanner(listOf(rule)).scan({ file.inputStream() }, encoding)
        }
        preview.copy(
            encoding = encoding,
            chapters = scan.chapters,
            totalChars = scan.totalChars,
            chosenRuleId = scan.chosenRuleId,
            ruleStats = scan.ruleStats,
            usedFallback = scan.usedFallback,
        )
    }

    /** 提交：staging 改名到正式目录 + 事务写库。 */
    suspend fun commit(preview: ImportPreview): Book = withContext(io) {
        val book = Book(
            id = preview.bookId,
            title = preview.title,
            author = preview.author,
            sourceFileName = preview.fileName,
            encoding = preview.encoding,
            totalChars = preview.totalChars,
            chapterCount = preview.chapters.size,
            createdAt = System.currentTimeMillis(),
            lastOpenedAt = null,
        )
        val chapters = preview.chapters.mapIndexed { index, chapter ->
            Chapter(
                bookId = preview.bookId,
                ordinal = index,
                title = chapter.title,
                byteStart = chapter.byteStart,
                byteLength = chapter.byteLength,
                charCount = chapter.charCount,
            )
        }
        files.commitStaging(preview.stagingId, preview.bookId)
        try {
            books.insertBook(book, chapters)
        } catch (e: Exception) {
            files.deleteBook(preview.bookId)
            throw e
        }
        book
    }

    fun discard(preview: ImportPreview) {
        File(files.stagingRoot, preview.stagingId).deleteRecursively()
    }

    fun cleanupStaging() {
        files.clearStaging()
    }

    /** 预览页里可切换的规则列表。 */
    fun availableRules(): List<ChapterRule> = ChapterRules.DEFAULT

    /** 预览页里点开某一章看正文。 */
    suspend fun readChapter(preview: ImportPreview, ordinal: Int): String = withContext(io) {
        val chapter = preview.chapters.getOrNull(ordinal) ?: return@withContext ""
        val file = stagingFile(preview)
        readTextSlice(file, chapter.byteStart, chapter.byteLength, preview.encoding)
    }

    // ---------------------------------------------------------------- internals

    private fun stagingFile(preview: ImportPreview): File =
        File(File(files.stagingRoot, preview.stagingId), "source.txt")

    private fun detectEncoding(file: File) =
        file.inputStream().use { input ->
            val buffer = ByteArray(SAMPLE_BYTES)
            var read = 0
            while (read < buffer.size) {
                val n = input.read(buffer, read, buffer.size - read)
                if (n <= 0) break
                read += n
            }
            val sample = buffer.copyOf(read)
            val detection = EncodingDetector.detect(sample)
            if (!looksLikeText(sample, detection.best)) {
                file.parentFile?.deleteRecursively()
                throw ImportException(ImportFailure.NOT_TEXT)
            }
            detection
        }

    /**
     * 二进制文件改扩展名的判定：最好的候选仍然解出大量替换字符/控制字符。
     */
    private fun looksLikeText(sample: ByteArray, encoding: TextEncoding): Boolean =
        EncodingDetector.printableRatio(sample, encoding) > 0.75

    private fun scan(file: File, encoding: TextEncoding): ScanResult =
        scanner.scan({ file.inputStream() }, encoding)
}
