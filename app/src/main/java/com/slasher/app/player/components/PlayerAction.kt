package com.slasher.app.player.components

/**
 * Sealed interface for all player UI actions.
 */
sealed interface PlayerAction {

    /** Toggle play/pause */
    object TogglePlay : PlayerAction

    /** Seek to position */
    data class Seek(val position: Long) : PlayerAction

    /** Skip forward/backward by milliseconds */
    data class Skip(val deltaMs: Long) : PlayerAction

    /** Previous track */
    object Previous : PlayerAction

    /** Next track */
    object Next : PlayerAction

    /** Toggle repeat mode */
    object ToggleRepeat : PlayerAction

    /** Toggle shuffle */
    object ToggleShuffle : PlayerAction

    /** Show speed menu */
    object ShowSpeedMenu : PlayerAction

    /** Show quality menu */
    object ShowQualityMenu : PlayerAction

    /** Show subtitle menu */
    object ShowSubtitleMenu : PlayerAction

    /** Show queue dialog */
    object ShowQueue : PlayerAction

    /** Toggle fullscreen */
    object ToggleFullscreen : PlayerAction

    /** Toggle fill mode */
    object ToggleFit : PlayerAction

    /** Toggle PiP */
    object TogglePip : PlayerAction

    /** Close player */
    object Close : PlayerAction

    /** Share media */
    object Share : PlayerAction

    /** More options */
    object More : PlayerAction

    /** Sleep timer */
    object SleepTimer : PlayerAction

    /** Add to collection */
    object AddToCollection : PlayerAction

    /** Show lyrics */
    object Lyrics : PlayerAction

    /** Audio settings */
    object AudioSettings : PlayerAction

    /** Set playback speed */
    data class SetSpeed(val speed: Float) : PlayerAction

    /** Set video quality */
    data class SetVideoQuality(val index: Int) : PlayerAction

    /** Set subtitle track */
    data class SetSubtitleTrack(val index: Int) : PlayerAction

    /** Set subtitle scale */
    data class SetSubtitleScale(val scale: Float) : PlayerAction

    /** Set subtitle delay */
    data class SetSubtitleDelay(val delay: Long) : PlayerAction

    /** Toggle video track (audio-only mode) */
    object ToggleVideoTrack : PlayerAction

    /** Retry after error */
    object Retry : PlayerAction
}