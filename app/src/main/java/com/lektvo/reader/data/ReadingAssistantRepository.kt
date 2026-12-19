package com.lektvo.reader.data

import androidx.room.withTransaction
import com.lektvo.reader.data.assistant.AssistantClient
import com.lektvo.reader.data.assistant.AssistantSecretStore
import com.lektvo.reader.data.db.ChapterSummaryEntity
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.domain.assistant.AssistantCitation
import com.lektvo.reader.domain.assistant.AssistantConfig
import com.lektvo.reader.domain.assistant.AssistantException
import com.lektvo.reader.domain.assistant.AssistantQaAnswer
import com.lektvo.reader.domain.assistant.BookAssistantOverview
import com.lektvo.reader.domain.assistant.ChapterSummaryResult
import com.lektvo.reader.domain.assistant.CharacterEntry
import com.lektvo.reader.domain.assistant.EvidenceChunk
import com.lektvo.reader.domain.assistant.NO_EVIDENCE_MESSAGE
import com.lektvo.reader.domain.assistant.StreamingEvidenceSelector
import com.lektvo.reader.domain.assistant.VerifiedStatement
import com.lektvo.reader.domain.assistant.buildChapterEvidenceChunks
import com.lektvo.reader.domain.assistant.extractConfirmedCharacterAliases
import com.lektvo.reader.domain.assistant.rangeSignature
import com.lektvo.reader.domain.assistant.verifyQaAnswer
import com.lektvo.reader.domain.assistant.verifySummaryResponse
import com.lektvo.reader.domain.memory.FIRST_READING_ROUND
import com.lektvo.reader.domain.memory.TextRange
import com.lektvo.reader.domain.memory.chapterFingerprint
import com.lektvo.reader.domain.memory.memoryKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class ReadingAssistantRepository(
    private val db: LektvoDatabase,
    private val books: BookRepository,
    private val memory: ReadingMemoryRepository,
    private val settings: SettingsStore,
    private val secrets: AssistantSecretStore,
    private val client: AssistantClient,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val dao = db.readingAssistantDao()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val globalEpoch = AtomicLong(0L)
    private val bookEpochs = ConcurrentHashMap<String, AtomicLong>()
    private val activeJobs = ConcurrentHashMap<String, MutableSet<Job>>()

    private fun epochFor(bookId: String): AtomicLong =
        bookEpochs.computeIfAbsent(bookId) { AtomicLong(0L) }

    private fun jobsFor(bookId: String): MutableSet<Job> =
        activeJobs.computeIfAbsent(bookId) { Collections.newSetFromMap(ConcurrentHashMap()) }

    private suspend fun activeRound(bookId: String): Int =
        db.bookDao().findById(bookId)?.currentRound?.coerceAtLeast(FIRST_READING_ROUND) ?: FIRST_READING_ROUND

    /**
     * 停用书童时调用：递增全局代数并立即取消全部在途生成/问答任务，防止迟到结果落库。
     */
    fun cancelAllActive() {
        globalEpoch.incrementAndGet()
        activeJobs.values.forEach { set ->
            set.toList().forEach { it.cancel() }
            set.clear()
        }
    }

    /**
     * 取消某本书的在途任务并推进该书代数。
     */
    fun cancelBook(bookId: String) {
        epochFor(bookId).incrementAndGet()
        activeJobs[bookId]?.let { set ->
            set.toList().forEach { it.cancel() }
            set.clear()
        }
    }

    /**
     * 清理本书生成记录（保留私人留意、眉批与书笺），同时阻断在途旧请求回写。
     */
    suspend fun clearBook(bookId: String) = withContext(Dispatchers.IO) {
        cancelBook(bookId)
        dao.deleteByBook(bookId)
    }

    /**
     * 清理全部书童生成记录并取消所有在途任务。
     */
    suspend fun clearAll() = withContext(Dispatchers.IO) {
        cancelAllActive()
        dao.deleteAll()
    }

    /**
     * 删书时调用：先递增代数并取消在途任务，再由数据库级联清理。
     */
    fun onBookDeleted(bookId: String) {
        cancelBook(bookId)
    }

    /**
     * 撤回补录、章节修订或阅读边界变化时调用：
     * 仅使指纹或已读区间签名不再匹配的章节摘要失效，保留未受影响的有效摘要。
     * 指定 [chapterKey] 时仅校验该章，避免每次翻页对全书已读章节做磁盘读取与 SHA-256。
     */
    suspend fun invalidateStale(bookId: String, chapterKey: String? = null) = withContext(Dispatchers.IO) {
        val round = activeRound(bookId)
        val existing = dao.listByBook(bookId, round)
        val targets = if (chapterKey == null) {
            cancelBook(bookId)
            existing
        } else {
            existing.filter { it.chapterKey == chapterKey }
        }
        if (targets.isEmpty()) return@withContext
        if (chapterKey != null) cancelBook(bookId)
        val targetKeys = targets.map { it.chapterKey }.toSet()
        val validMetas = memory.validReadMetas(bookId, round, chapterKeys = targetKeys)
            .associateBy { it.chapter.memoryKey() }
        for (row in targets) {
            val meta = validMetas[row.chapterKey]
            val stillValid = meta != null &&
                meta.fingerprint == row.fingerprint &&
                rangeSignature(meta.ranges) == row.rangeSignature
            if (!stillValid) {
                dao.deleteChapter(bookId, round, row.chapterKey)
            }
        }
    }

    /**
     * 仅根据当前轮次已读且指纹核验通过的区间构造本书正文证据片段。
     */
    suspend fun collectBookEvidence(bookId: String, round: Int? = null): List<EvidenceChunk> = withContext(Dispatchers.IO) {
        val readingRound = round ?: activeRound(bookId)
        val chunks = mutableListOf<EvidenceChunk>()
        var nextIndex = 1
        memory.forEachValidReadState(bookId, readingRound) { state ->
            val built = buildChapterEvidenceChunks(
                chapterKey = state.chapter.memoryKey(),
                chapterTitle = state.chapter.title,
                chapterOrdinal = state.chapter.ordinal,
                fingerprint = state.fingerprint,
                fullText = state.text,
                allowedRanges = state.ranges,
                startIndex = nextIndex,
            )
            chunks += built
            nextIndex += built.size
        }
        chunks
    }

    /** 流式筛选问答证据块：逐章切块即打分淘汰，不在内存中同时保留全书正文与全量块。 */
    private suspend fun selectBookEvidenceForQuestion(
        bookId: String,
        round: Int,
        question: String,
    ): List<EvidenceChunk> = withContext(Dispatchers.IO) {
        val selector = StreamingEvidenceSelector(question)
        var nextIndex = 1
        memory.forEachValidReadState(bookId, round) { state ->
            val built = buildChapterEvidenceChunks(
                chapterKey = state.chapter.memoryKey(),
                chapterTitle = state.chapter.title,
                chapterOrdinal = state.chapter.ordinal,
                fingerprint = state.fingerprint,
                fullText = state.text,
                allowedRanges = state.ranges,
                startIndex = nextIndex,
            )
            selector.offerAll(built)
            nextIndex += built.size
        }
        selector.build()
    }

    /**
     * 读取当前轮次仍然有效的已缓存书童总览（不发起模型请求）。
     * 先查已缓存摘要，若为空直接返回；非空时仅核验对应章节的指纹与已读区间，不把全书正文装入内存。
     */
    suspend fun loadValidOverview(bookId: String, config: AssistantConfig? = null): BookAssistantOverview =
        withContext(Dispatchers.IO) {
            val resolvedConfig = config ?: settings.assistantConfig.first()
            val round = activeRound(bookId)
            val sig = resolvedConfig.configSignature()
            val matchingRows = dao.listByBook(bookId, round).filter { it.configSignature == sig }
            if (matchingRows.isEmpty()) {
                return@withContext aggregateOverview(bookId, round, emptyList())
            }
            val targetKeys = matchingRows.mapTo(hashSetOf()) { it.chapterKey }
            val metasByKey = memory.validReadMetas(bookId, round, chapterKeys = targetKeys)
                .associateBy { it.chapter.memoryKey() }
            val validResults = matchingRows.mapNotNull { row ->
                val meta = metasByKey[row.chapterKey] ?: return@mapNotNull null
                if (meta.fingerprint != row.fingerprint) return@mapNotNull null
                if (rangeSignature(meta.ranges) != row.rangeSignature) return@mapNotNull null
                decodeEntity(row)
            }
            aggregateOverview(bookId, round, validResults)
        }

    /**
     * 增量生成或复用章节摘要、人物志、当前目标与未解线索。
     * - 重复打开时复用指纹、区间签名与配置版本均未变化的缓存结果
     * - 修订章节或边界变化仅使相关章节重新生成
     * - 指定 [targetChapterKey] 时仅对该章当前可用范围重新生成
     */
    suspend fun generateIncrementalOverview(
        bookId: String,
        targetChapterKey: String? = null,
        maxNewChapters: Int = 6,
    ): BookAssistantOverview = withContext(Dispatchers.IO) {
        val config = settings.assistantConfig.first()
        if (!config.isReadyForRequests()) {
            throw AssistantException(AssistantException.Kind.DISABLED, "书童未启用或未确认")
        }
        val gEpoch = globalEpoch.get()
        val bEpoch = epochFor(bookId).get()
        val round = activeRound(bookId)
        val configSig = config.configSignature()
        val apiKey = secrets.readApiKey()
        val aliases = extractConfirmedCharacterAliases(memory.confirmedCharacterAliasGroups(bookId, round))

        trackJob(bookId) {
            val metas = memory.validReadMetas(bookId, round)
            val metasByKey = metas.associateBy { it.chapter.memoryKey() }

            // 先清理本轮中已经失效的旧摘要（正文修订或边界缩小），全程不驻留各章正文
            val existingRows = dao.listByBook(bookId, round)
            val validExisting = linkedMapOf<String, ChapterSummaryResult>()
            for (row in existingRows) {
                val meta = metasByKey[row.chapterKey]
                val matches = meta != null &&
                    meta.fingerprint == row.fingerprint &&
                    rangeSignature(meta.ranges) == row.rangeSignature &&
                    row.configSignature == configSig
                if (matches) {
                    decodeEntity(row)?.let { validExisting[row.chapterKey] = it }
                } else {
                    dao.deleteChapter(bookId, round, row.chapterKey)
                }
            }

            val candidates = if (targetChapterKey != null) {
                metas.filter { it.chapter.memoryKey() == targetChapterKey }
            } else {
                metas.filter { it.chapter.memoryKey() !in validExisting }.takeLast(maxNewChapters)
            }

            for (candidateMeta in candidates) {
                currentCoroutineContext().ensureActive()
                ensureNotStale(bookId, gEpoch, bEpoch)
                val chapterKey = candidateMeta.chapter.memoryKey()
                val state = memory.validReadStates(bookId, round, chapterKeys = setOf(chapterKey))
                    .firstOrNull() ?: continue
                val evidence = buildChapterEvidenceChunks(
                    chapterKey = chapterKey,
                    chapterTitle = state.chapter.title,
                    chapterOrdinal = state.chapter.ordinal,
                    fingerprint = state.fingerprint,
                    fullText = state.text,
                    allowedRanges = state.ranges,
                    startIndex = 1,
                )
                if (evidence.isEmpty()) continue
                val raw = client.generateChapterSummary(
                    config = config,
                    apiKey = apiKey,
                    chapterTitle = state.chapter.title,
                    evidence = evidence,
                    knownAliases = aliases,
                )
                currentCoroutineContext().ensureActive()
                ensureNotStale(bookId, gEpoch, bEpoch)

                val expectedRangeSig = rangeSignature(state.ranges)
                val verified = verifySummaryResponse(
                    bookId = bookId,
                    round = round,
                    chapterKey = chapterKey,
                    chapterTitle = state.chapter.title,
                    chapterOrdinal = state.chapter.ordinal,
                    fingerprint = state.fingerprint,
                    rangeSignature = expectedRangeSig,
                    configSignature = configSig,
                    raw = raw,
                    evidence = evidence,
                    confirmedAliases = aliases,
                    updatedAt = clock(),
                )

                // 回写前再次校验开关、代数、书籍存在、轮次与当前已读边界
                val saved = persistSummaryIfValid(
                    bookId = bookId,
                    round = round,
                    chapterKey = chapterKey,
                    expectedFingerprint = state.fingerprint,
                    expectedRangeSig = expectedRangeSig,
                    gEpoch = gEpoch,
                    bEpoch = bEpoch,
                    result = verified,
                )
                if (saved) {
                    validExisting[chapterKey] = verified
                }
            }

            ensureNotStale(bookId, gEpoch, bEpoch)
            val ordered = metas.mapNotNull { validExisting[it.chapter.memoryKey()] }
            aggregateOverview(bookId, round, ordered)
        }
    }

    /**
     * 书内问答：仅发送当前轮次已读证据片段与本次问题，并严格核验每条出处。
     */
    suspend fun askQuestion(bookId: String, question: String): AssistantQaAnswer = withContext(Dispatchers.IO) {
        val trimmed = question.trim()
        if (trimmed.isEmpty()) {
            return@withContext AssistantQaAnswer(trimmed, NO_EVIDENCE_MESSAGE, emptyList(), grounded = false)
        }
        val config = settings.assistantConfig.first()
        if (!config.isReadyForRequests()) {
            throw AssistantException(AssistantException.Kind.DISABLED, "书童未启用或未确认")
        }
        val gEpoch = globalEpoch.get()
        val bEpoch = epochFor(bookId).get()
        val round = activeRound(bookId)
        val apiKey = secrets.readApiKey()

        trackJob(bookId) {
            val selected = selectBookEvidenceForQuestion(bookId, round, trimmed)
            if (selected.isEmpty()) {
                return@trackJob AssistantQaAnswer(trimmed, NO_EVIDENCE_MESSAGE, emptyList(), grounded = false)
            }
            val aliases = extractConfirmedCharacterAliases(memory.confirmedCharacterAliasGroups(bookId, round))
            currentCoroutineContext().ensureActive()
            ensureNotStale(bookId, gEpoch, bEpoch)

            val raw = client.answerQuestion(
                config = config,
                apiKey = apiKey,
                question = trimmed,
                evidence = selected,
                knownAliases = aliases,
            )
            currentCoroutineContext().ensureActive()
            ensureNotStale(bookId, gEpoch, bEpoch)
            if (!settings.assistantConfig.first().isReadyForRequests() || !books.exists(bookId)) {
                throw AssistantException(AssistantException.Kind.CANCELLED, "书童已停用或书籍已删除")
            }
            verifyQaAnswer(trimmed, raw, selected)
        }
    }

    /**
     * 校验一条出处是否仍可在当前轮次已读正文中回看（返回对应章序号与原文起始偏移）。
     */
    suspend fun resolveCitationForLookback(bookId: String, citation: AssistantCitation): Pair<Int, Int>? =
        withContext(Dispatchers.IO) {
            val round = activeRound(bookId)
            val meta = memory.validReadMetas(bookId, round, chapterKeys = setOf(citation.chapterKey))
                .firstOrNull()
                ?: return@withContext null
            if (meta.fingerprint != citation.fingerprint) return@withContext null
            val target = TextRange(citation.start, citation.endExclusive)
            val insideReadRange = meta.ranges.any { it.contains(target) }
            if (!insideReadRange) return@withContext null
            meta.chapter.ordinal to citation.start
        }

    private suspend fun persistSummaryIfValid(
        bookId: String,
        round: Int,
        chapterKey: String,
        expectedFingerprint: String,
        expectedRangeSig: String,
        gEpoch: Long,
        bEpoch: Long,
        result: ChapterSummaryResult,
    ): Boolean {
        if (globalEpoch.get() != gEpoch || epochFor(bookId).get() != bEpoch) return false
        if (!settings.assistantConfig.first().isReadyForRequests()) return false

        // 仅校验目标单章当前有效范围仍未缩小或修订，不扫描全书其它章节
        val currentMeta = memory.validReadMetas(bookId, round, chapterKeys = setOf(chapterKey))
            .firstOrNull()
            ?: return false
        if (currentMeta.fingerprint != expectedFingerprint) return false
        if (rangeSignature(currentMeta.ranges) != expectedRangeSig) return false

        return db.withTransaction {
            if (globalEpoch.get() != gEpoch || epochFor(bookId).get() != bEpoch) return@withTransaction false
            val book = db.bookDao().findById(bookId) ?: return@withTransaction false
            if (book.currentRound.coerceAtLeast(FIRST_READING_ROUND) != round) return@withTransaction false
            dao.upsert(encodeEntity(result))
            true
        }
    }

    private suspend fun ensureNotStale(bookId: String, gEpoch: Long, bEpoch: Long) {
        if (globalEpoch.get() != gEpoch || epochFor(bookId).get() != bEpoch) {
            throw AssistantException(AssistantException.Kind.CANCELLED, "请求已取消")
        }
        if (!settings.assistantConfig.first().isReadyForRequests()) {
            throw AssistantException(AssistantException.Kind.DISABLED, "书童已停用")
        }
    }

    private suspend fun <T> trackJob(bookId: String, block: suspend () -> T): T {
        val job = currentCoroutineContext()[Job]
        val set = jobsFor(bookId)
        if (job != null) set.add(job)
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } finally {
            if (job != null) set.remove(job)
        }
    }

    private fun aggregateOverview(
        bookId: String,
        round: Int,
        summaries: List<ChapterSummaryResult>,
    ): BookAssistantOverview {
        val charMap = linkedMapOf<String, CharacterEntry>()
        for (summary in summaries) {
            for (c in summary.characters) {
                val existing = charMap[c.name]
                charMap[c.name] = if (existing == null) {
                    c
                } else {
                    c.copy(
                        aliases = (existing.aliases + c.aliases).distinct(),
                        citations = (c.citations + existing.citations)
                            .distinctBy { "${it.chapterKey}:${it.start}:${it.endExclusive}" },
                    )
                }
            }
        }
        return BookAssistantOverview(
            bookId = bookId,
            round = round,
            summaries = summaries,
            characters = charMap.values.toList(),
            goals = summaries.flatMap { it.goals }.distinctBy { it.text },
            events = summaries.flatMap { it.events }.distinctBy { it.text },
            openThreads = summaries.flatMap { it.openThreads }.distinctBy { it.text },
        )
    }

    private fun encodeEntity(result: ChapterSummaryResult): ChapterSummaryEntity {
        val payload = StoredSummaryPayload(
            citations = result.citations.map(::toStoredCitation),
            characters = result.characters.map { c ->
                StoredCharacter(c.name, c.aliases, c.status, c.citations.map(::toStoredCitation))
            },
            goals = result.goals.map { StoredStatement(it.text, it.citations.map(::toStoredCitation)) },
            events = result.events.map { StoredStatement(it.text, it.citations.map(::toStoredCitation)) },
            openThreads = result.openThreads.map { StoredStatement(it.text, it.citations.map(::toStoredCitation)) },
        )
        return ChapterSummaryEntity(
            bookId = result.bookId,
            round = result.round,
            chapterKey = result.chapterKey,
            chapterTitle = result.chapterTitle,
            chapterOrdinal = result.chapterOrdinal,
            fingerprint = result.fingerprint,
            rangeSignature = result.rangeSignature,
            configSignature = result.configSignature,
            summary = result.summary,
            payloadJson = json.encodeToString(payload),
            updatedAt = result.updatedAt,
        )
    }

    private fun decodeEntity(entity: ChapterSummaryEntity): ChapterSummaryResult? {
        val payload = runCatching {
            json.decodeFromString<StoredSummaryPayload>(entity.payloadJson)
        }.getOrNull() ?: return null
        return ChapterSummaryResult(
            bookId = entity.bookId,
            round = entity.round,
            chapterKey = entity.chapterKey,
            chapterTitle = entity.chapterTitle,
            chapterOrdinal = entity.chapterOrdinal,
            fingerprint = entity.fingerprint,
            rangeSignature = entity.rangeSignature,
            configSignature = entity.configSignature,
            summary = entity.summary,
            citations = payload.citations.map(::fromStoredCitation),
            characters = payload.characters.map {
                CharacterEntry(it.name, it.aliases, it.status, it.citations.map(::fromStoredCitation))
            },
            goals = payload.goals.map { VerifiedStatement(it.text, it.citations.map(::fromStoredCitation)) },
            events = payload.events.map { VerifiedStatement(it.text, it.citations.map(::fromStoredCitation)) },
            openThreads = payload.openThreads.map { VerifiedStatement(it.text, it.citations.map(::fromStoredCitation)) },
            updatedAt = entity.updatedAt,
        )
    }

    private fun toStoredCitation(c: AssistantCitation) = StoredCitation(
        c.evidenceId, c.chapterKey, c.chapterTitle, c.chapterOrdinal, c.fingerprint, c.start, c.endExclusive, c.quote,
    )

    private fun fromStoredCitation(c: StoredCitation) = AssistantCitation(
        c.evidenceId, c.chapterKey, c.chapterTitle, c.chapterOrdinal, c.fingerprint, c.start, c.endExclusive, c.quote,
    )

    @Serializable
    private data class StoredCitation(
        val evidenceId: String,
        val chapterKey: String,
        val chapterTitle: String,
        val chapterOrdinal: Int,
        val fingerprint: String,
        val start: Int,
        val endExclusive: Int,
        val quote: String,
    )

    @Serializable
    private data class StoredStatement(
        val text: String,
        val citations: List<StoredCitation>,
    )

    @Serializable
    private data class StoredCharacter(
        val name: String,
        val aliases: List<String> = emptyList(),
        val status: String,
        val citations: List<StoredCitation>,
    )

    @Serializable
    private data class StoredSummaryPayload(
        val citations: List<StoredCitation> = emptyList(),
        val characters: List<StoredCharacter> = emptyList(),
        val goals: List<StoredStatement> = emptyList(),
        val events: List<StoredStatement> = emptyList(),
        val openThreads: List<StoredStatement> = emptyList(),
    )
}
