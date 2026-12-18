package com.lektvo.reader.domain.chapter

import com.lektvo.reader.domain.encoding.TextEncoding
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CharsetDecoder
import java.nio.charset.CodingErrorAction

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

        val totalBytes = readChunks(input, encoding, charset) { text, _, _, _, chunkCharBase ->
            var i = 0
            while (true) {
                var end = text.indexOf('\n', i)
                if (end < 0) end = text.length
                var lineEnd = end
                if (lineEnd > i && text[lineEnd - 1] == '\r') lineEnd--
                val line = text.substring(i, lineEnd).trimStart('\uFEFF').trim()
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

    /** 在块内按需把「字符下标」换算成「全局字节偏移」，含替换字符时直接按原始字节解码定位避免漂移。 */
    private class ChunkCursor(
        val text: String,
        val chunkBytes: ByteArray,
        val chunkByteLength: Int,
        val chunkByteStart: Long,
        val charset: Charset,
    ) {
        private val chunkByteEnd = chunkByteStart + chunkByteLength
        private val hasReplacement = text.indexOf('\uFFFD') >= 0
        private var decoder: CharsetDecoder? = null
        private var inBuf: ByteBuffer? = null
        private var local = 0
        private var byteCursor = chunkByteStart

        fun byteAt(index: Int): Long {
            val clamped = index.coerceIn(local, text.length)
            if (clamped == text.length) {
                local = text.length
                byteCursor = chunkByteEnd
                return byteCursor
            }
            if (clamped > local) {
                if (hasReplacement) {
                    val dec = decoder ?: charset.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPLACE)
                        .onUnmappableCharacter(CodingErrorAction.REPLACE)
                        .also { decoder = it }
                    val buf = inBuf ?: ByteBuffer.wrap(chunkBytes, 0, chunkByteLength).also { inBuf = it }
                    val out = CharBuffer.allocate(clamped - local)
                    dec.decode(buf, out, true)
                    byteCursor = (chunkByteStart + buf.position().toLong()).coerceAtMost(chunkByteEnd)
                } else {
                    byteCursor = (byteCursor + encodeLen(text, local, clamped, charset)).coerceAtMost(chunkByteEnd)
                }
                local = clamped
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

        val totalBytes = readChunks(input, encoding, charset) { text, chunkBytes, chunkByteLen, chunkByteStart, chunkCharBase ->
            val cursor = ChunkCursor(text, chunkBytes, chunkByteLen, chunkByteStart, charset)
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
                    out += ScannedChapter(open, startByte, (targetByte - startByte).coerceAtLeast(0L), chars)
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
            out += ScannedChapter(open, startByte, (totalBytes - startByte).coerceAtLeast(0L), chars)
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

        val totalBytes = readChunks(input, encoding, charset) { text, chunkBytes, chunkByteLen, chunkByteStart, _ ->
            val cursor = ChunkCursor(text, chunkBytes, chunkByteLen, chunkByteStart, charset)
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
                        byteLength = (cutByte - startByte).coerceAtLeast(0L),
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
            out += ScannedChapter("第${index}节", startByte, (totalBytes - startByte).coerceAtLeast(0L), sinceStart)
        }
        return out
    }

    /** 目标位置一定落在行首，所以标题从该下标读到行尾即可。 */
    private fun titleAt(text: String, index: Int): String? {
        if (index < 0 || index >= text.length) return null
        val end = text.indexOf('\n', index).let { if (it < 0) text.length else it }
        return text.substring(index, end).trimStart('\uFEFF').trim().ifEmpty { null }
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
        consume: (text: String, chunkBytes: ByteArray, chunkByteLen: Int, chunkByteStart: Long, chunkCharBase: Long) -> Unit,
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
                    // 极端单行文本：按编码字符边界安全切分，避免截断 UTF-16 双字节或 UTF-8 多字节序列
                    val safeCut = safeEmergencyCut(all, encoding)
                    if (safeCut <= 0) {
                        carry = all
                        continue
                    }
                    val text = String(all, 0, safeCut, charset)
                    consume(text, all, safeCut, byteBase, charBase)
                    charBase += text.length
                    byteBase += safeCut.toLong()
                    carry = if (safeCut < all.size) all.copyOfRange(safeCut, all.size) else ByteArray(0)
                    continue
                }

                val cut = findCut(all, encoding)
                if (cut <= 0) {
                    carry = all
                    continue
                }
                val text = String(all, 0, cut, charset)
                consume(text, all, cut, byteBase, charBase)
                charBase += text.length
                byteBase += cut.toLong()
                carry = all.copyOfRange(cut, all.size)
            }
            if (carry.isNotEmpty()) {
                val text = String(carry, charset)
                consume(text, carry, carry.size, byteBase, charBase)
                byteBase += carry.size
            }
        } finally {
            runCatching { input.close() }
        }
        return byteBase
    }

    private fun safeEmergencyCut(bytes: ByteArray, encoding: TextEncoding): Int = when (encoding) {
        TextEncoding.UTF16LE -> {
            var cut = bytes.size and 1.inv()
            if (cut >= 2) {
                val codeUnit = ((bytes[cut - 1].toInt() and 0xFF) shl 8) or (bytes[cut - 2].toInt() and 0xFF)
                if (codeUnit in 0xD800..0xDBFF) cut -= 2
            }
            cut
        }

        TextEncoding.UTF16BE -> {
            var cut = bytes.size and 1.inv()
            if (cut >= 2) {
                val codeUnit = ((bytes[cut - 2].toInt() and 0xFF) shl 8) or (bytes[cut - 1].toInt() and 0xFF)
                if (codeUnit in 0xD800..0xDBFF) cut -= 2
            }
            cut
        }

        TextEncoding.UTF8, TextEncoding.UTF8_BOM -> {
            var cut = bytes.size
            // 若尾部是不完整的 UTF-8 多字节序列，回退到该序列起始字节之前
            var cont = 0
            while (cut > 0 && cont < 3 && (bytes[cut - 1].toInt() and 0xC0) == 0x80) {
                cut--
                cont++
            }
            if (cut > 0) {
                val lead = bytes[cut - 1].toInt() and 0xFF
                val expectedLen = when {
                    lead < 0x80 -> 1
                    (lead and 0xE0) == 0xC0 -> 2
                    (lead and 0xF0) == 0xE0 -> 3
                    (lead and 0xF8) == 0xF0 -> 4
                    else -> 1
                }
                if (cont + 1 < expectedLen) {
                    cut--
                } else {
                    cut = bytes.size
                }
            }
            cut
        }

        else -> bytes.size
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