package com.lektvo.reader.data.source

/**
 * 正文清洗（任务 3.6）。
 *
 * 抓来的正文夹着导航、广告和站点尾巴。这里只做**文本层**的确定性处理：
 * 不去猜哪一段是"广告"，只用固定的行级模式，规则可复现、失败可复现。
 * 段落合并与缩进交给阅读器的 `DisplayText`，不在这里重复实现。
 */
object ContentCleaner {

    /** 整行丢弃的模式：站点名、追更提示、盗版声明、裸链接。 */
    private val DROP_LINE_PATTERNS = listOf(
        Regex("""^\s*(www\.|https?://|m\.|wap\.)\S+\s*$""", RegexOption.IGNORE_CASE),
        Regex("""^\s*[（(【\[]?(本章完|未完待续|请记住本站|手机版阅读|最新章节|返回目录|加入书签)[）)】\]]?\s*$"""),
        Regex("""^\s*请?收藏本站[:：]?\s*\S*\s*$"""),
        Regex("""^\s*(笔趣阁|新笔趣阁|顶点小说|八一中文网|燃文|书趣阁)\S*\s*$"""),
        // 「本章未完，请点击下一页继续阅读」这类整行提示：句子短且含固定词
        Regex("""^.{0,12}(本章未完|未完待续|请点击下一页|继续阅读|请记住本站|加入书签|返回目录).{0,24}$"""),
    )

    /** 行内尾巴：抓完正文后常见的「请记住本站域名」 */
    private val TAIL_PATTERNS = listOf(
        Regex("""[（(【\[]?(本章完|未完待续)[）)】\]]?\s*$"""),
        Regex("""\s*请记住(本站|本书)?(域名)?[:：]?\s*\S*\s*$"""),
    )

    private val BR_REGEX = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val BLOCK_END_REGEX = Regex("""</(p|div|h[1-6]|li|tr)>""", RegexOption.IGNORE_CASE)
    private val SCRIPT_TAG_REGEX = Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE)
    private val STYLE_TAG_REGEX = Regex("""<style[\s\S]*?</style>""", RegexOption.IGNORE_CASE)
    private val ANY_TAG_REGEX = Regex("""<[^>]+>""")

    /**
     * @param html 正文规则的抽取结果，可能是 html 也可能是纯文本
     */
    fun clean(html: String): String {
        if (html.isBlank()) return ""
        val text = if (html.contains('<')) toPlainText(html) else html
        return normalize(text)
    }

    fun toPlainText(html: String): String {
        val withBreaks = html
            .replace(BR_REGEX, "\n")
            .replace(BLOCK_END_REGEX, "\n")
        return withBreaks
            .replace(SCRIPT_TAG_REGEX, "")
            .replace(STYLE_TAG_REGEX, "")
            .replace(ANY_TAG_REGEX, "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
    }

    fun normalize(text: String): String {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val kept = mutableListOf<String>()
        for (raw in lines) {
            var line = raw.trim()
            if (line.isEmpty()) {
                // 连续空行折叠成单个空行（段落间距交给排版层）
                if (kept.isNotEmpty() && kept.last().isNotEmpty()) kept += ""
                continue
            }
            if (DROP_LINE_PATTERNS.any { it.matches(line) }) continue
            TAIL_PATTERNS.forEach { pattern -> line = line.replace(pattern, "") }
            line = line.trim()
            if (line.isEmpty()) continue
            kept += line
        }
        return kept.joinToString("\n").trim('\n')
    }

    /** 过短即判定抓取失败：宁可报错，也不要把「无内容」显示成空白页。 */
    fun tooShort(text: String, minChars: Int = 20): Boolean =
        text.count { !it.isWhitespace() } < minChars
}
