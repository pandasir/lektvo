package com.lektvo.reader

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lektvo.reader.data.db.ReadingMemoryEntity
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.memory.TextRange
import com.lektvo.reader.domain.memory.chapterFingerprint
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.reader.FlipMode
import com.lektvo.reader.domain.reader.ReaderTheme
import com.lektvo.reader.domain.source.SourceBook
import com.lektvo.reader.ui.bookshelf.BookshelfScreen
import com.lektvo.reader.ui.bookshelf.BookshelfViewModel
import com.lektvo.reader.ui.common.BookDetails
import com.lektvo.reader.ui.common.LocalAppContainer
import com.lektvo.reader.ui.reader.ReaderScreen
import com.lektvo.reader.ui.reader.ReaderViewModel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class ReadingMemoryCompletionTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private lateinit var app: AppContainer
    private lateinit var originalSettings: com.lektvo.reader.domain.reader.ReaderSettings
    private val books = mutableSetOf<String>()
    private val sourceText = "山里藏着一枚玉佩，没人记得它的来历。"

    @Before fun prepare() {
        app = AppContainer(ui.activity.application)
        runBlocking {
            originalSettings = app.settings.readerSettings.first()
            app.settings.updateReaderSettings { it.copy(flipMode = FlipMode.NONE, pageInfo = false) }
        }
    }

    @After fun cleanup() {
        runBlocking {
            app.settings.updateReaderSettings { originalSettings }
            books.forEach { app.books.delete(it) }
        }
    }

    @Test fun previewCancelKeepsSelectionAndConfirmSavesItToShelf() {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = MockResponse().setBody(when (request.path) {
                    "/book" -> "<h1>试读样书</h1><a class='toc' href='/toc'>目录</a>"
                    "/toc" -> "<dl id='list'><dd><a href='/chapter'>第一章</a></dd>" +
                        "<dd><a href='/second'>第二章</a></dd></dl>"
                    "/chapter", "/second" -> "<main id='content'>" + ("<p>" + sourceText + "</p>").repeat(12) + "</main>"
                    else -> ""
                })
            }
            val sourceId = server.url("/memory-test").toString()
            runBlocking {
                val imported = app.sources.import("""[{"bookSourceUrl":"$sourceId","bookSourceName":"试读样源","enabled":true,"searchUrl":"/search?q={{key}}",
                    "ruleSearch":{"bookList":"a","name":"text","bookUrl":"href"},
                    "ruleBookInfo":{"name":"h1@text","tocUrl":"a.toc@href"},
                    "ruleToc":{"chapterList":"#list dd","chapterName":"a@text","chapterUrl":"a@href"},
                    "ruleContent":{"content":"#content@html"}}]""")
                assertEquals(imported.failureReasons.toString(), 1, imported.added)
                app.sources.setEnabled(sourceId, true)
            }
            try {
                val source = SourceBook(sourceId, "试读样书", null, server.url("/book").toString())
                val reader = reader("preview") { ReaderViewModel(app, source) }
                val opened = mutableStateOf<String?>(null)
                val formalReader = mutableStateOf<ReaderViewModel?>(null)
                ui.setContent {
                    androidx.compose.runtime.key(formalReader.value) {
                        ReaderScreen(formalReader.value ?: reader, onBack = {}, onPreviewAdded = { opened.value = it })
                    }
                }
                awaitLayout(reader)
                val bookId = reader.state.value.book!!.id.also(books::add)
                val original = reader.state.value.pageSourceOffset
                selectQuote(reader, "玉")
                press("留意")
                press("取消")
                await("复制")
                assertEquals(original, reader.state.value.pageSourceOffset)
                assertFalse(runBlocking { app.books.exists(bookId) })
                assertTrue(runBlocking { app.database.readingMemoryDao().ranges(bookId, 1).isEmpty() })
                press("留意")
                await("加入书架后保存拾遗")
                ui.onNode(hasText("加入书架") and hasAnyAncestor(isDialog())).performClick()
                await("留意此处")
                press("记下此处")
                ui.waitUntil(8_000) { opened.value == bookId }
                val saved = runBlocking { app.database.readingMemoryDao().records(bookId, 1).single() }
                assertEquals("玉", saved.anchor.excerpt)
                assertEquals(original, runBlocking { app.books.progress(bookId)?.charOffset })
                val formal = reader("prefetch") { ReaderViewModel(app, bookId) }
                ui.runOnUiThread { formalReader.value = formal }
                awaitLayout(formal)
                ui.runOnIdle { repeat((formal.state.value.pageCount - 2).coerceAtLeast(0)) { formal.nextPage() } }
                ui.waitUntil(10_000) { app.chapterCache.exists(bookId, server.url("/second").toString()) }
                assertEquals(0, formal.state.value.chapterIndex)
                assertEquals(setOf("url:" + server.url("/chapter")), history(bookId))
            } finally {
                runBlocking { app.sources.delete(sourceId) }
            }
        }
    }

    @Test fun foregroundAndVisibleReaderAreRequiredForHistory() {
        val chapters = seed(List(5) { sourceText }, "阅读范围")
        val id = chapters.first().bookId
        val reader = reader("visibility") { ReaderViewModel(app, id) }
        ui.setContent { ReaderScreen(reader, onBack = {}) }
        awaitLayout(reader)
        ui.waitUntil(10_000) { history(id).isNotEmpty() }
        ui.runOnIdle { reader.openSettings() }
        await("排版")
        ui.runOnIdle { reader.jumpToChapter(1) }
        awaitLayout(reader, 1)
        ui.mainClock.advanceTimeBy(1_500)
        assertEquals(setOf("txt:0"), history(id))
        ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        ui.runOnUiThread { reader.closeSettings(); reader.jumpToChapter(2) }
        Thread.sleep(1_000)
        assertEquals(setOf("txt:0"), history(id))
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        awaitLayout(reader, 2)
        ui.waitUntil(10_000) { history(id).size == 2 }
        ui.runOnIdle { reader.jumpToChapter(3); reader.jumpToChapter(4) }
        awaitLayout(reader, 4)
        ui.waitUntil(10_000) { history(id).size == 3 }
        assertEquals(setOf(0, 2, 4).map { "txt:" + chapters[it].byteStart }.toSet(), history(id))
    }

    @Test fun detailMemoryBookReturnsToFilteredListAndEditPersists() {
        val chapter = seed(listOf(sourceText), "详情拾遗").single()
        val id = chapter.bookId
        record(chapter, "note", "原眉批", "玉佩")
        record(chapter, "clue", "原猜想", "玉")
        ui.setContent {
            CompositionLocalProvider(LocalAppContainer provides app) {
                BookDetails(id, {}, {}, {}, {}, {}, {})
            }
        }
        press("拾遗册")
        ui.onNode(hasText("眉批") and hasClickAction()).performClick()
        await("原眉批")
        ui.onNodeWithText("原猜想").assertDoesNotExist()
        press("回看原文")
        await("正在回看")
        press("回到拾遗册")
        await("原眉批")
        ui.onNodeWithText("原猜想").assertDoesNotExist()
        press("编辑")
        ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("修改后的眉批")
        press("记下此处")
        await("修改后的眉批")
        ui.onNode(hasText("留意") and hasClickAction()).performClick()
        await("原猜想")
        press("已经揭晓")
        ui.onNode(hasText("已揭晓") and hasClickAction()).performClick()
        await("原猜想")
    }

    @Test fun readerReturnsToTheSameMemoryFilterAfterManuallyRelinkingATxtQuote() {
        val chapter = seed(listOf(sourceText), "重新定位").single()
        val id = chapter.bookId
        val clue = record(chapter, "clue", "重扫前的猜想", "玉佩")
        record(chapter, "note", "另一条眉批", "玉佩")
        val revised = "前言。玉佩，玉佩。"
        runBlocking {
            app.files.sourceFile(id).writeText(revised)
            app.books.replaceChapters(id, listOf(chapter.copy(byteLength = revised.toByteArray().size.toLong(), charCount = revised.length)), revised.length)
        }
        val reader = reader("relink") { ReaderViewModel(app, id) }
        ui.setContent { ReaderScreen(reader, onBack = {}) }
        awaitLayout(reader)
        ui.runOnIdle { reader.toggleControls() }
        press("更多")
        press("拾遗册")
        ui.onNode(hasText("留意") and hasClickAction()).performClick()
        await("重扫前的猜想")
        ui.onNodeWithText("另一条眉批").assertDoesNotExist()
        press("回看原文")
        await("待重新定位 · 原文或已读范围不可用")
        ui.onNodeWithText("重新关联").performScrollTo().performClick()
        ui.onNodeWithText("拾遗册").assertDoesNotExist()
        await("找到原文后长按选择要关联的文字")
        selectQuote(reader, "玉")
        press("关联这段原文")
        await("重扫前的猜想")
        ui.onNodeWithText("另一条眉批").assertDoesNotExist()
        assertEquals(revised.indexOf("玉"), runBlocking { app.readingMemory.find(id, clue.id)?.anchor?.start })
        press("回看原文")
        await("正在回看")
        press("回到第 1 章")
        await("重扫前的猜想")
    }

    @Test fun combinedMarginMarkKeepsBothCluesAndTheOriginalPagination() {
        val chapters = seed(listOf(sourceText, (sourceText + "\n").repeat(70)), "重逢合并")
        val id = chapters.first().bookId
        record(chapters[0], "clue", "第一条线索", "玉佩")
        record(chapters[0], "clue", "第二条线索", "山里")
        runBlocking { app.settings.updateReaderSettings { it.copy(theme = ReaderTheme.NIGHT) } }
        val reader = reader("combined") { ReaderViewModel(app, id) }
        ui.setContent { ReaderScreen(reader, onBack = {}) }
        awaitLayout(reader)
        ui.runOnIdle { reader.jumpToChapter(1) }
        awaitLayout(reader, 1)
        val stamp = hasContentDescription("本页留意", substring = true)
        ui.waitUntil(10_000) { ui.onAllNodes(stamp).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, ui.onAllNodes(stamp).fetchSemanticsNodes().size)
        val name = ui.onNode(stamp).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].joinToString()
        assertTrue(name.contains("玉佩") && name.contains("山里"))
        val original = reader.state.value.paginated!!
        val pageIndex = reader.state.value.pageIndex
        ui.onNode(stamp).performClick()
        await("第一条线索")
        await("第二条线索")
        press("关闭")
        assertSame(original, reader.state.value.paginated)
        assertEquals(pageIndex, reader.state.value.pageIndex)
        assertTrue(original.pages.zipWithNext().all { (left, right) -> left.endChar == right.startChar })
    }

    @Test fun reviewKeepsTheSavedPositionThroughBackgroundAndReaderRecreation() {
        val chapters = seed(listOf(sourceText, sourceText), "继续读")
        val id = chapters.first().bookId
        record(chapters.first(), "clue", "旧线索", "玉佩")
        runBlocking { app.books.saveProgress(id, 1, 4) }
        val original = reader("progress-original") { ReaderViewModel(app, id) }
        val active = mutableStateOf(original)
        ui.setContent { androidx.compose.runtime.key(active.value) { ReaderScreen(active.value, onBack = {}) } }
        awaitLayout(original, 1)
        val stamp = hasContentDescription("本页留意 · 玉佩")
        ui.waitUntil(10_000) { ui.onAllNodes(stamp).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(stamp).performClick()
        press("回看原文")
        await("正在回看")
        ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertEquals(1, runBlocking { app.books.progress(id)?.chapterOrdinal })
        assertEquals(4, runBlocking { app.books.progress(id)?.charOffset })
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        ui.onNodeWithContentDescription("更多操作").performClick()
        press("从这里继续读")
        awaitLayout(original, 0)
        assertEquals(sourceText.indexOf("玉佩"), runBlocking { app.books.progress(id)?.charOffset })
        ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        ui.runOnUiThread { ui.activity.viewModelStore.clear() }
        val reopened = reader("progress-reopened") { ReaderViewModel(app, id) }
        ui.runOnUiThread { active.value = reopened }
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        awaitLayout(reopened, 0)
        assertEquals(sourceText.indexOf("玉佩"), reopened.state.value.pageSourceOffset)
    }

    @Test fun cancelBatchDeleteThenRemoveOnlySelectedEdition() {
        val first = seed(listOf(sourceText), "同名版本").single()
        val second = seed(listOf(sourceText), "同名版本").single()
        record(first, "note", "第一版笔记", "玉佩")
        record(second, "note", "第二版笔记", "玉佩")
        val shelf = ui.runOnUiThread { BookshelfViewModel(app) }
        ui.setContent {
            CompositionLocalProvider(LocalAppContainer provides app) {
                BookshelfScreen(onOpenBook = {}, onImport = {}, onDetails = {}, viewModel = shelf)
            }
        }
        ui.runOnIdle {
            shelf.beginSelection(first.bookId)
            shelf.toggleSelection(second.bookId)
            shelf.requestDeleteSelected()
        }
        press("取消")
        assertTrue(runBlocking { app.books.exists(first.bookId) && app.books.exists(second.bookId) })
        ui.runOnIdle { shelf.beginSelection(first.bookId); shelf.requestDeleteSelected() }
        press("删除")
        ui.waitUntil(8_000) { runBlocking { !app.books.exists(first.bookId) } }
        assertTrue(runBlocking { app.database.readingMemoryDao().records(first.bookId, 1).isEmpty() })
        assertEquals("第二版笔记", runBlocking { app.database.readingMemoryDao().records(second.bookId, 1).single().note })
    }

    private fun selectQuote(reader: ReaderViewModel, word: String) {
        val page = reader.state.value.paginated!!
        val index = page.displayText.originalDisplayOf(page.chapter.sourceText.indexOf(word))!!
        val line = page.layout.getLineForOffset(index)
        val lineCenter = (page.layout.getLineTop(line) + page.layout.getLineBottom(line)) / 2f
        ui.onNodeWithTag("Reader body").performTouchInput {
            longClick(Offset(page.horizontalPaddingPx + page.layout.getPrimaryHorizontal(index) + 2f,
                page.verticalPaddingPx + lineCenter - page.pages[reader.state.value.pageIndex].top))
        }
    }

    private fun history(id: String) = runBlocking { app.database.readingMemoryDao().ranges(id, 1).map { it.chapterKey }.toSet() }

    private fun reader(key: String, create: () -> ReaderViewModel) = ui.runOnUiThread {
        val factory = viewModelFactory { initializer { create() } }
        ViewModelProvider(ui.activity, factory)[key, ReaderViewModel::class.java]
    }

    private fun awaitLayout(reader: ReaderViewModel, chapter: Int = 0) {
        ui.waitUntil(12_000) {
            val state = reader.state.value
            assertNull(state.chapterError, state.chapterError)
            state.chapterIndex == chapter && state.paginated != null
        }
    }

    private fun await(text: String) = ui.waitUntil(8_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun press(text: String) {
        await(text)
        ui.onNodeWithText(text).performClick()
    }

    private fun seed(texts: List<String>, title: String): List<Chapter> = runBlocking {
        val id = UUID.randomUUID().toString().also(books::add)
        var offset = 0L
        val chapters = texts.mapIndexed { index, text ->
            val bytes = text.toByteArray().size.toLong()
            Chapter(id, index, "第 " + (index + 1) + " 章", offset, bytes, text.length).also { offset += bytes }
        }
        app.files.sourceFile(id).apply { parentFile?.mkdirs(); writeText(texts.joinToString("")) }
        app.books.insertBook(Book(id, title, null, "test.txt", TextEncoding.UTF8, texts.sumOf { it.length }, texts.size, 1, null), chapters)
        chapters
    }

    private fun record(chapter: Chapter, kind: String, note: String, quote: String): ReadingMemoryEntity = runBlocking {
        val text = checkNotNull(app.readingMemory.loadLocal(chapter))
        val fingerprint = chapterFingerprint(text)
        val index = text.indexOf(quote)
        app.readingMemory.recordVisible(chapter, fingerprint, TextRange(0, text.length))
        val anchor = app.readingMemory.makeAnchor(chapter, fingerprint, text, TextRange(index, index + quote.length))
        val record = ReadingMemoryEntity(UUID.randomUUID().toString(), chapter.bookId, 1, anchor, kind, quote, "", note,
            kind == "clue", 1, null, 1, 1)
        app.readingMemory.save(record, editing = false)
        record
    }
}
