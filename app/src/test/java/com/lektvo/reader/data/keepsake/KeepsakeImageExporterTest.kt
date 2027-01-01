package com.lektvo.reader.data.keepsake

import android.content.Context
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.domain.keepsake.BookSeal
import com.lektvo.reader.domain.keepsake.ReadingKeepsake
import com.lektvo.reader.domain.keepsake.buildKeepsakeCardModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.nio.file.Files
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class KeepsakeImageExporterTest {

    private lateinit var context: Context
    private lateinit var exportDir: File
    private lateinit var exporter: KeepsakeImageExporter

    private val sampleKeepsake = ReadingKeepsake(
        bookId = "b1",
        round = 1,
        bookTitle = "青山旧事",
        bookAuthor = "白衣卿相",
        startedAt = 1_704_067_200_000L,
        finishedAt = 1_706_659_200_000L,
        companionDays = 31,
        readingDurationMs = 14_400_000L,
        chaptersRead = 826,
        annotationCount = 12,
        clueCount = 5,
        seal = BookSeal.FINISHED,
        reflection = "书有千万字，前事皆可寻。玉佩伏笔横跨七百章，合卷时仍觉余韵绵长。\n".repeat(6).trim(),
        createdAt = 1_706_659_200_000L,
        updatedAt = 1_706_659_200_000L,
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        exportDir = Files.createTempDirectory("keepsake-export-test").toFile()
        exporter = KeepsakeImageExporter(context, FileKeepsakeSink(exportDir))
    }

    @After
    fun tearDown() {
        exportDir.deleteRecursively()
    }

    @Test
    fun exportProducesValidPngAndHideReflectionRemovesReflectionArea() = runTest {
        val withNote = buildKeepsakeCardModel(sampleKeepsake, hideReflection = false, zone = ZoneOffset.UTC)
        val withoutNote = buildKeepsakeCardModel(sampleKeepsake, hideReflection = true, zone = ZoneOffset.UTC)

        val resWith = exporter.export(withNote, displayName = "with_note")
        val resWithout = exporter.export(withoutNote, displayName = "without_note")

        assertTrue(resWith is KeepsakeExportResult.Success)
        assertTrue(resWithout is KeepsakeExportResult.Success)

        val fileWith = File((resWith as KeepsakeExportResult.Success).location)
        val fileWithout = File((resWithout as KeepsakeExportResult.Success).location)
        assertTrue(fileWith.exists() && fileWith.length() > 0L)
        assertTrue(fileWithout.exists() && fileWithout.length() > 0L)

        // 核对 PNG 魔数头
        val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertTrue(fileWith.readBytes().take(8).toByteArray().contentEquals(pngHeader))
        assertTrue(fileWithout.readBytes().take(8).toByteArray().contentEquals(pngHeader))

        // 隐藏感想后不绘制感想区域，图片高度应明显小于含长感想的版本
        val bmpWith = BitmapFactory.decodeFile(fileWith.absolutePath)
        val bmpWithout = BitmapFactory.decodeFile(fileWithout.absolutePath)
        assertNotNull(bmpWith)
        assertNotNull(bmpWithout)
        assertEquals(1080, bmpWith.width)
        assertEquals(1080, bmpWithout.width)
        assertTrue("含长感想的图片应高于隐藏感想的版本: ${bmpWith.height} vs ${bmpWithout.height}", bmpWith.height > bmpWithout.height)

        // 导出目录不留任何 .tmp 临时文件
        assertTrue(exportDir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun cancelDuringExportLeavesNoPartialFiles() = runTest {
        val model = buildKeepsakeCardModel(sampleKeepsake, hideReflection = false, zone = ZoneOffset.UTC)
        var cancelledCaught = false
        coroutineScope {
            val job = launch {
                try {
                    exporter.export(
                        model = model,
                        displayName = "cancelled_card",
                        beforeWrite = { cancel("user cancelled") },
                    )
                } catch (_: CancellationException) {
                    cancelledCaught = true
                }
            }
            job.join()
        }
        assertTrue(cancelledCaught)
        assertTrue("取消导出后不应留下任何文件或临时文件", exportDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun outOfSpaceLeavesNoPartialFileAndRetrySucceeds() = runTest {
        val model = buildKeepsakeCardModel(sampleKeepsake, hideReflection = false, zone = ZoneOffset.UTC)
        val failingSink = FileKeepsakeSink(exportDir) { raw ->
            object : FilterOutputStream(raw) {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    // 写入部分字节后模拟磁盘空间不足
                    raw.write(b, off, minOf(len, 16))
                    throw IOException("ENOSPC: No space left on device")
                }
            }
        }

        val failed = exporter.export(model, displayName = "retry_card", sink = failingSink)
        assertTrue(failed is KeepsakeExportResult.OutOfSpace)
        assertTrue("空间不足失败后不应留下残缺图片", exportDir.listFiles().orEmpty().isEmpty())

        // 清理空间后重试，导出成功
        val retried = exporter.export(model, displayName = "retry_card", sink = FileKeepsakeSink(exportDir))
        assertTrue(retried is KeepsakeExportResult.Success)
        val exportedFile = File((retried as KeepsakeExportResult.Success).location)
        assertTrue(exportedFile.exists() && exportedFile.length() > 0L)
        assertTrue(exportDir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun longReflectionCapsBitmapHeightAndSanitizesDisplayName() {
        val huge = sampleKeepsake.copy(
            bookTitle = "剑来/番外:第一章?*<test>",
            reflection = "这是一段超长读后感，用于验证导出位图高度受控不会触发 OOM。\n".repeat(400),
        )
        val model = buildKeepsakeCardModel(huge, hideReflection = false, zone = ZoneOffset.UTC)
        val fileName = KeepsakeImageExporter.defaultFileName(model)
        assertTrue("文件名不应包含非法路径字符：$fileName", !fileName.contains('/') && !fileName.contains(':') && !fileName.contains('*'))

        val bmp = exporter.renderBitmap(model)
        try {
            assertTrue("位图高度应限制在上限内，实际：${bmp.height}", bmp.height <= KeepsakeImageExporter.MAX_BITMAP_HEIGHT)
        } finally {
            bmp.recycle()
        }
        // 预览与导出共享截断后的 displayReflection，同时原始 reflection 保留完整文本供继续编辑
        assertNotNull(model.displayReflection)
        assertTrue(model.displayReflection!!.endsWith("…"))
        assertTrue(model.reflection!!.length > model.displayReflection!!.length)
    }

    @Test
    fun missingHistoryFieldsAndLongTitleRenderCleanly() {
        val sparse = sampleKeepsake.copy(
            bookTitle = "这是一个非常非常长且包含副标题的测试长书名——用于验证自动换行不会裁切",
            bookAuthor = null,
            startedAt = null,
            companionDays = null,
            readingDurationMs = null,
            chaptersRead = null,
            annotationCount = 0,
            clueCount = 0,
            reflection = "",
        )
        val model = buildKeepsakeCardModel(sparse, hideReflection = false, zone = ZoneOffset.UTC)
        assertTrue(model.metricFields.isEmpty())
        val bmp = exporter.renderBitmap(model)
        try {
            assertEquals(1080, bmp.width)
            assertTrue(bmp.height in 960..KeepsakeImageExporter.MAX_BITMAP_HEIGHT)
        } finally {
            bmp.recycle()
        }
    }
}
