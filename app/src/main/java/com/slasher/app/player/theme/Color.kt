package com.slasher.app.player.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * Slasher brand seed color - Slasher Green
 */
private val SlasherSeedColor = Color(0xFF1ED760)

/**
 * Media-specific color tokens for video player UI.
 * These are semantic colors that remain consistent regardless of dynamic color scheme.
 */
object MediaColors {
    /** Pure black surface for video playback area */
    val videoSurface = Color(0xFF000000)
    /** Light scrim (40% black) for subtle overlays */
    val scrimLight = Color(0x66000000)
    /** Medium scrim (60% black) for control backgrounds */
    val scrimMedium = Color(0x99000000)
    /** Heavy scrim (80% black) for full-screen overlays */
    val scrimHeavy = Color(0xCC000000)
    /** Control background - 90% black with slight transparency */
    val controlBackground = Color(0xE6000000)
    /** Slasher brand accent color */
    val accent = Color(0xFF1ED760)
    /** Content color on accent */
    val accentOn = Color(0xFF000000)
    /** Error color for media playback errors */
    val mediaError = Color(0xFFCF6679)
    /** Success color for media actions */
    val mediaSuccess = Color(0xFF1ED760)
    /** Warning color for buffering/loading */
    val mediaWarning = Color(0xFFF9B434)
}

/**
 * Creates the light color scheme with Slasher seed and media tokens integrated.
 */
private fun lightColorScheme(context: Context): androidx.compose.material3.ColorScheme {
    val dynamicScheme = if (Build.VERSION.SDK_INT >= 31) {
        dynamicLightColorScheme(context)
    } else null

    val seedScheme = lightColorScheme(
        primary = SlasherSeedColor,
        secondary = SlasherSeedColor.copy(alpha = 0.8f),
        tertiary = SlasherSeedColor.copy(alpha = 0.6f),
        error = MediaColors.mediaError,
        surface = Color.White,
        onSurface = Color.Black,
    )

    return dynamicScheme ?: seedScheme
}

/**
 * Creates the dark color scheme with Slasher seed and media tokens integrated.
 * Video player uses dark theme by default with black surface.
 */
private fun darkColorScheme(context: Context): androidx.compose.material3.ColorScheme {
    val dynamicScheme = if (Build.VERSION.SDK_INT >= 31) {
        dynamicDarkColorScheme(context)
    } else null

    val seedScheme = darkColorScheme(
        primary = SlasherSeedColor,
        secondary = SlasherSeedColor.copy(alpha = 0.8f),
        tertiary = SlasherSeedColor.copy(alpha = 0.6f),
        error = MediaColors.mediaError,
        surface = MediaColors.videoSurface,
        onSurface = Color.White,
    )

    return dynamicScheme ?: seedScheme
}

/**
 * Provides the appropriate color scheme based on system theme and dynamic color availability.
 */
@Composable
fun SlasherColorScheme(): androidx.compose.material3.ColorScheme {
    val context = LocalContext.current
    val isSystemInDarkTheme = isSystemInDarkTheme()

    return if (isSystemInDarkTheme) {
        darkColorScheme(context)
    } else {
        lightColorScheme(context)
    }
}

/**
 * CompositionLocal to provide MediaColors throughout the composition tree.
 * This allows components to access media-specific tokens without passing them explicitly.
 */
@Composable
fun ProvideMediaColors(content: @Composable () -> Unit) {
    // MediaColors is an object, so we don't need a CompositionLocal for it
    // It's globally accessible as MediaColors.videoSurface, etc.
    content()
}