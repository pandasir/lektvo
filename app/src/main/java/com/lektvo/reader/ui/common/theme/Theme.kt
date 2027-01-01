package com.lektvo.reader.ui.common.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val LightColors = lightColorScheme(
    primary = MonoInkLight,
    onPrimary = MonoWhite,
    primaryContainer = MonoSurfaceHighLight,
    onPrimaryContainer = MonoInkLight,
    secondary = EditionPoppy,
    onSecondary = MonoInkLight,
    secondaryContainer = ClayContainerLight,
    onSecondaryContainer = MonoInkLight,
    background = MonoWhite,
    onBackground = MonoInkLight,
    surface = MonoWhite,
    onSurface = MonoInkLight,
    surfaceVariant = MonoSurfaceHighLight,
    onSurfaceVariant = MonoInkMutedLight,
    surfaceContainerLowest = MonoSurfaceLowestLight,
    surfaceContainerLow = MonoSurfaceLowLight,
    surfaceContainer = MonoSurfaceLight,
    surfaceContainerHigh = MonoSurfaceHighLight,
    surfaceContainerHighest = MonoSurfaceHighestLight,
    outline = MonoOutlineLight,
    outlineVariant = MonoDividerLight,
    error = ErrorLight,
)

private val DarkColors = darkColorScheme(
    primary = MonoInkDark,
    onPrimary = MonoInkLight,
    primaryContainer = MonoSurfaceHighDark,
    onPrimaryContainer = MonoInkDark,
    secondary = EditionPoppyDark,
    onSecondary = MonoInkLight,
    secondaryContainer = ClayContainerDark,
    onSecondaryContainer = MonoInkDark,
    background = MonoBgDark,
    onBackground = MonoInkDark,
    surface = MonoBgDark,
    onSurface = MonoInkDark,
    surfaceVariant = MonoSurfaceHighDark,
    onSurfaceVariant = MonoInkMutedDark,
    surfaceContainerLowest = MonoSurfaceLowestDark,
    surfaceContainerLow = MonoSurfaceLowDark,
    surfaceContainer = MonoSurfaceDark,
    surfaceContainerHigh = MonoSurfaceHighDark,
    surfaceContainerHighest = MonoSurfaceHighestDark,
    outline = MonoOutlineDark,
    outlineVariant = MonoDividerDark,
    error = ErrorDark,
)

val LektvoShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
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
            val activity = view.context as? Activity ?: return@SideEffect
            WindowCompat.getInsetsController(activity.window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    MaterialTheme(colorScheme = colorScheme, typography = LektvoTypography, shapes = LektvoShapes, content = content)
}

/**
 * 供带彩色通栏（如书架续读区、书籍详情顶部）的页面按实际顶栏底色动态调整状态栏图标对比度，
 * 离开页面或收起通栏时自动恢复主题默认对比度。
 */
@Composable
fun SystemBarContrast(
    statusBarBackground: Color,
    navigationBarBackground: Color = MaterialTheme.colorScheme.background,
) {
    val view = LocalView.current
    val defaultLight = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val lightStatus = statusBarBackground.luminance() > 0.42f
    val lightNav = navigationBarBackground.luminance() > 0.42f
    if (!view.isInEditMode) {
        DisposableEffect(view, lightStatus, lightNav, defaultLight) {
            val activity = view.context as? Activity
            val controller = activity?.let { WindowCompat.getInsetsController(it.window, view) }
            controller?.isAppearanceLightStatusBars = lightStatus
            controller?.isAppearanceLightNavigationBars = lightNav
            onDispose {
                controller?.isAppearanceLightStatusBars = defaultLight
                controller?.isAppearanceLightNavigationBars = defaultLight
            }
        }
    }
}
