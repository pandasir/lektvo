package com.lektvo.reader.domain.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamingEvidenceSelectorTest {

    @Test
    fun keepsRecentTailTopScoredHitsAndChronologicalOrder() {
        val chunks = (1..20).map { idx ->
            val body = when (idx) {
                3 -> "陈平安在渡口收下了残缺玉佩。"
                9 -> "老人再次提起残缺玉佩与北境书院的渊源。"
                14 -> "残缺玉佩在夜色中微微发烫。"
                else -> "山道上的雨下了一整夜，少年继续赶路（片段$idx）。"
            }
            EvidenceChunk(
                id = "E$idx",
                chapterKey = "ch-$idx",
                chapterTitle = "第${idx}章",
                chapterOrdinal = idx - 1,
                fingerprint = "fp-$idx",
                start = 0,
                endExclusive = body.length,
                text = body,
            )
        }

        val selector = StreamingEvidenceSelector(question = "残缺玉佩和北境书院是什么关系？", maxChunks = 6)
        selector.offerAll(chunks)
        val selected = selector.build()

        assertEquals(6, selected.size)
        val ids = selected.map { it.id }
        // 必须保留末尾最近窗口（E19, E20）与高命中片段（E3, E9, E14），且严格按原文递增顺序排列
        assertEquals(ids.sortedBy { it.removePrefix("E").toInt() }, ids)
        assertEquals(true, "E3" in ids && "E9" in ids && "E14" in ids)
        assertEquals(true, "E19" in ids && "E20" in ids)
    }

    @Test
    fun prefersLaterChaptersOnEqualScores() {
        val chunks = (1..10).map { idx ->
            EvidenceChunk(
                id = "E$idx",
                chapterKey = "ch-$idx",
                chapterTitle = "第${idx}章",
                chapterOrdinal = idx - 1,
                fingerprint = "fp-$idx",
                start = 0,
                endExclusive = 10,
                text = "平淡无奇的赶路日常片段",
            )
        }
        val selector = StreamingEvidenceSelector(question = "完全不命中的问题", maxChunks = 4)
        selector.offerAll(chunks)
        assertEquals(listOf("E7", "E8", "E9", "E10"), selector.build().map { it.id })
    }
}
