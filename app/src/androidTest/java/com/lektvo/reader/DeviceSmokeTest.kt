package com.lektvo.reader

import android.content.Context
import android.graphics.Typeface
import android.os.Debug
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lektvo.reader.data.BookFiles
import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.data.LocalTxtSource
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.importer.PrepareOutcome
import com.lektvo.reader.data.importer.TxtImporter
import com.lektvo.reader.domain.reader.PaginationEngine
import com.lektvo.reader.domain.reader.ReaderSettings
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 真机冒烟测试（对应任务 4.7 / 9.1）。
 *
 * 用生产代码路径（真实 Room 库 + 真实私有目录）导入设备上的样例文件，测出导入耗时、
 * 首屏排版耗时与内存峰值。测完数据会留在库里，方便随后人工看界面。
 */
@RunWith(AndroidJUnit4::class)
class DeviceSmokeTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun sample(name: String): File? =
        context.getExternalFilesDir(null)?.resolve(name)?.takeIf { it.exists() }

    private fun importerFor(db: LektvoDatabase): Triple<TxtImporter, BookRepository, BookFiles> {
        val files = BookFiles(context)
        files.ensureRoots()
        val repo = BookRepository(db, files)
        return Triple(TxtImporter(files, repo), repo, files)
    }

    private fun peakHeapMb(block: () -> Unit): Double {
        var peak = 0L
        val sampler = Thread {
            val rt = Runtime.getRuntime()
            while (!Thread.currentThread().isInterrupted) {
                val used = rt.totalMemory() - rt.freeMemory()
                if (used > peak) peak = used
                try {
                    Thread.sleep(10)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
        sampler.start()
        block()
        sampler.interrupt()
        return peak / 1024.0 / 1024.0
    }

    @Test
    fun importLargeGbkNovelOnDevice() = runBlocking {
        val file = sample("big_novel_gbk.txt") ?: run {
            Log.i(TAG, "跳过：未找到 big_novel_gbk.txt")
            return@runBlocking
        }
        val db = androidx.room.Room.databaseBuilder(context, LektvoDatabase::class.java, LektvoDatabase.NAME)
            .build()
        val (importer, repo, files) = importerFor(db)
        files.clearStaging()

        val sizeMb = file.length() / 1024.0 / 1024.0
        val start = System.currentTimeMillis()
        val peak = peakHeapMb {
            val outcome = runBlocking {
                importer.prepare(
                    fileName = "big_novel_gbk.txt",
                    expectedSize = file.length(),
                    open = { file.inputStream() },
                )
            }
            when (outcome) {
                is PrepareOutcome.Ready -> {
                    runBlocking { importer.commit(outcome.preview) }
                    importResult = outcome.preview.chapters.size to outcome.preview.totalChars
                }

                is PrepareOutcome.Duplicate -> {
                    Log.i(TAG, "已存在同一本书，跳过导入：${outcome.title}")
                    importResult = 0 to 0
                }
            }
        }
        val elapsed = System.currentTimeMillis() - start
        val (chapterCount, totalChars) = importResult!!

        Log.i(
            TAG,
            "IMPORT_100MB size=${"%.1f".format(sizeMb)}MB chapters=$chapterCount chars=$totalChars " +
                "elapsedMs=$elapsed peakHeapMb=${"%.1f".format(peak)}",
        )

        if (chapterCount > 0) assertTrue("章节数应超过 3 万", chapterCount > 30_000)
        assertTrue("100MB 导入耗时不应超过 60 秒", elapsed < 60_000)
        assertTrue("导入峰值内存不应超过 300MB", peak < 300)
        db.close()
    }

    @Test
    fun firstPageLatencyForLargeChapterOnDevice() = runBlocking {
        val file = sample("big_novel_gbk.txt") ?: return@runBlocking
        val db = androidx.room.Room.databaseBuilder(context, LektvoDatabase::class.java, LektvoDatabase.NAME).build()
        val (_, repo, _) = importerFor(db)
        val books = repo.observeShelf().first()
        val book = books.firstOrNull() ?: run {
            Log.i(TAG, "跳过：库里没有书")
            db.close()
            return@runBlocking
        }
        val chapters = repo.chapters(book.book.id)
        val source = LocalTxtSource(BookFiles(context), repo)
        val text = source.load(chapters[0])
        val engine = PaginationEngine()
        val settings = ReaderSettings()

        for (chars in listOf(8_000, null)) {
            val start = System.nanoTime()
            val layout = engine.layout(
                chapterText = text,
                settings = settings,
                widthPx = 1080,
                heightPx = 2100,
                density = 3f,
                scaledDensity = 3f,
                typeface = Typeface.SERIF,
                maxChars = chars,
            )
            val ms = (System.nanoTime() - start) / 1_000_000.0
            Log.i(
                TAG,
                "LAYOUT chars=${chars ?: "full"} textLen=${text.length} elapsedMs=${"%.1f".format(ms)} " +
                    "lines=${layout.lines.size} partial=${layout.partial}",
            )
        }

        // 度量一次真实分页：整章排完需要多久
        val start = System.nanoTime()
        val paginated = engine.paginate(
            chapterText = text,
            settings = settings,
            widthPx = 1080,
            heightPx = 2100,
            density = 3f,
            scaledDensity = 3f,
            typeface = Typeface.SERIF,
        )
        val ms = (System.nanoTime() - start) / 1_000_000.0
        Log.i(TAG, "PAGINATE_FULL textLen=${text.length} pages=${paginated.pageCount} elapsedMs=${"%.1f".format(ms)}")
        assertTrue("章内页数应大于 1", paginated.pageCount > 1)
        assertEquals(0, paginated.pages.first().startChar)
        assertEquals(paginated.displayText.text.length, paginated.pages.last().endChar)
        db.close()
    }

    @Test
    fun emptyAndBinaryFilesAreRejectedOnDevice() = runBlocking {
        val db = androidx.room.Room.databaseBuilder(context, LektvoDatabase::class.java, LektvoDatabase.NAME).build()
        val (importer, _, files) = importerFor(db)
        files.clearStaging()

        val empty = runCatching {
            importer.prepare("empty.txt", 0L, { java.io.ByteArrayInputStream(ByteArray(0)) })
        }.exceptionOrNull()
        Log.i(TAG, "EMPTY_FILE -> ${empty?.message}")

        val binary = ByteArray(4096) { (it * 37 % 251).toByte() }
        val notText = runCatching {
            importer.prepare("fake.txt", binary.size.toLong(), { java.io.ByteArrayInputStream(binary) })
        }.exceptionOrNull()
        Log.i(TAG, "BINARY_FILE -> ${notText?.message}")

        assertTrue(empty != null)
        assertTrue(notText != null)
        assertTrue(files.stagingRoot.listFiles()?.isEmpty() ?: true)
        db.close()
    }

    companion object {
        private const val TAG = "LEKTVO_SMOKE"
        private var importResult: Pair<Int, Int>? = null
    }
}
