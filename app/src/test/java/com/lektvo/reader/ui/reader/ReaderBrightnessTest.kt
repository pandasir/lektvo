package com.lektvo.reader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderBrightnessTest {

    @Test
    fun normalizesStandardAndHighRangeValuesSafely() {
        assertEquals(0.5f, normalizeSystemBrightness(null), 0.001f)
        assertEquals(0.5f, normalizeSystemBrightness(-1), 0.001f)
        assertEquals(0.5f, normalizeSystemBrightness(128, maxScale = 0), 0.001f)

        assertEquals(MIN_READER_BRIGHTNESS, normalizeSystemBrightness(0), 0.001f)
        assertEquals(MIN_READER_BRIGHTNESS, normalizeSystemBrightness(5), 0.001f)
        assertEquals(128f / 255f, normalizeSystemBrightness(128), 0.001f)
        assertEquals(1.0f, normalizeSystemBrightness(255), 0.001f)
        // 超出上限的 OEM 异常值安全钳制到 1.0f
        assertEquals(1.0f, normalizeSystemBrightness(1024, maxScale = 255), 0.001f)
        // 支持高位宽系统亮度标尺（如 0..4095）
        assertEquals(2048f / 4095f, normalizeSystemBrightness(2048, maxScale = 4095), 0.001f)
    }
}
