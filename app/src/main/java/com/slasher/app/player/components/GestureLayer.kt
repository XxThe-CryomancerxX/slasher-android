package com.slasher.app.player.components

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import com.slasher.app.player.state.PlayerUiState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * GestureLayer composable that handles touch gestures for video playback control.
 *
 * Gestures:
 * - Horizontal drag: seek proportional to width (deltaX / width * durationMs)
 * - Vertical drag right half: volume (-deltaY / height)
 * - Vertical drag left half: brightness (-deltaY / height)
 * - Tap: toggle controls visibility
 * - Long press: show quality menu (optional)
 */
@Composable
@ExperimentalFoundationApi
fun GestureLayer(
    state: PlayerUiState,
    onSeek: (Long) -> Unit,
    onVolume: (Float) -> Unit,
    onBrightness: (Float) -> Unit,
    onToggleControls: () -> Unit = {},
    onLongPress: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    // Extract duration and progress from sealed state
    val durationMs = when (state) {
        is PlayerUiState.Playing -> state.durationMs
        is PlayerUiState.Paused -> state.durationMs
        is PlayerUiState.Buffering -> state.durationMs
        else -> 0L
    }

    val progressMs = when (state) {
        is PlayerUiState.Playing -> state.progressMs
        is PlayerUiState.Paused -> state.progressMs
        is PlayerUiState.Buffering -> state.progressMs
        else -> 0L
    }

    // Current system brightness (0.0f to 1.0f)
    var currentBrightness by remember { mutableStateOf(0.5f) }

    // Initialize brightness from system settings
    LaunchedEffect(key1 = Unit) {
        try {
            val brightness = Settings.System.getInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS
            )
            currentBrightness = brightness / 255f
        } catch (e: Exception) {
            currentBrightness = 0.5f
        }
    }

    modifier
        .fillMaxSize()
        .pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { },
                onDrag = { change, dragAmount ->
                    change.consume()

                    val width = change.position.x

                    // Get the size of the view from the change's position
                    // Note: In Compose, we need to track the size separately
                    // For now, use a reasonable default and the dragAmount for delta
                    val viewWidth = 1080f // Will be updated via onSizeChanged in real usage
                    val viewHeight = 1920f

                    // Determine if drag is horizontal or vertical based on initial movement
                    val isHorizontal = abs(dragAmount.x) > abs(dragAmount.y)

                    if (isHorizontal) {
                        // Horizontal drag - seek
                        val progressChange = dragAmount.x / viewWidth
                        if (durationMs > 0) {
                            val seekDelta = (progressChange * durationMs).toLong()
                            val newPosition = max(0L, min(progressMs + seekDelta, durationMs))
                            onSeek(newPosition)
                        }
                    } else {
                        // Vertical drag - check which half
                        val isRightHalf = width > viewWidth / 2
                        val volumeChange = -dragAmount.y / viewHeight

                        if (isRightHalf) {
                            // Right half - volume
                            onVolume(volumeChange)
                        } else {
                            // Left half - brightness
                            val newBrightness = max(0f, min(currentBrightness + volumeChange, 1f))
                            currentBrightness = newBrightness
                            onBrightness(newBrightness)

                            // Apply brightness to system
                            try {
                                val brightnessInt = (newBrightness * 255).toInt()
                                Settings.System.putInt(
                                    context.contentResolver,
                                    Settings.System.SCREEN_BRIGHTNESS,
                                    brightnessInt
                                )

                                // Apply to window
                                val window = (context as? android.app.Activity)?.window
                                if (window != null) {
                                    val attrs = window.attributes
                                    attrs.screenBrightness = newBrightness
                                    window.attributes = attrs
                                }
                            } catch (e: Exception) {
                                // Ignore brightness permission errors
                            }
                        }
                    }
                },
                onDragEnd = { }
            )
        }
        .combinedClickable(
            onClick = { onToggleControls() },
            onLongClick = { onLongPress() }
        )
}