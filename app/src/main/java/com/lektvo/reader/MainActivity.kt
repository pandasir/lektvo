package com.lektvo.reader

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.data.AppearanceMode
import com.lektvo.reader.ui.common.LocalAppContainer
import com.lektvo.reader.ui.common.theme.LektvoTheme
import com.lektvo.reader.ui.navigation.LektvoNavHost
import com.lektvo.reader.ui.reader.VolumeKeys

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        val container = (application as LektvoApp).container
        setContent {
            val appearance by container.settings.appearanceMode
                .collectAsStateWithLifecycle(initialValue = AppearanceMode.SYSTEM)
            val darkTheme = when (appearance) {
                AppearanceMode.SYSTEM -> isSystemInDarkTheme()
                AppearanceMode.LIGHT -> false
                AppearanceMode.DARK -> true
            }
            CompositionLocalProvider(LocalAppContainer provides container) {
                LektvoTheme(darkTheme = darkTheme) {
                    LektvoNavHost()
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (VolumeKeys.handle(keyCode)) return true
        return super.onKeyDown(keyCode, event)
    }
}
