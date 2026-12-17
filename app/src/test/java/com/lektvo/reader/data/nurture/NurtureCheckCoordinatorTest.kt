package com.lektvo.reader.data.nurture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.BookFiles
import com.lektvo.reader.data.BookRepository
import com.lektvo.reader.data.SerialNurtureRepository
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.db.SourceEntity
import com.lektvo.reader.data.source.BookCacheManager
import com.lektvo.reader.data.source.BookSourceEngine
import com.lektvo.reader.data.source.ChapterCache
import com.lektvo.reader.data.source.HttpFetcher
import com.lektvo.reader.data.source.NetChapterSource
import com.lektvo.reader.data.source.RequestLimiter
import com.lektvo.reader.data.source.SourceImporter
import com.lektvo.reader.data.source.SourceRepository
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.nurture.NurturePlanStatus
import com.lektvo.reader.domain.nurture.NurtureTargetKind
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NurtureCheckCoordinatorTest {

    private class FakeNotifier(var permissionGranted: Boolean = true) : NurtureNotifier {
        val notified = mutableListOf<String>()
        val cancelled = mutableListOf<String>()
        override fun canNotify(): Boolean = permissionGranted
        override fun notifyReached(bookId: String, bookTitle: String, planRound: Int, accumulatedChapters: Int): Boolean {
            if (!permissionGranted) return false
            notified += "$bookId:$planRound"
            return true
        }
        override fun cancelForBook(bookId: String) {
            cancelled += bookId
        }
    }

    private class FakeScheduler : NurtureScheduler {
        var scheduled = false
        override fun schedulePeriodicCheck(intervalHours: Long) { scheduled = true }
        override fun cancelPeriodicCheck() { scheduled = false }
        override fun isScheduled(): Boolean = scheduled
    }

    private lateinit var server: MockWebServer
    private lateinit var db: LektvoDatabase
    private lateinit var books: BookRepository
    private lateinit var sources: SourceRepository
    private lateinit var nurture: SerialNurtureRepository
    private lateinit var notifier: FakeNotifier
    private lateinit var scheduler: FakeScheduler
    private lateinit var coordinator: NurtureCheckCoordinator
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val files = BookFiles(context)
        books = BookRepository(db, files)
        nurture = SerialNurtureRepository(db, books)
        val fetcher = HttpFetcher(HttpFetcher.defaultClient(), RequestLimiter(defaultIntervalMs = 0))
        sources = SourceRepository(db, SourceImporter(db.sourceDao()), fetcher)
        val engine = BookSourceEngine(fetcher)
        val cacheManager = BookCacheManager(books, sources, ChapterCache(files), NetChapterSource(books, sources, engine), engine, nurture)
        notifier = FakeNotifier()
        scheduler = FakeScheduler()
        coordinator = NurtureCheckCoordinator(books, sources, cacheManager, nurture, notifier, scheduler)
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
    }

    private suspend fun seedBook(bookId: String, sourceEnabled: Boolean = true): String {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val ruleJson = """{"bookSourceUrl":"$baseUrl","bookSourceName":"源","enabled":$sourceEnabled,"ruleToc":{"chapterList":"#toc li a","chapterName":"text","chapterUrl":"href"}}"""
        db.sourceDao().upsert(SourceEntity(baseUrl, "BOOK", "源", null, sourceEnabled, false, ruleJson, 1L))
        val chapters = listOf(
            Chapter(bookId, 0, "第1章", -1, -1, 1000, "$baseUrl/c1"),
            Chapter(bookId, 1, "第2章", -1, -1, 1000, "$baseUrl/c2"),
        )
        books.insertRemoteBook(
            Book(bookId, "测试书", "作者", "remote", TextEncoding.UTF8, 2000, 2, 1L, 1L, baseUrl, "$baseUrl/book", 0),
            chapters,
        )
        books.saveProgress(bookId, 0, 100, "$baseUrl/c1")
        return baseUrl
    }

    @Test
    fun concurrentManualAndScheduledChecksNotifyAtMostOncePerRound() = runTest {
        val baseUrl = seedBook("b1")
        nurture.startOrEditPlan("b1", NurtureTargetKind.CHAPTERS, 2L, reminderEnabled = true, now = 1000L)

        val html = """<html><body><ul id="toc">
            <li><a href="$baseUrl/c1">第1章</a></li>
            <li><a href="$baseUrl/c2">第2章</a></li>
            <li><a href="$baseUrl/c3">第3章</a></li>
        </ul></body></html>"""
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody(html)
        }

        val outcomes = listOf(
            async { coordinator.checkBook("b1", now = 2000L) },
            async { coordinator.checkBook("b1", now = 2001L) },
        ).awaitAll()

        assertEquals(1, outcomes.count { it == CheckOutcome.REACHED_NOTIFIED })
        assertEquals(listOf("b1:1"), notifier.notified)
        assertEquals(1, nurture.latestPlan("b1")?.notifyCount)
    }

    @Test
    fun deniedPermissionKeepsReachedStatusWithoutNotification() = runTest {
        val baseUrl = seedBook("b2")
        notifier.permissionGranted = false
        nurture.startOrEditPlan("b2", NurtureTargetKind.CHAPTERS, 2L, reminderEnabled = true, now = 1000L)

        val html = """<html><body><ul id="toc">
            <li><a href="$baseUrl/c1">第1章</a></li>
            <li><a href="$baseUrl/c2">第2章</a></li>
            <li><a href="$baseUrl/c3">第3章</a></li>
        </ul></body></html>"""
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody(html)
        }

        val outcome = coordinator.checkBook("b2", now = 2000L)
        assertEquals(CheckOutcome.REACHED_SILENT, outcome)
        assertTrue(notifier.notified.isEmpty())
        assertEquals(NurturePlanStatus.REACHED, nurture.latestPlan("b2")?.status)
    }

    @Test
    fun disabledSourceSkipsNetworkAndDeleteCancelsSchedulerAndData() = runTest {
        seedBook("b3", sourceEnabled = false)
        nurture.startOrEditPlan("b3", NurtureTargetKind.CHAPTERS, 5L, reminderEnabled = true, now = 1000L)
        coordinator.setScheduledCheckEnabled(true)
        assertTrue(scheduler.isScheduled())

        val outcome = coordinator.checkBook("b3", now = 2000L)
        assertEquals(CheckOutcome.SOURCE_DISABLED, outcome)
        assertEquals(0, server.requestCount)
        assertNotNull(nurture.latestPlan("b3")?.lastError)

        coordinator.onBookDeleted("b3")
        books.delete("b3")
        assertTrue("b3" in notifier.cancelled)
        assertNull(nurture.latestPlan("b3"))
        assertFalse(scheduler.isScheduled())
    }
}
