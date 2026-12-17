package com.lektvo.reader.data.assistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.lektvo.reader.domain.assistant.sanitizeLogMessage
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface AssistantSecretStore {
    fun saveApiKey(apiKey: String)
    fun readApiKey(): String?
    fun hasApiKey(): Boolean
    fun clearApiKey()
}

class InMemoryAssistantSecretStore(private var value: String? = null) : AssistantSecretStore {
    override fun saveApiKey(apiKey: String) {
        value = apiKey.trim().ifEmpty { null }
    }

    override fun readApiKey(): String? = value

    override fun hasApiKey(): Boolean = !value.isNullOrBlank()

    override fun clearApiKey() {
        value = null
    }
}

/**
 * 使用 AndroidKeyStore + AES/GCM 加密保存书童接口密钥，不写入明文 DataStore，也不输出日志。
 */
class AndroidKeystoreSecretStore(context: Context) : AssistantSecretStore {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun saveApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            clearApiKey()
            return
        }
        val key = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        prefs.edit()
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .apply()
    }

    override fun readApiKey(): String? {
        val cipherText = prefs.getString(KEY_CIPHERTEXT, null) ?: return null
        val ivEncoded = prefs.getString(KEY_IV, null) ?: return null
        return runCatching {
            val key = getOrCreateSecretKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = Base64.decode(ivEncoded, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plain = cipher.doFinal(Base64.decode(cipherText, Base64.NO_WRAP))
            String(plain, Charsets.UTF_8).ifBlank { null }
        }.getOrNull()
    }

    override fun hasApiKey(): Boolean =
        prefs.contains(KEY_CIPHERTEXT) && prefs.contains(KEY_IV)

    override fun clearApiKey() {
        prefs.edit().remove(KEY_CIPHERTEXT).remove(KEY_IV).apply()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "lektvo_assistant_api_key_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        const val PREFS_NAME = "lektvo_assistant_secrets"
        const val KEY_CIPHERTEXT = "api_key_ct"
        const val KEY_IV = "api_key_iv"
    }
}

/**
 * 书童安全日志器：所有诊断输出强制经过脱敏，绝不记录凭据、正文片段或用户问题。
 */
fun interface AssistantLogSink {
    fun log(level: String, tag: String, message: String)
}

class AssistantSafeLogger(
    private val sink: AssistantLogSink = AssistantLogSink { level, tag, msg ->
        when (level) {
            "W" -> Log.w(tag, msg)
            "E" -> Log.e(tag, msg)
            else -> Log.i(tag, msg)
        }
    },
) {
    fun info(message: String, secrets: Collection<String> = emptyList(), sensitiveTexts: Collection<String> = emptyList()) {
        sink.log("I", TAG, sanitizeLogMessage(message, secrets, sensitiveTexts))
    }

    fun warn(message: String, secrets: Collection<String> = emptyList(), sensitiveTexts: Collection<String> = emptyList()) {
        sink.log("W", TAG, sanitizeLogMessage(message, secrets, sensitiveTexts))
    }

    fun error(message: String, secrets: Collection<String> = emptyList(), sensitiveTexts: Collection<String> = emptyList()) {
        sink.log("E", TAG, sanitizeLogMessage(message, secrets, sensitiveTexts))
    }

    private companion object {
        const val TAG = "LektvoAssistant"
    }
}
