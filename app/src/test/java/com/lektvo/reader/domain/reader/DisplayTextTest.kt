package com.lektvo.reader.domain.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayTextTest {

    @Test
    fun collapsesBlankLinesAndAddsIndent() {
        val display = DisplayText.from("　　第一段正文\n\n\n　　第二段正文\n", indentChars = 2)
        assertEquals("　　第一段正文\n　　第二段正文", display.text)
    }

    @Test
    fun mapsDisplayIndexBackToSource() {
        val source = "　　第一段\n\n第二段"
        val display = DisplayText.from(source, indentChars = 2)
        // 第一段首字在 display 的第 2 个位置，对应原章的第 2 个字符
        assertEquals(2, display.sourceOf(2))
        // 第二个段落的首个正文字符
        val secondParagraphSource = source.indexOf("第", source.indexOf("第") + 1)
        val displayIndex = display.text.indexOf("第", display.text.indexOf("第") + 1)
        assertEquals(secondParagraphSource, display.sourceOf(displayIndex))
    }

    @Test
    fun blankOnlyChapterProducesEmptyText() {
        val display = DisplayText.from("\n\n   \n", indentChars = 2)
        assertEquals("", display.text)
        assertEquals(0, display.sourceOf(0))
    }

    @Test
    fun indentDisabledKeepsTextFlush() {
        val display = DisplayText.from("　　段落\n", indentChars = 0)
        assertEquals("段落", display.text)
        assertTrue(display.sourceIndex.isNotEmpty())
    }
}
