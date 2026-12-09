package com.lektvo.reader.domain.chapter

import com.lektvo.reader.domain.encoding.TextEncoding
import java.io.InputStream
import java.nio.charset.Charset

/**
 * 流式分章扫描（见 design.md D4）。
 *
 * 两遍遍历：
 *  1. 解码一遍，统计「每条规则命中多少行、平均间隔多少字符」，据此择优；
 *  2. 用选中规则的命中位置再走一遍，算出每章的字节偏移与字数。
 *
 * 之所以要两遍：字节偏移只有在目标位置确定后才有意义，而目标位置又要等择优结束。
 * 代价是多一次解码，换来的是不必把上百万个候选位置同时留在内存里。
 */
private fun encodeLen(text: String, from: Int, to: Int, charset: Charset): Long {
    if (from >= to) return 0
    return text.substring(from, to).toByteArray(charset).size.toLong()
}

class ChapterScanner(private val rules: List<ChapterRule> = ChapterRules.DEFAULT) {

    companion object {
        const val MIN_HITS = 8
        const val MIN_GAP_CHARS = 100.0
        const val MAX_GAP_CHARS = 200_000.0
        const val PROLOGUE_TITLE = "前言"

        /**
         * 单条规则最多记录多少个命中位置。只存位置不存标题，所以这个上限可以放得很宽：
         * 100MB / 4.3 万章的真实文件必须能过（早期设成 2 万会把整本书误判为"无标题"）。
         */
        private const val MAX_STORED_POSITIONS = 200_000
        private const val BLOCK_SIZE = 64 * 1024
        private const val MAX_LINE_BYTES = BLOCK_SIZE * 8

        private fun countContent(text: String, from: Int, to: Int): Int {
            var n = 0
            for (i in from until to) {
                val c = text[i]
                if (c != '\n' && c != '\r') n++
            }
            return n
        }

        private fun countNonWhitespace(text: String, from: Int, to: Int): Int {
            var n = 0
            for (i in from until to) {
                val c = text[i]
                if (!c.isWhitespace()) n++
            }
            return n
        }
    }

    fun scan(open: () -> InputStream, encoding: TextEncoding): ScanResult {
        val charset = Charset.forName(encoding.charsetName)
        val first = scanRules(open(), encoding, charset)
        val chosen = choose(first.stats)

        val chapters = if (chosen == null) {
            buildByFixedSize(open(), encoding, charset)
        } else {
            buildByPositions(open(), encoding, charset, chosen.positions.toLongArray())
        }

        return ScanResult(
            chapters = chapters,
            totalChars = chapters.sumOf { it.charCount },
            chosenRuleId = chosen?.rule?.id ?: ChapterRules.FALLBACK_ID,
            ruleStats = first.stats.values.map {
                RuleStat(it.rule.id, it.hits, it.averageGap())
            },
            usedFallback = chosen == null,
        )
    }

    // ---------------------------------------------------------------- pass 1

    private class Acc(val rule: ChapterRule) {
        var hits = 0
        var lastChar = -1L
        var gapSum = 0L
        var overflow = false
        val positions = ArrayList<Long>()

        fun averageGap(): Double = if (hits > 1) gapSum.toDouble() / (hits - 1) else 0.0
    }

    private class FirstPass(val stats: LinkedHashMap<String, Acc>, val totalBytes: Long)

    private fun scanRules(input: InputStream, encoding: TextEncoding, charset: Charset): FirstPass {
        val stats = LinkedHashMap<String, Acc>()
        rules.forEach { stats[it.id] = Acc(it) }
        var streamChars = 0L

        val totalBytes = readChunks(input, encoding, charset) { text, _, chunkCharBase ->
            var i = 0
            while (true) {
                var end = text.indexOf('\n', i)
                if (end < 0) end = text.length
                var lineEnd = end
                if (lineEnd > i && text[lineEnd - 1] == '\r') lineEnd--
                val line = text.substring(i, lineEnd).trim()
                if (line.isNotEmpty()) {
                    val pos = chunkCharBase + i
                    stats.values.forEach { acc ->
                        if (acc.rule.matches(line)) {
                            acc.hits++
                            if (acc.lastChar >= 0) acc.gapSum += pos - acc.lastChar
                            acc.lastChar = pos
                            if (acc.positions.size < MAX_STORED_POSITIONS) {
                                acc.positions.add(pos)
                            } else {
                                acc.overflow = true
                            }
                        }
                    }
                }
                if (end >= text.length) break
                i = end + 1
            }
            streamChars += text.length
        }
        return FirstPass(stats, totalBytes)
    }

    private fun choose(stats: LinkedHashMap<String, Acc>): Acc? {
        var best: Acc? = null
        stats.values.forEach { acc ->
            if (acc.hits < MIN_HITS || acc.overflow) return@forEach
            val gap = acc.averageGap()
            if (gap < MIN_GAP_CHARS || gap > MAX_GAP_CHARS) return@forEach
            val current = best
            if (current == null || acc.hits > current.hits) best = acc
        }
        return best
    }

    // ---------------------------------------------------------------- pass 2

    /** 在块内按需把「字符下标」换算成「全局字节偏移」，全程只顺序编码一次。 */
    private class ChunkCursor(
        val text: String,
        val chunkByteStart: Long,
        val charset: Charset,
    ) {
        private var local = 0
        private var byteCursor = chunkByteStart

        fun byteAt(index: Int): Long {
            if (index > local) {
                byteCursor += encodeLen(text, local, index, charset)
                local = index
            }
            return byteCursor
        }

        fun finish() {
            byteAt(text.length)
        }
    }

    private fun buildByPositions(
        input: InputStream,
        encoding: TextEncoding,
        charset: Charset,
        targets: LongArray,
    ): List<ScannedChapter> {
        val out = ArrayList<ScannedChapter>(targets.size + 1)
        var targetIndex = 0
        var title: String? = null
        var startByte = 0L
        var chars = 0
        var nonWhitespace = 0

        val totalBytes = readChunks(input, encoding, charset) { text, chunkByteStart, chunkCharBase ->
            val cursor = ChunkCursor(text, chunkByteStart, charset)
            var segmentStart = 0
            while (targetIndex < targets.size && targets[targetIndex] < chunkCharBase + text.length) {
                val localTarget = (targets[targetIndex] - chunkCharBase).toInt().coerceIn(segmentStart, text.length)
                chars += countContent(text, segmentStart, localTarget)
                nonWhitespace += countNonWhitespace(text, segmentStart, localTarget)
                val targetByte = cursor.byteAt(localTarget)

                val open = title
                if (open == null) {
                    // 第一个标题之前的非空白内容单独成章
                    if (nonWhitespace > 0 && targetByte > 0) {
                        out += ScannedChapter(PROLOGUE_TITLE, 0, targetByte, chars)
                    }
                } else if (chars > 0) {
                    out += ScannedChapter(open, startByte, targetByte - startByte, chars)
                }

                title = titleAt(text, localTarget) ?: "第${targetIndex + 1}章"
                startByte = targetByte
                chars = 0
                nonWhitespace = 0
                segmentStart = localTarget
                targetIndex++
            }
            chars += countContent(text, segmentStart, text.length)
            nonWhitespace += countNonWhitespace(text, segmentStart, text.length)
            cursor.finish()
        }

        val open = title
        if (open != null && chars > 0) {
            out += ScannedChapter(open, startByte, totalBytes - startByte, chars)
        }
        return out
    }

    private fun buildByFixedSize(
        input: InputStream,
        encoding: TextEncoding,
        charset: Charset,
    ): List<ScannedChapter> {
        val out = ArrayList<ScannedChapter>()
        var index = 0
        var startByte = 0L
        var sinceStart = 0

        val totalBytes = readChunks(input, encoding, charset) { text, chunkByteStart, _ ->
            val cursor = ChunkCursor(text, chunkByteStart, charset)
            var segmentStart = 0
            for (i in text.indices) {
                val ch = text[i]
                if (ch == '\n' || ch == '\r') continue
                sinceStart++
                if (sinceStart == ChapterRules.FALLBACK_CHARS_PER_CHAPTER) {
                    val cut = i + 1
                    val cutByte = cursor.byteAt(cut)
                    index++
                    out += ScannedChapter(
                        title = "第${index}节",
                        byteStart = startByte,
                        byteLength = cutByte - startByte,
                        charCount = sinceStart,
                    )
                    startByte = cutByte
                    sinceStart = 0
                    segmentStart = cut
                }
            }
            cursor.finish()
        }

        if (sinceStart > 0) {
            index++
            out += ScannedChapter("第${index}节", startByte, totalBytes - startByte, sinceStart)
        }
        return out
    }

    /** 目标位置一定落在行首，所以标题从该下标读到行尾即可。 */
    private fun titleAt(text: String, index: Int): String? {
        if (index < 0 || index >= text.length) return null
        val end = text.indexOf('\n', index).let { if (it < 0) text.length else it }
        return text.substring(index, end).trim().ifEmpty { null }
    }

    // ---------------------------------------------------------------- chunking

    /**
     * 按行边界切块后增量解码。
     *
     * 切点永远落在换行符之后，因此每个块都是字符对齐的，块内字符回编码得到的字节数能
     * 精确累加成全局字节偏移（见 design.md D4）。
     */
    private inline fun readChunks(
        input: InputStream,
        encoding: TextEncoding,
        charset: Charset,
        consume: (text: String, chunkByteStart: Long, chunkCharBase: Long) -> Unit,
    ): Long {
        var byteBase = 0L
        var charBase = 0L
        var carry = ByteArray(0)
        val buffer = ByteArray(BLOCK_SIZE)
        try {
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                val all = ByteArray(carry.size + read)
                carry.copyInto(all, 0)
                buffer.copyInto(all, carry.size, 0, read)

                if (all.size > MAX_LINE_BYTES) {
                    // 极端单行文本：放弃按行切分，整块处理
                    val text = String(all, charset)
                    consume(text, byteBase, charBase)
                    charBase += text.length
                    byteBase += all.size
                    carry = ByteArray(0)
                    continue
                }

                val cut = findCut(all, encoding)
                if (cut <= 0) {
                    carry = all
                    continue
                }
                val text = String(all, 0, cut, charset)
                consume(text, byteBase, charBase)
                charBase += text.length
                byteBase += cut.toLong()
                carry = all.copyOfRange(cut, all.size)
            }
            if (carry.isNotEmpty()) {
                val text = String(carry, charset)
                consume(text, byteBase, charBase)
                byteBase += carry.size
            }
        } finally {
            runCatching { input.close() }
        }
        return byteBase
    }

    private fun findCut(bytes: ByteArray, encoding: TextEncoding): Int = when (encoding) {
        TextEncoding.UTF16LE -> {
            var cut = -1
            var i = 0
            while (i + 1 < bytes.size) {
                if (bytes[i] == 0x0A.toByte() && bytes[i + 1] == 0x00.toByte()) cut = i + 2
                i += 2
            }
            cut
        }

        TextEncoding.UTF16BE -> {
            var cut = -1
            var i = 0
            while (i + 1 < bytes.size) {
                if (bytes[i] == 0x00.toByte() && bytes[i + 1] == 0x0A.toByte()) cut = i + 2
                i += 2
            }
            cut
        }

        else -> {
            var cut = -1
            for (i in bytes.indices.reversed()) {
                if (bytes[i] == 0x0A.toByte()) {
                    cut = i + 1
                    break
                }
            }
            cut
        }
    }
}