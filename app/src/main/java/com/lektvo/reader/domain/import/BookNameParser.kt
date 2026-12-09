package com.lektvo.reader.domain.import

/**
 * 从文件名推断书名与作者（任务 4.4）。
 *
 * 支持的形态，按优先级：
 *  `《书名》作者`  → title=书名, author=作者
 *  `书名 - 作者` / `书名-作者` → 按最后一个分隔符切
 *  `书名 作者`     → 按最后一个空格切（前提是作者片段不像句子）
 *  其余             → title=去掉扩展名的文件名, author=null
 *
 * 尾部形如 `【精校版】`、`(完结)`、`_v2` 的修饰会被剥掉，因为它们不属于书名。
 */
object BookNameParser {

    data class Parsed(val title: String, val author: String?)

    private val trailingDecorations = listOf(
        Regex("""\s*[【\[（(][^】\]）)]{0,12}[】\]）)]\s*$"""),
        Regex("""_\S{1,12}$"""),
        Regex("""\s*\d{4}[-年]\d{1,2}[-月]\d{1,2}日?\s*$"""),
    )

    private val suspiciousAuthorChars = Regex("""[，。！？、；：""''（）《》【】]""")

    fun parse(rawFileName: String): Parsed {
        var name = rawFileName.substringBeforeLast('.', rawFileName).trim()
        trailingDecorations.forEach { name = it.replace(name, "").trim() }
        if (name.isEmpty()) name = rawFileName.trim()

        // 《书名》作者
        val bracketed = Regex("""^《(.+?)》\s*(.*)$""").find(name)
        if (bracketed != null) {
            val title = bracketed.groupValues[1].trim()
            val author = bracketed.groupValues[2].trim().trim('-', '—', ' ', '_')
            if (title.isNotEmpty()) return Parsed(title, author.ifEmpty { null })
        }

        // 书名 - 作者 / 书名-作者
        val dash = Regex("""^(.+?)\s*[-—–]\s*([^-—–]{1,20})$""").find(name)
        if (dash != null) {
            val title = dash.groupValues[1].trim()
            val author = dash.groupValues[2].trim()
            if (title.isNotEmpty() && looksLikeAuthor(author)) return Parsed(title, author)
        }

        // 书名 作者
        val space = name.lastIndexOfAny(charArrayOf(' ', '　', '_'))
        if (space > 0) {
            val title = name.substring(0, space).trim()
            val author = name.substring(space + 1).trim()
            if (title.isNotEmpty() && looksLikeAuthor(author)) return Parsed(title, author)
        }

        return Parsed(name.ifEmpty { rawFileName }, null)
    }

    private fun looksLikeAuthor(candidate: String): Boolean =
        candidate.isNotEmpty() &&
            candidate.length <= 20 &&
            !suspiciousAuthorChars.containsMatchIn(candidate) &&
            candidate.any { it.isLetter() }
}
