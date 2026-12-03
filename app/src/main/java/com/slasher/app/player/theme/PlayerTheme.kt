package com.slasher.app.player.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * Slasher brand seed color - Slasher Green #1ED760
 */
private val SlasherSeedColor = Color(0xFF1ED760)

/**
 * Creates the light color scheme for Slasher app.
 * Video player primarily uses dark theme, but light scheme is provided for completeness.
 */
private fun lightColorScheme(context: Context): androidx.compose.material3.ColorScheme {
    // Use dynamic color on API 31+ (Android 12+), fallback to seed-based scheme
    return if (Build.VERSION.SDK_INT >= 31) {
        dynamicLightColorScheme(context)
    } else {
        lightColorScheme(
            primary = SlasherSeedColor,
            secondary = SlasherSeedColor.copy(alpha = 0.8f),
            tertiary = SlasherSeedColor.copy(alpha = 0.6f),
            error = MediaColors.mediaError,
            surface = Color.White,
            onSurface = Color.Black,
        )
    }
}

/**
 * Creates the dark color scheme for Slasher app.
 * This is the primary theme for the video player with black video surface.
 */
private fun darkColorScheme(context: Context): androidx.compose.material3.ColorScheme {
    // Use dynamic color on API 31+ (Android 12+), fallback to seed-based scheme
    return if (Build.VERSION.SDK_INT >= 31) {
        dynamicDarkColorScheme(context)
    } else {
        darkColorScheme(
            primary = SlasherSeedColor,
            secondary = SlasherSeedColor.copy(alpha = 0.8f),
            tertiary = SlasherSeedColor.copy(alpha = 0.6f),
            error = MediaColors.mediaError,
            surface = MediaColors.videoSurface, // Pure black for video
            onSurface = Color.White,
        )
    }
}

/**
 * Main theme composable for Slasher video player.
 *
 * Provides Material 3 theming with:
 * - Dynamic color support (Android 12+)
 * - Slasher brand seed color (#1ED760)
 * - Media-specific color tokens (videoSurface, scrims, accent)
 * - Inter typography (system default for now)
 * - Custom shape tokens (0-28dp)
 * - Motion tokens for consistent animations
 *
 * @param darkTheme Whether to use dark theme (default: follow system)
 * @param content The composable content to theme
 */
@Composable
fun PlayerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = if (darkTheme) {
        darkColorScheme(context)
    } else {
        lightColorScheme(context)
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = SlasherTypography,
        shapes = SlasherShapes,
        content = content
    )
}

/**
 * Overload that allows explicit color scheme for testing or specific scenarios.
 */
@Composable
fun PlayerTheme(
    colorScheme: androidx.compose.material3.ColorScheme,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = colorScheme,
        typography = SlasherTypography,
        shapes = SlasherShapes,
        content = content
    )
}

/**
 * Surface composable optimized for video player with proper background.
 * Uses videoSurface color (pure black) for the video area.
 */
@Composable
fun VideoSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        color = MediaColors.videoSurface,
        shape = SlasherShapeTokens.videoSurface,
        content = content
    )
}

/**
 * Surface composable for control overlays with scrim background.
 */
@Composable
fun ControlSurface(
    modifier: Modifier = Modifier,
    heavy: Boolean = false,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        color = if (heavy) MediaColors.scrimHeavy else MediaColors.controlBackground,
        shape = SlasherShapeTokens.card,
        content = content
    )
}

/**
 * Surface composable for menus and bottom sheets.
 */
@Composable
fun MenuSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = SlasherShapeTokens.menu,
        tonalElevation = 8.dp,
        content = content
    )
}

/**
 * Surface composable for modal dialogs and PiP overlay.
 */
@Composable
fun ModalSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = SlasherShapeTokens.modal,
        tonalElevation = 16.dp,
        content = content
    )
}

/**
 * Provides access to the current PlayerTheme color scheme.
 */
@Composable
fun slasherColorScheme(): androidx.compose.material3.ColorScheme {
    return MaterialTheme.colorScheme
}

/**
 * Provides access to MediaColors tokens.
 * These are available globally as MediaColors.videoSurface, etc.
 */
@Composable
fun mediaColors() = MediaColors

/**
 * Provides access to MotionTokens.
 */
@Composable
fun motionTokens() = MotionTokens

/**
 * Provides access to SlasherShapeTokens.
 */
@Composable
fun slasherShapes() = SlasherShapeTokens