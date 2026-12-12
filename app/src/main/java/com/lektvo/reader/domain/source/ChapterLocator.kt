package com.lektvo.reader.domain.source

import com.lektvo.reader.domain.model.Chapter

/**
 * 网络书的阅读位置重映射（任务 6.5，design.md D10）。
 *
 * 目录会变：站点插章、删章、改地址。序号不可信，地址才是身份。
 * 逐级降级，最后一定给出一个合法下标——恢复阅读位置不能失败。
 */
object ChapterLocator {

    fun locate(
        chapters: List<Chapter>,
        chapterUrl: String?,
        savedOrdinal: Int,
        savedTitle: String? = null,
        maxTitleDrift: Int = 20,
    ): Int {
        if (chapters.isEmpty()) return 0

        // 1. 地址精确命中
        if (!chapterUrl.isNullOrBlank()) {
            val exact = chapters.indexOfFirst { it.remoteUrl == chapterUrl }
            if (exact >= 0) return exact
        }

        // 2. 同标题 + 序号邻近：应对 /123.html → /123_2.html 这类地址漂移
        if (!savedTitle.isNullOrBlank()) {
            val anchor = savedOrdinal.coerceIn(0, chapters.lastIndex)
            val from = (anchor - maxTitleDrift).coerceAtLeast(0)
            val to = (anchor + maxTitleDrift).coerceAtMost(chapters.lastIndex)
            var best = -1
            var bestDistance = Int.MAX_VALUE
            for (index in from..to) {
                if (chapters[index].title != savedTitle) continue
                val distance = kotlin.math.abs(index - anchor)
                if (distance < bestDistance) {
                    bestDistance = distance
                    best = index
                }
            }
            if (best >= 0) return best
        }

        // 3. 序号夹取
        return savedOrdinal.coerceIn(0, chapters.lastIndex)
    }
}
