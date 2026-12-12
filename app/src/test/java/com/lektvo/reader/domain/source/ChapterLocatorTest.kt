package com.lektvo.reader.domain.source

import com.lektvo.reader.domain.model.Chapter
import org.junit.Assert.assertEquals
import org.junit.Test

/** 任务 6.5：目录变化后进度不漂移。 */
class ChapterLocatorTest {

    private fun chapters(vararg pairs: Pair<String, String>): List<Chapter> =
        pairs.mapIndexed { index, (title, url) ->
            Chapter(
                bookId = "b",
                ordinal = index,
                title = title,
                byteStart = -1,
                byteLength = -1,
                charCount = 100,
                remoteUrl = url,
            )
        }

    @Test
    fun exactUrlWins() {
        val list = chapters("第一章" to "/1", "第二章" to "/2", "第三章" to "/3")
        // 序号被改了（保存时是 1），但地址还在
        assertEquals(1, ChapterLocator.locate(list, "/2", savedOrdinal = 0))
    }

    @Test
    fun insertedChaptersKeepPosition() {
        val before = chapters("第一章" to "/1", "第二章" to "/2", "第三章" to "/3")
        val savedIndex = 1
        val after = chapters(
            "序章" to "/0",
            "番外一" to "/x1",
            "番外二" to "/x2",
            "第一章" to "/1",
            "第二章" to "/2",
            "第三章" to "/3",
        )
        assertEquals(4, ChapterLocator.locate(after, before[savedIndex].remoteUrl, savedIndex, before[savedIndex].title))
    }

    @Test
    fun addressDriftFallsBackToTitleNearby() {
        val after = chapters("第一章" to "/1_2", "第二章" to "/2_2", "第三章" to "/3_2")
        assertEquals(1, ChapterLocator.locate(after, "/2", savedOrdinal = 1, savedTitle = "第二章"))
    }

    @Test
    fun titleOutsideDriftWindowIsIgnored() {
        val after = chapters(
            "甲" to "/a", "乙" to "/b", "丙" to "/c", "丁" to "/d",
        )
        // 标题在第 5 章，但保存序号是 0，超出 ±1 的窗口
        assertEquals(3, ChapterLocator.locate(after, "/gone", savedOrdinal = 3, savedTitle = "甲", maxTitleDrift = 1))
    }

    @Test
    fun everythingGoneClampsOrdinal() {
        val after = chapters("甲" to "/a", "乙" to "/b")
        assertEquals(1, ChapterLocator.locate(after, "/gone", savedOrdinal = 99))
        assertEquals(0, ChapterLocator.locate(emptyList(), "/gone", savedOrdinal = 3))
    }

    @Test
    fun localBookKeepsOrdinal() {
        val list = chapters("甲" to "/a", "乙" to "/b")
        assertEquals(0, ChapterLocator.locate(list, null, savedOrdinal = 0))
    }
}
