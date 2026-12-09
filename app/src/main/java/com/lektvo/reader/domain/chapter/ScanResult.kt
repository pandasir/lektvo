package com.lektvo.reader.domain.chapter

data class ScannedChapter(
    val title: String,
    val byteStart: Long,
    val byteLength: Long,
    val charCount: Int,
)

data class RuleStat(
    val ruleId: String,
    val hits: Int,
    val averageGapChars: Double,
) {
    val viable: Boolean get() = hits >= ChapterScanner.MIN_HITS
}

data class ScanResult(
    val chapters: List<ScannedChapter>,
    val totalChars: Int,
    val chosenRuleId: String,
    val ruleStats: List<RuleStat>,
    val usedFallback: Boolean,
)
