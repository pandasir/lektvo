package com.lektvo.reader.domain.reader

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 任务 6.2 / 6.5：装页数学的金标测试。
 *
 * 用固定的假行（每行 20px 高、10 个字符）代替真实排版，结果与字体度量无关，
 * 因此可以作为稳定的快照基线。
 */
class PageBreakerTest {

    private fun fakeLines(count: Int, charsPerLine: Int = 10, lineHeight: Float = 20f): List<LineMetrics> =
        (0 until count).map { i ->
            LineMetrics(
                top = i * lineHeight,
                bottom = (i + 1) * lineHeight,
                start = i * charsPerLine,
                end = (i + 1) * charsPerLine,
            )
        }

    @Test
    fun packsThreeLinesPerPageAtSixtyPx() {
        val pages = PageBreaker.pack(fakeLines(10), pageHeight = 60f, textLength = 100)

        assertEquals(4, pages.size)
        assertEquals(listOf(0 to 30, 30 to 60, 60 to 90, 90 to 100), pages.map { it.startChar to it.endChar })
        assertEquals(listOf(0 to 2, 3 to 5, 6 to 8, 9 to 9), pages.map { it.startLine to it.endLine })
        assertEquals(listOf(0f, 60f, 120f, 180f), pages.map { it.top })
    }

    @Test
    fun singleLineTallerThanPageStillGetsOwnPage() {
        val lines = listOf(
            LineMetrics(0f, 100f, 0, 5),
            LineMetrics(100f, 200f, 5, 10),
        )
        val pages = PageBreaker.pack(lines, pageHeight = 50f, textLength = 10)
        assertEquals(2, pages.size)
        assertEquals(0 to 5, pages[0].startChar to pages[0].endChar)
        assertEquals(5 to 10, pages[1].startChar to pages[1].endChar)
    }

    @Test
    fun emptyChapterHasNoPages() {
        assertEquals(0, PageBreaker.pack(emptyList(), 100f, 0).size)
    }

    @Test
    fun pageOfFindsContainingPage() {
        val pages = PageBreaker.pack(fakeLines(10), 60f, 100)
        assertEquals(0, PageBreaker.pageOf(pages, 0))
        assertEquals(0, PageBreaker.pageOf(pages, 29))
        assertEquals(1, PageBreaker.pageOf(pages, 30))
        assertEquals(3, PageBreaker.pageOf(pages, 99))
        assertEquals(3, PageBreaker.pageOf(pages, 1000))
    }

    @Test
    fun sourceOffsetAtParagraphPageBreakRestoresThatPage() {
        val display = DisplayText.from("第一段\n\n第二段")
        val secondPageStart = display.text.indexOf('\n') + 1
        val pages = PageBreaker.pack(
            listOf(LineMetrics(0f, 20f, 0, secondPageStart), LineMetrics(20f, 40f, secondPageStart, display.text.length)),
            pageHeight = 20f,
            textLength = display.text.length,
        ).map { page -> page.copy(startSource = display.sourceOf(page.startChar)) }

        val offset = pages[1].startSource
        assertEquals(0, PageBreaker.pageOf(pages, display.displayOf(offset)))
        assertEquals(1, PageBreaker.pageOfSource(pages, offset))
        assertEquals(0, PageBreaker.pageOfSource(pages, 0))
    }

    @Test fun oversizedHeadingStillMakesProgress() {
        val lines = listOf(LineMetrics(0f, 150f, 0, 60), LineMetrics(150f, 170f, 60, 70))
        val pages = PageBreaker.pack(lines, 80f, 70)
        assertEquals(listOf(0, 60), pages.map { it.startChar })
        assertEquals(70, pages.last().endChar)
    }
}
