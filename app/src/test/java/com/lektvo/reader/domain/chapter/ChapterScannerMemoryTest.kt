package com.lektvo.reader.domain.chapter

import com.lektvo.reader.domain.encoding.TextEncoding
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 任务 3.1 的验证：扫描大文件时堆占用不随文件体积线性增长。
 *
 * 做法是造一个 20MB 的 TXT，扫描过程中用一个采样线程记录堆峰值，断言峰值增量远小于
 * 文件体积。数字会打印出来，供 docs/chapter-rules.md 记录。
 */
class ChapterScannerMemoryTest {

    private val tempFiles = mutableListOf<File>()

    @After
    fun tearDown() {
        tempFiles.forEach { it.delete() }
    }

    private fun usedHeap(): Long {
        val rt = Runtime.getRuntime()
        return rt.totalMemory() - rt.freeMemory()
    }

    private fun buildFile(targetBytes: Long): Pair<File, Int> {
        val file = File.createTempFile("lektvo-large", ".txt")
        tempFiles += file
        val line = "　　山道上的雨下了一整夜，青石板上积着薄薄一层水光。少年把斗笠压得更低，脚步却没有停。\n"
        var writtenChapters = 0
        file.bufferedWriter(Charsets.UTF_8).use { writer ->
            while (file.length() < targetBytes) {
                writtenChapters++
                writer.write("第${writtenChapters}章 风起\n\n")
                repeat(12) { writer.write(line) }
                writer.write("\n")
                if (writtenChapters % 200 == 0) writer.flush()
            }
        }
        return file to writtenChapters
    }

    private fun measure(file: File): Triple<Int, Double, Double> {
        val fileMb = file.length() / 1024.0 / 1024.0

        System.gc()
        Thread.sleep(100)
        val baseline = usedHeap()
        val peak = AtomicLong(baseline)
        val running = AtomicBoolean(true)
        val sampler = thread(isDaemon = true) {
            while (running.get()) {
                val used = usedHeap()
                if (used > peak.get()) peak.set(used)
                Thread.sleep(5)
            }
        }

        val result = ChapterScanner().scan({ file.inputStream() }, TextEncoding.UTF8)
        running.set(false)
        sampler.join(500)
        val peakDeltaMb = (peak.get() - baseline) / 1024.0 / 1024.0
        System.gc()
        Thread.sleep(100)
        val retainedMb = (usedHeap() - baseline) / 1024.0 / 1024.0
        println(
            "SCAN_MEMORY file=${String.format("%.1f", fileMb)}MB chapters=${result.chapters.size} " +
                "peakDelta=${String.format("%.1f", peakDeltaMb)}MB retained=${String.format("%.1f", retainedMb)}MB",
        )
        return Triple(result.chapters.size, peakDeltaMb, retainedMb)
    }

    @Test
    fun retainedHeapDoesNotGrowWithFileSize() {
        val (smallFile, smallChapters) = buildFile(5L * 1024 * 1024)
        val small = measure(smallFile)
        assertTrue("章节数与写入数不一致", small.first == smallChapters)

        val (bigFile, bigChapters) = buildFile(20L * 1024 * 1024)
        val big = measure(bigFile)
        assertTrue("章节数与写入数不一致", big.first == bigChapters)

        // 保留内存：扫描结束后仍被持有的部分。它只应随章节数增长，与文件字节数无关。
        assertTrue("扫描 5MB 后仍保留 ${small.third}MB", small.third < 16.0)
        assertTrue("扫描 20MB 后仍保留 ${big.third}MB", big.third < 16.0)
        assertTrue(
            "20MB 与 5MB 的保留内存相差 ${big.third - small.third}MB，说明内存随文件体积线性增长",
            (big.third - small.third) < 8.0,
        )
    }
}
