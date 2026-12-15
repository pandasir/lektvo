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

    @Test
    fun mappingDoesNotOverflowOnLongMultiParagraphChapter() {
        val paragraphs = (1..100).map { "第${it}段正文内容测试。" }
        val chapter = paragraphs.joinToString("\n")

        val display = DisplayText.from(chapter, indentChars = 4)
        assertEquals(display.text.length, display.sourceIndex.size)

        // 映射应单调不减，且末尾段落仍准确映射回原章末尾，不会因数组越界归零
        for (i in 1 until display.sourceIndex.size) {
            assertTrue(
                "index $i 出现倒退：${display.sourceIndex[i - 1]} -> ${display.sourceIndex[i]}",
                display.sourceIndex[i] >= display.sourceIndex[i - 1],
            )
        }
        val lastParagraphStart = chapter.lastIndexOf("第100段")
        val lastDisplayStart = display.text.lastIndexOf("第100段")
        assertEquals(lastParagraphStart, display.sourceOf(lastDisplayStart))
        assertEquals(chapter.length - 1, display.sourceOf(display.text.length - 1))
    }

    @Test fun headingAndCrLfKeepSourceIndices() {
        val text = DisplayText.from("甲\r\n乙", 0).withHeading("第一回")
        assertEquals(0, text.sourceOf(0))
        assertEquals(3, text.sourceOf(text.text.indexOf('乙')))
        assertEquals(0, text.displayOf(0))
    }

    @Test
    fun crOnlyLineBreaksAndNoFirstParagraphIndent() {
        val display = DisplayText.from("甲\r乙\r\n丙", indentChars = 2, indentFirstParagraph = false)
        assertEquals("甲\n　　乙\n　　丙", display.text)
        assertEquals(0, display.sourceOf(0))
        assertEquals(2, display.sourceOf(display.text.indexOf('乙')))
        assertEquals(5, display.sourceOf(display.text.indexOf('丙')))
    }
}
