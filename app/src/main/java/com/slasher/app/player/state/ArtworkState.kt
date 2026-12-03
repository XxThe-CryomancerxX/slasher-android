package com.slasher.app.player.state

import android.graphics.Bitmap

/**
 * Type of placeholder to show when artwork is not available.
 */
enum class PlaceholderType {
    /** Empty queue - no media playing */
    EmptyQueue,
    /** Media is loading */
    Loading,
    /** Error occurred loading artwork */
    Error
}

/**
 * Source of the artwork.
 */
enum class ArtworkSource {
    /** Embedded in media file */
    Embedded,
    /** Fetched from network (Wikimedia, Openverse, etc.) */
    Network,
    /** Cached from previous fetch */
    Cache,
    /** Generated placeholder */
    Generated
}

/**
 * Artwork state sealed interface representing the state of media artwork loading.
 */
sealed interface ArtworkState {

    /** Artwork is currently loading */
    data class Loading(
        val placeholderType: PlaceholderType = PlaceholderType.Loading
    ) : ArtworkState

    /** Artwork loaded successfully with bitmap */
    data class Loaded(
        val bitmap: Bitmap,
        val source: ArtworkSource = ArtworkSource.Network
    ) : ArtworkState

    /** Artwork loading failed */
    data class Error(
        val placeholderType: PlaceholderType = PlaceholderType.Error,
        val errorMessage: String = ""
    ) : ArtworkState

    /** No artwork available, showing placeholder */
    data class Empty(
        val placeholderType: PlaceholderType = PlaceholderType.EmptyQueue
    ) : ArtworkState
}

/**
 * Artwork metadata for caching and display.
 */
data class ArtworkMetadata(
    val url: String?,
    val title: String?,
    val artist: String?,
    val source: ArtworkSource,
    val fetchedAt: Long = System.currentTimeMillis()
)