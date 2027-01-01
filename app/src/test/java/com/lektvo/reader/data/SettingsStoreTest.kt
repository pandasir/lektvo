package com.lektvo.reader.data

import androidx.test.core.app.ApplicationProvider
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lektvo.reader.domain.reader.ReaderFont
import com.lektvo.reader.domain.reader.LayoutPreset
import com.lektvo.reader.domain.reader.FlipMode
import com.lektvo.reader.domain.reader.ReaderTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 任务 5.1 / 7.6 的「偏好被持久化」验证：写入后重新读取必须一致。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsStoreTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @org.junit.Before
    fun clearPreferences() = kotlinx.coroutines.runBlocking {
        context.settingsDataStore.edit { it.clear() }
        Unit
    }

    @Test
    fun shelfViewModeRoundTrip() = runTest {
        val store = SettingsStore(context)
        store.setShelfViewMode(ShelfViewMode.LIST)
        assertEquals(ShelfViewMode.LIST, store.shelfViewMode.first())

        // 新建实例模拟重启后读取同一个 DataStore
        val reopened = SettingsStore(context)
        assertEquals(ShelfViewMode.LIST, reopened.shelfViewMode.first())
    }

    @Test
    fun readerSettingsRoundTrip() = runTest {
        val store = SettingsStore(context)
        store.updateReaderSettings {
            it.copy(
                fontSizeSp = 24f,
                lineSpacingMultiplier = 1.9f,
                theme = ReaderTheme.BLACK,
                flipMode = FlipMode.SLIDE,
                volumeKeyFlip = false,
                indentChars = 1,
                fullscreen = true,
            )
        }

        val settings = SettingsStore(context).readerSettings.first()
        assertEquals(24f, settings.fontSizeSp, 0.001f)
        assertEquals(1.9f, settings.lineSpacingMultiplier, 0.001f)
        assertEquals(ReaderTheme.BLACK, settings.theme)
        assertEquals(FlipMode.SLIDE, settings.flipMode)
        assertFalse(settings.volumeKeyFlip)
        assertEquals(1, settings.indentChars)
        assertTrue(settings.fullscreen)
    }

    @Test
    fun defaultsAreSaneWhenNothingStored() = runTest {
        val settings = SettingsStore(context).readerSettings.first()
        assertEquals(ReaderTheme.WHITE, settings.theme)
        assertEquals(ReaderTheme.WHITE, settings.lastLight)
        assertEquals(FlipMode.COVER, settings.flipMode)
        assertFalse(settings.fullscreen)
        assertTrue(settings.fontSizeSp in 14f..30f)
    }

    @Test
    fun legacyPaperThemePreservedOnUpgrade() = runTest {
        context.settingsDataStore.edit {
            it[stringPreferencesKey("reader_theme")] = ReaderTheme.PAPER.name
            it[stringPreferencesKey("reader_last_light")] = ReaderTheme.PAPER.name
        }
        val settings = SettingsStore(context).readerSettings.first()
        assertEquals(ReaderTheme.PAPER, settings.theme)
        assertEquals(ReaderTheme.PAPER, settings.toggleNight().toggleNight().theme)
    }

    @Test fun oldPreferencesAndPresetRoundTrip() = runTest {
        val store = SettingsStore(context)
        assertEquals(LayoutPreset.COMFORT, store.readerSettings.first().preset)
        context.settingsDataStore.edit {
            it[floatPreferencesKey("reader_line_spacing")] = 1.55f
            it[floatPreferencesKey("reader_h_padding")] = 20f
            it[stringPreferencesKey("reader_font")] = "removed"
        }
        val old = store.readerSettings.first()
        assertEquals(ReaderFont.SONG, old.font)
        assertEquals(null, old.preset)
        assertEquals(20f, old.horizontalPaddingDp)
        store.updateReaderSettings { LayoutPreset.COMPACT.applyTo(it.copy(theme = ReaderTheme.GREEN)).toggleNight() }
        val restored = SettingsStore(context).readerSettings.first()
        assertEquals(LayoutPreset.COMPACT, restored.preset)
        assertEquals(ReaderTheme.GREEN, restored.toggleNight().theme)
        AppearanceMode.entries.forEach { mode ->
            store.setAppearanceMode(mode)
            assertEquals(mode, SettingsStore(context).appearanceMode.first())
        }
    }
}
