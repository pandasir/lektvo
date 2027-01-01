package com.lektvo.reader

import android.content.ContentResolver
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.reader.FlipMode
import com.lektvo.reader.domain.reader.ReaderTheme
import com.lektvo.reader.ui.reader.ReaderScreen
import com.lektvo.reader.ui.reader.ReaderViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class ReadingMemoryTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun txtClueReunitesInAirplaneMode() = reunionStory(remote = false, mode = FlipMode.NONE)
    @Test fun cachedClueReunitesInAirplaneMode() = reunionStory(remote = true, mode = FlipMode.NONE)
    @Test fun coverSelectionAndReunion() = reunionStory(remote = false, mode = FlipMode.COVER)
    @Test fun slideSelectionAndReunion() = reunionStory(remote = false, mode = FlipMode.SLIDE)
    @Test fun scrollSelectionAndReunion() = reunionStory(remote = false, mode = FlipMode.SCROLL)

    private fun reunionStory(remote: Boolean, mode: FlipMode) {
        val container = AppContainer(ui.activity.application)
        val resolver: ContentResolver = ui.activity.contentResolver
        val airplane = Settings.Global.getInt(resolver, Settings.Global.AIRPLANE_MODE_ON, 0)
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("requireAirplane") == "true") {
            assertEquals(1, airplane)
        }
        val oldSettings = runBlocking { container.settings.readerSettings.first() }
        val id = UUID.randomUUID().toString()
        val book = Book(id, "拾遗验收", null, "story.txt", TextEncoding.UTF8, 737 * 40, 738, 1, null,
            sourceId = if (remote) "test-source" else null, sourceBookUrl = if (remote) "https://example.invalid/book" else null)
        val story = (1..738).map { number ->
            when (number) {
                36 -> "他从怀中取出一枚残缺的玉佩，放在少年手中。\n少年道了一声谢。"
                738 -> "少年望着那枚玉佩，终于记起了当年的约定。"
                else -> "他们一路向着山里走去。"
            }
        }
        var bytes = 0L
        val chapters = story.mapIndexed { index, text ->
            val length = text.toByteArray().size.toLong()
            Chapter(id, index, "第 "+(index+1)+" 章", if (remote) -1 else bytes, if (remote) -1 else length, text.length,
                if (remote) "https://example.invalid/chapters/" + (index + 1) else null).also { bytes += length }
        }
        val showReader = mutableStateOf(true)
        try {
            runBlocking {
                container.books.insertBook(book, chapters)
                if (remote) {
                    for (index in listOf(35, 737)) assertTrue(container.chapterCache.write(id, chapters[index].remoteUrl!!, story[index]))
                } else {
                    container.files.sourceFile(id).apply { parentFile?.mkdirs(); writeText(story.joinToString("")) }
                }
                val theme = if (remote) ReaderTheme.NIGHT else ReaderTheme.PAPER
                container.settings.updateReaderSettings { it.copy(flipMode = mode, pageInfo = false, theme = theme) }
                container.books.saveProgress(id, 35, 0, chapters[35].remoteUrl)
            }
            val reader = ui.runOnUiThread {
                val factory = viewModelFactory { initializer { ReaderViewModel(container, id) } }
                ViewModelProvider(ui.activity, factory)[ReaderViewModel::class.java]
            }
            ui.setContent { if (showReader.value) ReaderScreen(reader, onBack = {}) }
            ui.waitUntil(15_000) { reader.state.value.paginated != null && reader.state.value.chapterIndex == 35 }
            ui.waitUntil(15_000) { runBlocking { container.database.readingMemoryDao().ranges(id, 1).isNotEmpty() } }
            val paginated = reader.state.value.paginated!!
            val display = paginated.displayText.displayOf(story[35].indexOf("玉佩"))
            val line = paginated.layout.getLineForOffset(display)
            val x = (if (mode == FlipMode.SCROLL) 0f else paginated.horizontalPaddingPx) +
                paginated.layout.getPrimaryHorizontal(display) + 2f
            val y = (if (mode == FlipMode.SCROLL) 0f else paginated.verticalPaddingPx) +
                (paginated.layout.getLineTop(line) + paginated.layout.getLineBottom(line)) / 2f
            ui.onNodeWithTag("Reader body").performTouchInput { longClick(Offset(x, y)) }
            val endDisplay = paginated.displayText.originalDisplayOf(story[35].indexOf("道"))!!
            val endLine = paginated.layout.getLineForOffset(endDisplay)
            val dragEndX = x - paginated.layout.getPrimaryHorizontal(display) + paginated.layout.getPrimaryHorizontal(endDisplay)
            val dragEndY = y + paginated.layout.getLineTop(endLine) - paginated.layout.getLineTop(line)
            ui.onNodeWithTag("Reader body").performTouchInput { swipe(Offset(x, y), Offset(dragEndX, dragEndY)) }
            assertEquals(35, reader.state.value.chapterIndex)
            ui.onNodeWithText("复制").performClick()
            val clip = ui.runOnIdle { ui.activity.getSystemService(android.content.ClipboardManager::class.java).primaryClip }
            assertTrue(clip?.getItemAt(0)?.text.toString().contains('\n'))
            // 复制后自动收起选区并给出“已复制”反馈，重新长按选中“玉佩”以测试留意与重逢
            ui.onNodeWithTag("Reader body").performTouchInput { longClick(Offset(x, y)) }
            ui.onNodeWithText("留意").performClick()
            ui.waitUntil(8_000) { ui.onAllNodes(androidx.compose.ui.test.hasText("留意此处")).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("关键词，用顿号分隔").performTextReplacement("玉佩")
            ui.onNodeWithText("猜想（选填）").performTextReplacement("也许和身世有关")
            ui.onNodeWithText("记下此处").performClick()
            ui.waitUntil(8_000) { runBlocking { container.database.readingMemoryDao().records(id, 1).size == 1 } }
            ui.runOnIdle { reader.jumpToChapter(737) }
            val stamp = hasContentDescription("本页留意 · 玉佩")
            try {
                ui.waitUntil(10_000) { ui.onAllNodes(stamp).fetchSemanticsNodes().isNotEmpty() }
            } catch (failure: Throwable) {
                val ranges = runBlocking { container.database.readingMemoryDao().ranges(id, 1) }
                val current = reader.state.value
                throw AssertionError("重逢印记缺失，当前章 "+current.chapterIndex+"，已读范围 "+ranges, failure)
            }
            ui.onNode(stamp).performClick()
            ui.onNodeWithText("玉佩 · 702 章前").assertExists()
            ui.onNodeWithText("也许和身世有关").assertExists()
            ui.onNodeWithText("回看原文").performClick()
            ui.waitUntil(8_000) { ui.onAllNodes(androidx.compose.ui.test.hasText("正在回看")).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(737, runBlocking { container.books.progress(id)?.chapterOrdinal })
            ui.onNodeWithText("回到第 738 章").performClick()
            ui.onNodeWithText("已经揭晓").performClick()
            ui.waitUntil(8_000) { runBlocking { container.database.readingMemoryDao().records(id, 1).single().archivedAt != null } }
            assertEquals(737, reader.state.value.chapterIndex)
            ui.activityRule.scenario.onActivity { reader.onStop() }
            ui.onNodeWithTag("Reader body").performTouchInput { click(Offset(width * .10f, height * .50f)) }
            ui.waitUntil(8_000) { reader.state.value.chapterIndex == 736 || (remote && reader.state.value.chapterError != null) }
        } finally {
            ui.runOnIdle { showReader.value = false; ui.activity.viewModelStore.clear() }
            runBlocking {
                container.appScope.coroutineContext[Job]?.cancelAndJoin()
                container.books.delete(id)
                container.settings.updateReaderSettings { oldSettings }
            }
            container.database.close()
        }
    }
}
