package com.lektvo.reader.domain.assistant

import com.lektvo.reader.domain.memory.TextRange
import com.lektvo.reader.domain.memory.coalesce
import java.util.PriorityQueue

/**
 * 仅依据当前轮次已核验的已读区间构造正文证据片段。
 * 绝不接触未读章节、半章未读后文、眉批、留意猜想或书笺。
 */
fun buildChapterEvidenceChunks(
    chapterKey: String,
    chapterTitle: String,
    chapterOrdinal: Int,
    fingerprint: String,
    fullText: String,
    allowedRanges: List<TextRange>,
    startIndex: Int = 1,
    maxChunkChars: Int = MAX_EVIDENCE_CHUNK_CHARS,
): List<EvidenceChunk> {
    if (fullText.isEmpty() || allowedRanges.isEmpty()) return emptyList()
    val clamped = allowedRanges.mapNotNull { range ->
        val s = range.start.coerceIn(0, fullText.length)
        val e = range.end.coerceIn(0, fullText.length)
        if (s < e) TextRange(s, e) else null
    }.coalesce()
    if (clamped.isEmpty()) return emptyList()

    val chunks = mutableListOf<EvidenceChunk>()
    var nextId = startIndex
    val limit = maxChunkChars.coerceAtLeast(100)

    for (range in clamped) {
        var cursor = range.start
        while (cursor < range.end) {
            val hardEnd = minOf(cursor + limit, range.end)
            val splitEnd = if (hardEnd < range.end) {
                findNaturalSplit(fullText, cursor, hardEnd)
            } else {
                hardEnd
            }
            val slice = fullText.substring(cursor, splitEnd)
            if (slice.isNotBlank()) {
                chunks += EvidenceChunk(
                    id = "E${nextId++}",
                    chapterKey = chapterKey,
                    chapterTitle = chapterTitle,
                    chapterOrdinal = chapterOrdinal,
                    fingerprint = fingerprint,
                    start = cursor,
                    endExclusive = splitEnd,
                    text = slice,
                )
            }
            cursor = splitEnd
        }
    }
    return chunks
}

private fun findNaturalSplit(text: String, start: Int, hardEnd: Int): Int {
    val floor = start + ((hardEnd - start) * 2) / 3
    for (i in hardEnd - 1 downTo floor) {
        val c = text[i]
        if (c == '\n' || c == '。' || c == '！' || c == '？') {
            return i + 1
        }
    }
    return hardEnd
}

/**
 * 流式证据筛选器：逐章喂入证据块时只保留「最近窗口 + Top-K 高分最小堆」，
 * 峰值内存恒定为 O(maxChunks)，与全量 [selectEvidenceForQuestion] 输出严格一致。
 */
class StreamingEvidenceSelector(
    question: String,
    private val maxChunks: Int = MAX_EVIDENCE_CHUNKS,
) {
    private data class ScoredChunk(val chunk: EvidenceChunk, val score: Int, val index: Int)

    private val terms = extractQueryTerms(question)
    private val recentCount = if (maxChunks <= 0) 0 else minOf(3, maxChunks / 3).coerceAtLeast(1).coerceAtMost(maxChunks)
    private val remainingBudget = (maxChunks - recentCount).coerceAtLeast(0)
    private val recentWindow = ArrayDeque<Pair<EvidenceChunk, Int>>(recentCount + 1)
    private val topNonRecent = if (remainingBudget > 0) {
        PriorityQueue<ScoredChunk>(
            remainingBudget + 1,
            compareBy<ScoredChunk> { it.score }.thenBy { it.index },
        )
    } else {
        null
    }
    private var nextIndex = 0

    fun offer(chunk: EvidenceChunk) {
        if (maxChunks <= 0) return
        val idx = nextIndex++
        recentWindow.addLast(chunk to idx)
        if (recentWindow.size > recentCount) {
            val (evicted, evictedIdx) = recentWindow.removeFirst()
            val heap = topNonRecent ?: return
            val hitScore = terms.sumOf { term ->
                if (evicted.text.contains(term) || evicted.chapterTitle.contains(term)) term.length * 2 else 0
            }
            heap.offer(ScoredChunk(evicted, hitScore, evictedIdx))
            if (heap.size > remainingBudget) {
                heap.poll()
            }
        }
    }

    fun offerAll(chunks: Iterable<EvidenceChunk>) {
        for (chunk in chunks) offer(chunk)
    }

    fun build(): List<EvidenceChunk> {
        if (maxChunks <= 0 || (recentWindow.isEmpty() && (topNonRecent == null || topNonRecent.isEmpty()))) {
            return emptyList()
        }
        val combined = ArrayList<Pair<EvidenceChunk, Int>>(recentWindow.size + (topNonRecent?.size ?: 0))
        topNonRecent?.forEach { combined.add(it.chunk to it.index) }
        combined.addAll(recentWindow)
        combined.sortBy { it.second }
        return combined.map { it.first }
    }
}

/**
 * 为问答从全部已读证据片段中筛选最相关 + 最近的片段，保持原文顺序。
 */
fun selectEvidenceForQuestion(
    question: String,
    allChunks: List<EvidenceChunk>,
    maxChunks: Int = MAX_EVIDENCE_CHUNKS,
): List<EvidenceChunk> {
    if (allChunks.size <= maxChunks) return allChunks
    val selector = StreamingEvidenceSelector(question, maxChunks)
    selector.offerAll(allChunks)
    return selector.build()
}

private fun extractQueryTerms(question: String): Set<String> {
    val cleaned = question.trim()
        .replace(Regex("[？?！!。，,、：:；;“”\"'‘’（）()《》\\s]+"), " ")
        .trim()
    if (cleaned.isEmpty()) return emptySet()
    val terms = linkedSetOf<String>()
    for (token in cleaned.split(' ').filter { it.isNotBlank() }) {
        if (token.length >= 2) terms += token
        if (token.length > 2) {
            for (i in 0 until token.length - 1) {
                val bigram = token.substring(i, i + 2)
                if (bigram !in STOP_BIGRAMS) terms += bigram
            }
        }
    }
    return terms
}

private val STOP_BIGRAMS = setOf("什么", "怎么", "哪里", "在哪", "最后", "后来", "现在", "目前", "为什", "的是", "一次", "上次")

/**
 * 仅从用户已确认的人物关键词组提取别名映射，绝不读取猜想或眉批文本。
 */
fun extractConfirmedCharacterAliases(keywordGroups: List<String>): Map<String, List<String>> {
    val result = linkedMapOf<String, List<String>>()
    for (group in keywordGroups) {
        val names = group.split(',', '，', '、', ';', '；', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (names.size >= 2) {
            result[names.first()] = names.drop(1)
        }
    }
    return result
}

/**
 * 核验模型返回的引文：必须命中已发送的证据片段，且原文偏移严格落在已读区间内。
 */
fun verifyCitation(
    raw: RawCitation,
    evidenceById: Map<String, EvidenceChunk>,
): AssistantCitation? {
    val chunk = evidenceById[raw.evidenceId.trim()] ?: return null
    val cleanedQuote = raw.quote.trim().trim('「', '」', '“', '”', '"', '‘', '’')
    if (cleanedQuote.length < 2) return null

    val directIndex = chunk.text.indexOf(cleanedQuote)
    val matchRange = if (directIndex >= 0) {
        directIndex to (directIndex + cleanedQuote.length)
    } else {
        findWhitespaceInsensitiveMatch(chunk.text, cleanedQuote)
    } ?: return null

    val absStart = chunk.start + matchRange.first
    val absEnd = chunk.start + matchRange.second
    if (absStart < chunk.start || absEnd > chunk.endExclusive || absStart >= absEnd) {
        return null
    }
    return AssistantCitation(
        evidenceId = chunk.id,
        chapterKey = chunk.chapterKey,
        chapterTitle = chunk.chapterTitle,
        chapterOrdinal = chunk.chapterOrdinal,
        fingerprint = chunk.fingerprint,
        start = absStart,
        endExclusive = absEnd,
        quote = chunk.text.substring(matchRange.first, matchRange.second),
    )
}

private fun findWhitespaceInsensitiveMatch(haystack: String, needle: String): Pair<Int, Int>? {
    val normNeedle = needle.filterNot(Char::isWhitespace)
    if (normNeedle.length < 2) return null
    val normChars = StringBuilder(haystack.length)
    val indexMap = IntArray(haystack.length)
    var count = 0
    for (i in haystack.indices) {
        val c = haystack[i]
        if (!c.isWhitespace()) {
            normChars.append(c)
            indexMap[count++] = i
        }
    }
    val hit = normChars.indexOf(normNeedle)
    if (hit < 0) return null
    val origStart = indexMap[hit]
    val origEnd = indexMap[hit + normNeedle.length - 1] + 1
    return origStart to origEnd
}

fun verifyStatement(
    raw: RawStatement,
    evidenceById: Map<String, EvidenceChunk>,
): VerifiedStatement? {
    val text = raw.text.trim()
    if (text.isEmpty()) return null
    val verified = raw.citations.mapNotNull { verifyCitation(it, evidenceById) }.distinctBy {
        "${it.chapterKey}:${it.start}:${it.endExclusive}"
    }
    if (verified.isEmpty()) return null
    return VerifiedStatement(text = text, citations = verified)
}

fun verifyCharacterEntry(
    raw: RawCharacterEntry,
    evidenceById: Map<String, EvidenceChunk>,
    confirmedAliases: Map<String, List<String>>,
): CharacterEntry? {
    val name = raw.name.trim()
    val status = raw.status.trim()
    if (name.isEmpty() || status.isEmpty()) return null
    val verified = raw.citations.mapNotNull { verifyCitation(it, evidenceById) }.distinctBy {
        "${it.chapterKey}:${it.start}:${it.endExclusive}"
    }
    if (verified.isEmpty()) return null
    val evidenceText = verified.joinToString("\n") { it.quote }
    val allowedAliases = buildList {
        confirmedAliases[name].orEmpty().forEach { add(it) }
        raw.aliases.forEach { alias ->
            val trimmed = alias.trim()
            if (trimmed.isNotEmpty() && trimmed != name && evidenceText.contains(trimmed)) {
                add(trimmed)
            }
        }
    }.distinct()
    return CharacterEntry(
        name = name,
        aliases = allowedAliases,
        status = status,
        citations = verified,
    )
}

fun verifySummaryResponse(
    bookId: String,
    round: Int,
    chapterKey: String,
    chapterTitle: String,
    chapterOrdinal: Int,
    fingerprint: String,
    rangeSignature: String,
    configSignature: String,
    raw: RawSummaryResponse,
    evidence: List<EvidenceChunk>,
    confirmedAliases: Map<String, List<String>>,
    updatedAt: Long,
): ChapterSummaryResult {
    val byId = evidence.associateBy { it.id }
    val summaryCitations = raw.citations.mapNotNull { verifyCitation(it, byId) }
        .distinctBy { "${it.chapterKey}:${it.start}:${it.endExclusive}" }
    val characters = raw.characters.mapNotNull { verifyCharacterEntry(it, byId, confirmedAliases) }
    val goals = raw.goals.mapNotNull { verifyStatement(it, byId) }
    val events = raw.events.mapNotNull { verifyStatement(it, byId) }
    val openThreads = raw.openThreads.mapNotNull { verifyStatement(it, byId) }

    val fallbackCitations = summaryCitations.ifEmpty {
        (events.flatMap { it.citations } + characters.flatMap { it.citations } +
            goals.flatMap { it.citations } + openThreads.flatMap { it.citations })
            .distinctBy { "${it.chapterKey}:${it.start}:${it.endExclusive}" }
    }
    val verifiedSummary = when {
        raw.summary.isNotBlank() && summaryCitations.isNotEmpty() -> raw.summary.trim()
        fallbackCitations.isNotEmpty() -> fallbackCitations.first().quote
        else -> NO_EVIDENCE_MESSAGE
    }
    return ChapterSummaryResult(
        bookId = bookId,
        round = round,
        chapterKey = chapterKey,
        chapterTitle = chapterTitle,
        chapterOrdinal = chapterOrdinal,
        fingerprint = fingerprint,
        rangeSignature = rangeSignature,
        configSignature = configSignature,
        summary = verifiedSummary,
        citations = if (summaryCitations.isNotEmpty()) summaryCitations else fallbackCitations,
        characters = characters,
        goals = goals,
        events = events,
        openThreads = openThreads,
        updatedAt = updatedAt,
    )
}

/**
 * 核验书童问答：
 * - 无有效引文、伪造引文或跨界引文被拦截，返回「已读内容中暂未找到依据」
 * - 若回答中包含未出现在已读片段中的引号内容，降级为仅展示已核实原文或无依据提示
 */
fun verifyQaAnswer(
    question: String,
    raw: RawQaResponse,
    evidence: List<EvidenceChunk>,
): AssistantQaAnswer {
    val byId = evidence.associateBy { it.id }
    val verified = raw.citations.mapNotNull { verifyCitation(it, byId) }
        .distinctBy { "${it.chapterKey}:${it.start}:${it.endExclusive}" }
    val answer = raw.answer.trim()
    if (answer.isEmpty() || answer.contains(NO_EVIDENCE_MESSAGE) || verified.isEmpty()) {
        return AssistantQaAnswer(
            question = question,
            answer = NO_EVIDENCE_MESSAGE,
            citations = emptyList(),
            grounded = false,
            fallbackQuotesOnly = false,
        )
    }

    val allEvidenceText = evidence.joinToString("\n") { it.text }
    val embeddedQuotes = Regex("[“「\"]([^”」\"]{4,})[”」\"]").findAll(answer)
        .map { it.groupValues[1].trim() }
        .toList()
    val hasFabricatedInlineQuote = embeddedQuotes.any { q -> !allEvidenceText.contains(q) }
    if (hasFabricatedInlineQuote) {
        return AssistantQaAnswer(
            question = question,
            answer = "已为你核对到以下已读原文片段：\n" + verified.joinToString("\n") { "「${it.quote}」" },
            citations = verified,
            grounded = true,
            fallbackQuotesOnly = true,
        )
    }

    return AssistantQaAnswer(
        question = question,
        answer = answer,
        citations = verified,
        grounded = true,
        fallbackQuotesOnly = false,
    )
}
