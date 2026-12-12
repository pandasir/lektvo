package com.lektvo.reader.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lektvo.reader.domain.reader.FlipMode
import com.lektvo.reader.domain.reader.ReaderSettings
import com.lektvo.reader.domain.reader.ReaderTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore("lektvo-settings")

/**
 * 只存真实需要跨进程重启保留的偏好。书架筛选/排序是会话内状态，不进这里。
 */
class SettingsStore(private val context: Context) {

    private val viewModeKey = stringPreferencesKey("shelf_view_mode")

    val shelfViewMode: Flow<ShelfViewMode> =
        context.settingsDataStore.data.map { prefs ->
            ShelfViewMode.entries.firstOrNull { it.name == prefs[viewModeKey] } ?: ShelfViewMode.GRID
        }

    suspend fun setShelfViewMode(mode: ShelfViewMode) {
        context.settingsDataStore.edit { it[viewModeKey] = mode.name }
    }

    // ------------------------------------------------------------ 外观

    val appearanceMode: Flow<AppearanceMode> =
        context.settingsDataStore.data.map { prefs ->
            AppearanceMode.entries.firstOrNull { it.name == prefs[appearanceKey] } ?: AppearanceMode.SYSTEM
        }

    suspend fun setAppearanceMode(mode: AppearanceMode) {
        context.settingsDataStore.edit { it[appearanceKey] = mode.name }
    }

    // ------------------------------------------------------------ 阅读器偏好

    val readerSettings: Flow<ReaderSettings> = context.settingsDataStore.data.map { prefs ->
        ReaderSettings(
            fontSizeSp = prefs[fontSizeKey] ?: ReaderSettings().fontSizeSp,
            lineSpacingMultiplier = prefs[lineSpacingKey] ?: ReaderSettings().lineSpacingMultiplier,
            paragraphSpacingDp = prefs[paragraphSpacingKey] ?: ReaderSettings().paragraphSpacingDp,
            horizontalPaddingDp = prefs[hPaddingKey] ?: ReaderSettings().horizontalPaddingDp,
            verticalPaddingDp = prefs[vPaddingKey] ?: ReaderSettings().verticalPaddingDp,
            indentChars = prefs[indentKey] ?: ReaderSettings().indentChars,
            theme = ReaderTheme.entries.firstOrNull { it.name == prefs[themeKey] } ?: ReaderTheme.PAPER,
            flipMode = FlipMode.entries.firstOrNull { it.name == prefs[flipModeKey] } ?: FlipMode.COVER,
            volumeKeyFlip = prefs[volumeKeyFlipKey] ?: true,
            brightness = prefs[brightnessKey] ?: -1f,
            keepScreenOn = prefs[keepScreenOnKey] ?: true,
            pageInfo = prefs[pageInfoKey] ?: true,
        )
    }

    suspend fun updateReaderSettings(transform: (ReaderSettings) -> ReaderSettings) {
        context.settingsDataStore.edit { prefs ->
            val current = ReaderSettings(
                fontSizeSp = prefs[fontSizeKey] ?: ReaderSettings().fontSizeSp,
                lineSpacingMultiplier = prefs[lineSpacingKey] ?: ReaderSettings().lineSpacingMultiplier,
                paragraphSpacingDp = prefs[paragraphSpacingKey] ?: ReaderSettings().paragraphSpacingDp,
                horizontalPaddingDp = prefs[hPaddingKey] ?: ReaderSettings().horizontalPaddingDp,
                verticalPaddingDp = prefs[vPaddingKey] ?: ReaderSettings().verticalPaddingDp,
                indentChars = prefs[indentKey] ?: ReaderSettings().indentChars,
                theme = ReaderTheme.entries.firstOrNull { it.name == prefs[themeKey] } ?: ReaderTheme.PAPER,
                flipMode = FlipMode.entries.firstOrNull { it.name == prefs[flipModeKey] } ?: FlipMode.COVER,
                volumeKeyFlip = prefs[volumeKeyFlipKey] ?: true,
                brightness = prefs[brightnessKey] ?: -1f,
                keepScreenOn = prefs[keepScreenOnKey] ?: true,
                pageInfo = prefs[pageInfoKey] ?: true,
            )
            val next = transform(current)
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
        }
    }

    private companion object {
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
    }
}

enum class ShelfViewMode { GRID, LIST }

/** 书架 / 导入等非阅读界面的明暗模式。阅读器始终使用自己的阅读主题。 */
enum class AppearanceMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
}
