package com.lektvo.reader.data

import com.lektvo.reader.domain.encoding.TextEncoding
import java.io.File
import java.nio.charset.Charset
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class TextSliceTest {

    private val file = File.createTempFile("lektvo-slice", ".txt")

    @After
    fun tearDown() {
        file.delete()
    }

    @Test
    fun readsExactByteRangeAcrossEncodings() {
        val chapters = listOf(
            "第一章 风起\n\n山道上的雨下了一整夜。\n",
            "第二章 云涌\n\n少年把斗笠压得更低。\n",
        )
        for (encoding in listOf(TextEncoding.UTF8, TextEncoding.GBK, TextEncoding.UTF16LE)) {
            val charset = Charset.forName(encoding.charsetName)
            file.writeBytes(chapters.joinToString("").toByteArray(charset))
            var offset = 0L
            for (chapter in chapters) {
                val length = chapter.toByteArray(charset).size.toLong()
                assertEquals(chapter, readTextSlice(file, offset, length, encoding))
                offset += length
            }
        }
    }

    @Test
    fun stripsBomAtSliceStart() {
        val text = "第一段正文"
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(Charsets.UTF_8)
        file.writeBytes(bytes)
        assertEquals(text, readTextSlice(file, 0, bytes.size.toLong(), TextEncoding.UTF8_BOM))
    }

    @Test
    fun missingFileOrEmptyRangeReturnsEmpty() {
        assertEquals("", readTextSlice(File(file.parentFile, "missing-${System.nanoTime()}"), 0, 10, TextEncoding.UTF8))
        file.writeBytes("abc".toByteArray())
        assertEquals("", readTextSlice(file, 0, 0, TextEncoding.UTF8))
    }
}
