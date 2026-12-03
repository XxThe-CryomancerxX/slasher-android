package com.slasher.app.player.components

import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

import com.slasher.app.PlaybackEngine

/**
 * VideoLayer composable that wraps a SurfaceView via AndroidView for ExoPlayer video rendering.
 * Handles surface lifecycle and attaches/detaches the surface to/from PlaybackEngine.
 */
@Composable
fun VideoLayer(
    engine: PlaybackEngine,
    modifier: Modifier = Modifier,
    onSizeChanged: (Int, Int) -> Unit = { _, _ -> }
) {
    AndroidView(
        factory = { ctx ->
            SurfaceView(ctx).apply {
                setId(com.slasher.app.R.id.player_surface)
                setFocusable(false)
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        engine.attachSurface(holder.surface)
                    }

                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
                        engine.attachSurface(holder.surface)
                        onSizeChanged(w, h)
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        engine.attachSurface(null)
                    }
                })
            }
        },
        update = { view ->
            view.layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        },
        modifier = modifier
            .fillMaxSize()
    )
}