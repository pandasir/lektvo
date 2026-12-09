package com.lektvo.reader.domain

import com.lektvo.reader.domain.model.Chapter

/**
 * 章节正文的唯一来源（见 design.md D9）。
 *
 * 阅读器、分页、进度三块只认这个接口，将来接入网络书源时新增实现即可。
 */
interface ChapterContentSource {
    suspend fun load(chapter: Chapter): String
}
