package com.lektvo.reader.domain.encoding

import com.lektvo.reader.TestResources
import org.junit.Assert.assertEquals
import org.junit.Test

class EncodingBomTest {

    @Test
    fun detectsUtf8Bom() {
        val detection = EncodingDetector.detect(TestResources.bytes("utf8bom.txt"))
        assertEquals(TextEncoding.UTF8_BOM, detection.best)
        assertEquals(EncodingConfidence.HIGH, detection.confidence)
    }

    @Test
    fun detectsUtf16LeBom() {
        val detection = EncodingDetector.detect(TestResources.bytes("utf16le.txt"))
        assertEquals(TextEncoding.UTF16LE, detection.best)
        assertEquals(EncodingConfidence.HIGH, detection.confidence)
    }

    @Test
    fun detectsUtf16BeBom() {
        val detection = EncodingDetector.detect(TestResources.bytes("utf16be.txt"))
        assertEquals(TextEncoding.UTF16BE, detection.best)
        assertEquals(EncodingConfidence.HIGH, detection.confidence)
    }

    @Test
    fun withoutBomIsNotReportedAsBomEncoding() {
        val detection = EncodingDetector.detect(TestResources.bytes("utf8.txt"))
        assertEquals(TextEncoding.UTF8, detection.best)
        assertEquals(null, EncodingDetector.bomOf(TestResources.bytes("utf8.txt")))
    }
}
