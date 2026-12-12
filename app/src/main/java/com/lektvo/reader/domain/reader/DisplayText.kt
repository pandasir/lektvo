package com.lektvo.reader.domain.reader

/**
 * 阅读器呈现用的文本（见 specs/reader-pagination「正文段落规范化」）。
 *
 * 规范化做三件事：合并连续空行、去掉段落自带缩进、为每段补全角首行缩进。
 *
 * [sourceIndex] 把「呈现下标」映射回「原章下标」，页与进度的字符位置一律以原章坐标记录，
 * 这样用户改缩进时阅读位置不会漂。
 */
class DisplayText(
    val text: String,
    val sourceIndex: IntArray,
) {
    fun sourceOf(displayIndex: Int): Int =
        when {
            sourceIndex.isEmpty() -> 0
            displayIndex <= 0 -> 0
            displayIndex >= sourceIndex.size -> sourceIndex.last()
            else -> sourceIndex[displayIndex]
        }

    fun displayOf(sourceOffset: Int): Int {
        if (sourceIndex.isEmpty()) return 0
        for (i in sourceIndex.indices) {
            if (sourceIndex[i] >= sourceOffset) return i
        }
        return text.length - 1
    }

    companion object {
        const val INDENT_CHAR = '\u3000'

        fun from(
            chapterText: String,
            indentChars: Int = 2,
            /** false 时首段不补缩进：章节标题要居中，不能顶著两个全角空格 */
            indentFirstParagraph: Boolean = true,
        ): DisplayText {
            val normalized = chapterText.replace("\r\n", "\n").replace('\r', '\n')
            val builder = StringBuilder(normalized.length + 64)
            val mapping = IntArray(normalized.length + 64)
            var mapSize = 0

            val lines = normalized.split('\n')
            var sourceCursor = 0
            // 记录每行在原章中的起始下标
            val lineStarts = IntArray(lines.size)
            lines.forEachIndexed { index, line ->
                lineStarts[index] = sourceCursor
                sourceCursor += line.length + 1
            }

            var wroteAny = false
            lines.forEachIndexed { index, raw ->
                val lineStart = lineStarts[index]
                val leading = raw.indexOfFirst { !it.isWhitespace() }
                if (leading < 0) return@forEachIndexed // 空段落：合并掉

                val trimmed = raw.trim()
                val contentStart = lineStart + leading

                if (wroteAny) {
                    builder.append('\n')
                    if (mapSize == mapping.size) Unit
                    if (mapSize < mapping.size) mapping[mapSize] = contentStart
                    mapSize++
                }
                if (wroteAny || indentFirstParagraph) {
                    repeat(indentChars.coerceIn(0, 4)) {
                        builder.append(INDENT_CHAR)
                        if (mapSize < mapping.size) mapping[mapSize] = contentStart
                        mapSize++
                    }
                }
                trimmed.forEachIndexed { offset, ch ->
                    builder.append(ch)
                    if (mapSize < mapping.size) mapping[mapSize] = contentStart + offset
                    mapSize++
                }
                wroteAny = true
            }

            return DisplayText(
                text = builder.toString(),
                sourceIndex = mapping.copyOf(mapSize),
            )
        }
    }
}
