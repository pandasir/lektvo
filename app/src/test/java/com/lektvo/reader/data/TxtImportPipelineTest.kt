package com.lektvo.reader.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.importer.ImportException
import com.lektvo.reader.data.importer.ImportFailure
import com.lektvo.reader.data.importer.ImportPreview
import com.lektvo.reader.data.importer.PrepareOutcome
import com.lektvo.reader.data.importer.TxtImporter
import com.lektvo.reader.domain.chapter.ChapterRules
import com.lektvo.reader.domain.encoding.EncodingConfidence
import com.lektvo.reader.domain.encoding.TextEncoding
import java.io.ByteArrayInputStream
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TxtImportPipelineTest {

    private lateinit var db: LektvoDatabase
    private lateinit var files: BookFiles
    private lateinit var repo: BookRepository
    private lateinit var importer: TxtImporter

    private val bodyLine = "　　山道上的雨下了一整夜，青石板上积着薄薄一层水光。\n"

    private fun bookText(chapters: Int = 12, lines: Int = 12): String =
        (1..chapters).joinToString("") { n ->
            "第${n}章 风起\n\n" + bodyLine.repeat(lines) + "\n"
        }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        files = BookFiles(context)
        files.clearStaging()
        repo = BookRepository(db, files)
        importer = TxtImporter(files, repo)
    }

    @After
    fun tearDown() {
        db.close()
        files.booksRoot.deleteRecursively()
    }

    private suspend fun prepare(
        text: String,
        name: String = "测试书.txt",
        encoding: String = "UTF-8",
    ): PrepareOutcome = importer.prepare(
        fileName = name,
        expectedSize = text.toByteArray(charset(encoding)).size.toLong(),
        open = { ByteArrayInputStream(text.toByteArray(charset(encoding))) },
    )

    private fun charset(name: String) = java.nio.charset.Charset.forName(name)

    private fun ready(outcome: PrepareOutcome): ImportPreview {
        assertTrue("预期 Ready，实际 $outcome", outcome is PrepareOutcome.Ready)
        return (outcome as PrepareOutcome.Ready).preview
    }

    @Test
    fun commitWritesBookAndChaptersAndMovesFiles() = runTest {
        val preview = ready(prepare(bookText()))
        assertEquals(12, preview.chapters.size)
        assertEquals(EncodingConfidence.HIGH, preview.confidence)

        val book = importer.commit(preview)

        assertEquals(12, repo.chapters(book.id).size)
        assertNotNull(repo.find(book.id))
        assertTrue(files.sourceFile(book.id).exists())
        assertFalse(files.stagingRoot.listFiles()?.isNotEmpty() ?: false)
        assertEquals(bookText().count { it != '\n' }, book.totalChars)
    }

    @Test
    fun duplicateContentIsDetectedAndStagingRemoved() = runTest {
        val first = ready(prepare(bookText(), name = "a.txt"))
        importer.commit(first)

        val second = importer.prepare(
            fileName = "b.txt",
            expectedSize = null,
            open = { ByteArrayInputStream(bookText().toByteArray()) },
        )

        assertTrue("同内容不同文件名应判重，实际 $second", second is PrepareOutcome.Duplicate)
        assertEquals(first.bookId, (second as PrepareOutcome.Duplicate).bookId)
        assertEquals(1, repo.count())
        assertFalse("判重后 staging 应被清理", files.stagingRoot.listFiles()?.isNotEmpty() ?: false)
    }

    @Test
    fun sameNameDifferentContentCreatesTwoBooks() = runTest {
        importer.commit(ready(prepare(bookText(12), name = "同名.txt")))
        importer.commit(ready(prepare(bookText(15), name = "同名.txt")))
        assertEquals(2, repo.count())
    }

    @Test
    fun emptyFileIsRejectedAndLeavesNothingBehind() = runTest {
        val error = runCatching {
            importer.prepare("空.txt", 0L, { ByteArrayInputStream(ByteArray(0)) })
        }.exceptionOrNull()

        assertTrue("应为 ImportException，实际 $error", error is ImportException)
        assertEquals(ImportFailure.EMPTY_FILE, (error as ImportException).failure)
        assertFalse(files.stagingRoot.listFiles()?.isNotEmpty() ?: false)
        assertEquals(0, repo.count())
    }

    @Test
    fun binaryFileRenamedToTxtIsRejected() = runTest {
        val binary = ByteArray(4096) { (it * 37 % 251).toByte() }
        val error = runCatching {
            importer.prepare("伪装.txt", binary.size.toLong(), { ByteArrayInputStream(binary) })
        }.exceptionOrNull()

        assertTrue("应为 ImportException，实际 $error", error is ImportException)
        assertEquals(ImportFailure.NOT_TEXT, (error as ImportException).failure)
        assertEquals(0, repo.count())
    }

    @Test
    fun unreadableSourceIsReportedAndStagingCleaned() = runTest {
        val error = runCatching {
            importer.prepare("坏.txt", null, { throw java.io.FileNotFoundException("gone") })
        }.exceptionOrNull()

        assertEquals(ImportFailure.UNREADABLE, (error as ImportException).failure)
        assertFalse(files.stagingRoot.listFiles()?.isNotEmpty() ?: false)
    }

    @Test
    fun rescanWithAnotherEncodingAndRule() = runTest {
        val gbkText = bookText()
        val preview = importer.prepare(
            fileName = "gbk.txt",
            expectedSize = null,
            open = { ByteArrayInputStream(gbkText.toByteArray(charset("GBK"))) },
        ).let { ready(it) }

        assertEquals(TextEncoding.GBK, preview.encoding)
        assertEquals(12, preview.chapters.size)

        val fixed = importer.rescan(
            preview,
            encoding = TextEncoding.GBK,
            rule = ChapterRules.byId("chapter-arabic"),
        )
        assertEquals(12, fixed.chapters.size)
        assertEquals("chapter-arabic", fixed.chosenRuleId)

        val utf8 = importer.rescan(preview, encoding = TextEncoding.UTF8, rule = null)
        assertEquals(TextEncoding.UTF8, utf8.encoding)
    }

    @Test
    fun lowConfidenceIsFlaggedForAsciiLikeFile() = runTest {
        val latin = "Grüße aus München. Ça va très bien, mon ami.\n".repeat(30)
        val preview = ready(
            importer.prepare(
                "latin.txt",
                null,
                { ByteArrayInputStream(latin.toByteArray(charset("ISO-8859-1"))) },
            ),
        )
        assertEquals(EncodingConfidence.LOW, preview.confidence)
    }

    @Test
    fun deletingBookRemovesFilesAndRows() = runTest {
        val book = importer.commit(ready(prepare(bookText())))
        assertTrue(files.bookDir(book.id).exists())

        repo.delete(book.id)

        assertNull(repo.find(book.id))
        assertTrue(repo.chapters(book.id).isEmpty())
        assertFalse(files.bookDir(book.id).exists())
    }

    @Test
    fun progressRoundTripAndAbsoluteChars() = runTest {
        val book = importer.commit(ready(prepare(bookText(20))))

        repo.saveProgress(book.id, chapterOrdinal = 5, charOffset = 100)
        val progress = repo.progress(book.id)

        assertNotNull(progress)
        assertEquals(5, progress!!.chapterOrdinal)
        assertEquals(100, progress.charOffset)
        assertTrue("绝对字数应包含前 5 章", progress.absoluteChars > 100)
        assertTrue(progress.percent(book.totalChars) in 0f..1f)
    }
}
