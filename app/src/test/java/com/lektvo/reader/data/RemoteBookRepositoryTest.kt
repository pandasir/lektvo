package com.lektvo.reader.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.db.SourceEntity
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 任务 1.4：网络书入库、缓存计数与删除清理。
 *
 * 关键约束（specs/bookshelf「删除网络书时清理缓存」）：删书清缓存，但不删源；
 * 同源的另一本书不受影响。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RemoteBookRepositoryTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: LektvoDatabase
    private lateinit var files: BookFiles
    private lateinit var repo: BookRepository

    @Before
    fun setUp() {
        files = BookFiles(context).also { it.ensureRoots() }
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = BookRepository(db, files)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun remoteBook(id: String, url: String = "https://source.example") = Book(
        id = id,
        title = "网络书$id",
        author = "作者",
        sourceFileName = "",
        encoding = TextEncoding.UTF8,
        totalChars = 300,
        chapterCount = 3,
        createdAt = 1L,
        lastOpenedAt = null,
        sourceId = url,
        sourceBookUrl = "https://source.example/book/1",
    )

    private fun chapters(bookId: String) = (0..2).map { index ->
        Chapter(
            bookId = bookId,
            ordinal = index,
            title = "第${index + 1}章",
            byteStart = 0L,
            byteLength = 0L,
            charCount = 100,
            remoteUrl = "https://source.example/book/1/$index",
        )
    }

    private suspend fun seedSource(url: String = "https://source.example") {
        db.sourceDao().upsert(
            SourceEntity(
                url = url,
                kind = "BOOK",
                name = "示例源",
                groupName = null,
                enabled = true,
                needsScript = false,
                ruleJson = "{}",
                lastImportedAt = 1L,
            ),
        )
    }

    @Test
    fun insertRemoteBookStoresUrlInsteadOfByteOffsets() = runTest {
        seedSource()
        repo.insertRemoteBook(remoteBook("b1"), chapters("b1"))

        val stored = repo.chapters("b1")
        assertEquals(3, stored.size)
        assertEquals(-1L, stored[0].byteStart)
        assertEquals(-1L, stored[0].byteLength)
        assertEquals("https://source.example/book/1/0", stored[0].remoteUrl)

        val book = repo.find("b1")!!
        assertTrue(book.isRemote)
        assertEquals(0, book.cachedChapters)
    }

    @Test
    fun clearChapterCacheKeepsBookAndSource() = runTest {
        seedSource()
        repo.insertRemoteBook(remoteBook("b2"), chapters("b2"))

        val cacheDir = files.chaptersDir("b2").apply { mkdirs() }
        files.chapterCacheFile("b2", "abc").writeText("正文")
        repo.setCachedChapters("b2", 1)
        assertEquals(1, repo.find("b2")!!.cachedChapters)

        repo.clearChapterCache("b2")
        assertFalse(cacheDir.exists())
        assertEquals(0, repo.find("b2")!!.cachedChapters)
        assertEquals(3, repo.chapters("b2").size)
        assertEquals(1, db.sourceDao().count("BOOK"))
    }

    @Test
    fun cachedChapterUpdatesEstimatedTotal() = runTest {
        seedSource()
        val total = 2000
        val book = remoteBook("b-est").copy(chapterCount = total, totalChars = 0)
        val chapters = (0 until total).map { index ->
            Chapter(
                bookId = "b-est",
                ordinal = index,
                title = "第${index + 1}章",
                byteStart = -1,
                byteLength = -1,
                charCount = 0,
                remoteUrl = "https://source.example/book/1/$index",
            )
        }
        repo.insertRemoteBook(book, chapters)

        // 只缓存前 10 章，每章 500 字
        repeat(10) { index -> repo.recordChapterCached("b-est", index, 500) }

        val estimated = repo.find("b-est")!!.totalChars
        // 5000 已知 + 1990 未知 × 均值 500 = 1,000,000
        assertEquals(1_000_000, estimated)
        assertEquals(10, repo.find("b-est")!!.cachedChapters)

        // 进度落在这里：不能是 0%，也不可能是 100%
        repo.saveProgress("b-est", 5, 100, chapters[5].remoteUrl)
        val percent = repo.progress("b-est")!!.percent(estimated)
        assertTrue("百分比应在 (0,1) 之间，实际 $percent", percent > 0f && percent < 1f)

        // 缓存全本后收敛到真实字数
        (10 until total).forEach { index -> repo.recordChapterCached("b-est", index, 500) }
        assertEquals(1_000_000, repo.find("b-est")!!.totalChars)
        assertEquals(total, repo.find("b-est")!!.cachedChapters)
    }

    @Test
    fun deleteRemoteBookRemovesFilesButKeepsSourceAndSibling() = runTest {
        seedSource()
        repo.insertRemoteBook(remoteBook("b3"), chapters("b3"))
        repo.insertRemoteBook(remoteBook("b4"), chapters("b4"))
        files.chaptersDir("b3").mkdirs()
        files.chapterCacheFile("b3", "abc").writeText("正文")
        files.chaptersDir("b4").mkdirs()
        files.chapterCacheFile("b4", "def").writeText("正文")

        repo.delete("b3")

        assertNull(repo.find("b3"))
        assertFalse(files.bookDir("b3").exists())
        // 源不随书删除；同源的另一本书缓存完好
        assertEquals(1, db.sourceDao().count("BOOK"))
        assertTrue(files.chapterCacheFile("b4", "def").exists())
        assertEquals(3, repo.chapters("b4").size)
    }

    @Test
    fun applyTocUpdatesBookChapterCountAndTotals() = runTest {
        seedSource()
        repo.insertRemoteBook(remoteBook("b5").copy(chapterCount = 3, totalChars = 0), chapters("b5"))

        val expanded = (0..5).map { index ->
            Chapter(
                bookId = "b5",
                ordinal = index,
                title = "第${index + 1}章",
                byteStart = -1L,
                byteLength = -1L,
                charCount = if (index < 2) 500 else 0,
                remoteUrl = "https://source.example/book/1/$index",
            )
        }
        repo.applyToc("b5", expanded, characterHint = null, cachedChapters = 2)

        val updated = repo.find("b5")!!
        assertEquals(6, updated.chapterCount)
        assertEquals(2, updated.cachedChapters)
        assertEquals(3000, updated.totalChars)
    }

    @Test
    fun jumpingToUncachedRemoteChapterEstimatesNonZeroProgress() = runTest {
        seedSource()
        val total = 1646
        val book = remoteBook("b-jump").copy(chapterCount = total, totalChars = 0)
        val chapters = (0 until total).map { index ->
            Chapter(
                bookId = "b-jump",
                ordinal = index,
                title = "第${index + 1}章",
                byteStart = -1,
                byteLength = -1,
                charCount = 0,
                remoteUrl = "https://source.example/book/jump/$index",
            )
        }
        repo.insertRemoteBook(book, chapters)

        // 仅缓存前 3 章，每章 3200 字
        repeat(3) { index -> repo.recordChapterCached("b-jump", index, 3200) }
        val updatedBook = repo.find("b-jump")!!

        // 跳到第 278 章（ordinal 277，前序大多数章节尚未缓存）
        repo.saveProgress("b-jump", 277, 0, chapters[277].remoteUrl)
        val savedProgress = repo.progress("b-jump")!!
        val shelfPercent = com.lektvo.reader.domain.model.ShelfItem(updatedBook, savedProgress).percent
        assertTrue("远程书跳章百分比应接近 16.8%，实际 $shelfPercent", shelfPercent in 0.16f..0.18f)
    }
}
