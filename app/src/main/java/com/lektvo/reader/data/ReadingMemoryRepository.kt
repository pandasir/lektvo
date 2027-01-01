package com.lektvo.reader.data

import androidx.room.withTransaction
import com.lektvo.reader.data.db.*
import com.lektvo.reader.data.source.ChapterCache
import com.lektvo.reader.domain.memory.*
import com.lektvo.reader.domain.model.Chapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.withContext
import java.io.IOException

class ReadingMemoryRepository(
    private val db: LektvoDatabase,
    private val books: BookRepository,
    private val local: LocalTxtSource,
    private val cache: ChapterCache,
    private val onRangesChanged: (suspend (String) -> Unit)? = null,
    private val onChapterRangeChanged: (suspend (bookId: String, chapterKey: String) -> Unit)? = null,
    private val onReunion: (suspend (bookId: String, round: Int, record: ReadingMemoryEntity, chapterTitle: String, occurredAt: Long) -> Unit)? = null,
    private val onSessionRecorded: (suspend (bookId: String, round: Int, chapterTitle: String, occurredAt: Long, previousEndedAt: Long?) -> Unit)? = null,
) {
    private val dao = db.readingMemoryDao()
    private val sessions = db.readingSessionDao()

    private suspend fun activeRound(bookId: String): Int =
        db.bookDao().findById(bookId)?.currentRound?.coerceAtLeast(FIRST_READING_ROUND) ?: FIRST_READING_ROUND

    fun observeLastReading() = sessions.observeLastReadingActiveRound()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(bookId: String) = db.bookDao().observeBook(bookId).flatMapLatest { book ->
        dao.observe(bookId, book?.currentRound?.coerceAtLeast(FIRST_READING_ROUND) ?: FIRST_READING_ROUND)
    }

    fun observeRound(bookId: String, round: Int) = dao.observe(bookId, round)
    fun observeAll() = dao.observeAll()
    suspend fun find(bookId: String, recordId: String) = dao.record(recordId)?.takeIf { it.bookId == bookId }
    suspend fun delete(record: ReadingMemoryEntity) = dao.deleteRecord(record.id)
    suspend fun save(record: ReadingMemoryEntity, editing: Boolean) = db.withTransaction {
        if (editing) {
            val current = checkNotNull(dao.record(record.id))
            check(dao.updateRecord(record.copy(anchor = current.anchor, archivedAt = current.archivedAt)) == 1)
        } else {
            val anchor = record.anchor
            val chapter = db.chapterDao().find(record.bookId, anchor.chapterOrdinal)?.toDomain()
            check(chapter != null && chapter.memoryKey() == anchor.chapterKey)
            merge(chapter, anchor.fingerprint, TextRange(anchor.start, anchor.endExclusive), manual = false, readingRound = record.round)
            dao.insertRecord(record)
        }
    }

    suspend fun archive(record: ReadingMemoryEntity) = db.withTransaction {
        val current = dao.record(record.id) ?: return@withTransaction
        val now = System.currentTimeMillis()
        dao.updateRecord(current.copy(archivedAt = now, updatedAt = now))
    }

    suspend fun relink(record: ReadingMemoryEntity, anchor: TextAnchor) = db.withTransaction {
        val current = checkNotNull(dao.record(record.id))
        val chapter = db.chapterDao().find(record.bookId, anchor.chapterOrdinal)?.toDomain()
        check(chapter != null && chapter.memoryKey() == anchor.chapterKey)
        merge(chapter, anchor.fingerprint, TextRange(anchor.start, anchor.endExclusive), manual = false, readingRound = current.round)
        check(dao.updateRecord(current.copy(anchor = anchor, updatedAt = System.currentTimeMillis())) == 1)
    }

    data class RecapSegment(
        val chapter: Chapter,
        val text: String,
        val range: TextRange,
        val fingerprint: String = "",
        val round: Int = FIRST_READING_ROUND,
    ) {
        /** 构造用于临时原文回看的锚点（严格停留在已核实原文与范围内）。 */
        fun toAnchor(): TextAnchor = TextAnchor(
            chapterKey = chapter.memoryKey(),
            chapterTitle = chapter.title,
            chapterOrdinal = chapter.ordinal,
            fingerprint = fingerprint,
            start = range.start,
            endExclusive = range.end,
            excerpt = text,
            before = "",
            after = "",
        )
    }

    data class ReadingRecap(
        val bookId: String,
        val daysAway: Long,
        val endedAt: Long,
        val session: ReadingSessionEntity?,
        val segments: List<RecapSegment>,
        val memories: List<ReadingMemoryEntity>,
        val round: Int = FIRST_READING_ROUND,
        val hasMissingRecent: Boolean = false,
    )

    suspend fun recap(bookId: String, now: Long = System.currentTimeMillis(), round: Int? = null): ReadingRecap? = withContext(Dispatchers.IO) {
        val readingRound = round ?: activeRound(bookId)
        val latest = sessions.sessions(bookId, readingRound).firstOrNull() ?: return@withContext null
        val chapters = books.chapters(bookId)
        val recentIds = sessions.sessions(bookId, readingRound).take(3).map { it.id }.toSet()
        val rows = sessions.chapters(bookId, readingRound).filter { it.sessionId in recentIds }
        val chapterByKey = chapters.associateBy { it.memoryKey() }
        val rowsByChapter = rows.groupBy { it.chapterKey }
        val coalescedByChapter = linkedMapOf<String, List<TextRange>>()
        var missingRecent = false
        val segments = rowsByChapter.entries.mapNotNull { (chapterKey, chapterRows) ->
            val chapter = chapterByKey[chapterKey]
            if (chapter == null) {
                missingRecent = true
                return@mapNotNull null
            }
            val text = loadLocal(chapter)
            if (text == null) {
                missingRecent = true
                return@mapNotNull null
            }
            val fp = chapterFingerprint(text)
            val validRowRanges = chapterRows.mapNotNull { row ->
                if (row.fingerprint != fp) return@mapNotNull null
                if (row.start < 0 || row.start >= row.endExclusive || row.endExclusive > text.length) return@mapNotNull null
                TextRange(row.start, row.endExclusive)
            }
            if (validRowRanges.size < chapterRows.size) {
                missingRecent = true
            }
            if (validRowRanges.isEmpty()) return@mapNotNull null
            val merged = validRowRanges.coalesce()
            coalescedByChapter[chapterKey] = merged
            val latestRowRange = validRowRanges.first()
            val displayRange = merged.firstOrNull { it.contains(latestRowRange) } ?: merged.last()
            RecapSegment(
                chapter = chapter,
                text = text.substring(displayRange.start, displayRange.end),
                range = displayRange,
                fingerprint = fp,
                round = readingRound,
            )
        }
        val records = dao.records(bookId, readingRound).filter { record ->
            val target = TextRange(record.anchor.start, record.anchor.endExclusive)
            coalescedByChapter[record.anchor.chapterKey].orEmpty().any { it.contains(target) }
        }
        ReadingRecap(
            bookId = bookId,
            daysAway = daysSinceReading(latest.endedAt, now),
            endedAt = latest.endedAt,
            session = latest,
            segments = segments,
            memories = records,
            round = readingRound,
            hasMissingRecent = missingRecent,
        )
    }

    suspend fun loadLocal(chapter: Chapter): String? = withContext(Dispatchers.IO) {
        try {
            val url = chapter.remoteUrl
            if (url == null) local.load(chapter).takeIf(String::isNotEmpty)
            else cache.read(chapter.bookId, url)
        } catch (_: IOException) {
            null
        }
    }

    suspend fun recordVisible(chapter: Chapter, fingerprint: String, range: TextRange) {
        var changed = false
        db.withTransaction {
            val actual = db.chapterDao().find(chapter.bookId, chapter.ordinal)?.toDomain()
            val readingRound = activeRound(chapter.bookId)
            if (actual?.memoryKey() == chapter.memoryKey()) {
                merge(chapter, fingerprint, range, manual = false, readingRound = readingRound)
                changed = true
            }
        }
        if (changed) notifyChapterRangeChanged(chapter.bookId, chapter.memoryKey())
    }

    suspend fun recordReading(checkpoint: ReadingCheckpoint) {
        var notifyPreviousEnd: Long? = null
        var shouldNotifySession = false
        var rangesChanged = false
        val chapterKey = checkpoint.viewport.chapter.memoryKey()
        db.withTransaction {
            val (chapter, fingerprint, range) = checkpoint.viewport
            val key = chapterKey
            val actual = db.chapterDao().find(chapter.bookId, chapter.ordinal)?.toDomain()
            if (actual?.memoryKey() != key) return@withTransaction
            val previous = sessions.find(checkpoint.sessionId)
            check(previous == null || (previous.bookId == chapter.bookId && previous.round == checkpoint.round))
            val newStep = previous == null || checkpoint.step > previous.lastStep
            if (previous != null && (checkpoint.step < previous.lastStep ||
                    (!newStep && checkpoint.durationMs <= previous.lastStepDurationMs))) return@withTransaction
            if (previous == null) {
                notifyPreviousEnd = sessions.sessions(chapter.bookId, checkpoint.round).firstOrNull()?.endedAt
                shouldNotifySession = true
            }
            val newChars = if (newStep) {
                val alreadyRead = dao.overlapping(chapter.bookId, checkpoint.round, key, fingerprint, range.start, range.end)
                    .map { TextRange(maxOf(it.start, range.start), minOf(it.endExclusive, range.end)) }
                    .coalesce().sumOf { it.end - it.start }
                merge(chapter, fingerprint, range, manual = false, readingRound = checkpoint.round)
                range.end - range.start - alreadyRead
            } else 0
            val increment = checkpoint.durationMs - if (newStep) 0 else checkNotNull(previous).lastStepDurationMs
            sessions.save(ReadingSessionEntity(checkpoint.sessionId, chapter.bookId, checkpoint.round,
                (previous?.durationMs ?: 0) + increment, (previous?.newChars ?: 0) + newChars,
                maxOf(previous?.endedAt ?: 0, checkpoint.endedAt), checkpoint.step, checkpoint.durationMs))
            if (newStep) {
                val existing = sessions.findChapter(checkpoint.sessionId, key, fingerprint)
                val mergedRange = if (existing != null) {
                    val candidateStart = minOf(existing.start, range.start)
                    val candidateEnd = maxOf(existing.endExclusive, range.end)
                    val contiguousOrCovered =
                        (existing.start <= range.end && range.start <= existing.endExclusive) ||
                            dao.overlapping(chapter.bookId, checkpoint.round, key, fingerprint, candidateStart, candidateEnd)
                                .map { TextRange(it.start, it.endExclusive) }
                                .coalesce()
                                .any { it.start <= candidateStart && it.end >= candidateEnd }
                    if (contiguousOrCovered) TextRange(candidateStart, candidateEnd) else range
                } else {
                    range
                }
                sessions.saveChapter(ReadingSessionChapterEntity(checkpoint.sessionId, key, fingerprint,
                    mergedRange.start, mergedRange.end, checkpoint.step))
                rangesChanged = true
            }
        }
        // 在事务外通知监听方，避免在 Room 单线程事务中切 Dispatchers.IO 导致死锁
        if (rangesChanged) {
            notifyChapterRangeChanged(checkpoint.viewport.chapter.bookId, chapterKey)
        }
        if (shouldNotifySession) {
            onSessionRecorded?.invoke(
                checkpoint.viewport.chapter.bookId,
                checkpoint.round,
                checkpoint.viewport.chapter.title,
                checkpoint.endedAt,
                notifyPreviousEnd,
            )
        }
    }

    private suspend fun notifyChapterRangeChanged(bookId: String, chapterKey: String) {
        val targeted = onChapterRangeChanged
        if (targeted != null) {
            targeted.invoke(bookId, chapterKey)
        } else {
            onRangesChanged?.invoke(bookId)
        }
    }

    private suspend fun merge(chapter: Chapter, fingerprint: String, range: TextRange, manual: Boolean, readingRound: Int) {
        val book = chapter.bookId
        val key = chapter.memoryKey()
        val touching = dao.touching(book, readingRound, key, fingerprint, manual, range.start, range.end)
        if (touching.any { it.start <= range.start && it.endExclusive >= range.end }) return
        dao.deleteTouching(book, readingRound, key, fingerprint, manual, range.start, range.end)
        dao.insertRange(ReadRangeEntity(book, readingRound, key, fingerprint, manual,
            minOf(range.start, touching.minOfOrNull { it.start } ?: range.start),
            maxOf(range.end, touching.maxOfOrNull { it.endExclusive } ?: range.end)))
    }

    suspend fun supplement(bookId: String, first: Int, last: Int): Int = withContext(Dispatchers.IO) {
        val readingRound = activeRound(bookId)
        var count = 0
        for (chapter in books.chapters(bookId).filter { it.ordinal in first..last }) {
            currentCoroutineContext().ensureActive()
            val text = loadLocal(chapter) ?: continue
            if (text.isEmpty()) continue
            val fingerprint = chapterFingerprint(text)
            db.withTransaction {
                if (db.chapterDao().find(bookId, chapter.ordinal)?.toDomain()?.memoryKey() == chapter.memoryKey()) {
                    merge(chapter, fingerprint, TextRange(0, text.length), manual = true, readingRound = readingRound)
                    count++
                }
            }
        }
        if (count > 0) onRangesChanged?.invoke(bookId)
        count
    }

    suspend fun withdraw(bookId: String) {
        dao.clearManual(bookId, activeRound(bookId))
        onRangesChanged?.invoke(bookId)
    }

    private fun validRanges(rows: List<ReadRangeEntity>, fingerprint: String, length: Int) =
        rows.asSequence().filter { it.fingerprint == fingerprint && it.endExclusive <= length }
            .map { TextRange(it.start, it.endExclusive) }.toList().coalesce()

    data class ValidChapterReadState(
        val chapter: Chapter,
        val fingerprint: String,
        val text: String,
        val ranges: List<TextRange>,
    )

    data class ValidChapterReadMeta(
        val chapter: Chapter,
        val fingerprint: String,
        val ranges: List<TextRange>,
    )

    /**
     * 流式逐章核验已读正文：同一时刻堆内存中最多只保留一章正文字符串，
     * 单章查询（[chapterKeys] 仅 1 项）直接走主键前缀与索引，不拉取全书章节列表。
     */
    suspend fun forEachValidReadState(
        bookId: String,
        round: Int? = null,
        chapterKeys: Set<String>? = null,
        consume: suspend (ValidChapterReadState) -> Unit,
    ) = withContext(Dispatchers.IO) {
        if (chapterKeys != null && chapterKeys.isEmpty()) return@withContext
        val readingRound = round ?: activeRound(bookId)
        if (chapterKeys != null && chapterKeys.size == 1) {
            val onlyKey = chapterKeys.first()
            val rows = dao.rangesForChapter(bookId, readingRound, onlyKey)
            if (rows.isEmpty()) return@withContext
            val chapter = books.chapterByMemoryKey(bookId, onlyKey) ?: return@withContext
            val text = loadLocal(chapter)?.takeIf(String::isNotEmpty) ?: return@withContext
            val fingerprint = chapterFingerprint(text)
            val ranges = validRanges(rows, fingerprint, text.length)
            if (ranges.isNotEmpty()) {
                consume(ValidChapterReadState(chapter, fingerprint, text, ranges))
            }
            return@withContext
        }
        val rowsByKey = dao.ranges(bookId, readingRound)
            .let { rows -> if (chapterKeys == null) rows else rows.filter { it.chapterKey in chapterKeys } }
            .groupBy { it.chapterKey }
        if (rowsByKey.isEmpty()) return@withContext
        for (chapter in books.chapters(bookId)) {
            currentCoroutineContext().ensureActive()
            val rows = rowsByKey[chapter.memoryKey()] ?: continue
            val text = loadLocal(chapter)?.takeIf(String::isNotEmpty) ?: continue
            val fingerprint = chapterFingerprint(text)
            val ranges = validRanges(rows, fingerprint, text.length)
            if (ranges.isNotEmpty()) {
                consume(ValidChapterReadState(chapter, fingerprint, text, ranges))
            }
        }
    }

    /** 仅保留核验后的元信息（指纹与已读区间），立即可回收各章完整正文 String。 */
    suspend fun validReadMetas(
        bookId: String,
        round: Int? = null,
        chapterKeys: Set<String>? = null,
    ): List<ValidChapterReadMeta> {
        val metas = ArrayList<ValidChapterReadMeta>()
        forEachValidReadState(bookId, round, chapterKeys) { state ->
            metas += ValidChapterReadMeta(state.chapter, state.fingerprint, state.ranges)
        }
        return metas
    }

    suspend fun validReadStates(
        bookId: String,
        round: Int? = null,
        chapterKeys: Set<String>? = null,
    ): List<ValidChapterReadState> {
        val states = ArrayList<ValidChapterReadState>()
        forEachValidReadState(bookId, round, chapterKeys) { state ->
            states += state
        }
        return states
    }

    suspend fun confirmedCharacterAliasGroups(bookId: String, round: Int? = null): List<String> = withContext(Dispatchers.IO) {
        val readingRound = round ?: activeRound(bookId)
        dao.records(bookId, readingRound)
            .filter { it.kind.equals("clue", ignoreCase = true) && it.category == "人物" && it.keywords.isNotBlank() }
            .map { it.keywords }
    }

    data class Match(val chapter: Chapter, val anchor: TextAnchor, val snippet: String)
    data class SearchBatch(val matches: List<Match> = emptyList(), val incomplete: Boolean = false)
    data class SearchBoundary(val chapter: Chapter, val offset: Int) {
        fun restrict(candidate: Chapter, range: TextRange): TextRange? = when {
            candidate.ordinal < chapter.ordinal -> range
            candidate.memoryKey() == chapter.memoryKey() -> range.before(offset)
            else -> null
        }
    }

    data class Passage(
        val chapter: Chapter,
        val range: TextRange,
        val text: String,
        val offset: Int,
        val fingerprint: String,
        val searchBoundary: SearchBoundary? = null,
        val round: Int = FIRST_READING_ROUND,
    )

    suspend fun commitPosition(bookId: String, passage: Passage, offset: Int): Pair<Chapter, String> =
        withContext(Dispatchers.IO) {
            val key = passage.chapter.memoryKey()
            val chapter = checkNotNull(books.chapters(bookId).singleOrNull { it.memoryKey() == key })
            val text = checkNotNull(loadLocal(chapter))
            check(chapterFingerprint(text) == passage.fingerprint && offset in passage.range.start until passage.range.end)
            db.withTransaction {
                val currentActiveRound = activeRound(bookId)
                // 旧轮回看不能覆盖活动轮次的正式阅读进度
                check(passage.round == currentActiveRound)
                check(db.chapterDao().find(bookId, chapter.ordinal)?.toDomain()?.memoryKey() == key)
                val rows = dao.rangesForChapter(bookId, currentActiveRound, key)
                check(validRanges(rows, passage.fingerprint, text.length).any { offset in it.start until it.end })
                books.saveProgress(bookId, chapter.ordinal, offset, chapter.remoteUrl)
            }
            chapter to text
        }

    fun search(chapter: Chapter, before: Int, keyword: String) = flow {
        val word = keyword.trim()
        if (word.isEmpty()) return@flow
        val readingRound = activeRound(chapter.bookId)
        val ranges = dao.ranges(chapter.bookId, readingRound).groupBy { it.chapterKey }
        val chapters = books.chapters(chapter.bookId)
        val origin = chapters.firstOrNull { it.memoryKey() == chapter.memoryKey() } ?: return@flow
        val knownKeys = chapters.mapTo(hashSetOf()) { it.memoryKey() }
        if (ranges.keys.any { it !in knownKeys }) emit(SearchBatch(incomplete = true))
        for (candidate in chapters.asReversed()) {
            currentCoroutineContext().ensureActive()
            if (candidate.ordinal > origin.ordinal) continue
            val rows = ranges[candidate.memoryKey()] ?: continue
            val text = loadLocal(candidate)
            if (!books.exists(chapter.bookId)) return@flow
            val fingerprint = text?.let(::chapterFingerprint)
            if (text == null || fingerprint == null) {
                emit(SearchBatch(incomplete = true))
                continue
            }
            val matches = mutableListOf<Match>()
            for (range in validRanges(rows, fingerprint, text.length)) {
                val bound = if (candidate.ordinal == origin.ordinal) range.before(before) ?: continue else range
                var start = text.indexOf(word, bound.start)
                while (start >= 0 && start <= bound.end - word.length) {
                    currentCoroutineContext().ensureActive()
                    val hit = TextRange(start, start + word.length)
                    val anchor = anchor(candidate, text, fingerprint, hit, bound)
                    matches.add(Match(candidate, anchor, anchor.before + anchor.excerpt + anchor.after))
                    start = text.indexOf(word, hit.end)
                }
            }
            if (matches.isNotEmpty() || rows.any { it.fingerprint != fingerprint }) {
                if (!books.exists(chapter.bookId)) return@flow
                emit(SearchBatch(matches.asReversed(), incomplete = rows.any { it.fingerprint != fingerprint }))
            }
        }
    }.buffer(0).flowOn(Dispatchers.IO).takeWhile { books.exists(chapter.bookId) }

    suspend fun makeAnchor(chapter: Chapter, fingerprint: String, text: String, selection: TextRange): TextAnchor {
        val readingRound = activeRound(chapter.bookId)
        val range = validRanges(dao.rangesForChapter(chapter.bookId, readingRound, chapter.memoryKey()),
            fingerprint, text.length).firstOrNull { it.contains(selection) } ?: selection
        return anchor(chapter, text, fingerprint, selection, range)
    }

    private fun anchor(chapter: Chapter, text: String, hash: String, hit: TextRange, allowed: TextRange): TextAnchor =
        TextAnchor(chapter.memoryKey(), chapter.title, chapter.ordinal, hash, hit.start, hit.end,
            text.substring(hit.start, hit.end),
            text.substring(safeStart(text, maxOf(allowed.start, hit.start - 24)), hit.start),
            text.substring(hit.end, safeEnd(text, minOf(allowed.end, hit.end + 24))))

    suspend fun passage(bookId: String, anchor: TextAnchor, searchBoundary: SearchBoundary? = null, round: Int? = null): Passage? = withContext(Dispatchers.IO) {
        val readingRound = round ?: activeRound(bookId)
        val chapters = books.chapters(bookId)
        val boundary = if (searchBoundary == null) null else {
            val current = chapters.singleOrNull { it.memoryKey() == searchBoundary.chapter.memoryKey() }
                ?: return@withContext null
            searchBoundary.copy(chapter = current)
        }
        val original = chapters.firstOrNull { it.memoryKey() == anchor.chapterKey }
        val rows = dao.ranges(bookId, readingRound).groupBy { it.chapterKey }
        val originalText = original?.let { loadLocal(it) }
        if (original != null && originalText != null && chapterFingerprint(originalText) == anchor.fingerprint &&
            anchor.start in originalText.indices && anchor.endExclusive in (anchor.start + 1)..originalText.length &&
            originalText.substring(anchor.start, anchor.endExclusive) == anchor.excerpt) {
            val range = validRanges(rows[anchor.chapterKey].orEmpty(), anchor.fingerprint, originalText.length)
                .mapNotNull { if (boundary == null) it else boundary.restrict(original, it) }
                .firstOrNull { it.contains(TextRange(anchor.start, anchor.endExclusive)) }
            return@withContext range?.let {
                Passage(original, it, originalText.substring(it.start, it.end), anchor.start, anchor.fingerprint, boundary, readingRound)
            }
        }
        if (boundary != null) return@withContext null
        val candidates = if (anchor.chapterKey.startsWith("txt:")) chapters else listOfNotNull(original)
        var match: Passage? = null
        for (chapter in candidates) {
            currentCoroutineContext().ensureActive()
            val text = (if (chapter == original) originalText else loadLocal(chapter)) ?: continue
            val hash = chapterFingerprint(text)
            val allowed = validRanges(rows[chapter.memoryKey()].orEmpty(), hash, text.length)
            if (anchor.excerpt.isEmpty()) continue
            var start = text.indexOf(anchor.excerpt)
            while (start >= 0) {
                val end = start + anchor.excerpt.length
                if (start >= anchor.before.length && text.regionMatches(start - anchor.before.length, anchor.before, 0, anchor.before.length) &&
                    text.regionMatches(end, anchor.after, 0, anchor.after.length)) {
                    if (match != null) return@withContext null
                    val range = allowed.firstOrNull { it.contains(TextRange(start, end)) } ?: return@withContext null
                    match = Passage(chapter, range, text.substring(range.start, range.end), start, hash, null, readingRound)
                }
                start = text.indexOf(anchor.excerpt, start + 1)
            }
        }
        match
    }

    suspend fun adjacent(passage: Passage, forward: Boolean): Passage? = withContext(Dispatchers.IO) {
        val chapter = passage.chapter
        val currentBookChapter = books.chapters(chapter.bookId).singleOrNull { it.memoryKey() == chapter.memoryKey() }
            ?: return@withContext null
        val current = loadLocal(currentBookChapter) ?: return@withContext null
        if (chapterFingerprint(current) != passage.fingerprint) return@withContext null
        if (if (forward) passage.range.end != current.length else passage.range.start != 0) return@withContext null
        val next = books.chapter(chapter.bookId, currentBookChapter.ordinal + if (forward) 1 else -1) ?: return@withContext null
        val text = loadLocal(next) ?: return@withContext null
        // 严格沿用发起回看时的轮次，防止旧轮回看跨入新一轮已读范围
        val rows = dao.rangesForChapter(chapter.bookId, passage.round, next.memoryKey())
        val fingerprint = chapterFingerprint(text)
        val boundary = passage.searchBoundary
        val ranges = validRanges(rows, fingerprint, text.length)
            .mapNotNull { if (boundary == null) it else boundary.restrict(next, it) }
        val range = if (forward) ranges.firstOrNull { it.start == 0 } else ranges.lastOrNull { it.end == text.length }
        range?.let {
            Passage(next, it, text.substring(it.start, it.end), if (forward) it.start else it.end - 1, fingerprint, boundary, passage.round)
        }
    }

    suspend fun reunions(chapter: Chapter, fingerprint: String, text: String, visible: TextRange): List<ReadingMemoryEntity> {
        val newReunions = mutableListOf<Triple<Int, ReadingMemoryEntity, Long>>()
        val result = db.withTransaction {
            val readingRound = activeRound(chapter.bookId)
            val ordinals = books.chapters(chapter.bookId).associate { it.memoryKey() to it.ordinal }
            val key = chapter.memoryKey()
            dao.records(chapter.bookId, readingRound).filter { record ->
                if (record.kind != "clue" || record.archivedAt != null || !record.reminders) return@filter false
                val origin = ordinals[record.anchor.chapterKey] ?: return@filter false
                if (chapter.ordinal <= origin) return@filter false
                val occurrences = dao.occurrences(record.id)
                val existing = occurrences.firstOrNull { it.chapterKey == key }
                if (existing != null) return@filter existing.fingerprint == fingerprint &&
                    visible.contains(TextRange(existing.start, existing.endExclusive))
                val latest = maxOf(origin, occurrences.maxOfOrNull { ordinals[it.chapterKey] ?: origin } ?: origin)
                if (chapter.ordinal - latest < record.interval) return@filter false
                val hit = record.keywordList().mapNotNull { word ->
                    val start = text.indexOf(word, visible.start)
                    if (start >= 0 && start <= visible.end - word.length) TextRange(start, start + word.length) else null
                }.minByOrNull { it.start } ?: return@filter false
                val now = System.currentTimeMillis()
                dao.insertOccurrence(MemoryOccurrenceEntity(record.id, key, fingerprint, hit.start, hit.end, now))
                newReunions.add(Triple(readingRound, record, now))
                true
            }
        }
        newReunions.forEach { (readingRound, record, occurredAt) ->
            onReunion?.invoke(chapter.bookId, readingRound, record, chapter.title, occurredAt)
        }
        return result
    }

    private fun safeStart(text: String, offset: Int) =
        if (offset in 1 until text.length && text[offset].isLowSurrogate()) offset + 1 else offset

    private fun safeEnd(text: String, offset: Int) =
        if (offset in 1 until text.length && text[offset].isLowSurrogate()) offset - 1 else offset
}

fun ReadingMemoryEntity.keywordList(): List<String> = keywords.lineSequence().map(String::trim)
    .filter(String::isNotEmpty).distinct().toList()
