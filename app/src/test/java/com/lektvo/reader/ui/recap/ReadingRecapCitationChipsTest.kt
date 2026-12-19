package com.lektvo.reader.ui.recap

import com.lektvo.reader.domain.assistant.AssistantCitation
import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingRecapCitationChipsTest {

    private fun citation(
        chapterKey: String = "ch1",
        chapterTitle: String = "第1章 罗峰",
        start: Int = 0,
        end: Int = 20,
        quote: String = "“罗峰师兄！罗峰师兄！”一道粗厚的声音响起。",
    ) = AssistantCitation(
        evidenceId = "E1",
        chapterKey = chapterKey,
        chapterTitle = chapterTitle,
        chapterOrdinal = 0,
        fingerprint = "fp1",
        start = start,
        endExclusive = end,
        quote = quote,
    )

    @Test
    fun formatCitationChipLabelIncludesQuoteSnippetAndDistinguishesSameChapter() {
        val first = citation(start = 0, end = 24, quote = "盛夏的太阳仿佛一个大火球，高高悬挂在这块巨大翡翠之中")
        val second = citation(start = 80, end = 104, quote = "“罗峰师兄！罗峰师兄！”一道粗厚的声音响起。")

        assertEquals("第1章 罗峰 · 「盛夏的太阳仿佛一个大…」", formatCitationChipLabel(first))
        assertEquals("第1章 罗峰 · 「罗峰师兄！罗峰师兄…」", formatCitationChipLabel(second))
    }

    @Test
    fun formatCitationChipLabelHandlesBlankQuoteAndLongTitle() {
        val blankQuote = citation(quote = "  “” \n ")
        assertEquals("出处 · 第1章 罗峰", formatCitationChipLabel(blankQuote))

        val longTitle = citation(
            chapterTitle = "第1024章 非常非常长的章节标题名称",
            quote = "宜安区第三高中",
        )
        assertEquals("第1024章 非常非… · 「宜安区第三高中」", formatCitationChipLabel(longTitle))
    }

    @Test
    fun dedupeCitationsForDisplayRemovesDuplicateSpansAndQuotesWithinSameChapter() {
        val c1 = citation(chapterKey = "ch1", start = 0, end = 10, quote = "宜安区第三高中")
        val sameSpan = citation(chapterKey = "ch1", start = 0, end = 10, quote = "宜安区第三高中")
        val sameQuoteDifferentSpan = citation(chapterKey = "ch1", start = 50, end = 60, quote = "“宜安区第三高中”")
        val differentQuote = citation(chapterKey = "ch1", start = 80, end = 95, quote = "“阿峰，有人喊你。”")
        val sameQuoteOtherChapter = citation(chapterKey = "ch2", chapterTitle = "第2章", start = 5, end = 15, quote = "宜安区第三高中")

        val deduped = dedupeCitationsForDisplay(
            listOf(c1, sameSpan, sameQuoteDifferentSpan, differentQuote, sameQuoteOtherChapter),
        )
        assertEquals(listOf(c1, differentQuote, sameQuoteOtherChapter), deduped)
    }
}
