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
    private val generated: BooleanArray = BooleanArray(sourceIndex.size),
) {
    fun originalAt(index: Int): Int? =
        sourceIndex.getOrNull(index)?.takeUnless { generated[index] }

    fun prefix(end: Int) = DisplayText(text.substring(0, end), sourceIndex.copyOf(end), generated.copyOf(end))

    fun sourceOf(displayIndex: Int): Int =
        when {
            sourceIndex.isEmpty() -> 0
            displayIndex <= 0 -> 0
            displayIndex >= sourceIndex.size -> sourceIndex.last()
            else -> sourceIndex[displayIndex]
        }

    fun displayOf(sourceOffset: Int): Int {
        if (sourceIndex.isEmpty()) return 0
        var low = 0
        var high = sourceIndex.size
        while (low < high) {
            val middle = low + (high - low) / 2
            if (sourceIndex[middle] < sourceOffset) low = middle + 1 else high = middle
        }
        return low.coerceAtMost(sourceIndex.lastIndex)
    }

    fun originalDisplayOf(sourceOffset: Int): Int? {
        var index = displayOf(sourceOffset)
        while (index < text.length && sourceIndex[index] == sourceOffset) {
            if (!generated[index]) return index
            index++
        }
        return null
    }

    /** 目录补出的标题只占显示空间，原文与进度仍从零开始。 */
    fun withHeading(title: String): DisplayText {
        val prefix = title.trim() + "\n"
        val combined = IntArray(prefix.length + sourceIndex.size)
        sourceIndex.copyInto(combined, prefix.length)
        val decoration = BooleanArray(combined.size) { it < prefix.length }
        generated.copyInto(decoration, prefix.length)
        return DisplayText(prefix + text, combined, decoration)
    }

    companion object {
        const val INDENT_CHAR = '\u3000'

        fun from(
            chapterText: String,
            indentChars: Int = 2,
            /** false 时首段不补缩进：章节标题要居中，不能顶著两个全角空格 */
            indentFirstParagraph: Boolean = true,
            /** 非空时在产出超过该呈现字符数后提前停止扫描，供超长章节首屏前缀快排省去 90%+ 内存与扫描。 */
            maxDisplayChars: Int? = null,
        ): DisplayText {
            val effectiveIndent = indentChars.coerceIn(0, 4)
            val length = chapterText.length
            val fullEstimate = length + length / 8 + 16
            val initialCapacity = if (maxDisplayChars != null && maxDisplayChars > 0) {
                minOf(fullEstimate, maxDisplayChars + 256)
            } else {
                fullEstimate
            }
            val stopAfter = if (maxDisplayChars != null && maxDisplayChars > 0) maxDisplayChars + 2 else Int.MAX_VALUE
            val builder = StringBuilder(initialCapacity)
            var mapping = IntArray(initialCapacity)
            var generated = BooleanArray(initialCapacity)
            var mapSize = 0
            fun appendMapping(sourceOffset: Int, decoration: Boolean = false) {
                if (mapSize == mapping.size) {
                    mapping = mapping.copyOf(mapping.size * 2)
                    generated = generated.copyOf(mapping.size)
                }
                generated[mapSize] = decoration
                mapping[mapSize++] = sourceOffset
            }

            var wroteAny = false
            var cursor = 0
            while (cursor <= length && mapSize < stopAfter) {
                var lineEnd = cursor
                while (lineEnd < length && chapterText[lineEnd] != '\n' && chapterText[lineEnd] != '\r') {
                    lineEnd++
                }
                var start = cursor
                while (start < lineEnd && chapterText[start].isWhitespace()) start++
                var end = lineEnd
                while (end > start && chapterText[end - 1].isWhitespace()) end--

                if (start < end) {
                    if (wroteAny) {
                        builder.append('\n')
                        appendMapping(start, decoration = true)
                    }
                    if (wroteAny || indentFirstParagraph) {
                        repeat(effectiveIndent) {
                            builder.append(INDENT_CHAR)
                            appendMapping(start, decoration = true)
                        }
                    }
                    val remainingNeeded = (stopAfter - mapSize).coerceAtLeast(1)
                    val copyEnd = if (end - start > remainingNeeded) {
                        var cut = start + remainingNeeded
                        if (cut < end && chapterText[cut].isLowSurrogate()) cut++
                        cut
                    } else {
                        end
                    }
                    for (i in start until copyEnd) {
                        builder.append(chapterText[i])
                        appendMapping(i)
                    }
                    wroteAny = true
                }

                if (lineEnd >= length) break
                cursor = if (
                    chapterText[lineEnd] == '\r' &&
                    lineEnd + 1 < length &&
                    chapterText[lineEnd + 1] == '\n'
                ) {
                    lineEnd + 2
                } else {
                    lineEnd + 1
                }
            }

            return DisplayText(
                text = builder.toString(),
                sourceIndex = mapping.copyOf(mapSize),
                generated = generated.copyOf(mapSize),
            )
        }
    }
}
