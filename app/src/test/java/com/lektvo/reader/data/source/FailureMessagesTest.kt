package com.lektvo.reader.data.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 任务 6.7：四类失败必须给出不同文案，且「需要脚本」不可重试。 */
class FailureMessagesTest {

    @Test
    fun eachFailureKindHasItsOwnMessage() {
        val timeout = FailureMessages.describe(FetchFailure.Timeout("https://x"))
        val network = FailureMessages.describe(FetchFailure.Network("https://x", java.io.IOException("e")))
        val serverError = FailureMessages.describe(FetchFailure.Http(500, "https://x"))
        val notFound = FailureMessages.describe(FetchFailure.Http(404, "https://x"))
        val login = FailureMessages.describe(FetchFailure.Http(403, "https://x"))
        val noMatch = FailureMessages.describe(SourceFailure.NoMatch("目录列表"))
        val script = FailureMessages.describe(SourceFailure.ScriptRequired())

        val all = listOf(timeout, network, serverError, notFound, login, noMatch, script)
        assertEquals("每类失败的文案都必须不同，实际：$all", all.size, all.toSet().size)
        assertTrue(timeout.contains("超时"))
        assertTrue(network.contains("网络"))
        assertTrue(serverError.contains("500"))
        assertTrue(login.contains("登录"))
        assertTrue(noMatch.contains("失效"))
        assertTrue(script.contains("脚本"))
    }

    @Test
    fun retryableClassification() {
        assertTrue(FailureMessages.retryable(FetchFailure.Timeout("https://x")))
        assertTrue(FailureMessages.retryable(FetchFailure.Http(500, "https://x")))
        assertFalse("需要脚本的源再点一次也没用", FailureMessages.retryable(SourceFailure.ScriptRequired()))
        assertFalse(FailureMessages.retryable(SourceFailure.MissingRule("正文")))
    }
}
