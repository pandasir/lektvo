package com.lektvo.reader.ui.common.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val LightColors = lightColorScheme(
    primary = Sage40,
    onPrimary = Color.White,
    primaryContainer = SageContainerLight,
    onPrimaryContainer = Sage40,
    secondary = Clay,
    onSecondary = Color.White,
    background = PaperLight,
    onBackground = InkLight,
    surface = PaperSurfaceLight,
    onSurface = InkLight,
    onSurfaceVariant = InkMutedLight,
    surfaceVariant = SageContainerLight,
)

private val DarkColors = darkColorScheme(
    primary = Sage80,
    onPrimary = SageContainerDark,
    primaryContainer = SageContainerDark,
    onPrimaryContainer = Sage80,
    secondary = Clay,
    onSecondary = InkDarkBg,
    background = InkDarkBg,
    onBackground = InkDark,
    surface = InkDarkSurface,
    onSurface = InkDark,
    onSurfaceVariant = InkMutedDark,
    surfaceVariant = SageContainerDark,
)

@Composable
fun LektvoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    MaterialTheme(colorScheme = colorScheme, typography = LektvoTypography, content = content)
}
