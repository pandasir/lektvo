package com.lektvo.reader.domain.memory

import com.lektvo.reader.domain.model.Chapter
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/** UTF-16 offsets into the original chapter, with an exclusive end. */
data class TextRange(val start: Int, val end: Int) {
    init {
        require(start >= 0 && end > start)
    }

    fun before(offset: Int): TextRange? =
        if (offset > start) copy(end = minOf(end, offset)) else null

    fun contains(other: TextRange): Boolean = start <= other.start && end >= other.end

    fun merge(other: TextRange): TextRange? =
        if (end < other.start || other.end < start) null
        else TextRange(minOf(start, other.start), maxOf(end, other.end))
}

const val FIRST_READING_ROUND = 1

fun Chapter.memoryKey(): String = remoteUrl?.let { "url:$it" } ?: "txt:$byteStart"

private val HEX_DIGITS = "0123456789abcdef".toCharArray()

private fun ByteArray.toHexString(): String {
    val out = CharArray(size * 2)
    for (i in indices) {
        val v = this[i].toInt() and 0xFF
        out[i * 2] = HEX_DIGITS[v ushr 4]
        out[i * 2 + 1] = HEX_DIGITS[v and 0x0F]
    }
    return String(out)
}

fun chapterFingerprint(text: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    if (text.isEmpty()) return digest.digest().toHexString()
    val encoder = Charsets.UTF_8.newEncoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    val inBuf = CharBuffer.wrap(text)
    val outBytes = ByteArray(8192)
    val outBuf = ByteBuffer.wrap(outBytes)
    while (true) {
        val result = encoder.encode(inBuf, outBuf, true)
        if (outBuf.position() > 0) {
            digest.update(outBytes, 0, outBuf.position())
            outBuf.clear()
        }
        if (result.isUnderflow) break
    }
    while (true) {
        val result = encoder.flush(outBuf)
        if (outBuf.position() > 0) {
            digest.update(outBytes, 0, outBuf.position())
            outBuf.clear()
        }
        if (result.isUnderflow) break
    }
    return digest.digest().toHexString()
}

data class ChapterRevision(
    val bookId: String,
    val round: Int,
    val chapterKey: String,
    val fingerprint: String,
)

fun Chapter.revision(fingerprint: String, round: Int = FIRST_READING_ROUND) =
    ChapterRevision(bookId, round, memoryKey(), fingerprint)

fun Iterable<TextRange>.coalesce(): List<TextRange> {
    val merged = mutableListOf<TextRange>()
    for (range in sortedBy { it.start }) {
        val combined = merged.lastOrNull()?.merge(range)
        if (combined == null) merged.add(range) else merged[merged.lastIndex] = combined
    }
    return merged
}
