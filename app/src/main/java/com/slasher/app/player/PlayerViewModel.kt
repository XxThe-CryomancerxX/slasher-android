package com.slasher.app.player

import android.app.Application
import android.graphics.Bitmap
import android.media.AudioManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.slasher.app.PlaybackEngine
import com.slasher.app.player.state.ArtworkState
import com.slasher.app.player.state.PlayerUiState
import com.slasher.app.player.state.SubtitleTrack
import com.slasher.app.player.state.VideoQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * ViewModel for the video player screen.
 * Hoists all UI state and implements PlaybackEngine.Listener.
 */
class PlayerViewModel(
    application: Application,
    private val playbackEngine: PlaybackEngine,
    private val artworkRepository: ArtworkRepository
) : AndroidViewModel(application), PlaybackEngine.Listener {

    /** Current UI state exposed as StateFlow */
    val uiState = MutableStateFlow<PlayerUiState>(PlayerUiState.Loading())

    /** Current media info */
    private var currentTitle = ""
    private var currentArtist = ""
    private var currentDetail = ""
    private var currentArtworkUrl: String? = null

    /** Queue state */
    private var queueCount = 0
    private var canPrevious = false
    private var canNext = false

    /** Video quality options (UI state version) */
    private var videoQualities: List<VideoQuality> = emptyList()
    private var selectedQuality = -1

    /** Subtitle tracks */
    private var subtitleTracks: List<SubtitleTrack> = emptyList()
    private var selectedSubtitle = -1

    /** Playback settings */
    private var repeatMode = 0
    private var shuffle = false
    private var fill = false

    /** PiP state */
    private var pipActive = false

    /** Controls visibility */
    private var controlsVisible = true

    /** Subtitle settings */
    private var subtitleScale = 1.0f
    private var subtitleDelay = 0L

    init {
        // Load initial queue state
        updateQueueState()
        // Refresh video qualities from playback engine
        refreshVideoQualities()
    }

    /**
     * Update the UI state with a new state object.
     */
    private fun updateUiState(newState: PlayerUiState) {
        uiState.value = newState
    }

    /**
     * Refresh video qualities from PlaybackEngine.
     */
    private fun refreshVideoQualities() {
        val engineQualities = playbackEngine.getAvailableVideoQualities()
        videoQualities = engineQualities.mapIndexed { index, q ->
            VideoQuality(
                index = index,
                label = q.label,
                bitrate = q.bitrate,
                width = q.width,
                height = q.height
            )
        }
    }

    /**
     * Create a Playing state from current values.
     */
    private fun createPlayingState(): PlayerUiState.Playing {
        return PlayerUiState.Playing(
            title = currentTitle,
            artist = currentArtist,
            detail = currentDetail,
            artwork = getCurrentArtworkState(),
            durationMs = playbackEngine.duration.toLong(),
            progressMs = playbackEngine.position.toLong(),
            bufferedPercent = playbackEngine.getBufferedPercent(),
            speed = playbackEngine.getSpeed(),
            repeatMode = repeatMode,
            shuffle = shuffle,
            fullscreen = false, // Not available in PlaybackEngine yet
            fill = fill,
            videoQualities = videoQualities,
            selectedQuality = selectedQuality,
            videoTrackEnabled = playbackEngine.isVideoTrackEnabled(),
            subtitleChoices = subtitleTracks,
            selectedSubtitle = selectedSubtitle,
            subtitleScale = subtitleScale,
            subtitleDelay = subtitleDelay,
            queueCount = queueCount,
            canPrevious = canPrevious,
            canNext = canNext,
            pipActive = pipActive,
            controlsVisible = controlsVisible
        )
    }

    /**
     * Create a Paused state from current values.
     */
    private fun createPausedState(): PlayerUiState.Paused {
        return PlayerUiState.Paused(
            title = currentTitle,
            artist = currentArtist,
            detail = currentDetail,
            artwork = getCurrentArtworkState(),
            durationMs = playbackEngine.duration.toLong(),
            progressMs = playbackEngine.position.toLong(),
            bufferedPercent = playbackEngine.getBufferedPercent(),
            speed = playbackEngine.getSpeed(),
            repeatMode = repeatMode,
            shuffle = shuffle,
            fullscreen = false,
            fill = fill,
            videoQualities = videoQualities,
            selectedQuality = selectedQuality,
            videoTrackEnabled = playbackEngine.isVideoTrackEnabled(),
            subtitleChoices = subtitleTracks,
            selectedSubtitle = selectedSubtitle,
            subtitleScale = subtitleScale,
            subtitleDelay = subtitleDelay,
            queueCount = queueCount,
            canPrevious = canPrevious,
            canNext = canNext,
            pipActive = pipActive,
            controlsVisible = controlsVisible
        )
    }

    /**
     * Get current artwork state.
     */
    private fun getCurrentArtworkState(): ArtworkState {
        // This would typically load from artworkRepository
        // For now, return loading state
        return ArtworkState.Loading()
    }

    /**
     * Load artwork for current media.
     */
    private fun loadArtwork() {
        if (currentArtworkUrl != null) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val bitmap = artworkRepository.getArtwork(currentArtworkUrl!!)
                    if (bitmap != null) {
                        // Update state with loaded artwork
                        val current = uiState.value
                        val newState = when (current) {
                            is PlayerUiState.Playing -> current.copy(artwork = ArtworkState.Loaded(bitmap))
                            is PlayerUiState.Paused -> current.copy(artwork = ArtworkState.Loaded(bitmap))
                            is PlayerUiState.Buffering -> current.copy(artwork = ArtworkState.Loaded(bitmap))
                            else -> current
                        }
                        updateUiState(newState)
                    }
                } catch (e: Exception) {
                    // Artwork loading failed, keep placeholder
                }
            }
        }
    }

    /**
     * Update queue state from playback service.
     */
    private fun updateQueueState() {
        // This would get queue info from PlaybackService
        // For now, use defaults
        queueCount = 0
        canPrevious = false
        canNext = false
    }

    // ==================== PlaybackEngine.Listener ====================

    override fun onPrepared(duration: Int, width: Int, height: Int) {
        // State will be updated via onStateChanged to Playing
        refreshVideoQualities()
    }

    override fun onStateChanged(state: PlaybackEngine.State) {
        val newState = when (state) {
            PlaybackEngine.State.IDLE -> PlayerUiState.Loading("Idle")
            PlaybackEngine.State.LOADING -> PlayerUiState.Loading("Preparing...")
            PlaybackEngine.State.PLAYING -> createPlayingState()
            PlaybackEngine.State.PAUSED -> createPausedState()
            PlaybackEngine.State.ENDED -> PlayerUiState.Completed(
                title = currentTitle,
                artist = currentArtist,
                artwork = getCurrentArtworkState(),
                queueCount = queueCount,
                canPrevious = canPrevious,
                canNext = canNext
            )
            PlaybackEngine.State.ERROR -> PlayerUiState.Error(
                message = "Playback error",
                title = currentTitle,
                artist = currentArtist,
                artwork = ArtworkState.Error(),
                canRetry = true
            )
        }
        updateUiState(newState)
    }

    override fun onError(message: String) {
        val newState = PlayerUiState.Error(
            message = message,
            title = currentTitle,
            artist = currentArtist,
            artwork = ArtworkState.Error(),
            canRetry = true
        )
        updateUiState(newState)
    }

    override fun onCompletion() {
        // Handled by onStateChanged -> ENDED
    }

    override fun onPlaybackIntentCanceled() {
        // Could show a UI message
    }

    override fun onFocusSuspended() {
        // Audio focus lost temporarily
    }

    override fun onAudibleStateChanged() {
        // Update playing state
        val current = uiState.value
        val newState = when (current) {
            is PlayerUiState.Playing -> current.copy(
                progressMs = playbackEngine.position.toLong(),
                bufferedPercent = playbackEngine.getBufferedPercent(),
                speed = playbackEngine.getSpeed()
            )
            is PlayerUiState.Paused -> current.copy(
                progressMs = playbackEngine.position.toLong(),
                bufferedPercent = playbackEngine.getBufferedPercent(),
                speed = playbackEngine.getSpeed()
            )
            is PlayerUiState.Buffering -> current.copy(
                progressMs = playbackEngine.position.toLong(),
                bufferedPercent = playbackEngine.getBufferedPercent(),
                speed = playbackEngine.getSpeed()
            )
            else -> current
        }
        updateUiState(newState)
    }

    // ==================== UI Actions (delegated to PlaybackEngine) ====================

    /** Toggle play/pause */
    fun togglePlayPause() {
        if (playbackEngine.isPlaying()) {
            playbackEngine.pause()
        } else {
            playbackEngine.play()
        }
    }

    /** Seek to position */
    fun seekTo(position: Long) {
        playbackEngine.seekTo(position.toInt())
    }

    /** Set playback speed */
    fun setPlaybackSpeed(speed: Float) {
        playbackEngine.setSpeed(speed)
    }

    /** Set video quality */
    fun setVideoQuality(index: Int) {
        if (index >= 0 && index < videoQualities.size) {
            selectedQuality = index
            // The engine qualities are in the same order as UI qualities since we map them
            val engineQualities = playbackEngine.getAvailableVideoQualities()
            if (index < engineQualities.size) {
                val engineQuality = engineQualities[index]
                playbackEngine.selectVideoQuality(engineQuality.rendererIndex, engineQuality.groupIndex, engineQuality.trackIndex)
            }

            val current = uiState.value
            val newState = when (current) {
                is PlayerUiState.Playing -> current.copy(selectedQuality = index)
                is PlayerUiState.Paused -> current.copy(selectedQuality = index)
                is PlayerUiState.Buffering -> current.copy(selectedQuality = index)
                else -> current
            }
            updateUiState(newState)
        }
    }

    /** Set subtitle track */
    fun setSubtitleTrack(index: Int) {
        selectedSubtitle = index
        // PlaybackEngine doesn't have subtitle selection yet - placeholder

        val current = uiState.value
        val newState = when (current) {
            is PlayerUiState.Playing -> current.copy(selectedSubtitle = index)
            is PlayerUiState.Paused -> current.copy(selectedSubtitle = index)
            is PlayerUiState.Buffering -> current.copy(selectedSubtitle = index)
            else -> current
        }
        updateUiState(newState)
    }

    /** Set subtitle scale */
    fun setSubtitleScale(scale: Float) {
        subtitleScale = scale
        // PlaybackEngine doesn't have this yet - placeholder

        val current = uiState.value
        val newState = when (current) {
            is PlayerUiState.Playing -> current.copy(subtitleScale = scale)
            is PlayerUiState.Paused -> current.copy(subtitleScale = scale)
            is PlayerUiState.Buffering -> current.copy(subtitleScale = scale)
            else -> current
        }
        updateUiState(newState)
    }

    /** Set subtitle delay */
    fun setSubtitleDelay(delay: Long) {
        subtitleDelay = delay
        // PlaybackEngine doesn't have this yet - placeholder

        val current = uiState.value
        val newState = when (current) {
            is PlayerUiState.Playing -> current.copy(subtitleDelay = delay)
            is PlayerUiState.Paused -> current.copy(subtitleDelay = delay)
            is PlayerUiState.Buffering -> current.copy(subtitleDelay = delay)
            else -> current
        }
        updateUiState(newState)
    }

    /** Toggle repeat mode */
    fun toggleRepeatMode() {
        repeatMode = (repeatMode + 1) % 3
        val looping = repeatMode == 2 // 2 = repeat one
        playbackEngine.setLooping(looping)

        val current = uiState.value
        val newState = when (current) {
            is PlayerUiState.Playing -> current.copy(repeatMode = repeatMode)
            is PlayerUiState.Paused -> current.copy(repeatMode = repeatMode)
            is PlayerUiState.Buffering -> current.copy(repeatMode = repeatMode)
            else -> current
        }
        updateUiState(newState)
    }

    /** Toggle shuffle */
    fun toggleShuffle() {
        shuffle = !shuffle
        // PlaybackEngine doesn't have shuffle yet - placeholder

        val current = uiState.value
        val newState = when (current) {
            is PlayerUiState.Playing -> current.copy(shuffle = shuffle)
            is PlayerUiState.Paused -> current.copy(shuffle = shuffle)
            is PlayerUiState.Buffering -> current.copy(shuffle = shuffle)
            else -> current
        }
        updateUiState(newState)
    }

    /** Toggle fullscreen */
    fun toggleFullscreen() {
        // PlaybackEngine doesn't have fullscreen control - would be handled by Activity
    }

    /** Toggle fill mode */
    fun toggleFill() {
        fill = !fill
        // PlaybackEngine doesn't have fill mode - would be handled by Compose layout

        val current = uiState.value
        val newState = when (current) {
            is PlayerUiState.Playing -> current.copy(fill = fill)
            is PlayerUiState.Paused -> current.copy(fill = fill)
            is PlayerUiState.Buffering -> current.copy(fill = fill)
            else -> current
        }
        updateUiState(newState)
    }

    /** Toggle video track (audio-only mode) */
    fun toggleVideoTrack() {
        val enabled = !playbackEngine.isVideoTrackEnabled()
        playbackEngine.setVideoTrackEnabled(enabled)

        val current = uiState.value
        val newState = when (current) {
            is PlayerUiState.Playing -> current.copy(videoTrackEnabled = enabled)
            is PlayerUiState.Paused -> current.copy(videoTrackEnabled = enabled)
            is PlayerUiState.Buffering -> current.copy(videoTrackEnabled = enabled)
            else -> current
        }
        updateUiState(newState)
    }

    /** Previous track */
    fun previous() {
        if (canPrevious) {
            // PlaybackEngine doesn't have previous/next - would be handled by PlaybackService
        }
    }

    /** Next track */
    fun next() {
        if (canNext) {
            // PlaybackEngine doesn't have previous/next - would be handled by PlaybackService
        }
    }

    /** Set PiP active state */
    fun setPipActive(active: Boolean) {
        pipActive = active

        val current = uiState.value
        val newState = when (current) {
            is PlayerUiState.Playing -> current.copy(pipActive = active)
            is PlayerUiState.Paused -> current.copy(pipActive = active)
            is PlayerUiState.Buffering -> current.copy(pipActive = active)
            else -> current
        }
        updateUiState(newState)
    }

    /** Set controls visibility */
    fun setControlsVisible(visible: Boolean) {
        controlsVisible = visible

        val current = uiState.value
        val newState = when (current) {
            is PlayerUiState.Playing -> current.copy(controlsVisible = visible)
            is PlayerUiState.Paused -> current.copy(controlsVisible = visible)
            is PlayerUiState.Buffering -> current.copy(controlsVisible = visible)
            else -> current
        }
        updateUiState(newState)
    }

    /** Retry playback after error */
    fun retry() {
        // Would trigger re-resolution of current media
    }

    /** Update media info (title, artist, detail) */
    fun updateMediaInfo(title: String, artist: String, detail: String) {
        currentTitle = title
        currentArtist = artist
        currentDetail = detail

        val current = uiState.value
        val newState = when (current) {
            is PlayerUiState.Playing -> current.copy(title = title, artist = artist, detail = detail)
            is PlayerUiState.Paused -> current.copy(title = title, artist = artist, detail = detail)
            is PlayerUiState.Buffering -> current.copy(title = title, artist = artist, detail = detail)
            else -> current
        }
        updateUiState(newState)
    }

    override fun onCleared() {
        super.onCleared()
        // PlaybackEngine doesn't have removeListener - it's a one-shot listener pattern
    }
}

/**
 * Repository interface for artwork loading and caching.
 * Implementation provided in Task 8.
 */
interface ArtworkRepository {
    suspend fun getArtwork(url: String): Bitmap?
    suspend fun searchArtwork(query: String): List<String>
    suspend fun cacheArtwork(url: String, bitmap: Bitmap)
    fun clearCache()
}