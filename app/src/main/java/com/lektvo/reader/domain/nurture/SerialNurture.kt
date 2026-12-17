package com.lektvo.reader.domain.nurture

import com.lektvo.reader.domain.memory.FIRST_READING_ROUND
import com.lektvo.reader.domain.memory.memoryKey
import com.lektvo.reader.domain.model.Chapter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class NurtureTargetKind(val label: String) {
    CHAPTERS("章节数"),
    DATE("目标日期"),
    CHARS("字数"),
    DURATION("阅读时长"),
    VOLUME_END("本卷结束"),
    COMPLETION("全书完结"),
}

enum class NurturePlanStatus(val label: String) {
    ACTIVE("继续养着"),
    REACHED("已经养好"),
    DISMISSED("已解除"),
}

enum class TocEntryKind {
    CHAPTER,
    VOLUME,
    INVALID,
    DUPLICATE,
}

data class ClassifiedChapter(
    val chapter: Chapter,
    val kind: TocEntryKind,
    val uncertain: Boolean = false,
)

data class BookNurturePlan(
    val bookId: String,
    val planRound: Int,
    val readingRound: Int = FIRST_READING_ROUND,
    val status: NurturePlanStatus,
    val targetKind: NurtureTargetKind,
    val targetValue: Long,
    val targetVolumeName: String? = null,
    val startChapterKey: String? = null,
    val startChapterUrl: String? = null,
    val startChapterTitle: String = "",
    val startOrdinal: Int = 0,
    val startLost: Boolean = false,
    val accumulatedChapters: Int = 0,
    val accumulatedChars: Long = 0L,
    val estimatedCount: Int = 0,
    val lastCheckedAt: Long? = null,
    val lastSuccessAt: Long? = null,
    val lastError: String? = null,
    val reminderEnabled: Boolean = false,
    val notifiedAt: Long? = null,
    val notifyCount: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val dismissedAt: Long? = null,
) {
    val isActiveOrReached: Boolean get() = status != NurturePlanStatus.DISMISSED
    val isReached: Boolean get() = status == NurturePlanStatus.REACHED

    fun remainingChapters(): Int = when (targetKind) {
        NurtureTargetKind.CHAPTERS -> (targetValue.toInt() - accumulatedChapters).coerceAtLeast(0)
        else -> 0
    }
}

data class BookUpdateRecord(
    val id: String,
    val bookId: String,
    val checkedAt: Long,
    val addedChapters: Int,
    val removedChapters: Int,
    val totalChapters: Int,
    val addedUrls: List<String>,
)

data class NurtureProgressCalculation(
    val startFound: Boolean,
    val startOrdinal: Int,
    val accumulatedChapters: Int,
    val accumulatedChars: Long,
    val estimatedCount: Int,
    val uncertainCount: Int,
    val reached: Boolean,
)

object TocClassifier {
    private val volumeOnlyRegex = Regex(
        """^(?:第[一二三四五六七八九十百千万零〇两0-9]+[卷部篇]|卷[一二三四五六七八九十0-9]+|正文卷|VIP卷|番外卷|作品相关|Volume\s+\d+)(?:[\s:：\-—].*)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val chapterMarkerRegex = Regex(
        """(?:第[一二三四五六七八九十百千万零〇两0-9]+[章节回话幕]|^\d+[.、\s])""",
    )

    fun classify(
        chapters: List<Chapter>,
        excludedUrls: Set<String> = emptySet(),
    ): List<ClassifiedChapter> {
        val seenUrls = HashSet<String>(excludedUrls)
        return chapters.map { chapter ->
            val url = chapter.remoteUrl?.trim()
            val title = chapter.title.trim()
            val invalid = title.isEmpty() ||
                (url != null && (url.isEmpty() || url == "#" || url.startsWith("javascript:", ignoreCase = true)))
            if (invalid) {
                ClassifiedChapter(chapter, TocEntryKind.INVALID)
            } else if (isVolumeTitle(title)) {
                ClassifiedChapter(chapter, TocEntryKind.VOLUME)
            } else if (url != null && !seenUrls.add(url)) {
                ClassifiedChapter(chapter, TocEntryKind.DUPLICATE)
            } else {
                val uncertain = url == null && chapter.charCount == 0
                ClassifiedChapter(chapter, TocEntryKind.CHAPTER, uncertain = uncertain)
            }
        }
    }

    fun isVolumeTitle(title: String): Boolean {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return false
        return volumeOnlyRegex.matches(trimmed) && !chapterMarkerRegex.containsMatchIn(trimmed)
    }
}

object NurtureProgressCalculator {

    fun availableTargets(
        chapters: List<Chapter>,
        readingSpeed: ReadingSpeedEstimate,
        hasCompletionSignal: Boolean,
    ): Map<NurtureTargetKind, String?> {
        val hasKnownChars = chapters.any { it.charCount > 0 }
        val hasVolumes = chapters.any { TocClassifier.isVolumeTitle(it.title) }
        return mapOf(
            NurtureTargetKind.CHAPTERS to null,
            NurtureTargetKind.DATE to null,
            NurtureTargetKind.CHARS to if (hasKnownChars) null else "暂无章节字数样本",
            NurtureTargetKind.DURATION to when {
                !hasKnownChars -> "暂无章节字数样本"
                !readingSpeed.isReliable -> "需先积累至少 3 次且满 10 分钟阅读"
                else -> null
            },
            NurtureTargetKind.VOLUME_END to if (hasVolumes) null else "目录未提供可靠分卷信息",
            NurtureTargetKind.COMPLETION to if (hasCompletionSignal) null else "书源未提供可靠完结状态",
        )
    }

    fun todayEpochDay(nowMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate().toEpochDay()

    fun localDateFromEpochDay(epochDay: Long): LocalDate = LocalDate.ofEpochDay(epochDay)

    fun calculate(
        chapters: List<Chapter>,
        startChapterKey: String?,
        startChapterUrl: String?,
        finishedChapterKeys: Set<String>,
        targetKind: NurtureTargetKind,
        targetValue: Long,
        targetVolumeName: String? = null,
        bookCompleted: Boolean = false,
        readingSpeedCharsPerMin: Double? = null,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): NurtureProgressCalculation {
        val startIndex = locateStartIndex(chapters, startChapterKey, startChapterUrl)
        if (startIndex < 0) {
            return NurtureProgressCalculation(
                startFound = false,
                startOrdinal = 0,
                accumulatedChapters = 0,
                accumulatedChars = 0L,
                estimatedCount = 0,
                uncertainCount = 0,
                reached = false,
            )
        }

        val knownCharCounts = chapters.mapNotNull { it.charCount.takeIf { c -> c > 0 } }
        val avgChars = if (knownCharCounts.isNotEmpty()) knownCharCounts.average().toLong() else 0L

        val startUrl = chapters[startIndex].remoteUrl?.trim()?.takeIf { it.isNotEmpty() }
        val excludedUrls = buildSet {
            if (startUrl != null) add(startUrl)
            // Keep earlier chapters' URLs so duplicates of already-passed URLs aren't counted
            for (i in 0 until startIndex) {
                chapters[i].remoteUrl?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
            }
        }

        val tail = if (startIndex + 1 < chapters.size) chapters.subList(startIndex + 1, chapters.size) else emptyList()
        val classified = TocClassifier.classify(tail, excludedUrls = excludedUrls)

        var accumulated = 0
        var accumulatedChars = 0L
        var estimatedCount = 0
        var uncertainCount = 0
        var volumeEnded = false
        var seenTargetVolume = targetVolumeName.isNullOrBlank() ||
            (0..startIndex).any { idx ->
                val t = chapters[idx].title.trim()
                TocClassifier.isVolumeTitle(t) && t.contains(targetVolumeName, ignoreCase = true)
            }

        for (entry in classified) {
            when (entry.kind) {
                TocEntryKind.VOLUME -> {
                    val volTitle = entry.chapter.title.trim()
                    if (!targetVolumeName.isNullOrBlank()) {
                        if (volTitle.contains(targetVolumeName, ignoreCase = true)) {
                            seenTargetVolume = true
                        } else if (seenTargetVolume) {
                            volumeEnded = true
                        }
                    }
                }
                TocEntryKind.CHAPTER -> {
                    if (entry.uncertain) uncertainCount++
                    if (entry.chapter.memoryKey() !in finishedChapterKeys) {
                        accumulated++
                        if (entry.chapter.charCount > 0) {
                            accumulatedChars += entry.chapter.charCount.toLong()
                        } else {
                            accumulatedChars += avgChars
                            if (avgChars > 0L) estimatedCount++
                        }
                    }
                }
                TocEntryKind.INVALID, TocEntryKind.DUPLICATE -> Unit
            }
        }

        val today = todayEpochDay(nowMillis, zoneId)
        val reached = when (targetKind) {
            NurtureTargetKind.CHAPTERS -> accumulated >= targetValue
            NurtureTargetKind.DATE -> today >= targetValue
            NurtureTargetKind.CHARS -> accumulatedChars >= targetValue
            NurtureTargetKind.DURATION -> {
                val speed = readingSpeedCharsPerMin
                if (speed != null && speed > 0.0) {
                    (accumulatedChars / speed) >= targetValue.toDouble()
                } else {
                    false
                }
            }
            NurtureTargetKind.VOLUME_END -> volumeEnded && accumulated > 0
            NurtureTargetKind.COMPLETION -> bookCompleted
        }

        return NurtureProgressCalculation(
            startFound = true,
            startOrdinal = chapters[startIndex].ordinal,
            accumulatedChapters = accumulated,
            accumulatedChars = accumulatedChars,
            estimatedCount = estimatedCount,
            uncertainCount = uncertainCount,
            reached = reached,
        )
    }

    fun locateStartIndex(
        chapters: List<Chapter>,
        startChapterKey: String?,
        startChapterUrl: String?,
    ): Int {
        if (!startChapterUrl.isNullOrBlank()) {
            val byUrl = chapters.indexOfFirst { it.remoteUrl == startChapterUrl }
            if (byUrl >= 0) return byUrl
        }
        if (!startChapterKey.isNullOrBlank()) {
            val byKey = chapters.indexOfFirst { it.memoryKey() == startChapterKey }
            if (byKey >= 0) return byKey
        }
        return -1
    }
}
