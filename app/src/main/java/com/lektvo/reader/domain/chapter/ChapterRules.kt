package com.lektvo.reader.domain.chapter

/**
 * 内置分章规则集。顺序即优先级：命中数相同时排在前的胜出。
 */
object ChapterRules {

    private const val NUM = "0-9０-９〇零一二三四五六七八九十百千万两"

    val DEFAULT: List<ChapterRule> = listOf(
        ChapterRule(
            id = "chapter-mixed",
            displayName = "第X章（阿拉伯/中文数字混用）",
            pattern = Regex("""^\s*第\s*[$NUM]{1,10}\s*[章节回篇集]"""),
        ),
        ChapterRule(
            id = "chapter-arabic",
            displayName = "第1章（阿拉伯数字）",
            pattern = Regex("""^\s*第\s*[0-9０-９]{1,6}\s*[章节回篇集]"""),
        ),
        ChapterRule(
            id = "chapter-cn",
            displayName = "第一章（中文数字）",
            pattern = Regex("""^\s*第\s*[〇零一二三四五六七八九十百千两]{1,8}\s*[章节回篇集]"""),
        ),
        ChapterRule(
            id = "volume",
            displayName = "卷X / 第X卷",
            pattern = Regex("""^\s*(卷\s*[$NUM]{1,6}|第\s*[$NUM]{1,6}\s*卷)"""),
        ),
        ChapterRule(
            id = "special",
            displayName = "楔子 / 序章 / 番外",
            pattern = Regex("""^\s*(楔子|序章|序言|引子|尾声|终章|后记|番外|完本感言)"""),
            maxTitleLength = 24,
        ),
        ChapterRule(
            id = "numbered-line",
            displayName = "1. 标题（纯数字编号）",
            pattern = Regex("""^\s*[0-9]{1,4}\s*[.、·]\s*\S"""),
            maxTitleLength = 40,
        ),
    )

    fun byId(id: String): ChapterRule? = DEFAULT.firstOrNull { it.id == id }

    /** 回退规则的标识：找不到章节标题时按固定字数切分。 */
    const val FALLBACK_ID = "fixed-size"

    /** 回退切分时每章的字符数。 */
    const val FALLBACK_CHARS_PER_CHAPTER = 3000
}
