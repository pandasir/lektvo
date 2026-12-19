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
    if (from >= to) return 0L
    when (charset) {
        Charsets.UTF_8 -> {
            var bytes = 0L
            var i = from
            while (i < to) {
                val c = text[i]
                when {
                    c.code < 0x80 -> {
                        bytes += 1L
                        i++
                    }
                    c.code < 0x800 -> {
                        bytes += 2L
                        i++
                    }
                    c.isHighSurrogate() -> {
                        if (i + 1 < to && text[i + 1].isLowSurrogate()) {
                            bytes += 4L
                            i += 2
                        } else {
                            // 孤立代理项回退给标准库处理（UTF-8 替换为 '?' 占 1 字节）
                            return text.substring(from, to).toByteArray(charset).size.toLong()
                        }
                    }
                    c.isLowSurrogate() -> {
                        return text.substring(from, to).toByteArray(charset).size.toLong()
                    }
                    else -> {
                        bytes += 3L
                        i++
                    }
                }
            }
            return bytes
        }
        Charsets.UTF_16LE, Charsets.UTF_16BE -> {
            var i = from
            while (i < to) {
                val c = text[i]
                if (c.isHighSurrogate()) {
                    if (i + 1 < to && text[i + 1].isLowSurrogate()) {
                        i += 2
                        continue
                    }
                    return text.substring(from, to).toByteArray(charset).size.toLong()
                }
                if (c.isLowSurrogate()) {
                    return text.substring(from, to).toByteArray(charset).size.toLong()
                }
                i++
            }
            return (to - from) * 2L
        }
        else -> return text.substring(from, to).toByteArray(charset).size.toLong()
    }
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

    /** 原始长整型动态数组，避免数万章多规则匹配时产生十余万个装箱 `java.lang.Long`。 */
    private class LongList(initialCapacity: Int = 64) {
        private var data = LongArray(initialCapacity)
        var size: Int = 0
            private set

        fun add(value: Long) {
            if (size == data.size) {
                data = data.copyOf(data.size * 2)
            }
            data[size++] = value
        }

        fun toLongArray(): LongArray = data.copyOf(size)
    }

    private class Acc(val rule: ChapterRule) {
        var hits = 0
        var lastChar = -1L
        var gapSum = 0L
        var overflow = false
        val positions = LongList()

        fun averageGap(): Double = if (hits > 1) gapSum.toDouble() / (hits - 1) else 0.0
    }

    private class FirstPass(val stats: LinkedHashMap<String, Acc>, val totalBytes: Long)

    private fun scanRules(input: InputStream, encoding: TextEncoding, charset: Charset): FirstPass {
        val stats = LinkedHashMap<String, Acc>()
        rules.forEach { stats[it.id] = Acc(it) }
        val accList = stats.values.toTypedArray()
        val maxRuleTitleLen = rules.maxOfOrNull { it.maxTitleLength } ?: 0
        var streamChars = 0L

        val totalBytes = readChunks(input, encoding, charset) { text, _, _, _, chunkCharBase ->
            var i = 0
            while (true) {
                var end = text.indexOf('\n', i)
                if (end < 0) end = text.length
                var lineEnd = end
                if (lineEnd > i && text[lineEnd - 1] == '\r') lineEnd--

                // 先在原字符串上跳过 BOM 与首尾空白并检查长度上限，过滤掉 >85% 的长正文行，避免每行 substring+trim 分配
                var s = i
                while (s < lineEnd && text[s] == '\uFEFF') s++
                while (s < lineEnd && text[s].isWhitespace()) s++
                var e = lineEnd
                while (e > s && text[e - 1].isWhitespace()) e--
                val trimmedLen = e - s

                if (trimmedLen in 1..maxRuleTitleLen) {
                    val line = text.substring(s, e)
                    val pos = chunkCharBase + i
                    for (acc in accList) {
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
        var work = ByteArray(BLOCK_SIZE * 2)
        var carryLen = 0
        try {
            while (true) {
                if (work.size - carryLen < BLOCK_SIZE) {
                    val nextCap = maxOf(work.size * 2, carryLen + BLOCK_SIZE)
                    work = work.copyOf(nextCap)
                }
                val read = input.read(work, carryLen, BLOCK_SIZE)
                if (read <= 0) break
                val totalLen = carryLen + read

                if (totalLen > MAX_LINE_BYTES) {
                    // 极端单行文本：按编码字符边界安全切分，避免截断 UTF-16、UTF-8 或 GBK/GB18030 多字节序列
                    val safeCut = safeEmergencyCut(work, totalLen, encoding)
                    if (safeCut <= 0) {
                        carryLen = totalLen
                        continue
                    }
                    val text = String(work, 0, safeCut, charset)
                    consume(text, work, safeCut, byteBase, charBase)
                    charBase += text.length
                    byteBase += safeCut.toLong()
                    val rem = totalLen - safeCut
                    if (rem > 0) {
                        work.copyInto(work, destinationOffset = 0, startIndex = safeCut, endIndex = totalLen)
                    }
                    carryLen = rem
                    continue
                }

                val cut = findCut(work, totalLen, encoding)
                if (cut <= 0) {
                    carryLen = totalLen
                    continue
                }
                val text = String(work, 0, cut, charset)
                consume(text, work, cut, byteBase, charBase)
                charBase += text.length
                byteBase += cut.toLong()
                val rem = totalLen - cut
                if (rem > 0) {
                    work.copyInto(work, destinationOffset = 0, startIndex = cut, endIndex = totalLen)
                }
                carryLen = rem
            }
            if (carryLen > 0) {
                val text = String(work, 0, carryLen, charset)
                consume(text, work, carryLen, byteBase, charBase)
                byteBase += carryLen
            }
        } finally {
            runCatching { input.close() }
        }
        return byteBase
    }

    private fun safeEmergencyCut(bytes: ByteArray, length: Int, encoding: TextEncoding): Int = when (encoding) {
        TextEncoding.UTF16LE -> {
            var cut = length and 1.inv()
            if (cut >= 2) {
                val codeUnit = ((bytes[cut - 1].toInt() and 0xFF) shl 8) or (bytes[cut - 2].toInt() and 0xFF)
                if (codeUnit in 0xD800..0xDBFF) cut -= 2
            }
            cut
        }

        TextEncoding.UTF16BE -> {
            var cut = length and 1.inv()
            if (cut >= 2) {
                val codeUnit = ((bytes[cut - 2].toInt() and 0xFF) shl 8) or (bytes[cut - 1].toInt() and 0xFF)
                if (codeUnit in 0xD800..0xDBFF) cut -= 2
            }
            cut
        }

        TextEncoding.UTF8, TextEncoding.UTF8_BOM -> {
            var cut = length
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
                    cut = length
                }
            }
            cut
        }

        TextEncoding.GBK, TextEncoding.GB18030 -> safeGbCut(bytes, length, isGb18030 = encoding == TextEncoding.GB18030)
    }

    /**
     * GBK / GB18030 安全切分点：
     * - 0x00..0x2F、0x3A..0x3F、0x7F 绝不会作为 GBK 双字节或 GB18030 四字节的后续字节，其后必为字符边界；
     * - 若整段无此类同步字节，则缓冲区起点 `0` 本身必为上一轮切分留下的字符边界；
     * - 从最近同步点正向扫描至 `length`，若末尾存在未闭合的 2 字节或 4 字节序列则回退到该序列首字节。
     */
    private fun safeGbCut(bytes: ByteArray, length: Int, isGb18030: Boolean): Int {
        var sync = 0
        for (i in (length - 1) downTo 0) {
            val b = bytes[i].toInt() and 0xFF
            if (b <= 0x2F || b in 0x3A..0x3F || b == 0x7F) {
                sync = i + 1
                break
            }
        }
        var pos = sync
        while (pos < length) {
            val b1 = bytes[pos].toInt() and 0xFF
            if (b1 < 0x80) {
                pos += 1
                continue
            }
            if (b1 in 0x81..0xFE) {
                if (pos + 1 >= length) return pos
                val b2 = bytes[pos + 1].toInt() and 0xFF
                if (b2 in 0x40..0x7E || b2 in 0x80..0xFE) {
                    pos += 2
                    continue
                }
                if (isGb18030 && b2 in 0x30..0x39) {
                    if (pos + 2 >= length) return pos
                    val b3 = bytes[pos + 2].toInt() and 0xFF
                    if (b3 !in 0x81..0xFE) {
                        pos += 1
                        continue
                    }
                    if (pos + 3 >= length) return pos
                    val b4 = bytes[pos + 3].toInt() and 0xFF
                    if (b4 in 0x30..0x39) {
                        pos += 4
                        continue
                    }
                }
            }
            pos += 1
        }
        return length
    }

    private fun findCut(bytes: ByteArray, length: Int, encoding: TextEncoding): Int = when (encoding) {
        TextEncoding.UTF16LE -> {
            var cut = -1
            var i = 0
            while (i + 1 < length) {
                if (bytes[i] == 0x0A.toByte() && bytes[i + 1] == 0x00.toByte()) cut = i + 2
                i += 2
            }
            cut
        }

        TextEncoding.UTF16BE -> {
            var cut = -1
            var i = 0
            while (i + 1 < length) {
                if (bytes[i] == 0x00.toByte() && bytes[i + 1] == 0x0A.toByte()) cut = i + 2
                i += 2
            }
            cut
        }

        else -> {
            var cut = -1
            for (i in (length - 1) downTo 0) {
                if (bytes[i] == 0x0A.toByte()) {
                    cut = i + 1
                    break
                }
            }
            cut
        }
    }
}