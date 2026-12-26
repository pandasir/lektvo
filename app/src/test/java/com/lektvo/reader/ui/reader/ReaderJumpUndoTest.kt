package com.lektvo.reader.ui.reader

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.AppContainer
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.reader.FlipMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReaderJumpUndoTest {

    private lateinit var container: AppContainer
    private val stores = mutableListOf<ViewModelStore>()
    private val createdBookIds = mutableListOf<String>()

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Default)
        container = AppContainer(ApplicationProvider.getApplicationContext())
        runBlocking {
            container.settings.updateReaderSettings { it.copy(flipMode = FlipMode.COVER) }
        }
    }

    @After
    fun tearDown() {
        stores.forEach { it.clear() }
        stores.clear()
        runBlocking {
            createdBookIds.forEach { container.books.delete(it) }
            container.appScope.coroutineContext[Job]?.cancelAndJoin()
        }
        container.database.close()
        Dispatchers.resetMain()
    }

    private fun createViewModel(bookId: String): ReaderViewModel {
        val store = ViewModelStore().also { stores += it }
        val factory = viewModelFactory { initializer { ReaderViewModel(container, bookId) } }
        return ViewModelProvider(store, factory)[ReaderViewModel::class.java]
    }

    private fun insertBook(chapterTexts: List<String>, titles: List<String>): String = runBlocking {
        val bookId = UUID.randomUUID().toString()
        createdBookIds += bookId
        container.files.sourceFile(bookId).apply {
            parentFile?.mkdirs()
            writeText(chapterTexts.joinToString(""))
        }
        var byteOffset = 0L
        val chapters = chapterTexts.mapIndexed { index, text ->
            val bytes = text.toByteArray().size.toLong()
            val chapter = Chapter(
                bookId = bookId,
                ordinal = index,
                title = titles[index],
                byteStart = byteOffset,
                byteLength = bytes,
                charCount = text.length,
            )
            byteOffset += bytes
            chapter
        }
        val book = Book(
            id = bookId,
            title = "跳章撤回测试书",
            author = null,
            sourceFileName = "$bookId.txt",
            encoding = TextEncoding.UTF8,
            totalChars = chapterTexts.sumOf { it.length },
            chapterCount = chapters.size,
            createdAt = System.currentTimeMillis(),
            lastOpenedAt = null,
        )
        container.books.insertBook(book, chapters)
        bookId
    }

    private suspend fun waitForCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(15)
        }
        assertTrue("等待状态变更超时", predicate())
    }

    @Test
    fun tocJumpRecordsFloatingUndoAndRestoresExactCharacterOffset() = runBlocking {
        val chapters = listOf(
            "第一章 初见\n" + "　　这是第一章用于制造多页内容的正文段落。\n".repeat(40),
            "第二章 远行\n" + "　　这是第二章的正文内容。\n".repeat(20),
            "第三章 归来\n" + "　　这是第三章的正文内容。\n".repeat(20),
        )
        val bookId = insertBook(chapters, listOf("第一章 初见", "第二章 远行", "第三章 归来"))
        val vm = createViewModel(bookId)
        vm.onViewport(width = 600, height = 500, density = 2f, scaledDensity = 2f)
        waitForCondition { vm.state.value.paginated != null && vm.state.value.pageCount >= 3 }

        assertTrue(vm.nextPage())
        assertTrue(vm.nextPage())
        val originalPage = vm.state.value.pageIndex
        val originalOffset = vm.state.value.pageSourceOffset
        assertTrue(originalOffset > 0)

        // 目录跳到第三章：记录悬浮撤回起点
        vm.jumpToChapter(2, recordUndo = true, showFloatingUndo = true, preserveOrigin = false)
        waitForCondition { vm.state.value.chapterIndex == 2 && vm.state.value.paginated != null }
        val origin = vm.state.value.jumpOrigin
        assertNotNull(origin)
        assertEquals(0, origin!!.chapterIndex)
        assertEquals(originalOffset, origin.sourceOffset)
        assertEquals("第一章 初见", origin.chapterTitle)
        assertTrue(origin.showFloatingUndo)

        // 自动淡出仅收起悬浮标志，不影响底栏保留的一步撤回
        vm.clearFloatingUndo()
        assertFalse(vm.state.value.jumpOrigin!!.showFloatingUndo)

        // 执行撤回：精确回到第一章原页与原字符偏移
        vm.undoJump()
        waitForCondition { vm.state.value.chapterIndex == 0 && vm.state.value.pageIndex == originalPage }
        assertEquals(originalOffset, vm.state.value.pageSourceOffset)
        assertNull(vm.state.value.jumpOrigin)
    }

    @Test
    fun consecutiveSliderJumpsPreserveInitialOriginAndManualFlipClearsIt() = runBlocking {
        val chapters = (1..5).map { idx ->
            "第${idx}章\n" + "　　第${idx}章正文内容用于验证连续滑块拖动。\n".repeat(25)
        }
        val bookId = insertBook(chapters, (1..5).map { "第${it}章" })
        val vm = createViewModel(bookId)
        vm.onViewport(width = 600, height = 500, density = 2f, scaledDensity = 2f)
        waitForCondition { vm.state.value.paginated != null && vm.state.value.pageCount >= 2 }

        assertTrue(vm.nextPage())
        val startOffset = vm.state.value.pageSourceOffset

        // 控制栏连续多次拖动滑块：必须保留首次起点（第 1 章 startOffset）
        vm.jumpToChapter(2, recordUndo = true, showFloatingUndo = false, preserveOrigin = true)
        waitForCondition { vm.state.value.chapterIndex == 2 && vm.state.value.paginated != null }
        vm.jumpToChapter(4, recordUndo = true, showFloatingUndo = false, preserveOrigin = true)
        waitForCondition { vm.state.value.chapterIndex == 4 && vm.state.value.paginated != null }

        val origin = vm.state.value.jumpOrigin
        assertNotNull(origin)
        assertEquals(0, origin!!.chapterIndex)
        assertEquals(startOffset, origin.sourceOffset)
        assertFalse(origin.showFloatingUndo)

        // 手动翻页后自动清空撤回入口
        assertTrue(vm.nextPage())
        assertNull(vm.state.value.jumpOrigin)
    }

    @Test
    fun singleChapterPageJumpSupportsUndo() = runBlocking {
        val singleChapter = listOf(
            "唯一章\n" + "　　单章长文测试段落，保证能够切出多页。\n".repeat(60),
        )
        val bookId = insertBook(singleChapter, listOf("唯一章"))
        val vm = createViewModel(bookId)
        vm.onViewport(width = 600, height = 500, density = 2f, scaledDensity = 2f)
        waitForCondition { vm.state.value.paginated != null && vm.state.value.pageCount >= 4 }

        assertTrue(vm.nextPage())
        val originPage = vm.state.value.pageIndex
        val originOffset = vm.state.value.pageSourceOffset

        val lastPage = vm.state.value.pageCount - 1
        vm.jumpToPage(lastPage, recordUndo = true, preserveOrigin = true)
        assertEquals(lastPage, vm.state.value.pageIndex)
        assertEquals(originOffset, vm.state.value.jumpOrigin?.sourceOffset)

        vm.undoJump()
        assertEquals(originPage, vm.state.value.pageIndex)
        assertEquals(originOffset, vm.state.value.pageSourceOffset)
        assertNull(vm.state.value.jumpOrigin)
    }
}
