package com.lektvo.reader.domain.encoding

import com.lektvo.reader.TestResources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EncodingDetectorTest {

    private fun assertDetects(sample: String, expected: TextEncoding) {
        val detection = EncodingDetector.detect(TestResources.bytes(sample))
        assertEquals("样本 $sample 识别错误，候选：${detection.candidates}", expected, detection.best)
        assertEquals(EncodingConfidence.HIGH, detection.confidence)
    }

    @Test
    fun detectsAllSixEncodings() {
        assertDetects("utf8.txt", TextEncoding.UTF8)
        assertDetects("utf8bom.txt", TextEncoding.UTF8_BOM)
        assertDetects("utf16le.txt", TextEncoding.UTF16LE)
        assertDetects("utf16be.txt", TextEncoding.UTF16BE)
        assertDetects("gbk.txt", TextEncoding.GBK)
        assertDetects("gb18030.txt", TextEncoding.GB18030)
    }

    @Test
    fun candidatesAlwaysContainGbk() {
        // BOM 存在时直接采信，不再产出候选集
        listOf("gbk.txt", "utf8.txt", "gb18030.txt").forEach { sample ->
            val detection = EncodingDetector.detect(TestResources.bytes(sample))
            assertNotNull(
                "$sample 的候选集中缺少 GBK：${detection.candidates}",
                detection.candidates.firstOrNull { it.encoding == TextEncoding.GBK },
            )
        }
    }

    @Test
    fun gbkScoresWinOnGbkBytes() {
        val sample = TestResources.bytes("gbk.txt")
        val gbk = EncodingDetector.score(sample, TextEncoding.GBK)
        val utf16le = EncodingDetector.score(sample, TextEncoding.UTF16LE)
        assertTrue("GBK=$gbk 应显著高于 UTF-16LE=$utf16le", gbk > utf16le + 0.3)
    }

    @Test
    fun asciiIsTreatedAsUtf8() {
        val detection = EncodingDetector.detect(TestResources.bytes("ascii.txt"))
        assertEquals(TextEncoding.UTF8, detection.best)
        assertEquals(EncodingConfidence.HIGH, detection.confidence)
    }

    @Test
    fun englishUtf8IsNotMistakenForUtf16() {
        // 回归：英文正文里 ASCII 成对字节被 UTF-16 读成汉字，会拿到比 UTF-8 更高的「汉字占比」，
        // 曾把一本英文书整本判成 UTF-16BE，正文全是乱码。
        val sample = TestResources.bytes("english_utf8.txt")
        val detection = EncodingDetector.detect(sample)
        assertEquals("候选：${detection.candidates}", TextEncoding.UTF8, detection.best)
        assertEquals(EncodingConfidence.HIGH, detection.confidence)
        assertTrue(
            "UTF-16 的分数必须低于 UTF-8",
            EncodingDetector.score(sample, TextEncoding.UTF16BE) < EncodingDetector.score(sample, TextEncoding.UTF8),
        )
    }

    @Test
    fun textWithoutHanziIsLowConfidence() {
        val detection = EncodingDetector.detect(TestResources.bytes("latin1.txt"))
        assertEquals(EncodingConfidence.LOW, detection.confidence)
    }

    @Test
    fun decodeAllReturnsOriginalText() {
        val expected = String(TestResources.bytes("expected_text.txt"), Charsets.UTF_8)
        assertEquals(expected, EncodingDetector.decodeAll(TestResources.bytes("gbk.txt"), TextEncoding.GBK))
        assertEquals(expected, EncodingDetector.decodeAll(TestResources.bytes("utf8bom.txt"), TextEncoding.UTF8_BOM))
        assertEquals(expected, EncodingDetector.decodeAll(TestResources.bytes("utf16be.txt"), TextEncoding.UTF16BE))
    }

    @Test
    fun manualListExposesAllEncodings() {
        assertEquals(6, TextEncoding.manualList.size)
        assertEquals(
            listOf("UTF-8", "UTF-8 (BOM)", "UTF-16 LE", "UTF-16 BE", "GBK", "GB18030"),
            TextEncoding.manualList.map { it.displayName },
        )
    }
}
