package com.lektvo.reader.domain.source

/**
 * Legado 选择器的下标语法（真实源里 43.8% 用到，例如 `a.0@href`、`ul@li!0`、`p.0:-1`）。
 *
 * 语义与 Legado 一致：
 * - `tag.N`：取第 N 个（0 起，负数从末尾数）
 * - `tag!N`：排除第 N 个（返回其余所有元素）
 * - `tag.a:b[:step]`：按下标区间取，`b = -1` 表示到末尾
 * - `tag!a:b[:step]`：排除下标区间内的元素
 *
 * 只解析「选择器 + 下标」这一层，不碰 CSS 本身。
 */
data class SelectorPlan(
    val css: String,
    val index: IndexSpec?,
) {
    data class IndexSpec(
        val start: Int,
        val end: Int?,
        val step: Int,
        val exclude: Boolean = false,
    )

    fun <T> apply(elements: List<T>): List<T> {
        val spec = index ?: return elements
        if (elements.isEmpty()) return elements

        val matchedIndices = if (spec.end == null) {
            val position = if (spec.start < 0) elements.size + spec.start else spec.start
            if (position in elements.indices) listOf(position) else emptyList()
        } else {
            val lastIndex = elements.lastIndex
            val from = (if (spec.start < 0) elements.size + spec.start else spec.start).coerceIn(0, lastIndex)
            val rawEnd = spec.end
            val to = (if (rawEnd < 0) elements.size + rawEnd else rawEnd).coerceIn(0, lastIndex)
            if (from > to) {
                emptyList()
            } else {
                val step = if (spec.step == 0) 1 else kotlin.math.abs(spec.step)
                (from..to step step).toList()
            }
        }

        return if (spec.exclude) {
            val excluded = matchedIndices.toHashSet()
            elements.filterIndexed { i, _ -> i !in excluded }
        } else {
            matchedIndices.mapNotNull { elements.getOrNull(it) }
        }
    }
}

object SelectorIndex {

    private val SINGLE = Regex("""^(.+?)([.!])(-?\d+)$""")
    private val RANGE = Regex("""^(.+?)([.!])(-?\d+):(-?\d+)(?::(-?\d+))?$""")

    /**
     * 把 `a.1` / `li!0` / `p.0:-1:2` 拆成「基础选择器 + 下标」。
     * 不含下标的写法原样返回，避免误伤正常 CSS（例如 `.muted`）。
     */
    fun parse(selector: String): Pair<String, SelectorPlan.IndexSpec?> {
        val text = selector.trim()
        if (text.isEmpty()) return "" to null

        // 下标通常落在**最后一个选择器片段**上（`#list dd.0`）。带空格时只解析最后一段，
        // 其余部分保持原样，避免把中间片段的 `@` 级联语义搞混。
        val spaceIndex = text.lastIndexOf(' ')
        if (spaceIndex > 0) {
            val head = text.substring(0, spaceIndex)
            val (lastCss, lastSpec) = parseSegment(text.substring(spaceIndex + 1))
            return if (lastSpec == null) text to null else "$head $lastCss" to lastSpec
        }
        return parseSegment(text)
    }

    private fun parseSegment(text: String): Pair<String, SelectorPlan.IndexSpec?> {

        RANGE.matchEntire(text)?.let { match ->
            val base = match.groupValues[1]
            val spec = SelectorPlan.IndexSpec(
                start = match.groupValues[3].toInt(),
                end = match.groupValues[4].toInt(),
                step = match.groupValues[5].toIntOrNull() ?: 1,
                exclude = match.groupValues[2] == "!",
            )
            return normaliseBase(base) to spec
        }

        SINGLE.matchEntire(text)?.let { match ->
            val base = match.groupValues[1]
            return normaliseBase(base) to SelectorPlan.IndexSpec(
                start = match.groupValues[3].toInt(),
                end = null,
                step = 1,
                exclude = match.groupValues[2] == "!",
            )
        }

        return text to null
    }

    /** `ul` → `ul`；`.author` 保持；空串表示当前元素。 */
    private fun normaliseBase(base: String): String = base.trim()
}
