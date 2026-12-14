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

    /** 目录补出的标题只占显示空间，原文与进度仍从零开始。 */
    fun withHeading(title: String): DisplayText {
        val prefix = title.trim() + "\n"
        return DisplayText(prefix + text, IntArray(prefix.length) + sourceIndex)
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
            val lines = normalized.split('\n')
            val effectiveIndent = indentChars.coerceIn(0, 4)
            val initialCapacity = normalized.length + lines.size * (effectiveIndent + 1) + 16
            val builder = StringBuilder(initialCapacity)
            var mapping = IntArray(initialCapacity)
            var mapSize = 0
            fun appendMapping(sourceOffset: Int) {
                if (mapSize == mapping.size) {
                    mapping = mapping.copyOf(mapping.size * 2)
                }
                mapping[mapSize++] = sourceOffset
            }

            var sourceCursor = 0
            // 记录每行在原章中的起始下标
            val lineStarts = IntArray(lines.size)
            lines.forEachIndexed { index, line ->
                lineStarts[index] = sourceCursor
                sourceCursor += line.length
                sourceCursor += if (chapterText.startsWith("\r\n", sourceCursor)) 2 else 1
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
                    appendMapping(contentStart)
                }
                if (wroteAny || indentFirstParagraph) {
                    repeat(effectiveIndent) {
                        builder.append(INDENT_CHAR)
                        appendMapping(contentStart)
                    }
                }
                trimmed.forEachIndexed { offset, ch ->
                    builder.append(ch)
                    appendMapping(contentStart + offset)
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
