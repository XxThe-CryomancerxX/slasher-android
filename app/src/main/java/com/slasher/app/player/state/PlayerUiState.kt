package com.slasher.app.player.state

import androidx.compose.ui.graphics.Color
import com.slasher.app.player.state.PlaceholderType

/**
 * Player UI state sealed interface representing all possible states of the video player.
 */
sealed interface PlayerUiState {

    /** Initial loading state */
    data class Loading(
        val message: String = "Loading..."
    ) : PlayerUiState

    /** Playing state with full metadata */
    data class Playing(
        val title: String = "",
        val artist: String = "",
        val detail: String = "",
        val artwork: ArtworkState = ArtworkState.Empty(PlaceholderType.Loading),
        val durationMs: Long = 0,
        val progressMs: Long = 0,
        val bufferedPercent: Int = 0,
        val speed: Float = 1.0f,
        val repeatMode: Int = 0, // 0=off, 1=all, 2=one
        val shuffle: Boolean = false,
        val fullscreen: Boolean = false,
        val fill: Boolean = false,
        val videoQualities: List<VideoQuality> = emptyList(),
        val selectedQuality: Int = -1,
        val videoTrackEnabled: Boolean = true,
        val subtitleChoices: List<SubtitleTrack> = emptyList(),
        val selectedSubtitle: Int = -1,
        val subtitleScale: Float = 1.0f,
        val subtitleDelay: Long = 0,
        val queueCount: Int = 0,
        val canPrevious: Boolean = false,
        val canNext: Boolean = false,
        val pipActive: Boolean = false,
        val controlsVisible: Boolean = true
    ) : PlayerUiState

    /** Paused state - extends Playing but with paused flag */
    data class Paused(
        val title: String = "",
        val artist: String = "",
        val detail: String = "",
        val artwork: ArtworkState = ArtworkState.Empty(PlaceholderType.Loading),
        val durationMs: Long = 0,
        val progressMs: Long = 0,
        val bufferedPercent: Int = 0,
        val speed: Float = 1.0f,
        val repeatMode: Int = 0,
        val shuffle: Boolean = false,
        val fullscreen: Boolean = false,
        val fill: Boolean = false,
        val videoQualities: List<VideoQuality> = emptyList(),
        val selectedQuality: Int = -1,
        val videoTrackEnabled: Boolean = true,
        val subtitleChoices: List<SubtitleTrack> = emptyList(),
        val selectedSubtitle: Int = -1,
        val subtitleScale: Float = 1.0f,
        val subtitleDelay: Long = 0,
        val queueCount: Int = 0,
        val canPrevious: Boolean = false,
        val canNext: Boolean = false,
        val pipActive: Boolean = false,
        val controlsVisible: Boolean = true
    ) : PlayerUiState

    /** Buffering state */
    data class Buffering(
        val title: String = "",
        val artist: String = "",
        val detail: String = "",
        val artwork: ArtworkState = ArtworkState.Empty(PlaceholderType.Loading),
        val durationMs: Long = 0,
        val progressMs: Long = 0,
        val bufferedPercent: Int = 0,
        val speed: Float = 1.0f,
        val repeatMode: Int = 0,
        val shuffle: Boolean = false,
        val fullscreen: Boolean = false,
        val fill: Boolean = false,
        val videoQualities: List<VideoQuality> = emptyList(),
        val selectedQuality: Int = -1,
        val videoTrackEnabled: Boolean = true,
        val subtitleChoices: List<SubtitleTrack> = emptyList(),
        val selectedSubtitle: Int = -1,
        val subtitleScale: Float = 1.0f,
        val subtitleDelay: Long = 0,
        val queueCount: Int = 0,
        val canPrevious: Boolean = false,
        val canNext: Boolean = false,
        val pipActive: Boolean = false,
        val controlsVisible: Boolean = true,
        val message: String = "Buffering..."
    ) : PlayerUiState

    /** Error state */
    data class Error(
        val message: String,
        val title: String = "",
        val artist: String = "",
        val artwork: ArtworkState = ArtworkState.Empty(PlaceholderType.Error),
        val canRetry: Boolean = true
    ) : PlayerUiState

    /** Playback completed state */
    data class Completed(
        val title: String = "",
        val artist: String = "",
        val artwork: ArtworkState = ArtworkState.Empty(PlaceholderType.Loading),
        val queueCount: Int = 0,
        val canPrevious: Boolean = false,
        val canNext: Boolean = false
    ) : PlayerUiState
}

/**
 * Video quality option for quality selection menu.
 */
data class VideoQuality(
    val index: Int,
    val label: String,
    val bitrate: Long,
    val width: Int,
    val height: Int
) {
    val resolution: String = "${width}x${height}"
}

/**
 * Subtitle track option for subtitle selection menu.
 */
data class SubtitleTrack(
    val index: Int,
    val label: String,
    val language: String,
    val isExternal: Boolean = false
)