package com.mangatranslator.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Immutable
data class AnnaExtraColors(
    val readerCanvas: Color,
    val isDark: Boolean,
    val heroTranslateGradient: Brush
)

private val LocalAnnaExtraColors = staticCompositionLocalOf {
    AnnaExtraColors(
        readerCanvas = Color(0xFFF1F5F9),
        isDark = false,
        heroTranslateGradient = Brush.linearGradient(
            colors = listOf(Color(0xFF0066E6), Color(0xFF00C49A))
        )
    )
}

object AnnaTheme {
    val colors: AnnaExtraColors
        @Composable
        get() = LocalAnnaExtraColors.current
}

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF2B82FF),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF142642),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFF14D9AE),
    onSecondary = Color(0xFF032820),
    secondaryContainer = Color(0xFF142642),
    onSecondaryContainer = Color(0xFFCCFBF1),
    background = Color(0xFF0B0F17),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF131A26),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E293B),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF263348),
    outlineVariant = Color(0xFF263348),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF451A1A),
    onErrorContainer = Color(0xFFFECACA)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF0066E6),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE6F0FF),
    onPrimaryContainer = Color(0xFF003B8E),
    secondary = Color(0xFF00B894),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6F0FF),
    onSecondaryContainer = Color(0xFF0F172A),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF64748B),
    outline = Color(0xFFE2E8F0),
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

private val MinimalistShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun MangaTranslatorTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extraColors = AnnaExtraColors(
        readerCanvas = if (darkTheme) Color(0xFF000000) else Color(0xFFF1F5F9),
        isDark = darkTheme,
        heroTranslateGradient = Brush.linearGradient(
            colors = listOf(Color(0xFF0066E6), Color(0xFF00C49A))
        )
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalAnnaExtraColors provides extraColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = MinimalistShapes,
            content = content
        )
    }
}
