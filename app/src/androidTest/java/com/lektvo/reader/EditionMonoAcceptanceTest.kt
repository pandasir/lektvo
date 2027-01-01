package com.lektvo.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lektvo.reader.data.db.BookNurturePlanEntity
import com.lektvo.reader.data.db.ReadingMemoryEntity
import com.lektvo.reader.data.db.TextAnchor
import com.lektvo.reader.domain.encoding.TextEncoding
import com.lektvo.reader.domain.memory.ReadingCheckpoint
import com.lektvo.reader.domain.memory.ReadingViewport
import com.lektvo.reader.domain.memory.TextRange
import com.lektvo.reader.domain.memory.chapterFingerprint
import com.lektvo.reader.domain.memory.memoryKey
import com.lektvo.reader.domain.model.Book
import com.lektvo.reader.domain.model.Chapter
import com.lektvo.reader.domain.reader.FlipMode
import com.lektvo.reader.domain.reader.ReaderTheme
import com.lektvo.reader.ui.bookshelf.BookshelfScreen
import com.lektvo.reader.ui.bookshelf.BookshelfViewModel
import com.lektvo.reader.ui.common.LocalAppContainer
import com.lektvo.reader.ui.reader.ReaderScreen
import com.lektvo.reader.ui.reader.ReaderViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.FileOutputStream
import java.time.ZoneId
import java.util.UUID

/**
 * Edition + Mono 真机跨模块验收测试（对应 tasks.md 9.1 / 9.2 / 9.3）。
 * 仅在独立预览包（com.lektvo.reader.preview）中运行，不触碰用户原有数据。
 */
class EditionMonoAcceptanceTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    /**
     * 任务 9.1：离线本地 TXT 主链路
     * 「短摘 → 续读第 128 章 → 长按沈砚 → 回溯 → 第 113 章正在回看 → 一键回到第 128 章」
     * 并核对回看期间无新增已读范围、无新增有效时长、无新增重逢，且部分缓存网络书可安全提示缺失。
     */
    @Test
    fun task91_offlineMainFlowAndPartialCacheFallback() {
        val app = AppContainer(ui.activity.application)
        val oldSettings = runBlocking { app.settings.readerSettings.first() }
        val localId = "acc-91-local-${UUID.randomUUID()}"
        val remoteId = "acc-91-remote-${UUID.randomUUID()}"
        val now = System.currentTimeMillis()

        val chapterTexts = (1..130).map { n ->
            when (n) {
                113 -> "江雪初霁，沈砚在旧渡口留下一枚青铜印，嘱咐船夫待秋分再启。\n岸边芦苇随风低伏，远山如黛。"
                127 -> "前夜江风大作，渡船延误半日，众人暂歇于客栈二楼。"
                128 -> "晨雾未散，沈砚隔着江雾望来，袖口仍沾着昨夜的霜气。\n船夫轻声提醒，旧印之约已至。"
                else -> "第 $n 章寻常行路，山道蜿蜒，行客络绎不绝。"
            }
        }
        var byteCursor = 0L
        val localChapters = chapterTexts.mapIndexed { idx, text ->
            val len = text.toByteArray().size.toLong()
            Chapter(localId, idx, "第 ${idx + 1} 章", byteCursor, len, text.length).also { byteCursor += len }
        }
        val localBook = Book(
            id = localId,
            title = "暮江录",
            author = "林晚舟",
            sourceFileName = "暮江录.txt",
            encoding = TextEncoding.UTF8,
            totalChars = chapterTexts.sumOf { it.length },
            chapterCount = localChapters.size,
            createdAt = now - 20 * 86_400_000L,
            lastOpenedAt = now - 2 * 86_400_000L,
        )

        val openedBookId = mutableStateOf<String?>(null)
        val activeReader = mutableStateOf<ReaderViewModel?>(null)

        try {
            runBlocking {
                app.settings.updateReaderSettings { it.copy(flipMode = FlipMode.NONE, pageInfo = true, theme = ReaderTheme.WHITE) }
                app.files.sourceFile(localId).apply {
                    parentFile?.mkdirs()
                    writeText(chapterTexts.joinToString(""))
                }
                app.books.insertBook(localBook, localChapters)
                // 记录第 113、127、128 章为本轮已读，正式进度停在第 128 章开头
                val ch113 = localChapters[112]
                val ch127 = localChapters[126]
                val ch128 = localChapters[127]
                app.readingMemory.recordReading(
                    ReadingCheckpoint(
                        sessionId = "s-91-1",
                        round = 1,
                        step = 1,
                        viewport = ReadingViewport(ch113, chapterFingerprint(chapterTexts[112]), TextRange(0, chapterTexts[112].length)),
                        durationMs = 300_000L,
                        endedAt = now - 9 * 86_400_000L,
                    ),
                )
                app.readingMemory.recordReading(
                    ReadingCheckpoint(
                        sessionId = "s-91-2",
                        round = 1,
                        step = 1,
                        viewport = ReadingViewport(ch127, chapterFingerprint(chapterTexts[126]), TextRange(0, chapterTexts[126].length)),
                        durationMs = 240_000L,
                        endedAt = now - 8 * 86_400_000L,
                    ),
                )
                app.readingMemory.recordReading(
                    ReadingCheckpoint(
                        sessionId = "s-91-3",
                        round = 1,
                        step = 1,
                        viewport = ReadingViewport(ch128, chapterFingerprint(chapterTexts[127]), TextRange(0, chapterTexts[127].length)),
                        durationMs = 180_000L,
                        endedAt = now - 7 * 86_400_000L,
                    ),
                )
                app.books.saveProgress(localId, chapterOrdinal = 127, charOffset = 0)
            }

            // 1. 书架：展开原位短摘 -> 点击继续阅读进入第 128 章
            val shelfVm = ui.runOnUiThread { BookshelfViewModel(app) }
            ui.setContent {
                CompositionLocalProvider(LocalAppContainer provides app) {
                    val r = activeReader.value
                    if (r == null) {
                        BookshelfScreen(
                            onOpenBook = { openedBookId.value = it },
                            onImport = {},
                            onDetails = {},
                            viewModel = shelfVm,
                        )
                    } else {
                        ReaderScreen(viewModel = r, onBack = {})
                    }
                }
            }
            ui.waitUntil(8_000) { ui.onAllNodesWithText("前情回顾").fetchSemanticsNodes().isNotEmpty() }
            ui.onAllNodesWithText("前情回顾").onFirst().performClick()
            ui.waitUntil(8_000) { ui.onAllNodesWithText("完整回顾 ↗").fetchSemanticsNodes().isNotEmpty() }
            ui.waitUntil(8_000) { ui.onAllNodesWithText("返回封面").fetchSemanticsNodes().isNotEmpty() }
            ui.onAllNodesWithText("续读第 128 章").onFirst().performClick()
            ui.waitUntil(5_000) { openedBookId.value == localId }

            // 2. 打开阅读器第 128 章
            val readerVm = ui.runOnUiThread {
                val factory = viewModelFactory { initializer { ReaderViewModel(app, localId) } }
                ViewModelProvider(ui.activity, factory)["acc-91-reader", ReaderViewModel::class.java]
            }
            ui.runOnUiThread { activeReader.value = readerVm }
            ui.waitUntil(12_000) { readerVm.state.value.paginated != null && readerVm.state.value.chapterIndex == 127 }
            val startCharOffset = readerVm.state.value.pageSourceOffset
            assertEquals(0, startCharOffset)

            // 记录回看前的基准状态
            val baselineRanges = runBlocking { app.database.readingMemoryDao().ranges(localId, 1) }
            val baselineDuration = runBlocking { app.database.readingSessionDao().sessions(localId, 1).sumOf { it.durationMs } }
            val baselineMilestones = runBlocking { app.database.readingKeepsakeDao().milestonesByBook(localId).size }

            // 3. 长按「沈砚」→ 点「回溯」→ 点第 113 章进入「正在回看」
            val page = readerVm.state.value.paginated!!
            val targetOffset = page.chapter.sourceText.indexOf("沈砚")
            assertTrue("第 128 章应包含沈砚", targetOffset >= 0)
            val dispIdx = page.displayText.originalDisplayOf(targetOffset)!!
            val line = page.layout.getLineForOffset(dispIdx)
            val tapX = page.horizontalPaddingPx + page.layout.getPrimaryHorizontal(dispIdx) + 4f
            val tapY = page.verticalPaddingPx + (page.layout.getLineTop(line) + page.layout.getLineBottom(line)) / 2f
            ui.onNodeWithTag("Reader body").performTouchInput { longClick(Offset(tapX, tapY)) }

            ui.waitUntil(8_000) { ui.onAllNodesWithText("回溯").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("回溯").performClick()

            // 等待紧凑回溯浮页查到第 113 章
            ui.waitUntil(10_000) { ui.onAllNodesWithText("第 113 章", substring = true).fetchSemanticsNodes().isNotEmpty() }
            ui.onAllNodesWithText("第 113 章", substring = true).onFirst().performClick()

            // 4. 核对进入「正在回看」且不污染正式进度、已读范围、有效时长和重逢事件
            ui.waitUntil(8_000) { ui.onAllNodesWithText("正在回看").fetchSemanticsNodes().isNotEmpty() }
            ui.waitUntil(5_000) { ui.onAllNodesWithText("青铜印", substring = true).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(127, runBlocking { app.books.progress(localId)?.chapterOrdinal })
            assertEquals(0, runBlocking { app.books.progress(localId)?.charOffset })

            val duringRanges = runBlocking { app.database.readingMemoryDao().ranges(localId, 1) }
            val duringDuration = runBlocking { app.database.readingSessionDao().sessions(localId, 1).sumOf { it.durationMs } }
            val duringMilestones = runBlocking { app.database.readingKeepsakeDao().milestonesByBook(localId).size }
            assertEquals("回看期间不应新增已读范围", baselineRanges.size, duringRanges.size)
            assertEquals("回看期间不应增加有效时长", baselineDuration, duringDuration)
            assertEquals("回看期间不应触发重逢或新阅历", baselineMilestones, duringMilestones)

            // 5. 一键「回到第 128 章」同时收起回看、回溯与选区
            ui.onNodeWithText("回到第 128 章").performClick()
            ui.waitUntil(8_000) { ui.onAllNodesWithText("正在回看").fetchSemanticsNodes().isEmpty() }
            assertTrue(ui.onAllNodesWithText("回溯").fetchSemanticsNodes().isEmpty())
            assertEquals(127, readerVm.state.value.chapterIndex)
            assertEquals(startCharOffset, readerVm.state.value.pageSourceOffset)

            // 6. 复测部分缓存网络书的材料缺失路径（离线不发起补抓）
            runBlocking {
                val remoteChapters = listOf(
                    Chapter(remoteId, 0, "第 1 章", -1, -1, 40, "https://example.invalid/r/1"),
                    Chapter(remoteId, 1, "第 2 章", -1, -1, 40, "https://example.invalid/r/2"),
                )
                val remoteBook = Book(
                    id = remoteId,
                    title = "半缓存网书",
                    author = "测试",
                    sourceFileName = "",
                    encoding = TextEncoding.UTF8,
                    totalChars = 80,
                    chapterCount = 2,
                    createdAt = now,
                    lastOpenedAt = now,
                    sourceId = "https://example.invalid",
                    sourceBookUrl = "https://example.invalid/book",
                    cachedChapters = 1,
                )
                app.books.insertBook(remoteBook, remoteChapters)
                // 仅缓存第 2 章，故意不缓存第 1 章，但为第 1 章留有已读范围
                val ch1Text = "第一章里的沈砚已失去缓存。"
                val ch2Text = "第二章再次提及沈砚。"
                app.chapterCache.write(remoteId, remoteChapters[1].remoteUrl!!, ch2Text)
                app.readingMemory.recordVisible(remoteChapters[0], chapterFingerprint(ch1Text), TextRange(0, ch1Text.length))
                app.readingMemory.recordVisible(remoteChapters[1], chapterFingerprint(ch2Text), TextRange(0, ch2Text.length))
                val anchorMissing = TextAnchor(
                    chapterKey = remoteChapters[0].memoryKey(),
                    chapterTitle = remoteChapters[0].title,
                    chapterOrdinal = 0,
                    fingerprint = chapterFingerprint(ch1Text),
                    start = 5,
                    endExclusive = 7,
                    excerpt = "沈砚",
                    before = "第一章里的",
                    after = "已失去缓存。",
                )
                val passage = app.readingMemory.passage(remoteId, anchorMissing, round = 1)
                assertEquals("缺失缓存的章节应返回 null 而不联网补抓", null, passage)
            }
            Log.i(TAG, "TASK_91_PASS localId=$localId remoteId=$remoteId")
        } finally {
            ui.runOnIdle { activeReader.value = null; ui.activity.viewModelStore.clear() }
            runBlocking {
                app.appScope.coroutineContext[Job]?.cancelAndJoin()
                app.books.delete(localId)
                app.books.delete(remoteId)
                app.settings.updateReaderSettings { oldSettings }
            }
            app.database.close()
        }
    }

    /**
     * 任务 9.2：为预览包写入覆盖升级样本库（旧水墨模板、自选封面图、缓存网书、多轮书笺、拾遗与养书计划），
     * 保留在预览库中供实机日夜/大字/横屏/无动画截图验收。
     */
    @Test
    fun task92_seedUpgradeShowcaseLibrary() = runBlocking {
        val app = AppContainer(ui.activity.application)
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()

        // 1. 主角书《暮江录》
        val b1 = "showcase-mujianglu"
        app.books.delete(b1)
        val ch1Texts = (1..130).map { n ->
            when (n) {
                113 -> "江雪初霁，沈砚在旧渡口留下一枚青铜印，嘱咐船夫待秋分再启。\n岸边芦苇随风低伏，远山如黛。"
                128 -> "晨雾未散，沈砚隔着江雾望来，袖口仍沾着昨夜的霜气。\n船夫轻声提醒，旧印之约已至，渡船今夜便要启程。"
                else -> "第 $n 章行记：江畔灯火明灭，舟楫往来不绝。"
            }
        }
        var off1 = 0L
        val ch1 = ch1Texts.mapIndexed { i, t ->
            val len = t.toByteArray().size.toLong()
            Chapter(b1, i, "第 ${i + 1} 章 江雾渡口", off1, len, t.length).also { off1 += len }
        }
        app.files.sourceFile(b1).apply { parentFile?.mkdirs(); writeText(ch1Texts.joinToString("")) }
        app.books.insertBook(
            Book(b1, "暮江录", "林晚舟", "暮江录.txt", TextEncoding.UTF8, ch1Texts.sumOf { it.length }, ch1.size, now - 18 * 86_400_000L, now - 1000L, coverTemplate = "POPPY"),
            ch1,
        )
        app.books.saveProgress(b1, 127, 0)
        app.readingMemory.recordReading(
            ReadingCheckpoint(
                sessionId = "show-s1",
                round = 1,
                step = 1,
                viewport = ReadingViewport(ch1[112], chapterFingerprint(ch1Texts[112]), TextRange(0, ch1Texts[112].length)),
                durationMs = 2_400_000L,
                endedAt = now - 9 * 86_400_000L,
            ),
        )
        app.readingMemory.recordReading(
            ReadingCheckpoint(
                sessionId = "show-s2",
                round = 1,
                step = 1,
                viewport = ReadingViewport(ch1[127], chapterFingerprint(ch1Texts[127]), TextRange(0, ch1Texts[127].length)),
                durationMs = 3_600_000L,
                endedAt = now - 8 * 86_400_000L,
            ),
        )
        val anchor113 = app.readingMemory.makeAnchor(ch1[112], chapterFingerprint(ch1Texts[112]), ch1Texts[112], TextRange(5, 7))
        app.readingMemory.save(
            ReadingMemoryEntity(
                id = "show-clue-1",
                bookId = b1,
                round = 1,
                anchor = anchor113,
                kind = "clue",
                keywords = "沈砚、青铜印",
                category = "人物",
                note = "旧渡口留印之人，疑似与京中失案有关",
                reminders = true,
                interval = 10,
                archivedAt = null,
                createdAt = now - 9 * 86_400_000L,
                updatedAt = now - 9 * 86_400_000L,
            ),
            editing = false,
        )

        // 2. 多轮完本书《长安的荔枝》
        val b2 = "showcase-lizhi"
        app.books.delete(b2)
        val t2 = "一骑红尘妃子笑，无人知是荔枝来。\n岭南驿路漫漫，李善德算尽日程与冰块损耗。"
        val ch2 = listOf(Chapter(b2, 0, "第一章 荔枝使", 0, t2.toByteArray().size.toLong(), t2.length))
        app.files.sourceFile(b2).apply { parentFile?.mkdirs(); writeText(t2) }
        app.books.insertBook(
            Book(b2, "长安的荔枝", "马伯庸", "长安的荔枝.txt", TextEncoding.UTF8, t2.length, 1, now - 10 * 86_400_000L, now - 2000L, coverTemplate = "PERSIMMON"),
            ch2,
        )
        app.readingMemory.recordReading(
            ReadingCheckpoint(
                sessionId = "show-lizhi-s1",
                round = 1,
                step = 1,
                viewport = ReadingViewport(ch2[0], chapterFingerprint(t2), TextRange(0, t2.length)),
                durationMs = 11_520_000L,
                endedAt = now - 3 * 86_400_000L,
            ),
        )
        app.readingKeepsake.confirmFinished(b2, reflection = "合上书时，我在地图上沿着驿路从岭南走到了长安。", finishedAt = now - 2 * 86_400_000L, zone = zone)
        app.readingKeepsake.startReread(b2, startedAt = now - 86_400_000L)

        // 3. 保留旧版水墨模板《烟雨江南》
        val b3 = "showcase-legacy-jacket"
        app.books.delete(b3)
        val t3 = "江南烟雨蒙蒙，古桥青瓦静候归人。"
        app.files.sourceFile(b3).apply { parentFile?.mkdirs(); writeText(t3) }
        app.books.insertBook(
            Book(b3, "烟雨江南旧藏", "旧墨客", "旧藏.txt", TextEncoding.UTF8, t3.length, 1, now - 5 * 86_400_000L, now - 3000L, coverMode = "generated", coverTemplate = "RIVER"),
            listOf(Chapter(b3, 0, "序章", 0, t3.toByteArray().size.toLong(), t3.length)),
        )

        // 4. 自选封面图 + 缺作者超长标题
        val b4 = "showcase-custom-cover"
        app.books.delete(b4)
        val t4 = "这是一本用来验证自选封面、缺作者与超长书名排版稳定性的本地藏书。"
        app.files.sourceFile(b4).apply { parentFile?.mkdirs(); writeText(t4) }
        app.books.insertBook(
            Book(b4, "关于现代都市与古老渡口之间跨越三百年的漫长叙事", null, "长书名.txt", TextEncoding.UTF8, t4.length, 1, now - 4 * 86_400_000L, now - 4000L, coverMode = "custom"),
            listOf(Chapter(b4, 0, "第一章", 0, t4.toByteArray().size.toLong(), t4.length)),
        )
        val customBmp = Bitmap.createBitmap(300, 435, Bitmap.Config.ARGB_8888)
        Canvas(customBmp).drawColor(Color.parseColor("#2454E8"))
        val coverFile = app.files.coverFile(b4).apply { parentFile?.mkdirs() }
        FileOutputStream(coverFile).use { customBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        customBmp.recycle()

        // 5. 养书连载网书
        val b5 = "showcase-nurture"
        app.books.delete(b5)
        val ch5 = (0 until 20).map { idx ->
            Chapter(b5, idx, "第 ${idx + 1} 章 云海剑影", -1, -1, 1200, "https://example.invalid/nurture/${idx + 1}")
        }
        app.books.insertBook(
            Book(
                id = b5,
                title = "云海剑气",
                author = "青冥",
                sourceFileName = "",
                encoding = TextEncoding.UTF8,
                totalChars = 24_000,
                chapterCount = 20,
                createdAt = now - 6 * 86_400_000L,
                lastOpenedAt = now - 5000L,
                sourceId = "https://example.invalid",
                sourceBookUrl = "https://example.invalid/nurture",
                cachedChapters = 5,
                coverTemplate = "COBALT",
            ),
            ch5,
        )
        app.books.saveProgress(b5, 19, 0, ch5[19].remoteUrl)
        app.database.serialNurtureDao().upsertPlan(
            BookNurturePlanEntity(
                bookId = b5,
                planRound = 1,
                readingRound = 1,
                status = "ACTIVE",
                targetKind = "CHAPTERS",
                targetValue = 50L,
                startChapterKey = ch5[19].memoryKey(),
                startChapterUrl = ch5[19].remoteUrl,
                startChapterTitle = ch5[19].title,
                startOrdinal = 19,
                accumulatedChapters = 36,
                lastCheckedAt = now - 1800_000L,
                lastSuccessAt = now - 1800_000L,
                createdAt = now - 6 * 86_400_000L,
                updatedAt = now - 1800_000L,
            ),
        )

        val shelf = app.books.observeShelf().first()
        assertTrue("样本库应包含 5 本展示书", shelf.size >= 5)
        Log.i(TAG, "TASK_92_SEEDED books=${shelf.size}")
        app.database.close()
    }

    /**
     * 任务 9.3：按 docs/bookshelf-perf.md 同口径写入 100 本本地 TXT + 100 本带缓存模拟网络书 = 200 本混合书库。
     */
    @Test
    fun task93_seedMixed200BooksLibrary() = runBlocking {
        val app = AppContainer(ui.activity.application)
        val now = System.currentTimeMillis()
        val existing = app.books.observeShelf().first()
        val localCount = existing.count { !it.book.isRemote }
        val remoteCount = existing.count { it.book.isRemote }

        val start = System.currentTimeMillis()
        val body = "　　山道上的雨下了一整夜，青石板上积着薄薄一层水光。\n".repeat(8)
        // 补足 100 本本地书
        for (i in localCount until 100) {
            val id = "perf-local-$i"
            val chaptersText = (1..12).map { n -> "第${n}章 风起\n\n$body" }
            var cursor = 0L
            val chapters = chaptersText.mapIndexed { idx, txt ->
                val bytes = txt.toByteArray().size.toLong()
                Chapter(id, idx, "第 ${idx + 1} 章 风起", cursor, bytes, txt.length).also { cursor += bytes }
            }
            app.files.sourceFile(id).apply { parentFile?.mkdirs(); writeText(chaptersText.joinToString("")) }
            app.books.insertBook(
                Book(id, "本地混合样书 $i", "作者甲", "local_$i.txt", TextEncoding.UTF8, chaptersText.sumOf { it.length }, chapters.size, now - i * 1000L, now - i * 1000L),
                chapters,
            )
            if (i < 5) app.books.saveProgress(id, 2, 0)
        }
        // 补足 100 本带缓存模拟网络书
        for (i in remoteCount until 100) {
            val id = "perf-remote-$i"
            val chapters = (0 until 12).map { idx ->
                Chapter(id, idx, "第 ${idx + 1} 章 远帆", -1, -1, body.length, "https://perf.invalid/$i/$idx")
            }
            app.books.insertBook(
                Book(
                    id = id,
                    title = "网源混合样书 $i",
                    author = "作者乙",
                    sourceFileName = "",
                    encoding = TextEncoding.UTF8,
                    totalChars = body.length * 12,
                    chapterCount = 12,
                    createdAt = now - (100 + i) * 1000L,
                    lastOpenedAt = now - (100 + i) * 1000L,
                    sourceId = "https://perf.invalid",
                    sourceBookUrl = "https://perf.invalid/book/$i",
                    cachedChapters = 2,
                ),
                chapters,
            )
            app.chapterCache.write(id, chapters[0].remoteUrl!!, body)
            app.chapterCache.write(id, chapters[1].remoteUrl!!, body)
        }
        val seedElapsed = System.currentTimeMillis() - start

        val emitStart = System.nanoTime()
        val shelf = app.books.observeShelf().first()
        val emitMs = (System.nanoTime() - emitStart) / 1_000_000.0
        Log.i(TAG, "MIXED_200 total=${shelf.size} seedMs=$seedElapsed firstEmitMs=${"%.1f".format(emitMs)}")
        assertTrue("混合书库总数应 >= 200", shelf.size >= 200)
        app.database.close()
    }

    companion object {
        private const val TAG = "LEKTVO_ACCEPTANCE"
    }
}
