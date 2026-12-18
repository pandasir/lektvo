package com.lektvo.reader.domain.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantModelPartitionTest {

    @Test
    fun partitionsChatAndObviousNonChatModelsWithDedupAndSorting() {
        val input = listOf(
            "  qwen2.5:14b  ",
            "",
            "   ",
            "gpt-4o-mini",
            "deepseek-chat",
            "gpt-4o-mini",
            "text-embedding-3-small",
            "nomic-embed-text",
            "BAAI/bge-m3",
            "bge-reranker-v2-m3",
            "whisper-1",
            "tts-1-hd",
            "dall-e-3",
            "black-forest-labs/FLUX.1-dev",
            "omni-moderation-latest",
            "Qwen-VL-Max",
        )

        val result = partitionAssistantModels(input)

        assertEquals(
            listOf("deepseek-chat", "gpt-4o-mini", "Qwen-VL-Max", "qwen2.5:14b"),
            result.chatModels,
        )
        assertEquals(
            listOf(
                "BAAI/bge-m3",
                "bge-reranker-v2-m3",
                "black-forest-labs/FLUX.1-dev",
                "dall-e-3",
                "nomic-embed-text",
                "omni-moderation-latest",
                "text-embedding-3-small",
                "tts-1-hd",
                "whisper-1",
            ),
            result.otherModels,
        )
        assertEquals(13, result.totalCount)
    }

    @Test
    fun doesNotMisclassifyMultimodalOrReasoningChatModels() {
        val chatModels = listOf(
            "gpt-4o",
            "gpt-4o-audio-preview",
            "gpt-4-vision-preview",
            "qwen-omni-turbo",
            "deepseek-reasoner",
            "claude-3-5-sonnet-20241022",
            "gemini-2.5-flash",
            "llama-3.3-70b-instruct",
        )
        for (model in chatModels) {
            assertFalse("Expected $model to stay in chatModels", isLikelyNonChatModel(model))
        }
        assertTrue(isLikelyNonChatModel("gpt-4o-transcribe"))
        assertTrue(isLikelyNonChatModel("imagen-3.0-generate-002"))
        assertTrue(isLikelyNonChatModel("stable-diffusion-xl"))
    }
}
