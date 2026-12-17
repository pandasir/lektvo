package com.lektvo.reader

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.reader.FlipMode
import com.lektvo.reader.ui.reader.ReaderScreen
import com.lektvo.reader.ui.reader.ReaderViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class ReaderScrollTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun draggingPastChapterStartReturnsToEndOfPreviousChapter() {
        val container = AppContainer(ui.activity.application)
        val settings = runBlocking { container.settings.readerSettings.first() }
        val firstChapter = "第一章 开始\n" + "这是一段用于验证滚动位置的正文。\n".repeat(160)
        val secondChapter = "第二章 继续\n短章正文"
        val chapters = listOf(firstChapter, secondChapter)
        val book = Book(
            id = UUID.randomUUID().toString(),
            title = "滚动回翻",
            author = null,
            sourceFileName = "滚动回翻.txt",
            encoding = TextEncoding.UTF8,
            totalChars = chapters.sumOf { it.length },
            chapterCount = chapters.size,
            createdAt = System.currentTimeMillis(),
            lastOpenedAt = null,
        )
        val showReader = mutableStateOf(true)
        try {
            runBlocking {
                val firstChapterBytes = firstChapter.toByteArray().size.toLong()
                container.files.sourceFile(book.id).apply {
                    parentFile?.mkdirs()
                    writeText(chapters.joinToString(""))
                }
                container.books.insertBook(book, listOf(
                    Chapter(book.id, 0, "第一章 开始", 0, firstChapterBytes, firstChapter.length),
                    Chapter(book.id, 1, "第二章 继续", firstChapterBytes, secondChapter.toByteArray().size.toLong(), secondChapter.length),
                ))
                container.settings.updateReaderSettings { it.copy(flipMode = FlipMode.SCROLL, pageInfo = true) }
                container.books.saveProgress(book.id, chapterOrdinal = 1, charOffset = 0)
            }
            val reader = ui.runOnUiThread {
                val factory = viewModelFactory { initializer { ReaderViewModel(container, book.id) } }
                ViewModelProvider(ui.activity, factory)[ReaderViewModel::class.java]
            }
            ui.setContent {
                if (showReader.value) {
                    ReaderScreen(viewModel = reader, onBack = {})
                }
            }
            ui.waitUntil(5_000) { reader.state.value.paginated != null }
            ui.onNodeWithText("第 2/2 章").assertExists()
            ui.onRoot().performTouchInput { swipeDown(startY = height * .25f, endY = height * .75f) }
            ui.waitUntil(5_000) {
                val state = reader.state.value
                state.chapterIndex == 0 && state.scrollSourceOffset in firstChapter.length / 2 until firstChapter.length
            }
            ui.onNodeWithText("第 1/2 章").assertExists()
        } finally {
            ui.runOnIdle {
                showReader.value = false
                ui.activity.viewModelStore.clear()
            }
            ui.waitForIdle()
            runBlocking {
                container.appScope.coroutineContext[Job]?.cancelAndJoin()
                container.books.delete(book.id)
                container.settings.updateReaderSettings { settings }
            }
            container.database.close()
        }
    }

    @Test
    fun draggingPastShortChapterEndAdvancesToNextChapter() {
        val container = AppContainer(ui.activity.application)
        val settings = runBlocking { container.settings.readerSettings.first() }
        val firstChapter = "第一章 开始\n短章正文"
        val secondChapter = "第二章 继续\n下一章正文"
        val chapters = listOf(firstChapter, secondChapter)
        val book = Book(
            id = UUID.randomUUID().toString(),
            title = "短章上滑翻章",
            author = null,
            sourceFileName = "短章上滑翻章.txt",
            encoding = TextEncoding.UTF8,
            totalChars = chapters.sumOf { it.length },
            chapterCount = chapters.size,
            createdAt = System.currentTimeMillis(),
            lastOpenedAt = null,
        )
        val showReader = mutableStateOf(true)
        try {
            runBlocking {
                val firstChapterBytes = firstChapter.toByteArray().size.toLong()
                container.files.sourceFile(book.id).apply {
                    parentFile?.mkdirs()
                    writeText(chapters.joinToString(""))
                }
                container.books.insertBook(book, listOf(
                    Chapter(book.id, 0, "第一章 开始", 0, firstChapterBytes, firstChapter.length),
                    Chapter(book.id, 1, "第二章 继续", firstChapterBytes, secondChapter.toByteArray().size.toLong(), secondChapter.length),
                ))
                container.settings.updateReaderSettings { it.copy(flipMode = FlipMode.SCROLL, pageInfo = true) }
                container.books.saveProgress(book.id, chapterOrdinal = 0, charOffset = 0)
            }
            val reader = ui.runOnUiThread {
                val factory = viewModelFactory { initializer { ReaderViewModel(container, book.id) } }
                ViewModelProvider(ui.activity, factory)[ReaderViewModel::class.java]
            }
            ui.setContent {
                if (showReader.value) {
                    ReaderScreen(viewModel = reader, onBack = {})
                }
            }
            ui.waitUntil(5_000) { reader.state.value.paginated != null }
            ui.onNodeWithText("第 1/2 章").assertExists()
            ui.onRoot().performTouchInput { swipeUp(startY = height * .75f, endY = height * .25f) }
            ui.waitUntil(5_000) { reader.state.value.chapterIndex == 1 }
            ui.onNodeWithText("第 2/2 章").assertExists()
        } finally {
            ui.runOnIdle {
                showReader.value = false
                ui.activity.viewModelStore.clear()
            }
            ui.waitForIdle()
            runBlocking {
                container.appScope.coroutineContext[Job]?.cancelAndJoin()
                container.books.delete(book.id)
                container.settings.updateReaderSettings { settings }
            }
            container.database.close()
        }
    }
}
