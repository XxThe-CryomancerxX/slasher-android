package com.slasher.app.player.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.slasher.app.player.state.PlayerUiState

/**
 * Controls overlay that stacks TopAppBar, CenterPlayButton, and BottomControls
 * with animated visibility.
 */
@Composable
@ExperimentalFoundationApi
@ExperimentalMaterial3Api
fun ControlsOverlay(
    state: PlayerUiState,
    onAction: (PlayerAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val isVideo = when (state) {
        is PlayerUiState.Playing -> state.videoTrackEnabled
        is PlayerUiState.Paused -> state.videoTrackEnabled
        is PlayerUiState.Buffering -> state.videoTrackEnabled
        else -> true
    }

    val controlsVisible = when (state) {
        is PlayerUiState.Playing -> state.controlsVisible
        is PlayerUiState.Paused -> state.controlsVisible
        is PlayerUiState.Buffering -> state.controlsVisible
        else -> true
    }

    val pipActive = when (state) {
        is PlayerUiState.Playing -> state.pipActive
        is PlayerUiState.Paused -> state.pipActive
        is PlayerUiState.Buffering -> state.pipActive
        else -> false
    }

    // Only show controls if not in PiP and controls are visible
    val shouldShowControls = controlsVisible && !pipActive

    Surface(
        modifier = modifier
            .fillMaxSize(),
        color = Color.Transparent
    ) {
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            // Top App Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                contentAlignment = androidx.compose.ui.Alignment.TopStart
            ) {
                TopAppBar(
                    state = state,
                    onAction = onAction,
                    modifier = Modifier
                )
            }

            // Center Play Button (only for video when paused/buffering)
            if (isVideo) {
                val isPlaying = when (state) {
                    is PlayerUiState.Playing -> true
                    else -> false
                }

                val isBuffering = when (state) {
                    is PlayerUiState.Buffering -> true
                    else -> false
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize(),
                    contentAlignment = androidx.compose.ui.Alignment.Center
                ) {
                    CenterPlayButton(
                        isPlaying = isPlaying,
                        isBuffering = isBuffering,
                        onClick = { onAction(PlayerAction.TogglePlay) }
                    )
                }
            }

            // Bottom Controls
            Box(
                modifier = Modifier
                    .fillMaxSize(),
                contentAlignment = androidx.compose.ui.Alignment.BottomCenter
            ) {
                BottomControls(
                    state = state,
                    onAction = onAction,
                    modifier = Modifier
                )
            }
        }
    }
}