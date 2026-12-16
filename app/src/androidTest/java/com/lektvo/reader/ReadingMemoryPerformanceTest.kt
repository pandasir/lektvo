package com.lektvo.reader

import android.graphics.Typeface
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.memory.TextRange
import com.lektvo.reader.domain.memory.chapterFingerprint
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.reader.PaginationEngine
import com.lektvo.reader.domain.reader.ReaderSettings
import com.lektvo.reader.domain.reader.FlipMode
import com.lektvo.reader.ui.reader.ReaderScreen
import com.lektvo.reader.ui.reader.ReaderViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import java.util.UUID

class ReadingMemoryPerformanceTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun localRecallAndPaginationOver100MiB(): Unit = runBlocking {
        val app = AppContainer(ApplicationProvider.getApplicationContext())
        val id = UUID.randomUUID().toString()
        val paragraph = "山间云雾散开。".repeat(100) + "\n"
        val body = paragraph.repeat(143).take(99_995) + "玉佩旧事。"
        assertEquals(100_000, body.length)
        val bytes = body.toByteArray()
        val total = 350
        val book = Book(id, "大文本验证", null, "large.txt", TextEncoding.UTF8, total * body.length, total, 1, null)
        val chapters = List(total) { index ->
            Chapter(id, index, "第 " + (index + 1) + " 章", index * bytes.size.toLong(), bytes.size.toLong(), body.length)
        }
        val file = app.files.sourceFile(id)
        val previousSettings = app.settings.readerSettings.first()
        val memoryInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memoryInfo)
        val baseline = memoryInfo.totalPss
        var peak = baseline
        val sampler = launch(Dispatchers.Default) {
            val sample = Debug.MemoryInfo()
            while (true) {
                Debug.getMemoryInfo(sample)
                peak = maxOf(peak, sample.totalPss)
                delay(30)
            }
        }
        try {
            file.parentFile?.mkdirs()
            file.outputStream().use { output -> repeat(total) { output.write(bytes) } }
            assertTrue(file.length() >= 100 * 1024 * 1024)
            app.books.insertBook(book, chapters)
            val finger = chapterFingerprint(body)
            for (chapter in chapters) app.readingMemory.recordVisible(chapter, finger, TextRange(0, body.length))
            val started = SystemClock.elapsedRealtime()
            val first = app.readingMemory.search(chapters.last(), 0, "玉佩").first { it.matches.isNotEmpty() }
            val firstMs = SystemClock.elapsedRealtime() - started
            assertEquals(total - 2, first.matches.first().chapter.ordinal)
            val search = launch(Dispatchers.Default) {
                app.readingMemory.search(chapters.last(), 0, "从未出现的词").collect()
            }
            delay(12)
            val cancelStarted = SystemClock.elapsedRealtime()
            search.cancelAndJoin()
            val cancelMs = SystemClock.elapsedRealtime() - cancelStarted
            val engine = PaginationEngine()
            val settings = ReaderSettings()
            val prefixStarted = SystemClock.elapsedRealtime()
            val prefix = engine.layout(body, settings, 840, 1680, 2.625f, 2.625f, Typeface.SERIF, 8_000)
            val prefixPages = engine.pack(prefix)
            val prefixMs = SystemClock.elapsedRealtime() - prefixStarted
            val fullStarted = SystemClock.elapsedRealtime()
            val pages = engine.pack(engine.layout(body, settings, 840, 1680, 2.625f, 2.625f, Typeface.SERIF))
            val layoutMs = SystemClock.elapsedRealtime() - fullStarted
            assertTrue(prefixPages.size in 2 until pages.size)
            assertEquals(prefixPages.first(), pages.first())
            assertTrue(pages.zipWithNext().all { (firstPage, secondPage) -> firstPage.endChar == secondPage.startChar })
            app.settings.updateReaderSettings { it.copy(flipMode = FlipMode.SLIDE) }
            measurePageTurns(app, id)
            sampler.cancelAndJoin()
            Log.i("MemoryPerf", "bytes=" + file.length() + " firstMs=" + firstMs + " cancelMs=" + cancelMs +
                " baselinePssKiB=" + baseline + " peakSampledPssKiB=" + peak + " prefixLayoutMs=" + prefixMs +
                " fullLayoutMs=" + layoutMs + " pages=" + pages.size)
        } finally {
            sampler.cancelAndJoin()
            app.books.delete(id)
            app.settings.updateReaderSettings { previousSettings }
        }
    }

    private fun measurePageTurns(app: AppContainer, bookId: String) {
        val reader = ui.runOnUiThread {
            val factory = viewModelFactory { initializer { ReaderViewModel(app, bookId) } }
            ViewModelProvider(ui.activity, factory)[ReaderViewModel::class.java]
        }
        ui.setContent { ReaderScreen(reader, onBack = {}) }
        ui.waitUntil(15_000) { reader.state.value.paginated?.complete == true }
        val frames = mutableListOf<Long>()
        val listener = Window.OnFrameMetricsAvailableListener { _, metric, _ ->
            metric.getMetric(FrameMetrics.TOTAL_DURATION).takeIf { it > 0 }?.let(frames::add)
        }
        ui.runOnUiThread { ui.activity.window.addOnFrameMetricsAvailableListener(listener, Handler(Looper.getMainLooper())) }
        val start = SystemClock.elapsedRealtime()
        try {
            repeat(12) { index ->
                ui.onNodeWithTag("Reader body").performTouchInput { click(Offset(width * .91f, height * .55f)) }
                ui.waitUntil(3_000) { reader.state.value.pageIndex == index + 1 }
                ui.waitForIdle()
            }
        } finally {
            ui.runOnUiThread { ui.activity.window.removeOnFrameMetricsAvailableListener(listener) }
        }
        val measured = ui.runOnIdle { frames.sorted() }
        assertTrue("Window did not report rendered frames", measured.isNotEmpty())
        Log.i("MemoryPerf", "turns=12 turnWallMs=" + (SystemClock.elapsedRealtime() - start) + " measuredFrames=" + measured.size +
            " p95FrameMs=" + measured[(measured.size * .95).toInt()] / 1_000_000.0 +
            " worstFrameMs=" + measured.last() / 1_000_000.0)
    }
}
