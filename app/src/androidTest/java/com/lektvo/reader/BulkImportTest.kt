package com.lektvo.reader

import android.content.Context
import android.util.Log
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lektvo.reader.data.BookFiles
import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.importer.ImportException
import com.lektvo.reader.data.importer.PrepareOutcome
import com.lektvo.reader.data.importer.TxtImporter
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 把设备上的整批 TXT 导入真实书架（一次性的数据准备工作，不是常规测试）。
 *
 * 源目录：/sdcard/Android/data/com.lektvo.reader/files/import/
 * 导入完成后源文件会被删除，避免占双份空间。
 */
@RunWith(AndroidJUnit4::class)
class BulkImportTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun importAllTxtFromImportFolder() = runBlocking {
        val root = context.getExternalFilesDir(null)?.resolve("import")
        if (root == null || !root.exists()) {
            Log.i(TAG, "跳过：没有 import 目录")
            return@runBlocking
        }

        Log.i(TAG, "BULK_DIR root=${root.absolutePath} exists=${root.exists()} canRead=${root.canRead()}")
        root.listFiles()?.forEach { f ->
            Log.i(TAG, "BULK_ENTRY name=${f.name} isDir=${f.isDirectory} children=${if (f.isDirectory) f.listFiles()?.size else -1}")
        }
        val sourceFiles = root.walkTopDown().filter { it.isFile && it.extension.lowercase() == "txt" }.toList()
        Log.i(TAG, "BULK_START files=${sourceFiles.size}")

        val db = Room.databaseBuilder(context, LektvoDatabase::class.java, LektvoDatabase.NAME).build()
        val files = BookFiles(context).also { it.ensureRoots() }
        val repo = BookRepository(db, files)
        val importer = TxtImporter(files, repo)

        val before = repo.count()
        var imported = 0
        var duplicated = 0
        var failed = 0
        var failedChars = 0L
        val failures = mutableListOf<String>()
        val start = System.currentTimeMillis()

        sourceFiles.sortedBy { it.path }.forEachIndexed { index, file ->
            val outcome = try {
                importer.prepare(
                    fileName = file.name,
                    expectedSize = file.length(),
                    open = { file.inputStream() },
                )
            } catch (e: ImportException) {
                failed++
                if (failures.size < 25) failures += "${file.name}: ${e.failure}"
                null
            } catch (e: Exception) {
                failed++
                if (failures.size < 25) failures += "${file.name}: ${e::class.simpleName}"
                null
            }
            when (outcome) {
                is PrepareOutcome.Ready -> {
                    importer.commit(outcome.preview)
                    imported++
                }
                is PrepareOutcome.Duplicate -> duplicated++
                null -> Unit
            }
            if (outcome is PrepareOutcome.Ready) failedChars += outcome.preview.totalChars
            if ((index + 1) % 40 == 0) {
                val el = (System.currentTimeMillis() - start) / 1000.0
                Log.i(TAG, "BULK_PROGRESS ${index + 1}/${sourceFiles.size} imported=$imported dup=$duplicated failed=$failed elapsed=${String.format("%.1f", el)}s")
            }
        }

        val elapsed = (System.currentTimeMillis() - start) / 1000.0
        val after = repo.count()
        Log.i(
            TAG,
            "BULK_DONE files=${sourceFiles.size} imported=$imported duplicated=$duplicated failed=$failed " +
                "books=$before->$after elapsed=${String.format("%.1f", elapsed)}s chars=$failedChars",
        )
        failures.forEach { Log.i(TAG, "BULK_FAIL $it") }

        assertTrue("导入后书架应显著变多（$before -> $after）", after > before + 100)
        db.close()
        root.deleteRecursively()
        Log.i(TAG, "已删除设备上的 import 源目录")
    }

    companion object {
        private const val TAG = "LEKTVO_BULK"
    }
}
