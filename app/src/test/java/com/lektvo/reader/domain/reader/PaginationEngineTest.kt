package com.lektvo.reader.domain.reader

import android.graphics.Typeface
import com.lektvo.reader.domain.memory.TextRange
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 任务 6.6 的不变量：所有页依次拼接必须完整覆盖正文（不丢字、不重字）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PaginationEngineTest {

    private val engine = PaginationEngine()

    private val paragraph = "　　山道上的雨下了一整夜，青石板上积着薄薄一层水光。少年把斗笠压得更低，脚步却没有停。"

    @Test
    fun selectableBodyOffsetSurvivesHeadingIndentPrefixAndFontChange() {
        val text = "　　𠮷字与玉佩。\n\n　　" + paragraph.repeat(100)
        val range = TextRange(2, 4)
        val prefix = engine.layout(text, ReaderSettings(), 1080, 1920, 3f, 3f, Typeface.SERIF,
            maxChars = 100, title = "生成的章节标题")
        val full = engine.layout(text, ReaderSettings(indentChars = 4), 1080, 1920, 3f, 3f, Typeface.SANS_SERIF,
            title = "生成的章节标题")
        for (chapter in listOf(prefix, full)) {
            assertNull(chapter.displayText.originalAt(0))
            val display = chapter.displayRange(range)!!
            assertEquals("𠮷", chapter.displayText.text.substring(display.first, display.last))
            assertEquals(range, chapter.graphemeAt(3))
            val line = chapter.layout.getLineForOffset(display.first)
            val top = chapter.lines[line].top
            val bottom = chapter.lines[line].bottom
            assertNull(chapter.visibleText(top, (top + bottom) / 2))
            assertEquals(2, chapter.visibleText(top, bottom)?.start)
        }
    }

    private fun paginate(text: String, settings: ReaderSettings = ReaderSettings()): Paginated =
        engine.paginate(
            chapterText = text,
            settings = settings,
            widthPx = 1080,
            heightPx = 1920,
            density = 3f,
            scaledDensity = 3f,
            typeface = Typeface.SERIF,
        )

    @Test
    fun pagesCoverWholeDisplayTextWithoutGaps() {
        val paginated = paginate((1..40).joinToString("\n") { paragraph })
        val pages = paginated.pages

        assertTrue("长章应分成多页", pages.size > 1)
        assertEquals(0, pages.first().startChar)
        assertEquals(paginated.displayText.text.length, pages.last().endChar)
        pages.zipWithNext().forEach { (a, b) ->
            assertEquals("页与页之间出现空隙或重叠", a.endChar, b.startChar)
        }
    }

    @Test
    fun sourceOffsetsAreMonotonic() {
        val paginated = paginate((1..20).joinToString("\n") { paragraph })
        val sources = paginated.pages.map { it.startSource }
        assertEquals(sources.sorted(), sources)
        assertTrue(sources.all { it >= 0 })
    }

    @Test
    fun goldenSnapshotOfPageStarts() {
        // 金标：同一文本 + 同一参数，页数与每页起始字符应稳定。
        // 若换了 Robolectric 的字体度量，这里会变，需重新登记。
        val paginated = paginate((1..40).joinToString("\n") { paragraph })
        val snapshot = paginated.pages.joinToString("|") { "${it.startLine}-${it.endLine}@${it.startChar}" }
        // 金标值取自 Robolectric 的排版度量（它对字宽的处理是固定的），换测试运行器或
        // 改动分页算法都需要重新登记这个基线。
        // 舒适预设，换行符包含在行尾时同样计算 8dp 段距。
        assertEquals("0-18@0|19-37@836|38-39@1672", snapshot)
        pagesAreDeterministic((1..40).joinToString("\n") { paragraph })
    }

    private fun pagesAreDeterministic(text: String) {
        val again = paginate(text)
        assertEquals(again.pages.size, paginate(text).pages.size)
    }

    @Test
    fun changingFontSizeInvalidatesCacheKey() {
        val text = (1..40).joinToString("\n") { paragraph }
        val small = paginate(text, ReaderSettings(fontSizeSp = 16f))
        val large = paginate(text, ReaderSettings(fontSizeSp = 26f))

        // Robolectric 的文字度量不随字号变化，这里只验证缓存 key 必然不同 ——
        // 缓存失效逻辑依赖它，而真机上的页数变化属于人工验收项（见 docs/acceptance 说明）。
        assertTrue(small.configHash != large.configHash)
        assertEquals(0, large.pages.first().startChar)
        assertEquals(large.displayText.text.length, large.pages.last().endChar)
    }
}
