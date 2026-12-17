package com.lektvo.reader.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.db.ReadRangeEntity
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.memory.FIRST_READING_ROUND
import com.lektvo.reader.domain.memory.memoryKey
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.nurture.NurturePlanStatus
import com.lektvo.reader.domain.nurture.NurtureProgressCalculator
import com.lektvo.reader.domain.nurture.NurtureTargetKind
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SerialNurtureRepositoryTest {

    private lateinit var db: LektvoDatabase
    private lateinit var books: BookRepository
    private lateinit var nurture: SerialNurtureRepository
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        books = BookRepository(db, BookFiles(context))
        nurture = SerialNurtureRepository(db, books)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedRemoteBook(bookId: String = "r1", chapterCount: Int = 25): List<Chapter> {
        val chapters = (0 until chapterCount).map { idx ->
            Chapter(
                bookId = bookId,
                ordinal = idx,
                title = "第${idx + 1}章",
                byteStart = -1,
                byteLength = -1,
                charCount = 1000,
                remoteUrl = "https://example.com/$bookId/$idx",
            )
        }
        val book = Book(
            id = bookId,
            title = "夜行记",
            author = "作者",
            sourceFileName = "remote",
            encoding = TextEncoding.UTF8,
            totalChars = chapterCount * 1000,
            chapterCount = chapterCount,
            createdAt = 1L,
            lastOpenedAt = 1L,
            sourceId = "https://example.com",
            sourceBookUrl = "https://example.com/$bookId",
            cachedChapters = chapterCount,
        )
        books.insertRemoteBook(book, chapters)
        return chapters
    }

    @Test
    fun chapterTargetEditReadAheadDismissAndNewRound() = runTest {
        val chapters = seedRemoteBook("r1", chapterCount = 24)
        // 当前读到第 1 章（ordinal = 0），后面还有 23 章未读
        books.saveProgress("r1", 0, 500, chapters[0].remoteUrl)

        val created = nurture.startOrEditPlan("r1", NurtureTargetKind.CHAPTERS, 50L, now = 1000L)
        assertEquals(NurturePlanStatus.ACTIVE, created.status)
        assertEquals(23, created.accumulatedChapters)
        assertEquals(27, created.remainingChapters())

        // 提前读完第 2~4 章（ordinal 1, 2, 3）
        for (i in 1..3) {
            db.readingMemoryDao().insertRange(
                ReadRangeEntity("r1", FIRST_READING_ROUND, chapters[i].memoryKey(), "fp$i", false, 0, 1000),
            )
        }
        val afterReadAhead = nurture.recalculate("r1", now = 2000L)!!
        assertEquals(20, afterReadAhead.accumulatedChapters)
        assertEquals(30, afterReadAhead.remainingChapters())

        // 修改目标为 20 章 -> 立即达标
        val editedToReached = nurture.startOrEditPlan("r1", NurtureTargetKind.CHAPTERS, 20L, now = 3000L)
        assertEquals(NurturePlanStatus.REACHED, editedToReached.status)

        // 修改目标为 30 章 -> 回到继续养着
        val editedBack = nurture.startOrEditPlan("r1", NurtureTargetKind.CHAPTERS, 30L, now = 4000L)
        assertEquals(NurturePlanStatus.ACTIVE, editedBack.status)

        // 解除计划：保留进度，计划变为 DISMISSED
        val dismissed = nurture.dismissPlan("r1", now = 5000L)!!
        assertEquals(NurturePlanStatus.DISMISSED, dismissed.status)
        assertNotNull(books.progress("r1"))

        // 开启新一轮：以当前进度（第 4 章，ordinal = 3）为新起点
        books.saveProgress("r1", 3, 1000, chapters[3].remoteUrl)
        val round2 = nurture.startNewRound("r1", NurtureTargetKind.CHAPTERS, 10L, now = 6000L)
        assertEquals(2, round2.planRound)
        assertEquals(3, round2.startOrdinal)
        assertEquals(20, round2.accumulatedChapters)
        assertEquals(NurturePlanStatus.REACHED, round2.status)
        assertEquals(2, nurture.plansForBook("r1").size)
    }

    @Test
    fun dateTargetReachesOnTargetDayWithoutNewChaptersAndReschedules() = runTest {
        val chapters = seedRemoteBook("r2", chapterCount = 5)
        books.saveProgress("r2", 4, 500, chapters[4].remoteUrl)

        val day0 = 1_700_000_000_000L
        val today = NurtureProgressCalculator.todayEpochDay(day0)
        val targetDay = today + 7

        val plan = nurture.startOrEditPlan("r2", NurtureTargetKind.DATE, targetDay, now = day0)
        assertEquals(NurturePlanStatus.ACTIVE, plan.status)

        // 到达目标日期，即使积攒为 0 也标记为已达标
        val day7 = day0 + 7 * 86_400_000L
        val due = nurture.recalculate("r2", now = day7)!!
        assertEquals(NurturePlanStatus.REACHED, due.status)

        // 改期到未来
        val rescheduled = nurture.startOrEditPlan("r2", NurtureTargetKind.DATE, targetDay + 7, now = day7)
        assertEquals(NurturePlanStatus.ACTIVE, rescheduled.status)
        assertFalse(rescheduled.isReached)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsLocalBookPlan() = runTest {
        val local = Book("l1", "本地书", null, "a.txt", TextEncoding.UTF8, 100, 1, 1L, 1L)
        books.insertBook(local, listOf(Chapter("l1", 0, "第一章", 0, 100, 100)))
        nurture.startOrEditPlan("l1", NurtureTargetKind.CHAPTERS, 10L)
    }
}
