package com.azhan.music.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * 暖瓷声学拟态皮肤：浅色「暖瓷宣纸」/ 深色「暖曜黑胶」两套独立配色。
 */
private fun NeuPalette.toColorScheme() = if (isDark) {
    darkColorScheme(
        primary = accent,
        onPrimary = Color(0xFF1A1410),
        primaryContainer = surfaceElevated,
        onPrimaryContainer = accent,
        secondary = accentSoft,
        onSecondary = Color(0xFF1A1410),
        tertiary = heart,
        background = background,
        onBackground = textPrimary,
        surface = surfaceElevated,
        onSurface = textPrimary,
        surfaceVariant = surfaceInset,
        onSurfaceVariant = textSecondary,
        surfaceContainer = surfaceElevated,
        surfaceContainerHigh = surfaceElevated,
        outline = textSecondary,
        outlineVariant = shadow,
        error = Color(0xFFF2736A),
    )
} else {
    lightColorScheme(
        primary = accent,
        onPrimary = Color.White,
        primaryContainer = surfaceElevated,
        onPrimaryContainer = accent,
        secondary = accentSoft,
        onSecondary = Color.White,
        tertiary = heart,
        background = background,
        onBackground = textPrimary,
        surface = surfaceElevated,
        onSurface = textPrimary,
        surfaceVariant = surfaceInset,
        onSurfaceVariant = textSecondary,
        surfaceContainer = surfaceElevated,
        surfaceContainerHigh = surfaceElevated,
        outline = textSecondary,
        outlineVariant = shadow,
        error = Color(0xFFD64C42),
    )
}

/**
 * @param darkTheme 由设置里的「外观」决定（跟随系统 / 浅色 / 深色），默认跟随系统。
 */
@Composable
fun MusicTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkNeuPalette else LightNeuPalette
    val colorScheme = remember(palette) { palette.toColorScheme() }

    // 状态栏/导航栏图标颜色跟着皮肤走：深色皮肤配浅色图标，浅色皮肤配深色图标
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalNeu provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}
