package com.lektvo.reader.data.importer

import com.lektvo.reader.domain.chapter.RuleStat
import com.lektvo.reader.domain.chapter.ScannedChapter
import com.lektvo.reader.domain.encoding.EncodingConfidence
import com.lektvo.reader.domain.encoding.TextEncoding

enum class ImportStage { COPYING, DETECTING, SCANNING }

/** 导入失败的四种可读原因（见 specs/txt-import）。 */
enum class ImportFailure {
    EMPTY_FILE,
    NOT_TEXT,
    OUT_OF_SPACE,
    UNREADABLE,
}

class ImportException(val failure: ImportFailure, cause: Throwable? = null) :
    Exception(failure.name, cause)

/**
 * 目录预览所需的全部信息。此时文件还在 staging，尚未入库。
 */
data class ImportPreview(
    val stagingId: String,
    val bookId: String,
    val fileName: String,
    val title: String,
    val author: String?,
    val encoding: TextEncoding,
    val confidence: EncodingConfidence,
    val chapters: List<ScannedChapter>,
    val totalChars: Int,
    val chosenRuleId: String,
    val ruleStats: List<RuleStat>,
    val usedFallback: Boolean,
    val byteSize: Long,
)

sealed interface PrepareOutcome {
    data class Ready(val preview: ImportPreview) : PrepareOutcome
    data class Duplicate(val bookId: String, val title: String) : PrepareOutcome
}
