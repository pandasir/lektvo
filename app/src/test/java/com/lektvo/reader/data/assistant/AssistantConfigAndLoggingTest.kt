package com.lektvo.reader.data.assistant

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.SettingsStore
import com.lektvo.reader.data.settingsDataStore
import com.lektvo.reader.domain.assistant.AssistantProviderKind
import com.lektvo.reader.domain.assistant.sanitizeLogMessage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AssistantConfigAndLoggingTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @org.junit.Before
    fun clearPreferences() = kotlinx.coroutines.runBlocking {
        context.settingsDataStore.edit { it.clear() }
        Unit
    }

    @Test
    fun assistantDefaultsToDisabledAndUnconfirmed() = runTest {
        val store = SettingsStore(context)
        val initial = store.assistantConfig.first()
        assertFalse(initial.enabled)
        assertFalse(initial.confirmed)
        assertFalse(initial.isReadyForRequests())
        assertEquals(AssistantProviderKind.ON_DEVICE, initial.providerKind)
    }

    @Test
    fun changingEndpointOrProviderRequiresReconfirmationBeforeEnabling() = runTest {
        val store = SettingsStore(context)
        store.updateAssistantConfig {
            it.copy(
                providerKind = AssistantProviderKind.OPENAI_COMPATIBLE,
                endpoint = "https://api.example.com/v1",
                modelName = "gpt-4o-mini",
                enabled = true, // 未确认前不能直接生效
            )
        }
        val unconfirmed = store.assistantConfig.first()
        assertFalse(unconfirmed.confirmed)
        assertFalse(unconfirmed.enabled)
        assertFalse(unconfirmed.isReadyForRequests())

        store.confirmAndEnableAssistant()
        val enabled = store.assistantConfig.first()
        assertTrue(enabled.confirmed)
        assertTrue(enabled.enabled)
        assertTrue(enabled.isReadyForRequests())

        // 更换地址后自动撤销确认，防止静默发往新接收方
        store.updateAssistantConfig {
            it.copy(endpoint = "https://other.example.com/v1")
        }
        val afterEndpointChange = store.assistantConfig.first()
        assertFalse(afterEndpointChange.confirmed)
        assertFalse(afterEndpointChange.enabled)
        assertFalse(afterEndpointChange.isReadyForRequests())
    }

    @Test
    fun loggerRedactsCredentialsBookTextAndUserQuestions() {
        val logs = mutableListOf<String>()
        val logger = AssistantSafeLogger { level, tag, message ->
            logs += "$level/$tag: $message"
        }
        val secret = "sk-live-9876543210abcdef"
        val excerpt = "他从怀中取出一枚残缺的玉佩，放在少年手中。"
        val question = "陈平安把玉佩交给谁了？"

        logger.error(
            message = "Request failed Authorization: Bearer $secret body=$excerpt q=$question api_key=$secret",
            secrets = listOf(secret),
            sensitiveTexts = listOf(excerpt, question),
        )

        assertEquals(1, logs.size)
        val line = logs.single()
        assertFalse(line.contains(secret))
        assertFalse(line.contains(excerpt))
        assertFalse(line.contains(question))
        assertTrue(line.contains("[REDACTED]"))
        assertTrue(line.contains("[REDACTED_TEXT]"))

        val standalone = sanitizeLogMessage("token=my-secret-value Bearer abcdef123456")
        assertFalse(standalone.contains("my-secret-value"))
        assertFalse(standalone.contains("abcdef123456"))
    }
}
