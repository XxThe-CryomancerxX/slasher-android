package com.slasher.app.player.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slasher.app.player.state.PlayerUiState

/**
 * Top app bar for video and audio modes.
 * Video: title, detail, close, share
 * Audio: artwork, title, artist, sleep timer, route, lyrics, share, queue, more
 */
@Composable
@ExperimentalFoundationApi
@ExperimentalMaterial3Api
fun TopAppBar(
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

    // Animate visibility - simplified without animation library
    val visible by remember { mutableStateOf(true) }
    val alpha by remember { mutableStateOf(if (visible) 1f else 0f) }

    val title = when (state) {
        is PlayerUiState.Playing -> state.title
        is PlayerUiState.Paused -> state.title
        is PlayerUiState.Buffering -> state.title
        is PlayerUiState.Error -> state.title
        else -> ""
    }

    val detail = when (state) {
        is PlayerUiState.Playing -> state.detail
        is PlayerUiState.Paused -> state.detail
        is PlayerUiState.Buffering -> state.detail
        is PlayerUiState.Error -> state.artist
        else -> ""
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
    ) {
        androidx.compose.material3.TopAppBar(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Transparent),
            title = {
                if (isVideo) {
                    // Video mode: title and detail
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
                    ) {
                        Text(
                            text = title,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                        if (detail.isNotBlank()) {
                            Text(
                                text = detail,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                fontSize = 14.sp,
                                maxLines = 1
                            )
                        }
                    }
                } else {
                    // Audio mode: artwork + title/artist
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Artwork placeholder
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(8.dp))
                        ) {
                            // TODO: Add ArtworkImage here when available
                        }
                        Column(
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = title,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                            if (detail.isNotBlank()) {
                                Text(
                                    text = detail,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                    fontSize = 13.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            },
            navigationIcon = {
                IconButton(onClick = { onAction(PlayerAction.Close) }) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Fechar",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            actions = {
                if (isVideo) {
                    // Video: Share, More
                    IconButton(onClick = { onAction(PlayerAction.Share) }) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Compartilhar",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { onAction(PlayerAction.More) }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Mais opções",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                } else {
                    // Audio: Sleep timer, Route, Lyrics, Share, Queue, More
                    IconButton(onClick = { onAction(PlayerAction.SleepTimer) }) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = "Timer de sono",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { onAction(PlayerAction.AudioSettings) }) {
                        Icon(
                            imageVector = Icons.Default.Cast,
                            contentDescription = "Rota de áudio",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { onAction(PlayerAction.Lyrics) }) {
                        Icon(
                            imageVector = Icons.Default.FormatQuote,
                            contentDescription = "Letras",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { onAction(PlayerAction.Share) }) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Compartilhar",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { onAction(PlayerAction.ShowQueue) }) {
                        Icon(
                            imageVector = Icons.Default.Queue,
                            contentDescription = "Fila de reprodução",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { onAction(PlayerAction.More) }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Mais opções",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                actionIconContentColor = MaterialTheme.colorScheme.onSurface
            )
        )

        // Scrim for video mode
        if (isVideo) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                                Color.Transparent
                            )
                        )
                    )
            )
        }
    }
}