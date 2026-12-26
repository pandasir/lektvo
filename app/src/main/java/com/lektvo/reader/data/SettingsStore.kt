package com.lektvo.reader.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lektvo.reader.domain.assistant.AssistantConfig
import com.lektvo.reader.domain.assistant.AssistantProviderKind
import com.lektvo.reader.domain.reader.ReaderFont
import com.lektvo.reader.domain.reader.FlipMode
import com.lektvo.reader.domain.reader.ReaderSettings
import com.lektvo.reader.domain.reader.ReaderTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lektvo-settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * 只存真实需要跨进程重启保留的偏好。书架筛选/排序是会话内状态，不进这里。
 */
class SettingsStore(private val context: Context) {

    private val viewModeKey = stringPreferencesKey("shelf_view_mode")

    val shelfViewMode: Flow<ShelfViewMode> =
        context.settingsDataStore.data.map { prefs ->
            ShelfViewMode.entries.firstOrNull { it.name == prefs[viewModeKey] } ?: ShelfViewMode.GRID
        }.distinctUntilChanged()

    suspend fun setShelfViewMode(mode: ShelfViewMode) {
        context.settingsDataStore.edit { it[viewModeKey] = mode.name }
    }

    // ------------------------------------------------------------ 外观

    val appearanceMode: Flow<AppearanceMode> =
        context.settingsDataStore.data.map { prefs ->
            AppearanceMode.entries.firstOrNull { it.name == prefs[appearanceKey] } ?: AppearanceMode.SYSTEM
        }.distinctUntilChanged()

    suspend fun setAppearanceMode(mode: AppearanceMode) {
        context.settingsDataStore.edit { it[appearanceKey] = mode.name }
    }

    // ------------------------------------------------------------ 阅读器偏好

    val readerSettings: Flow<ReaderSettings> = context.settingsDataStore.data
        .map(::readSettings)
        .distinctUntilChanged()

    private fun readSettings(prefs: Preferences): ReaderSettings {
        val defaults = ReaderSettings()
        return ReaderSettings(
            font = ReaderFont.entries.find { it.name == prefs[fontKey] } ?: defaults.font,
            lastLight = ReaderTheme.entries.find {
                it.name == prefs[lightKey] && it != ReaderTheme.BLACK && it != ReaderTheme.NIGHT
            } ?: defaults.lastLight,
            fontSizeSp = prefs[fontSizeKey] ?: defaults.fontSizeSp,
            lineSpacingMultiplier = prefs[lineSpacingKey] ?: defaults.lineSpacingMultiplier,
            paragraphSpacingDp = prefs[paragraphSpacingKey] ?: defaults.paragraphSpacingDp,
            horizontalPaddingDp = prefs[hPaddingKey] ?: defaults.horizontalPaddingDp,
            verticalPaddingDp = prefs[vPaddingKey] ?: defaults.verticalPaddingDp,
            indentChars = prefs[indentKey] ?: defaults.indentChars,
            theme = ReaderTheme.entries.firstOrNull { it.name == prefs[themeKey] } ?: ReaderTheme.PAPER,
            flipMode = FlipMode.entries.firstOrNull { it.name == prefs[flipModeKey] } ?: FlipMode.COVER,
            volumeKeyFlip = prefs[volumeKeyFlipKey] ?: true,
            brightness = prefs[brightnessKey] ?: -1f,
            keepScreenOn = prefs[keepScreenOnKey] ?: true,
            pageInfo = prefs[pageInfoKey] ?: true,
            fullscreen = prefs[fullscreenKey] ?: false,
        )
    }

    suspend fun updateReaderSettings(transform: (ReaderSettings) -> ReaderSettings) {
        context.settingsDataStore.edit { prefs ->
            val next = transform(readSettings(prefs))
            prefs[fontKey] = next.font.name
            prefs[lightKey] = next.lastLight.name
            prefs[fontSizeKey] = next.fontSizeSp
            prefs[lineSpacingKey] = next.lineSpacingMultiplier
            prefs[paragraphSpacingKey] = next.paragraphSpacingDp
            prefs[hPaddingKey] = next.horizontalPaddingDp
            prefs[vPaddingKey] = next.verticalPaddingDp
            prefs[indentKey] = next.indentChars
            prefs[themeKey] = next.theme.name
            prefs[flipModeKey] = next.flipMode.name
            prefs[volumeKeyFlipKey] = next.volumeKeyFlip
            prefs[brightnessKey] = next.brightness
            prefs[keepScreenOnKey] = next.keepScreenOn
            prefs[pageInfoKey] = next.pageInfo
            prefs[fullscreenKey] = next.fullscreen
        }
    }

    val nurtureScheduledCheck: Flow<Boolean> =
        context.settingsDataStore.data.map { it[nurtureScheduledCheckKey] ?: false }.distinctUntilChanged()

    suspend fun setNurtureScheduledCheck(enabled: Boolean) {
        context.settingsDataStore.edit { it[nurtureScheduledCheckKey] = enabled }
    }

    // ------------------------------------------------------------ 可选书童（默认关闭）

    val assistantConfig: Flow<AssistantConfig> =
        context.settingsDataStore.data.map(::readAssistantConfig).distinctUntilChanged()

    private fun readAssistantConfig(prefs: Preferences): AssistantConfig {
        val defaults = AssistantConfig()
        return AssistantConfig(
            enabled = prefs[assistantEnabledKey] ?: false,
            confirmed = prefs[assistantConfirmedKey] ?: false,
            providerKind = AssistantProviderKind.entries.firstOrNull {
                it.name == prefs[assistantProviderKey]
            } ?: defaults.providerKind,
            endpoint = prefs[assistantEndpointKey] ?: "",
            modelName = prefs[assistantModelKey] ?: "",
            timeoutSeconds = (prefs[assistantTimeoutKey] ?: defaults.timeoutSeconds).coerceIn(5, 180),
            configVersion = (prefs[assistantConfigVersionKey] ?: defaults.configVersion).coerceAtLeast(1),
        )
    }

    suspend fun updateAssistantConfig(transform: (AssistantConfig) -> AssistantConfig) {
        context.settingsDataStore.edit { prefs ->
            val current = readAssistantConfig(prefs)
            val next = transform(current)
            val endpointChanged = current.endpoint.trim() != next.endpoint.trim()
            val providerChanged = current.providerKind != next.providerKind
            val modelChanged = current.modelName.trim() != next.modelName.trim()
            val version = if (endpointChanged || providerChanged || modelChanged) {
                maxOf(current.configVersion + 1, next.configVersion)
            } else {
                next.configVersion.coerceAtLeast(1)
            }
            // 更换服务方或地址后，需重新确认披露方可启用
            val confirmed = if (providerChanged || endpointChanged) {
                false
            } else {
                next.confirmed
            }
            prefs[assistantEnabledKey] = next.enabled && confirmed
            prefs[assistantConfirmedKey] = confirmed
            prefs[assistantProviderKey] = next.providerKind.name
            prefs[assistantEndpointKey] = next.endpoint.trim()
            prefs[assistantModelKey] = next.modelName.trim()
            prefs[assistantTimeoutKey] = next.timeoutSeconds.coerceIn(5, 180)
            prefs[assistantConfigVersionKey] = version
        }
    }

    suspend fun confirmAndEnableAssistant() {
        context.settingsDataStore.edit { prefs ->
            prefs[assistantConfirmedKey] = true
            prefs[assistantEnabledKey] = true
        }
    }

    suspend fun disableAssistant() {
        context.settingsDataStore.edit { prefs ->
            prefs[assistantEnabledKey] = false
        }
    }

    private companion object {
        val fontKey = stringPreferencesKey("reader_font")
        val lightKey = stringPreferencesKey("reader_last_light")
        val appearanceKey = stringPreferencesKey("appearance_mode")
        val fontSizeKey = floatPreferencesKey("reader_font_size")
        val lineSpacingKey = floatPreferencesKey("reader_line_spacing")
        val paragraphSpacingKey = floatPreferencesKey("reader_paragraph_spacing")
        val hPaddingKey = floatPreferencesKey("reader_h_padding")
        val vPaddingKey = floatPreferencesKey("reader_v_padding")
        val indentKey = intPreferencesKey("reader_indent")
        val themeKey = stringPreferencesKey("reader_theme")
        val flipModeKey = stringPreferencesKey("reader_flip_mode")
        val volumeKeyFlipKey = booleanPreferencesKey("reader_volume_flip")
        val brightnessKey = floatPreferencesKey("reader_brightness")
        val keepScreenOnKey = booleanPreferencesKey("reader_keep_screen_on")
        val pageInfoKey = booleanPreferencesKey("reader_page_info")
        val fullscreenKey = booleanPreferencesKey("reader_fullscreen")
        val nurtureScheduledCheckKey = booleanPreferencesKey("nurture_scheduled_check")
        val assistantEnabledKey = booleanPreferencesKey("assistant_enabled")
        val assistantConfirmedKey = booleanPreferencesKey("assistant_confirmed")
        val assistantProviderKey = stringPreferencesKey("assistant_provider_kind")
        val assistantEndpointKey = stringPreferencesKey("assistant_endpoint")
        val assistantModelKey = stringPreferencesKey("assistant_model_name")
        val assistantTimeoutKey = intPreferencesKey("assistant_timeout_seconds")
        val assistantConfigVersionKey = intPreferencesKey("assistant_config_version")
    }
}

enum class ShelfViewMode { GRID, LIST }

/** 书架 / 导入等非阅读界面的明暗模式。阅读器始终使用自己的阅读主题。 */
enum class AppearanceMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
}
