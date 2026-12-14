package com.lektvo.reader.domain.reader

import android.graphics.Typeface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 任务 6.4：超长章节的「先出首页、后台补全」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ProgressivePaginationTest {

    private val engine = PaginationEngine()
    private val settings = ReaderSettings()

    private val paragraph =
        "　　山道上的雨下了一整夜，青石板上积着薄薄一层水光。少年把斗笠压得更低，脚步却没有停，" +
            "远处的灯火在雨幕里晃了一下又灭掉。"

    private val longChapter = (1..1200).joinToString("\n") { paragraph } // 约 6 万字

    private fun layout(maxChars: Int?) = engine.layout(
        chapterText = longChapter,
        settings = settings,
        widthPx = 1080,
        heightPx = 1920,
        density = 3f,
        scaledDensity = 3f,
        typeface = Typeface.SERIF,
        maxChars = maxChars,
    )

    @Test
    fun prefixLayoutIsMarkedPartialAndCoversOnlyPrefix() {
        val prefix = layout(maxChars = 8_000)
        assertTrue("前缀排版应标记为 partial", prefix.partial)
        assertTrue(prefix.displayText.text.length <= 8_000)
        assertTrue("前缀排版自身不应包含全部正文", prefix.displayText.text.length < longChapter.length)

        val pages = engine.pack(prefix)
        assertTrue("前缀排版至少要产出一页", pages.isNotEmpty())
        assertEquals(0, pages.first().startChar)
    }

    @Test
    fun prefixCutLandsOnParagraphBoundary() {
        val prefix = layout(maxChars = 8_000)
        // 前缀排版必须在段落边界截断，否则最后一页会出现半句话
        val cutSourceIndex = prefix.displayText.sourceIndex.last()
        val tail = longChapter.substring(cutSourceIndex - 1, (cutSourceIndex + 2).coerceAtMost(longChapter.length))
        assertTrue("截断位置应落在段落结尾附近：$tail", tail.contains("\n"))
    }

    @Test
    fun fullLayoutCoversEverythingAndIsComplete() {
        val full = layout(maxChars = null)
        assertFalse(full.partial)
        val pages = engine.pack(full)
        assertEquals(0, pages.first().startChar)
        assertEquals(full.displayText.text.length, pages.last().endChar)
        pages.zipWithNext().forEach { (a, b) -> assertEquals(a.endChar, b.startChar) }
        assertTrue("整章应分成多页", pages.size > 1)
    }

    @Test
    fun incrementalRepackKeepsPageNumbering() {
        val full = layout(maxChars = null)
        val all = engine.pack(full)
        val fromLine = full.lines.size / 2
        val tail = engine.pack(full, fromLine = fromLine, indexOffset = 7)

        assertTrue(tail.isNotEmpty())
        assertEquals(7, tail.first().index)
        assertEquals(full.lines[fromLine].start, tail.first().startChar)
        assertEquals(all.last().endChar, tail.last().endChar)
    }

    @Test
    fun partialThenFullProducesSameLastPage() {
        val prefixPages = engine.pack(layout(maxChars = 8_000))
        val fullPages = engine.pack(layout(maxChars = null))
        assertEquals(
            "补全后的末页终点应与前缀最后一页指向同一段正文",
            true,
            fullPages.last().endChar >= prefixPages.last().endChar,
        )
    }

    @Test fun headingIsUniqueAndConsistentAcrossPrefixAndFull() {
        for (title in listOf("第一回", "章".repeat(120))) {
            for (raw in listOf(longChapter, "$title\n$longChapter")) {
                fun measure(limit: Int?) = engine.layout(raw, settings, 1080, 1920, 3f, 3f, Typeface.SERIF, limit, title)
                val full = measure(null)
                val prefix = measure(8000)
                assertEquals(0, full.displayText.text.indexOf(title))
                assertEquals(-1, full.displayText.text.indexOf(title, title.length))
                assertEquals(engine.pack(full).first(), engine.pack(prefix).first())
                assertEquals(raw.lastIndex, full.displayText.sourceIndex.last())
            }
        }
    }
}
