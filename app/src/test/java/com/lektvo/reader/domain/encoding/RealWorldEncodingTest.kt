package com.lektvo.reader.domain.encoding

import com.lektvo.reader.TestResources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 任务 2.6：用三本真实中文古籍（Project Gutenberg 公版书，各截取约 300KB）验证识别准确率。
 *
 * 三本书分别是《西遊記》《三國志演義》《豆棚閒話》，均为繁体，覆盖了简繁混排之外的另一种真实分布。
 */
class RealWorldEncodingTest {

    private data class Case(val sample: String, val expected: TextEncoding)

    private val cases = listOf(
        Case("real-xiyouji-utf8.txt", TextEncoding.UTF8),
        Case("real-xiyouji-utf16le.txt", TextEncoding.UTF16LE),
        Case("real-xiyouji-gbk.txt", TextEncoding.GBK),
        Case("real-xiyouji-gb18030.txt", TextEncoding.GBK),
        Case("real-sanguo-utf8.txt", TextEncoding.UTF8),
        Case("real-sanguo-utf16le.txt", TextEncoding.UTF16LE),
        Case("real-sanguo-gbk.txt", TextEncoding.GBK),
        Case("real-doupeng-utf8.txt", TextEncoding.UTF8),
        Case("real-doupeng-utf16le.txt", TextEncoding.UTF16LE),
        Case("real-doupeng-gbk.txt", TextEncoding.GBK),
    )

    @Test
    fun detectsRealBooksAcrossEncodings() {
        val failures = mutableListOf<String>()
        cases.forEach { case ->
            val detection = EncodingDetector.detect(TestResources.bytes(case.sample))
            println(
                "REAL_ENCODING ${case.sample} -> ${detection.best} (${detection.confidence}) " +
                    detection.candidates.take(3).joinToString { "${it.encoding}=${String.format("%.3f", it.score)}" },
            )
            if (detection.best != case.expected) {
                failures += "${case.sample}: 期望 ${case.expected}，实际 ${detection.best}"
            }
        }
        assertTrue("识别失败：\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun realBooksAreDetectedWithHighConfidence() {
        cases.forEach { case ->
            val detection = EncodingDetector.detect(TestResources.bytes(case.sample))
            assertEquals("${case.sample} 应为高置信", EncodingConfidence.HIGH, detection.confidence)
        }
    }
}
