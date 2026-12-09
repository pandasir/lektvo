package com.lektvo.reader

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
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
            CompositionLocalProvider(LocalAppContainer provides container) {
                LektvoTheme {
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
