package com.lektvo.reader.domain.chapter

import com.lektvo.reader.domain.encoding.TextEncoding
import java.io.File
import java.nio.charset.Charset
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterScannerTest {

    private val scanner = ChapterScanner()
    private val tempFiles = mutableListOf<File>()

    @After
    fun tearDown() {
        tempFiles.forEach { it.delete() }
    }

    // ------------------------------------------------------------ fixtures

    private val bodyLine = "　　山道上的雨下了一整夜，青石板上积着薄薄一层水光。少年把斗笠压得更低，脚步却没有停。\n"

    private fun chapter(n: Int, lines: Int = 12): String {
        val title = "第${n}章 风起"
        return title + "\n\n" + bodyLine.repeat(lines) + "\n"
    }

    private fun book(chapters: Int, lines: Int = 12): String =
        (1..chapters).joinToString("") { chapter(it, lines) }

    private fun write(text: String, encoding: TextEncoding = TextEncoding.UTF8): File {
        val file = File.createTempFile("lektvo-scan", ".txt")
        file.writeBytes(text.toByteArray(Charset.forName(encoding.charsetName)))
        tempFiles += file
        return file
    }

    private fun scan(file: File, encoding: TextEncoding = TextEncoding.UTF8): ScanResult =
        scanner.scan({ file.inputStream() }, encoding)

    private fun readChapter(file: File, chapter: ScannedChapter, encoding: TextEncoding = TextEncoding.UTF8): String {
        val bytes = file.readBytes()
        val slice = bytes.copyOfRange(
            chapter.byteStart.toInt(),
            (chapter.byteStart + chapter.byteLength).toInt(),
        )
        return String(slice, Charset.forName(encoding.charsetName))
    }

    // ------------------------------------------------------------ scenarios

    @Test
    fun picksChapterRuleAndFindsEveryChapter() {
        val file = write(book(chapters = 20))
        val result = scan(file)

        assertEquals("chapter-mixed", result.chosenRuleId)
        assertEquals(false, result.usedFallback)
        assertEquals(20, result.chapters.size)
        assertEquals(listOf("第1章 风起", "第2章 风起", "第20章 风起"), listOf(
            result.chapters.first().title,
            result.chapters[1].title,
            result.chapters.last().title,
        ))
    }

    @Test
    fun byteOffsetsLandExactlyOnChapterTitles() {
        val file = write(book(chapters = 12))
        val result = scan(file)
        result.chapters.forEachIndexed { index, chapter ->
            val text = readChapter(file, chapter)
            assertTrue(
                "第 ${index} 章的字节偏移没有落在标题上，实际开头：${text.take(20)}",
                text.startsWith(chapter.title),
            )
        }
    }

    @Test
    fun chapterByteRangesAreContiguousAndCoverFile() {
        val file = write(book(chapters = 8))
        val result = scan(file)
        assertEquals(0L, result.chapters.first().byteStart)
        result.chapters.zipWithNext().forEach { (a, b) ->
            assertEquals(
                "第 ${a.byteStart} 章与下一章之间出现空隙或重叠",
                a.byteStart + a.byteLength,
                b.byteStart,
            )
        }
        val last = result.chapters.last()
        assertEquals(file.length(), last.byteStart + last.byteLength)
    }

    @Test
    fun totalCharsEqualsContentCharsOfSource() {
        val source = book(chapters = 15)
        val expected = source.count { it != '\n' && it != '\r' }
        val result = scan(write(source))

        assertEquals(expected, result.totalChars)
        assertEquals(expected, result.chapters.sumOf { it.charCount })
    }

    @Test
    fun singleAccidentalTitleInBodyIsRejected() {
        val prose = "　　" + "他翻着书页，忽然看到第一章三个字，心里一动。".repeat(400)
        val source = "第一章\n\n" + prose + "\n"
        val result = scan(write(source))

        assertTrue("命中 1 次不足 8 次，应回退", result.usedFallback)
        assertEquals(ChapterRules.FALLBACK_ID, result.chosenRuleId)
        assertTrue(result.ruleStats.all { it.hits < ChapterScanner.MIN_HITS })
    }

    @Test
    fun denseTableOfContentsIsRejected() {
        val toc = (1..60).joinToString("") { "第${it}章 标题${it}\n" }
        val source = "目录\n" + toc + "\n" + bodyLine.repeat(200)
        val result = scan(write(source))

        assertTrue("目录页标题间隔过密，应回退", result.usedFallback)
        val mixed = result.ruleStats.first { it.ruleId == "chapter-mixed" }
        assertTrue("平均间隔应小于下限：${mixed.averageGapChars}", mixed.averageGapChars < ChapterScanner.MIN_GAP_CHARS)
    }

    @Test
    fun fileWithoutTitlesFallsBackToFixedSize() {
        val source = "　　" + "山道上的雨下了一整夜。".repeat(500)
        val result = scan(write(source))

        assertTrue(result.usedFallback)
        assertEquals(2, result.chapters.size) // 3000 字 + 余下
        assertEquals("第1节", result.chapters.first().title)
        assertEquals(3000, result.chapters.first().charCount)
        assertEquals(result.totalChars, result.chapters.sumOf { it.charCount })
    }

    @Test
    fun contentBeforeFirstTitleBecomesPrologue() {
        val source = "　　这是一段没有标题的开场白，交代了背景。\n\n" + book(chapters = 10)
        val result = scan(write(source))

        assertEquals(11, result.chapters.size)
        assertEquals(ChapterScanner.PROLOGUE_TITLE, result.chapters.first().title)
        assertEquals(0L, result.chapters.first().byteStart)
        assertTrue(readChapter(write(source), result.chapters.first()).contains("开场白"))
    }

    @Test
    fun scansGbkAndUtf16WithSameOffsets() {
        val source = book(chapters = 10)
        listOf(TextEncoding.GBK, TextEncoding.UTF16LE, TextEncoding.UTF16BE).forEach { encoding ->
            val file = write(source, encoding)
            val result = scan(file, encoding)
            assertEquals("$encoding 章节数不一致", 10, result.chapters.size)
            assertEquals("$encoding 字数不一致", source.count { it != '\n' }, result.totalChars)
            result.chapters.forEach { chapter ->
                assertTrue(
                    "$encoding 偏移错误：${readChapter(file, chapter, encoding).take(20)}",
                    readChapter(file, chapter, encoding).startsWith(chapter.title),
                )
            }
        }
    }

    @Test
    fun handlesMoreThanTwentyThousandChapters() {
        // 回归：早期把「单规则最多记 2 万个命中」当成失败条件，导致 4 万章的真实大文件
        // 被判成「没有标题」而回退固定字数切分。
        val paragraph = "　　" + "雨".repeat(100)
        val source = (1..25_000).joinToString("") { "第${it}章 风起\n\n$paragraph\n\n" }
        val result = scan(write(source))

        assertEquals("chapter-mixed", result.chosenRuleId)
        assertEquals(25_000, result.chapters.size)
        assertEquals("第25000章 风起", result.chapters.last().title)
    }

    @Test
    fun scansMultiBlockChapterAcrossChunkBoundary() {
        // 单章 5 万字，必然跨越多个 64KB 块
        val big = "第1章 长夜\n\n" + bodyLine.repeat(1200) + "\n"
        val source = big + (2..11).joinToString("") { chapter(it) }
        val file = write(source)
        val result = scan(file)

        assertEquals(11, result.chapters.size)
        assertEquals(result.totalChars, source.count { it != '\n' })
        assertTrue(readChapter(file, result.chapters.last()).startsWith("第11章 风起"))
    }

    @Test
    fun stripsBomOnFirstChapterAndKeepsExactOffsetsWithMalformedBytes() {
        val bomBook = "\uFEFF" + book(chapters = 10)
        val bomFile = write(bomBook, TextEncoding.UTF8)
        val bomResult = scan(bomFile, TextEncoding.UTF8)
        assertEquals(10, bomResult.chapters.size)
        assertEquals("第1章 风起", bomResult.chapters.first().title)

        // 构造含非法 UTF-8 字节的章节文件，验证 ChunkCursor 不会发生字节偏移漂移
        val malformed = File.createTempFile("lektvo-malformed", ".txt").also { tempFiles += it }
        val baos = java.io.ByteArrayOutputStream()
        for (i in 1..10) {
            baos.write("第${i}章 风起\n\n".toByteArray(Charsets.UTF_8))
            baos.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x80.toByte()))
            baos.write(bodyLine.repeat(6).toByteArray(Charsets.UTF_8))
        }
        malformed.writeBytes(baos.toByteArray())
        val malformedResult = scan(malformed, TextEncoding.UTF8)
        assertEquals(10, malformedResult.chapters.size)
        assertEquals(0L, malformedResult.chapters.first().byteStart)
        malformedResult.chapters.forEachIndexed { idx, ch ->
            assertTrue("第 ${idx} 章长度必须为正", ch.byteLength > 0)
            val slice = readChapter(malformed, ch, TextEncoding.UTF8)
            assertTrue("第 ${idx} 章偏移漂移，实际开头：${slice.take(20)}", slice.startsWith(ch.title))
        }
        assertEquals(malformed.length(), malformedResult.chapters.last().let { it.byteStart + it.byteLength })
    }

    @Test
    fun emergencyCutOnOver512KbGbkAndGb18030SingleLinePreservesEveryCharacter() {
        // 以单字节 ASCII 'A' 开头使后续多字节序列整体错开奇偶边界，且全文无 '\n' 迫使触发 >512KB safeEmergencyCut
        val gbkSource = "A" + "青石板上积着薄薄一层水光，少年把斗笠压得更低。".repeat(14_000)
        val gbkFile = write(gbkSource, TextEncoding.GBK)
        assertTrue("测试样本必须超过 MAX_LINE_BYTES (512KB)", gbkFile.length() > 524_288L)

        val gbkResult = scan(gbkFile, TextEncoding.GBK)
        assertTrue(gbkResult.usedFallback)
        val gbkReconstructed = gbkResult.chapters.joinToString("") { readChapter(gbkFile, it, TextEncoding.GBK) }
        assertEquals("GBK 超长单行紧急切分不应出现半字截断或乱码错位", gbkSource, gbkReconstructed)

        // GB18030 四字节扩展字符（如 "𠮷" = 0x95 0x33 0xC2 0x31，含数字区字节 0x30..0x39）跨边界切分测试
        val gb18030Source = "AB" + "少年走过𠮷祥茶肆，风雪愈急。".repeat(22_000)
        val gb18030File = write(gb18030Source, TextEncoding.GB18030)
        assertTrue("GB18030 测试样本必须超过 MAX_LINE_BYTES (512KB)", gb18030File.length() > 524_288L)

        val gb18030Result = scan(gb18030File, TextEncoding.GB18030)
        assertTrue(gb18030Result.usedFallback)
        val gb18030Reconstructed = gb18030Result.chapters.joinToString("") {
            readChapter(gb18030File, it, TextEncoding.GB18030)
        }
        assertEquals("GB18030 四字节字符跨块紧急切分不应出现截断或乱码", gb18030Source, gb18030Reconstructed)
    }
}
