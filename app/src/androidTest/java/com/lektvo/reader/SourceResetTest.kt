package com.lektvo.reader

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lektvo.reader.domain.source.SourceKind
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 维护工具：清空全部书源/订阅源，再导入一个源包并（可选）启用。
 *
 * ```
 * base64 -i pack.json | adb shell "run-as com.lektvo.reader sh -c 'base64 -d > cache/reset-pack.json'"
 * adb shell am instrument -w -e class com.lektvo.reader.SourceResetTest \
 *   -e pack reset-pack.json -e enable true \
 *   com.lektvo.reader.test/androidx.test.runner.AndroidJUnitRunner
 * ```
 */
@RunWith(AndroidJUnit4::class)
class SourceResetTest {

    private val args = InstrumentationRegistry.getArguments()
    private val pack = args.getString("pack") ?: "reset-pack.json"
    private val enable = args.getString("enable") != "false"

    @Test
    fun reset() {
        assumeTrue("维护工具：需 -e manual true 才执行", args.getString("manual") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as LektvoApp
        val container = app.container
        val dao = container.database.sourceDao()

        val cachePack = File(app.cacheDir, pack)
        assertEquals("源包不存在：${cachePack.absolutePath}", true, cachePack.exists())

        // 1. 清空：源 + 已抓的订阅文章（文章外键指向源，源没了就成孤儿）
        val db = container.database.openHelper.writableDatabase
        val before = kotlinx.coroutines.runBlocking {
            dao.count(SourceKind.BOOK.name) + dao.count(SourceKind.RSS.name)
        }
        db.execSQL("DELETE FROM article")
        db.execSQL("DELETE FROM source")
        val after = kotlinx.coroutines.runBlocking {
            dao.count(SourceKind.BOOK.name) + dao.count(SourceKind.RSS.name)
        }
        Log.i(TAG, "已清空：$before 条 → 剩余 $after 条")
        check(after == 0) { "清空失败，仍有 $after 条" }

        // 2. 导入
        val summary = kotlinx.coroutines.runBlocking {
            cachePack.inputStream().use { container.sourceImporter.import(it) }
        }
        Log.i(TAG, "导入结果：新增 ${summary.added}，更新 ${summary.updated}，跳过 ${summary.skipped}")

        // 3. 可选启用
        val urls = kotlinx.coroutines.runBlocking { dao.allUrls() }
        if (enable) {
            kotlinx.coroutines.runBlocking { urls.forEach { dao.setEnabled(it, true) } }
        }
        val bookCount = kotlinx.coroutines.runBlocking { dao.count(SourceKind.BOOK.name) }
        val enabledCount = kotlinx.coroutines.runBlocking { dao.enabledCount(SourceKind.BOOK.name) }
        val rssCount = kotlinx.coroutines.runBlocking { dao.count(SourceKind.RSS.name) }
        Log.i(TAG, "最终：书源 $bookCount 条，启用 $enabledCount 条，订阅源 $rssCount 条")
        val total = bookCount + rssCount
        check(total == summary.added + summary.updated) { "条数不符：库里 $total，导入 ${summary.added + summary.updated}" }
    }

    private companion object {
        const val TAG = "RESET"
    }
}
