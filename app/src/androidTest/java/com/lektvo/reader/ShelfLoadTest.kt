package com.lektvo.reader

import android.content.Context
import android.util.Log
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lektvo.reader.data.BookFiles
import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.importer.ImportPreview
import com.lektvo.reader.data.importer.ImportStage
import com.lektvo.reader.data.importer.PrepareOutcome
import com.lektvo.reader.data.importer.TxtImporter
import java.io.ByteArrayInputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 任务 5.8：200 本书的书架负载。
 *
 * 用生产代码路径把 200 本小书真正导入库里，然后测：
 *  - 逐本导入总耗时
 *  - 书架 Flow 首次发出 200 项的时间（相当于首屏）
 *  - 单本书的章节列表查询时间
 *
 * 跑完后数据留在库里，因此这个测试要按「手工装 APK + am instrument」的方式跑，
 * 不能用 connectedAndroidTest（它跑完会卸载应用、清数据）。
 */
@RunWith(AndroidJUnit4::class)
class ShelfLoadTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun bookText(index: Int): String {
        val line = "　　第 $index 本的正文。山道上的雨下了一整夜，青石板上积着薄薄一层水光。\n"
        return (1..12).joinToString("") { n -> "第${n}章 风起\n\n" + line.repeat(6) + "\n" }
    }

    @Test
    fun shelfWithTwoHundredBooks() = runBlocking {
        val db = Room.databaseBuilder(context, LektvoDatabase::class.java, LektvoDatabase.NAME).build()
        val files = BookFiles(context)
        files.ensureRoots()
        val repo = BookRepository(db, files)
        val importer = TxtImporter(files, repo)

        val existing = repo.count()
        Log.i(TAG, "START existing=$existing")
        val target = 200
        if (existing < target) {
            val start = System.currentTimeMillis()
            for (i in existing until target) {
                val text = bookText(i)
                val bytes = text.toByteArray(Charsets.UTF_8)
                val outcome = importer.prepare(
                    fileName = "负载测试$i.txt",
                    expectedSize = bytes.size.toLong(),
                    open = { ByteArrayInputStream(bytes) },
                )
                when (outcome) {
                    is PrepareOutcome.Ready -> importer.commit(outcome.preview)
                    is PrepareOutcome.Duplicate -> Unit
                }
            }
            val elapsed = System.currentTimeMillis() - start
            Log.i(TAG, "IMPORT_200 books=${target - existing} elapsedMs=$elapsed perBook=${elapsed / (target - existing)}")
        }

        val total = repo.count()
        val firstEmissionStart = System.nanoTime()
        val shelf = repo.observeShelf().first()
        val firstEmissionMs = (System.nanoTime() - firstEmissionStart) / 1_000_000.0
        val firstMs = String.format("%.1f", firstEmissionMs)
        Log.i(TAG, "SHELF_FIRST_EMISSION books=$total items=${shelf.size} elapsedMs=$firstMs")

        val queryStart = System.nanoTime()
        val chapters = repo.chapters(shelf.first().book.id)
        val queryMs = (System.nanoTime() - queryStart) / 1_000_000.0
        val queryText = String.format("%.1f", queryMs)
        Log.i(TAG, "CHAPTERS_QUERY count=${chapters.size} elapsedMs=$queryText")

        assertTrue("书架应有 200 本书", shelf.size >= 200)
        db.close()
    }

    companion object {
        private const val TAG = "LEKTVO_SHELF"
    }
}
