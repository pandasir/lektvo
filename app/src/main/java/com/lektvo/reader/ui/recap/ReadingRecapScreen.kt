package com.lektvo.reader.ui.recap

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.ReadingMemoryRepository
import com.lektvo.reader.data.db.ReadingMemoryEntity
import com.lektvo.reader.data.db.TextAnchor
import com.lektvo.reader.domain.assistant.AssistantCitation
import com.lektvo.reader.domain.assistant.AssistantConfig
import com.lektvo.reader.domain.assistant.AssistantQaAnswer
import com.lektvo.reader.domain.assistant.BookAssistantOverview
import com.lektvo.reader.domain.memory.memoryKey
import com.lektvo.reader.ui.common.LocalAppContainer
import com.lektvo.reader.ui.reader.MemoryEditor
import com.lektvo.reader.ui.reader.MemoryPassage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReadingRecapScreen(
    bookId: String,
    onBack: () -> Unit,
    onContinue: () -> Unit,
    onOpen: (String, Int) -> Unit,
    onOpenMemory: () -> Unit,
) {
    val app = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val assistantConfig by app.settings.assistantConfig.collectAsStateWithLifecycle(initialValue = AssistantConfig())

    val books by app.books.observeShelf().collectAsStateWithLifecycle(emptyList())
    val bookTitle = remember(books, bookId) { books.find { it.book.id == bookId }?.book?.title }
    var recap by remember(bookId) { mutableStateOf<ReadingMemoryRepository.ReadingRecap?>(null) }
    var editor by remember { mutableStateOf<ReadingMemoryEntity?>(null) }
    var lookbackPassage by remember { mutableStateOf<ReadingMemoryRepository.Passage?>(null) }
    var lookbackNotice by remember { mutableStateOf<String?>(null) }

    var overview by remember(bookId) { mutableStateOf<BookAssistantOverview?>(null) }
    var assistantBusy by remember(bookId) { mutableStateOf(false) }
    var assistantError by remember(bookId) { mutableStateOf<String?>(null) }

    var questionInput by remember(bookId) { mutableStateOf("") }
    var qaAnswer by remember(bookId) { mutableStateOf<AssistantQaAnswer?>(null) }
    var qaBusy by remember(bookId) { mutableStateOf(false) }
    var qaError by remember(bookId) { mutableStateOf<String?>(null) }

    LaunchedEffect(bookId) {
        recap = app.readingMemory.recap(bookId)
    }

    LaunchedEffect(bookId, assistantConfig) {
        if (assistantConfig.isReadyForRequests()) {
            overview = app.readingAssistant.loadValidOverview(bookId, assistantConfig)
        } else {
            overview = null
            qaAnswer = null
            assistantError = null
            qaError = null
        }
    }

    fun openCitation(citation: AssistantCitation) {
        scope.launch {
            lookbackNotice = null
            val resolved = app.readingAssistant.resolveCitationForLookback(bookId, citation)
            if (resolved == null) {
                lookbackNotice = "该出处对应的原文已失效或未在当前已读范围内"
                return@launch
            }
            val (verifiedOrdinal, verifiedStart) = resolved
            val anchor = TextAnchor(
                chapterKey = citation.chapterKey,
                chapterTitle = citation.chapterTitle,
                chapterOrdinal = verifiedOrdinal,
                fingerprint = citation.fingerprint,
                start = verifiedStart,
                endExclusive = citation.endExclusive,
                excerpt = citation.quote,
                before = "",
                after = "",
            )
            val opened = app.readingMemory.passage(bookId, anchor)
            if (opened != null) {
                lookbackPassage = opened
            } else {
                lookbackNotice = "该出处对应的原文已失效或未在当前已读范围内"
            }
        }
    }

    fun refreshAssistant() {
        scope.launch {
            assistantBusy = true
            assistantError = null
            try {
                overview = app.readingAssistant.generateIncrementalOverview(bookId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                assistantError = e.message ?: "书童生成失败，可手动重试或继续使用离线回顾"
            } finally {
                assistantBusy = false
            }
        }
    }

    fun submitQuestion() {
        val q = questionInput.trim()
        if (q.isEmpty() || qaBusy) return
        scope.launch {
            qaBusy = true
            qaError = null
            try {
                qaAnswer = app.readingAssistant.askQuestion(bookId, q)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                qaError = e.message ?: "问答失败，可手动重试"
            } finally {
                qaBusy = false
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Column {
                        Text("前情回顾", style = MaterialTheme.typography.titleLarge)
                        if (!bookTitle.isNullOrBlank()) {
                            Text(
                                bookTitle,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回")
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Button(
                    onClick = onContinue,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .navigationBarsPadding()
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .heightIn(min = 50.dp),
                ) {
                    Text("继续阅读", fontSize = 16.sp)
                }
            }
        },
    ) { pad ->
        val value = recap
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(vertical = 18.dp),
        ) {
            if (assistantConfig.isReadyForRequests()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("书童提要", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                TextButton(enabled = !assistantBusy, onClick = ::refreshAssistant) {
                                    Text(if (assistantBusy) "生成中…" else if (overview?.summaries.isNullOrEmpty()) "生成提要" else "增量更新")
                                }
                            }
                            assistantError?.let { err ->
                                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                            lookbackNotice?.let { notice ->
                                Text(notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                            val currentOverview = overview
                            if (currentOverview != null && currentOverview.summaries.isNotEmpty()) {
                                currentOverview.summaries.forEach { item ->
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(item.chapterTitle, style = MaterialTheme.typography.titleSmall)
                                        Text(item.summary, style = MaterialTheme.typography.bodyMedium)
                                        CitationChips(item.citations, ::openCitation)
                                    }
                                }
                                if (currentOverview.characters.isNotEmpty()) {
                                    Text("人物与处境", style = MaterialTheme.typography.titleSmall)
                                    currentOverview.characters.forEach { character ->
                                        val aliasSuffix = if (character.aliases.isNotEmpty()) "（${character.aliases.joinToString("、")}）" else ""
                                        Text("${character.name}$aliasSuffix：${character.status}", style = MaterialTheme.typography.bodyMedium)
                                        CitationChips(character.citations, ::openCitation)
                                    }
                                }
                                if (currentOverview.goals.isNotEmpty()) {
                                    Text("当前目标", style = MaterialTheme.typography.titleSmall)
                                    currentOverview.goals.forEach { goal ->
                                        Text("· ${goal.text}", style = MaterialTheme.typography.bodyMedium)
                                        CitationChips(goal.citations, ::openCitation)
                                    }
                                }
                                if (currentOverview.openThreads.isNotEmpty()) {
                                    Text("未解线索", style = MaterialTheme.typography.titleSmall)
                                    currentOverview.openThreads.forEach { thread ->
                                        Text("· ${thread.text}", style = MaterialTheme.typography.bodyMedium)
                                        CitationChips(thread.citations, ::openCitation)
                                    }
                                }
                            } else if (!assistantBusy && assistantError == null) {
                                Text(
                                    "仅基于本轮已读正文生成带出处的提要，不包含未读章节与私人批注。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            Spacer(Modifier.height(4.dp))
                            OutlinedTextField(
                                value = questionInput,
                                onValueChange = { questionInput = it },
                                label = { Text("向书童提问（如：他上一次出现在哪里？）") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    enabled = !qaBusy && questionInput.isNotBlank(),
                                    onClick = ::submitQuestion,
                                ) { Text(if (qaBusy) "核对中…" else "提问") }
                                TextButton(
                                    enabled = !assistantBusy && !qaBusy,
                                    onClick = {
                                        scope.launch {
                                            app.readingAssistant.clearBook(bookId)
                                            overview = null
                                            qaAnswer = null
                                        }
                                    },
                                ) { Text("清理本书生成记录") }
                            }
                            qaError?.let { err ->
                                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                            qaAnswer?.let { answer ->
                                Text(answer.answer, style = MaterialTheme.typography.bodyMedium)
                                CitationChips(answer.citations, ::openCitation)
                            }
                        }
                    }
                }
            }

            if (value == null) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("暂无有效阅读会话", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "先继续阅读即可自动记录前情，也可以去拾遗册补录已读章节。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(onClick = onOpenMemory) { Text("去拾遗册补录") }
                        }
                    }
                }
            } else {
                item {
                    val mins = value.session?.durationMs?.div(60_000) ?: 0L
                    val durationLabel = if (mins <= 0L) "不足 1 分钟" else "$mins 分钟"
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (value.daysAway == 0L) "最近读过" else "相隔 ${value.daysAway} 天",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            "有效阅读 $durationLabel · 新读约 ${value.session?.newChars ?: 0} 字",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (value.segments.isEmpty()) {
                    item {
                        Text(
                            "原文缓存暂不可用，已跳过缺失片段。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (value.hasMissingRecent && value.segments.isNotEmpty()) {
                    item {
                        Text(
                            "部分近期原文已修订或缓存缺失，以下仅展示仍可核实的已读片段。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(value.segments, key = { it.chapter.memoryKey() }) { segment ->
                    Surface(
                        onClick = {
                            scope.launch {
                                lookbackNotice = null
                                val opened = app.readingMemory.passage(
                                    bookId = segment.chapter.bookId,
                                    anchor = segment.toAnchor(),
                                    round = segment.round,
                                )
                                if (opened != null) {
                                    lookbackPassage = opened
                                } else {
                                    lookbackNotice = "该片段对应的原文已失效或未在当前已读范围内"
                                }
                            }
                        },
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    segment.chapter.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "回看原文 ›",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = cleanRecapExcerpt(segment.text),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                lineHeight = 24.sp,
                            )
                        }
                    }
                }
                if (value.memories.isNotEmpty()) {
                    item { Text("还在留意", style = MaterialTheme.typography.titleMedium) }
                    items(value.memories, key = { it.id }) { record ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        record.keywords.replace("\n", "、").ifBlank { "眉批" },
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        record.note.ifBlank { record.anchor.excerpt },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                TextButton(onClick = { editor = record }) { Text("编辑") }
                            }
                        }
                    }
                }
            }
        }
    }

    lookbackPassage?.let { opened ->
        MemoryPassage(
            initial = opened,
            memory = app.readingMemory,
            returnLabel = "返回前情回顾",
            close = { lookbackPassage = null },
            bookTitle = bookTitle,
        ) { target, offset ->
            app.readingMemory.commitPosition(bookId, target, offset)
            lookbackPassage = null
            onContinue()
        }
    }

    editor?.let { record ->
        MemoryEditor(record, { editor = null }) { updated ->
            app.readingMemory.save(updated, editing = true)
            recap = app.readingMemory.recap(bookId)
        }
    }
}

private fun cleanRecapExcerpt(raw: String, maxChars: Int = 160): String {
    val paragraphs = raw
        .replace("\r\n", "\n")
        .split('\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    if (paragraphs.isEmpty()) return ""
    // 如果首段是极短残句（如页面顶部的“摸……”），且后续有完整段落，跳过残句
    val cleaned = if (paragraphs.size > 1 && paragraphs.first().length <= 10) {
        paragraphs.drop(1)
    } else {
        paragraphs
    }
    val joined = cleaned.joinToString("\n\n")
    if (joined.length <= maxChars) return joined
    val slice = joined.take(maxChars)
    val sentenceEnd = slice.lastIndexOfAny(charArrayOf('。', '！', '？', '”', '」', '\n'))
    return if (sentenceEnd >= maxChars / 2) {
        slice.substring(0, sentenceEnd + 1).trimEnd()
    } else {
        slice.trimEnd() + "……"
    }
}

private const val MAX_VISIBLE_CITATIONS_WITHOUT_COLLAPSE = 3
private const val COLLAPSED_VISIBLE_CITATIONS = 2

internal fun dedupeCitationsForDisplay(citations: List<AssistantCitation>): List<AssistantCitation> {
    if (citations.size <= 1) return citations
    val seenSpan = HashSet<String>(citations.size)
    val seenQuote = HashSet<String>(citations.size)
    val result = ArrayList<AssistantCitation>(citations.size)
    for (citation in citations) {
        val spanKey = "${citation.chapterKey}:${citation.start}:${citation.endExclusive}"
        if (!seenSpan.add(spanKey)) continue
        val normalizedQuote = normalizeCitationQuote(citation.quote)
        if (normalizedQuote.isNotEmpty()) {
            val quoteKey = "${citation.chapterKey}:$normalizedQuote"
            if (!seenQuote.add(quoteKey)) continue
        }
        result += citation
    }
    return result
}

internal fun formatCitationChipLabel(
    citation: AssistantCitation,
    maxQuoteChars: Int = 10,
    maxTitleChars: Int = 10,
): String {
    val title = citation.chapterTitle.trim().ifEmpty { "原文" }
    val normalizedQuote = normalizeCitationQuote(citation.quote)
    if (normalizedQuote.isEmpty()) {
        return "出处 · $title"
    }
    val shortTitle = if (title.length > maxTitleChars) {
        title.take(maxTitleChars).trimEnd() + "…"
    } else {
        title
    }
    val snippet = if (normalizedQuote.length > maxQuoteChars) {
        val cut = normalizedQuote.take(maxQuoteChars)
            .trimEnd(' ', '，', '。', '！', '？', '、', '：', '；', ',', '.', '!', '?', ':', ';', '”', '’', '」')
        (cut.ifEmpty { normalizedQuote.take(maxQuoteChars).trimEnd() }) + "…"
    } else {
        normalizedQuote
    }
    return "$shortTitle · 「$snippet」"
}

private fun normalizeCitationQuote(raw: String): String =
    raw.replace(Regex("\\s+"), " ")
        .trim()
        .trim('「', '」', '“', '”', '"', '‘', '’', '《', '》')
        .trim()

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CitationChips(
    citations: List<AssistantCitation>,
    onOpen: (AssistantCitation) -> Unit,
) {
    val deduped = remember(citations) { dedupeCitationsForDisplay(citations) }
    if (deduped.isEmpty()) return
    var expanded by remember(deduped) { mutableStateOf(false) }
    val shouldCollapse = deduped.size > MAX_VISIBLE_CITATIONS_WITHOUT_COLLAPSE && !expanded
    val visible = if (shouldCollapse) deduped.take(COLLAPSED_VISIBLE_CITATIONS) else deduped
    val hiddenCount = deduped.size - visible.size

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        visible.forEach { citation ->
            AssistChip(
                onClick = { onOpen(citation) },
                label = {
                    Text(
                        text = formatCitationChipLabel(citation),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
        if (hiddenCount > 0) {
            AssistChip(
                onClick = { expanded = true },
                label = { Text("其余 $hiddenCount 处出处") },
            )
        } else if (expanded && deduped.size > MAX_VISIBLE_CITATIONS_WITHOUT_COLLAPSE) {
            AssistChip(
                onClick = { expanded = false },
                label = { Text("收起出处") },
            )
        }
    }
}
