package com.lektvo.reader.domain.memory

import com.lektvo.reader.domain.model.Chapter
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

fun chapterFingerprint(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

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
