package com.lektvo.reader.data.source

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.db.LektvoDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File

/**
 * 任务 4.1 / 4.2 / 4.3 / 4.6：流式导入、类型判别、去重更新、结果统计。
 *
 * 语料取自 aoaostar 的真实结构（书源 / 订阅源 / 主题 / 音频源）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SourceImporterTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: LektvoDatabase
    private lateinit var importer: SourceImporter

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        importer = SourceImporter(db.sourceDao()) { 1000L }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private val bookSourceJson = """
        {
          "bookSourceUrl": "https://a.example",
          "bookSourceName": "甲源",
          "bookSourceGroup": "精品",
          "bookSourceType": 0,
          "enabled": true,
          "searchUrl": "/s?q={{key}}",
          "ruleSearch": {"bookList": "div.item", "name": "h3@text", "bookUrl": "a@href"},
          "ruleToc": {"chapterList": "#list dd", "chapterName": "a@text", "chapterUrl": "a@href"},
          "ruleContent": {"content": "#content@html"}
        }
    """.trimIndent()

    private val scriptedSourceJson = """
        {
          "bookSourceUrl": "https://b.example",
          "bookSourceName": "乙源",
          "searchUrl": "/s?q={{key}}",
          "ruleSearch": {"bookList": "div.item", "name": "h3@text", "bookUrl": "a@href"},
          "ruleToc": {"chapterList": "#list dd", "chapterName": "a@text", "chapterUrl": "<js>java.ajax(baseUrl)</js>"},
          "ruleContent": {"content": "#content@html"}
        }
    """.trimIndent()

    private val rssSourceJson = """
        {
          "sourceUrl": "https://legado.aoaostar.com",
          "sourceName": "阅读APP源 - AOAOSTAR",
          "sourceIcon": "https://www.aoaostar.com/favicon.ico",
          "sourceGroup": "书源",
          "enabled": true,
          "loadWithBaseUrl": true,
          "ruleArticles": "id.content@h3",
          "ruleLink": "a@href",
          "ruleTitle": "a@textNodes",
          "singleUrl": true,
          "sortUrl": "首页::https://legado.aoaostar.com",
          "articleStyle": 0,
          "enableJs": true
        }
    """.trimIndent()

    private val themeJson = """{"themeName":"夜间","bgColor":"#000000"}"""

    private val audioSourceJson = """
        {
          "bookSourceUrl": "https://c.example",
          "bookSourceName": "有声源",
          "bookSourceType": 1,
          "searchUrl": "/s?q={{key}}"
        }
    """.trimIndent()

    private fun pack(vararg parts: String) = parts.joinToString(",", "[", "]")

    // ---------------------------------------------------------------- 判别与统计

    @Test
    fun classifiesAndCountsEachKind() = runTest {
        val summary = importer.import(
            ByteArrayInputStream(
                pack(bookSourceJson, scriptedSourceJson, rssSourceJson, themeJson, audioSourceJson)
                    .toByteArray(),
            ),
        )

        assertEquals(5, summary.total)
        assertEquals(3, summary.added)
        assertEquals(0, summary.updated)
        assertEquals(1, summary.needsScript)
        assertEquals(1, summary.unsupportedBookTypes)
        assertEquals(1, summary.unsupportedOther.size)
        // 主题被明确拒绝，且原因可读
        assertTrue(summary.unsupportedOther.keys.any { it.contains("主题") })

        assertEquals(2, db.sourceDao().count("BOOK"))
        assertEquals(1, db.sourceDao().count("RSS"))
        assertTrue(db.sourceDao().find("https://b.example")!!.needsScript)
    }

    @Test
    fun newSourcesAreDisabledByDefault() = runTest {
        importer.import(ByteArrayInputStream(pack(bookSourceJson).toByteArray()))
        assertFalse(db.sourceDao().find("https://a.example")!!.enabled)
        assertEquals(0, db.sourceDao().enabledCount("BOOK"))
    }

    @Test
    fun importCanEnableEverythingOnRequest() = runTest {
        importer.import(ByteArrayInputStream(pack(bookSourceJson).toByteArray()), defaultEnabled = true)
        assertEquals(1, db.sourceDao().enabledCount("BOOK"))
    }

    @Test
    fun ruleJsonKeepsOriginalText() = runTest {
        importer.import(ByteArrayInputStream(pack(bookSourceJson).toByteArray()))
        val stored = db.sourceDao().find("https://a.example")!!.ruleJson
        assertTrue("原文必须包含未被 DTO 建模的字段", stored.contains("bookSourceGroup"))
        assertTrue(stored.contains("ruleToc"))
    }

    // ---------------------------------------------------------------- 去重

    @Test
    fun reimportUpdatesInsteadOfDuplicating() = runTest {
        importer.import(ByteArrayInputStream(pack(bookSourceJson, rssSourceJson).toByteArray()))

        val renamed = bookSourceJson.replace("甲源", "甲源（改名）")
        val summary = importer.import(ByteArrayInputStream(pack(renamed, rssSourceJson).toByteArray()))

        assertEquals(0, summary.added)
        assertEquals(2, summary.updated)
        assertEquals(2, summary.imported)
        assertEquals(1, db.sourceDao().count("BOOK"))
        assertEquals(1, db.sourceDao().count("RSS"))
        assertEquals("甲源（改名）", db.sourceDao().find("https://a.example")!!.name)
    }

    @Test
    fun reimportKeepsUserEnabledState() = runTest {
        importer.import(ByteArrayInputStream(pack(bookSourceJson).toByteArray()))
        db.sourceDao().setEnabled("https://a.example", true)

        importer.import(ByteArrayInputStream(pack(bookSourceJson).toByteArray()))
        assertTrue("用户手动启用的源不能被导入覆盖", db.sourceDao().find("https://a.example")!!.enabled)
    }

    @Test
    fun sameNameDifferentUrlStaysSeparate() = runTest {
        val other = bookSourceJson.replace("https://a.example", "https://a2.example")
        importer.import(ByteArrayInputStream(pack(bookSourceJson, other).toByteArray()))
        assertEquals(2, db.sourceDao().count("BOOK"))
    }

    // ---------------------------------------------------------------- 容错与取消

    @Test
    fun brokenEntryDoesNotAbortThePack() = runTest {
        val summary = importer.import(
            ByteArrayInputStream(pack(bookSourceJson, """{"bookSourceName":"缺地址"}""", rssSourceJson).toByteArray()),
        )
        assertEquals(2, summary.added)
        assertEquals(1, summary.skipped)
        assertTrue(summary.unsupportedOther.keys.any { it.contains("缺少书源地址") })
    }

    @Test
    fun garbageInputWritesNothing() = runTest {
        // 无论解析器选择抛错还是记成失败，都不允许落库
        runCatching { importer.import(ByteArrayInputStream("not json".toByteArray())) }
        assertEquals(0, db.sourceDao().count("BOOK"))
        assertEquals(0, db.sourceDao().count("RSS"))
    }

    @Test
    fun cancellationKeepsAlreadyImportedRows() = runTest {
        val text = pack(bookSourceJson, scriptedSourceJson.replace("b.example", "b2.example"))
        val failure = runCatching {
            importer.import(ByteArrayInputStream(text.toByteArray())) { done ->
                if (done == 1) throw kotlinx.coroutines.CancellationException("user cancel")
            }
        }

        assertTrue(failure.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertEquals("取消前已提交的条目必须保留", 1, db.sourceDao().count("BOOK"))
    }

    // ---------------------------------------------------------------- 大包

    @Test
    fun largeSyntheticPackStreams() = runTest {
        val entries = (1..8000).joinToString(",") { index ->
            """{"bookSourceUrl":"https://s$index.example","bookSourceName":"源$index","searchUrl":"/s?q={{key}}"}"""
        }
        val file = File.createTempFile("lektvo-pack", ".json").apply {
            writeText("[$entries]")
            deleteOnExit()
        }
        val sizeMb = file.length() / 1024.0 / 1024.0

        val runtime = Runtime.getRuntime()
        System.gc()
        val before = runtime.totalMemory() - runtime.freeMemory()

        val summary = file.inputStream().use { importer.import(it) }

        val after = runtime.totalMemory() - runtime.freeMemory()
        val growthMb = (after - before) / 1024.0 / 1024.0

        assertEquals(8000, summary.total)
        assertEquals(8000, summary.added)
        assertEquals(8000, db.sourceDao().count("BOOK"))
        // 流式解码的硬指标：峰值增长远小于「把 8000 条全驻留内存」的量级
        assertTrue("包 ${"%.1f".format(sizeMb)}MB，内存增长 ${"%.0f".format(growthMb)}MB", growthMb < 256)
    }

    @Test
    fun realPackIfAvailable() = runTest {
        val path = System.getenv("LEKTVO_SOURCE_PACK") ?: return@runTest
        val file = File(path)
        Assume.assumeTrue("未提供真实源包：$path", file.exists())

        val runtime = Runtime.getRuntime()
        System.gc()
        val before = runtime.totalMemory() - runtime.freeMemory()
        val summary = file.inputStream().use { importer.import(it) }
        val growthMb = (runtime.totalMemory() - runtime.freeMemory() - before) / 1024.0 / 1024.0

        println(
            "真实源包 ${file.length() / 1024 / 1024}MB：总 ${summary.total}，新增 ${summary.added}，" +
                "需脚本 ${summary.needsScript}，跳过 ${summary.skipped}，内存增长 ${"%.0f".format(growthMb)}MB",
        )
        assertTrue(summary.total > 1000)
        assertTrue("内存增长 ${"%.0f".format(growthMb)}MB", growthMb < 256)
    }
}
