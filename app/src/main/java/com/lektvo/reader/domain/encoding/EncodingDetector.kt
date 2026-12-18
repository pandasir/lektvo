package com.lektvo.reader.domain.encoding

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

enum class EncodingConfidence { HIGH, LOW }

data class EncodingCandidate(val encoding: TextEncoding, val score: Double)

data class EncodingDetection(
    val best: TextEncoding,
    val confidence: EncodingConfidence,
    val candidates: List<EncodingCandidate>,
)

/**
 * 编码识别（见 design.md D3）。
 *
 * 策略：BOM 优先 → 对固定候选集逐个试解码打分 → 最高分不足或与次高分过近则标记低置信。
 *
 * 之所以不对每个编码做严格解码后二选一，是因为「能不能解出常用汉字」才是中文小说的强信号：
 * UTF-8 字节被当作 GBK 解码时同样会得到成片的汉字，但会夹杂替换字符与控制字符，打分能把它们压下去。
 */
object EncodingDetector {

    /** 只嗅探前 64KB：编码是全文一致的，样本越大只是变慢。 */
    const val SAMPLE_LIMIT = 64 * 1024

    private const val HANZI_MIN_RATIO = 0.60
    private const val ASCII_MIN_RATIO = 0.90
    private const val LATIN_MAX_HANZI = 0.02
    private const val MIN_MARGIN = 0.05
    private const val STRICT_BONUS = 0.05
    private const val REPLACEMENT_PENALTY = 2.0
    private const val CONTROL_PENALTY = 1.0
    private const val NEWLINE_PENALTY = 0.5
    private const val WHITESPACE_PENALTY = 0.6
    private const val MIN_RELIABLE_SAMPLE = 256

    /** 分数相同时的偏好顺序：同一份文本能被多种编码「合法」解出时，UTF-8 最可能是原意。 */
    private val preference = mapOf(
        TextEncoding.UTF8 to 0,
        TextEncoding.UTF8_BOM to 1,
        TextEncoding.GBK to 2,
        TextEncoding.GB18030 to 3,
        TextEncoding.UTF16LE to 4,
        TextEncoding.UTF16BE to 5,
    )

    private fun rankOf(encoding: TextEncoding): Int = preference[encoding] ?: Int.MAX_VALUE

    fun detect(bytes: ByteArray, limit: Int = SAMPLE_LIMIT): EncodingDetection {
        val sample = if (bytes.size <= limit) bytes else bytes.copyOf(limit)
        val bom = bomOf(sample)
        if (bom != null) {
            return EncodingDetection(
                best = bom,
                confidence = EncodingConfidence.HIGH,
                candidates = listOf(EncodingCandidate(bom, 1.0)),
            )
        }
        val candidates = TextEncoding.entries
            .map { EncodingCandidate(it, score(sample, it)) }
            .sortedWith(
                compareByDescending<EncodingCandidate> { it.score }
                    .thenBy { rankOf(it.encoding) },
            )
        // 纯 ASCII：所有 ASCII 兼容编码解码结果一致，而 UTF-16 会把 "Ch" 之类双字节读成汉字，
        // 打分反而偏高。这种情况直接采信 UTF-8。
        if (sample.all { it >= 0 }) {
            return EncodingDetection(TextEncoding.UTF8, EncodingConfidence.HIGH, candidates)
        }
        val best = candidates.first()
        val runnerUp = candidates.getOrNull(1)
        val (hanziRatio, asciiRatio, wsRatio) = ratios(sample, best.encoding)
        val looksChinese = hanziRatio >= HANZI_MIN_RATIO
        val looksLatin = asciiRatio >= ASCII_MIN_RATIO && hanziRatio <= LATIN_MAX_HANZI && wsRatio >= 0.01
        val confidence = when {
            // 样本太短，任何判断都不值得采信
            sample.size < MIN_RELIABLE_SAMPLE -> EncodingConfidence.LOW
            // 既不像中文正文，也不像纯西文正文（典型是把 Latin-1 的欧洲语文误读成 GBK：
            // 单词被拆出零散的汉字，两种语言混在一起）——这种情况下必须提示用户
            !looksChinese && !looksLatin -> EncodingConfidence.LOW
            // 一个汉字都没有，说明样本不是中文正文（纯 ASCII / 空文件），交给用户决定
            best.score < HANZI_MIN_RATIO -> EncodingConfidence.LOW
            runnerUp == null -> EncodingConfidence.HIGH
            best.score - runnerUp.score >= MIN_MARGIN -> EncodingConfidence.HIGH
            // 分数过于接近：若偏好顺序已站在 best 这边，说明它至少不比对手可疑
            rankOf(best.encoding) <= rankOf(runnerUp.encoding) -> EncodingConfidence.HIGH
            else -> EncodingConfidence.LOW
        }
        return EncodingDetection(best.encoding, confidence, candidates)
    }

    /** 按指定编码解码全量字节，去掉开头的 BOM 字符。 */
    fun decodeAll(bytes: ByteArray, encoding: TextEncoding): String {
        val charset = Charset.forName(encoding.charsetName)
        val text = charset.decode(ByteBuffer.wrap(bytes)).toString()
        return stripBomChar(text)
    }

    fun bomOf(bytes: ByteArray): TextEncoding? {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            return TextEncoding.UTF8_BOM
        }
        if (bytes.size >= 2) {
            val b0 = bytes[0]
            val b1 = bytes[1]
            if (b0 == 0xFF.toByte() && b1 == 0xFE.toByte()) return TextEncoding.UTF16LE
            if (b0 == 0xFE.toByte() && b1 == 0xFF.toByte()) return TextEncoding.UTF16BE
        }
        return null
    }

    fun score(sample: ByteArray, encoding: TextEncoding): Double {
        val text = decodeLenient(sample, encoding)
        if (text.isEmpty()) return 0.0
        var expected = 0
        var replacement = 0
        var control = 0
        var whitespace = 0
        for (ch in text) {
            when {
                ch == '\uFFFD' -> replacement++
                ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t' -> whitespace++
                isHanzi(ch) -> expected++
                // 中文之外的书（英文/拉美文）同样是合法正文：可打印 ASCII、CJK 标点、拉丁重音字母
                ch in ' '..'~' -> expected++
                ch in '\u3000'..'\u303F' || ch in '\uFF00'..'\uFF65' -> expected++
                isControl(ch) -> control++
            }
        }
        val total = text.length.toDouble()
        val base = (expected + whitespace) / total -
            REPLACEMENT_PENALTY * (replacement / total) -
            CONTROL_PENALTY * (control / total)
        val bonus = if (strictlyDecodable(sample, encoding)) STRICT_BONUS else 0.0
        // 原始字节里有换行、解出来却没有换行，说明换行字节被当成了多字节字符的一部分（典型是
        // 把 UTF-8/GBK 文本误读成 UTF-16）。这是区分 UTF-16 假阳性的关键信号。
        val lostNewlines = sample.any { it == 0x0A.toByte() } && !text.contains('\n')
        // 同理：原文里空格占一定比例，解出来却几乎没有空白，说明空格字节被当成多字节字符吃掉了。
        // 这是把英文 ASCII 文本误判成 UTF-16 的典型特征。
        val lostWhitespace = sample.count { it == 0x20.toByte() } > sample.size * 0.02 &&
            whitespace / total < 0.005
        val newlinePenalty = if (lostNewlines) NEWLINE_PENALTY else 0.0
        val whitespacePenalty = if (lostWhitespace) WHITESPACE_PENALTY else 0.0
        return base + bonus - newlinePenalty - whitespacePenalty
    }

    /**
     * 解码后「可打印字符」的占比，用来判断一个文件到底是不是文本（任务 4.5 的二进制拦截）。
     * 与 [score] 解耦：score 负责「选哪个编码」，这里只回答「像不像文本」。
     */
    fun printableRatio(sample: ByteArray, encoding: TextEncoding): Double {
        val text = decodeLenient(sample, encoding)
        if (text.isEmpty()) return 0.0
        var printable = 0
        for (ch in text) {
            val ok = ch == '\n' || ch == '\r' || ch == '\t' || ch == '\uFEFF' ||
                ch in ' '..'~' ||
                isHanzi(ch) ||
                ch in '\u3000'..'\u303F' ||
                ch in '\u3040'..'\u30FF' || // 日文平假名/片假名
                ch in '\uAC00'..'\uD7AF' || // 韩文音节
                ch in '\u00A0'..'\u024F' || // 拉丁扩展（法/德/西/葡等）
                ch in '\u0370'..'\u03FF' || // 希腊字母
                ch in '\u0400'..'\u04FF' || // 西里尔字母
                ch in '\u2000'..'\u206F' || // 常规标点（引号/破折号/省略号）
                ch in '\uFF00'..'\uFF65'
            if (ok) printable++
        }
        return printable.toDouble() / text.length
    }

    /** 解码后的汉字 / 可打印 ASCII / 空白 三者占比。 */
    private fun ratios(sample: ByteArray, encoding: TextEncoding): Triple<Double, Double, Double> {
        val text = decodeLenient(sample, encoding)
        if (text.isEmpty()) return Triple(0.0, 0.0, 0.0)
        var hanzi = 0
        var ascii = 0
        var ws = 0
        for (ch in text) {
            when {
                isHanzi(ch) -> hanzi++
                ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t' -> ws++
                ch in ' '..'~' -> ascii++
            }
        }
        val total = text.length.toDouble()
        return Triple(hanzi / total, ascii / total, ws / total)
    }

    fun isHanzi(ch: Char): Boolean =
        ch in '\u4E00'..'\u9FFF' ||
            ch in '\u3400'..'\u4DBF' ||
            ch in '\uF900'..'\uFAFF'

    private fun isControl(ch: Char): Boolean =
        (ch < ' ' && ch != '\n' && ch != '\r' && ch != '\t') ||
            ch == '\u007F' ||
            ch in '\uE000'..'\uF8FF'

    private fun decodeLenient(sample: ByteArray, encoding: TextEncoding): String {
        val decoder = Charset.forName(encoding.charsetName).newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        val endOfInput = sample.size < SAMPLE_LIMIT
        val inBuf = ByteBuffer.wrap(sample)
        val outBuf = CharBuffer.allocate(sample.size + 4)
        val sb = StringBuilder(sample.size)
        while (true) {
            outBuf.clear()
            val result = decoder.decode(inBuf, outBuf, endOfInput)
            outBuf.flip()
            sb.append(outBuf)
            if (result.isUnderflow) break
        }
        if (endOfInput) {
            outBuf.clear()
            decoder.flush(outBuf)
            outBuf.flip()
            sb.append(outBuf)
        }
        return stripBomChar(sb.toString())
    }

    private fun strictlyDecodable(sample: ByteArray, encoding: TextEncoding): Boolean {
        return try {
            val decoder = Charset.forName(encoding.charsetName).newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            // 样本达到 64KB 截断上限时，忽略末尾可能被截断的半个多字节字符
            val endOfInput = sample.size < SAMPLE_LIMIT
            val inBuf = ByteBuffer.wrap(sample)
            val outBuf = CharBuffer.allocate(4096)
            while (true) {
                outBuf.clear()
                val result = decoder.decode(inBuf, outBuf, endOfInput)
                if (result.isMalformed || result.isUnmappable) return false
                if (result.isUnderflow) break
            }
            if (endOfInput) {
                outBuf.clear()
                val flushResult = decoder.flush(outBuf)
                if (flushResult.isMalformed || flushResult.isUnmappable) return false
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun stripBomChar(text: String): String =
        if (text.isNotEmpty() && text[0] == '\uFEFF') text.substring(1) else text
}
