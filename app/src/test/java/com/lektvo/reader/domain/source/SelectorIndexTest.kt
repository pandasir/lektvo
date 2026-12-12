package com.lektvo.reader.domain.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 真实源里 43.8% 用到下标语法（`a.1` / `li!0` / `p!0:-1`），这里锁住语义。 */
class SelectorIndexTest {

    private fun spec(selector: String) = SelectorIndex.parse(selector)

    @Test
    fun plainSelectorIsUntouched() {
        assertEquals("div.item" to null, spec("div.item"))
        assertEquals("#list dd" to null, spec("#list dd"))
        assertEquals(".muted" to null, spec(".muted"))
    }

    @Test
    fun singleIndex() {
        val (css, index) = spec("a.1")
        assertEquals("a", css)
        assertEquals(SelectorPlan.IndexSpec(1, null, 1, exclude = false), index)
        assertEquals(listOf("b"), SelectorPlan(css, index).apply(listOf("a", "b", "c")))

        val (css2, index2) = spec("li!0")
        assertEquals("li", css2)
        assertEquals(SelectorPlan.IndexSpec(0, null, 1, exclude = true), index2)
        assertEquals(listOf("b", "c"), SelectorPlan(css2, index2).apply(listOf("a", "b", "c")))
    }

    @Test
    fun negativeIndexFromEnd() {
        val (css, index) = spec("td.-1")
        assertEquals("td", css)
        assertEquals(-1, index!!.start)
        assertEquals(listOf("c"), SelectorPlan(css, index).apply(listOf("a", "b", "c")))

        val (cssEx, indexEx) = spec("td!-1")
        assertEquals(listOf("a", "b"), SelectorPlan(cssEx, indexEx).apply(listOf("a", "b", "c")))
    }

    @Test
    fun rangeWithInclusiveEnd() {
        val (css, index) = spec("p.0:-1")
        assertEquals("p", css)
        assertEquals(listOf("a", "b", "c"), SelectorPlan(css, index).apply(listOf("a", "b", "c")))

        val (cssEx, indexEx) = spec("p!0:1")
        assertEquals("p", cssEx)
        assertEquals(listOf("c"), SelectorPlan(cssEx, indexEx).apply(listOf("a", "b", "c")))
    }

    @Test
    fun rangeWithStep() {
        val (css, index) = spec("li.0:4:2")
        assertEquals("li", css)
        assertEquals(listOf("0", "2", "4"), SelectorPlan(css, index).apply(listOf("0", "1", "2", "3", "4")))
    }

    @Test
    fun outOfRangeYieldsEmptyNotCrash() {
        val (css, index) = spec("a.99")
        assertEquals(emptyList<String>(), SelectorPlan(css, index).apply(listOf("a", "b")))
    }

    @Test
    fun classWithDigitSuffixIsTreatedAsIndexOnlyAfterDot() {
        // `.author.0` 是「class=author 的第 0 个」，不是 class 名叫 0
        val (css, index) = spec(".author.0")
        assertEquals(".author", css)
        assertEquals(0, index!!.start)
        assertNull(spec(".author").second)
    }
}
