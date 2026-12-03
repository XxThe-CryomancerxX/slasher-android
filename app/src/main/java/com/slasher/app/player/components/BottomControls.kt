package com.slasher.app.player.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slasher.app.player.state.PlayerUiState

/**
 * Bottom controls for video and audio modes.
 * Video: seek bar, transport (back10, play/pause, forward10), tools row
 * Audio: shuffle, previous, play/pause, next, repeat + timeline
 */
@Composable
@ExperimentalFoundationApi
@ExperimentalMaterial3Api
fun BottomControls(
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

    val bufferedPercent = when (state) {
        is PlayerUiState.Playing -> state.bufferedPercent
        is PlayerUiState.Paused -> state.bufferedPercent
        is PlayerUiState.Buffering -> state.bufferedPercent
        else -> 0
    }

    val isPlaying = when (state) {
        is PlayerUiState.Playing -> true
        else -> false
    }

    val repeatMode = when (state) {
        is PlayerUiState.Playing -> state.repeatMode
        is PlayerUiState.Paused -> state.repeatMode
        is PlayerUiState.Buffering -> state.repeatMode
        else -> 0
    }

    val shuffle = when (state) {
        is PlayerUiState.Playing -> state.shuffle
        is PlayerUiState.Paused -> state.shuffle
        is PlayerUiState.Buffering -> state.shuffle
        else -> false
    }

    val speed = when (state) {
        is PlayerUiState.Playing -> state.speed
        is PlayerUiState.Paused -> state.speed
        is PlayerUiState.Buffering -> state.speed
        else -> 1.0f
    }

    val fill = when (state) {
        is PlayerUiState.Playing -> state.fill
        is PlayerUiState.Paused -> state.fill
        is PlayerUiState.Buffering -> state.fill
        else -> false
    }

    val fullscreen = when (state) {
        is PlayerUiState.Playing -> state.fullscreen
        is PlayerUiState.Paused -> state.fullscreen
        is PlayerUiState.Buffering -> state.fullscreen
        else -> false
    }

    val pipActive = when (state) {
        is PlayerUiState.Playing -> state.pipActive
        is PlayerUiState.Paused -> state.pipActive
        is PlayerUiState.Buffering -> state.pipActive
        else -> false
    }

    val videoTrackEnabled = when (state) {
        is PlayerUiState.Playing -> state.videoTrackEnabled
        is PlayerUiState.Paused -> state.videoTrackEnabled
        is PlayerUiState.Buffering -> state.videoTrackEnabled
        else -> true
    }

    // Seek position state for slider
    var sliderPosition by remember { mutableStateOf(progressMs.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isVideo) {
                // Video mode: Seek bar + Transport + Tools

                // Seek bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatTime(progressMs),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 12.sp
                    )

                    Slider(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        value = if (isDragging) sliderPosition else progressMs.toFloat(),
                        onValueChange = { value ->
                            sliderPosition = value
                            isDragging = true
                        },
                        onValueChangeFinished = {
                            onAction(PlayerAction.Seek(sliderPosition.toLong()))
                            isDragging = false
                        },
                        valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.4f)
                        )
                    )

                    Text(
                        text = formatTime(durationMs),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 12.sp
                    )
                }

                // Transport controls
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Skip back 10s
                    IconButton(
                        onClick = { onAction(PlayerAction.Skip(-10000)) }
                    ) {
                        Icon(Icons.Default.Replay10, contentDescription = "Retroceder 10 segundos", tint = MaterialTheme.colorScheme.onSurface)
                    }

                    // Play/Pause
                    IconButton(
                        onClick = { onAction(PlayerAction.TogglePlay) },
                        colors = androidx.compose.material3.IconButtonDefaults.iconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pausar" else "Reproduzir",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }

                    // Skip forward 10s
                    IconButton(
                        onClick = { onAction(PlayerAction.Skip(10000)) }
                    ) {
                        Icon(Icons.Default.Forward10, contentDescription = "Adiantar 10 segundos", tint = MaterialTheme.colorScheme.onSurface)
                    }
                }

                // Tools row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Quality
                    IconButton(onClick = { onAction(PlayerAction.ShowQualityMenu) }) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Qualidade",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Repeat
                    IconButton(onClick = { onAction(PlayerAction.ToggleRepeat) }) {
                        val repeatIcon = when (repeatMode) {
                            0 -> Icons.Default.Repeat
                            1 -> Icons.Default.Repeat
                            2 -> Icons.Default.RepeatOne
                            else -> Icons.Default.Repeat
                        }
                        val repeatTint = when (repeatMode) {
                            0 -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Icon(repeatIcon, contentDescription = "Repetir", tint = repeatTint)
                    }

                    // Speed
                    IconButton(onClick = { onAction(PlayerAction.ShowSpeedMenu) }) {
                        Icon(
                            imageVector = Icons.Default.Speed,
                            contentDescription = "Velocidade: ${speed}x",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Queue
                    IconButton(onClick = { onAction(PlayerAction.ShowQueue) }) {
                        Icon(
                            imageVector = Icons.Default.Queue,
                            contentDescription = "Fila",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Subtitle
                    IconButton(onClick = { onAction(PlayerAction.ShowSubtitleMenu) }) {
                        val subtitleIcon = Icons.Default.ClosedCaption
                        val subtitleTint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                        Icon(subtitleIcon, contentDescription = "Legendas", tint = subtitleTint)
                    }

                    // PiP
                    IconButton(onClick = { onAction(PlayerAction.TogglePip) }) {
                        Icon(
                            imageVector = Icons.Default.PictureInPicture,
                            contentDescription = "Picture-in-Picture",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Fit/Fill
                    IconButton(onClick = { onAction(PlayerAction.ToggleFit) }) {
                        val fitIcon = if (fill) Icons.Default.AspectRatio else Icons.Default.CropFree
                        val fitTint = if (fill) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                        Icon(fitIcon, contentDescription = if (fill) "Ajustar" else "Preencher", tint = fitTint)
                    }

                    // Fullscreen
                    IconButton(onClick = { onAction(PlayerAction.ToggleFullscreen) }) {
                        val fsIcon = if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen
                        val fsContentDescription = if (fullscreen) "Sair tela cheia" else "Tela cheia"
                        Icon(fsIcon, contentDescription = fsContentDescription, tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
            } else {
                // Audio mode: Shuffle, Previous, Play/Pause, Next, Repeat + Timeline

                // Timeline
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatTime(progressMs),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 12.sp
                    )

                    Slider(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        value = if (isDragging) sliderPosition else progressMs.toFloat(),
                        onValueChange = { value ->
                            sliderPosition = value
                            isDragging = true
                        },
                        onValueChangeFinished = {
                            onAction(PlayerAction.Seek(sliderPosition.toLong()))
                            isDragging = false
                        },
                        valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.4f)
                        )
                    )

                    Text(
                        text = formatTime(durationMs),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 12.sp
                    )
                }

                // Transport controls
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Shuffle
                    IconButton(onClick = { onAction(PlayerAction.ToggleShuffle) }) {
                        val shuffleTint = if (shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                        Icon(Icons.Default.Shuffle, contentDescription = "Aleatório", tint = shuffleTint)
                    }

                    // Previous
                    IconButton(onClick = { onAction(PlayerAction.Previous) }) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Anterior", tint = MaterialTheme.colorScheme.onSurface)
                    }

                    // Play/Pause
                    IconButton(
                        onClick = { onAction(PlayerAction.TogglePlay) },
                        colors = androidx.compose.material3.IconButtonDefaults.iconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pausar" else "Reproduzir",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }

                    // Next
                    IconButton(onClick = { onAction(PlayerAction.Next) }) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Próximo", tint = MaterialTheme.colorScheme.onSurface)
                    }

                    // Repeat
                    IconButton(onClick = { onAction(PlayerAction.ToggleRepeat) }) {
                        val repeatIcon = when (repeatMode) {
                            0 -> Icons.Default.Repeat
                            1 -> Icons.Default.Repeat
                            2 -> Icons.Default.RepeatOne
                            else -> Icons.Default.Repeat
                        }
                        val repeatTint = when (repeatMode) {
                            0 -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Icon(repeatIcon, contentDescription = "Repetir", tint = repeatTint)
                    }
                }
            }
        }
    }
}

/** Format milliseconds as MM:SS or HH:MM:SS */
fun formatTime(ms: Long): String {
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}