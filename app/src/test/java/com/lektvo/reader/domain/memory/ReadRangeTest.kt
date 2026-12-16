package com.lektvo.reader.domain.memory

import com.lektvo.reader.domain.model.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadRangeTest {
    @Test
    fun combinesAdjacentAndOverlappingRangesWithoutFillingGaps() {
        val ranges = listOf(TextRange(20, 24), TextRange(8, 11), TextRange(0, 5), TextRange(5, 9))
        assertEquals(listOf(TextRange(0, 11), TextRange(20, 24)), ranges.coalesce())
    }

    @Test
    fun clipsAtSelectionStartEvenWhenWholePageHadBeenRead() {
        val page = TextRange(310, 700)
        assertEquals(TextRange(310, 582), page.before(582))
        assertNull(page.before(310))
        assertEquals(page, page.before(800))
    }

    @Test
    fun isolatesBooksRoundsSkippedChaptersAndTextRevisions() {
        val first = Chapter("b", 0, "甲", 0, 100, 100)
        val last = first.copy(ordinal = 2, byteStart = 200)
        val hash = chapterFingerprint("玉佩")
        val read = mapOf(first.revision(hash) to TextRange(0, 2), last.revision(hash) to TextRange(0, 1))
        assertNull(read[first.copy(ordinal = 1, byteStart = 100).revision(hash)])
        assertNull(read[first.copy(bookId = "another").revision(hash)])
        assertNull(read[first.revision(hash, round = 2)])
        assertNotEquals(hash, chapterFingerprint("玉簪"))
        assertNull(read[first.revision(chapterFingerprint("玉簪"))])
    }

    @Test
    fun remoteReorderingKeepsChapterIdentity() {
        val chapter = Chapter("b", 0, "甲", -1, -1, 2, "https://example.org/1")
        assertEquals(chapter.revision("hash"), chapter.copy(ordinal = 99).revision("hash"))
    }
}
