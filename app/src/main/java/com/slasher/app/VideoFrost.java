// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;

/** Samples a tiny frame only while the controls are visible, and paints it inside their panels. */
final class VideoFrost {
    private static final int SIZE = 32;
    private static final long FRAME_INTERVAL_MS = 450;
    private final SurfaceView surface;
    private final View host;
    private final Bitmap capture = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
    private final Bitmap blurred = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
    private final int[] pixels = new int[SIZE * SIZE];
    private final int[] scratch = new int[pixels.length];
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Path clip = new Path();
    private final RectF bounds = new RectF();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Runnable tick = this::sample;
    private boolean active, moving, pending, ready, requested;
    private int failures;
    private Bitmap poster;

    VideoFrost(SurfaceView surface, View host) {
        this.surface = surface;
        this.host = host;
    }

    void refresh(boolean visible) {
        active = visible;
        main.removeCallbacks(tick);
        if (visible) requestFrame();
        else {
            ready = false;
            host.invalidate();
        }
    }

    void setPoster(Bitmap frame) {
        poster = null;
        if (frame != null && !frame.isRecycled()) {
            poster = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
            bounds.set(0, 0, SIZE, SIZE);
            new Canvas(poster).drawBitmap(frame, null, bounds, paint);
            blur(poster, poster);
        } else ready = false;
        host.invalidate();
    }

    private void blur(Bitmap source, Bitmap destination) {
        source.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE);
        ArtworkBackdrop.blur(pixels, scratch, SIZE, 2, false);
        ArtworkBackdrop.blur(scratch, pixels, SIZE, 2, true);
        destination.setPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE);
    }

    void setMoving(boolean value) {
        if (moving == value) return;
        moving = value;
        requestFrame();
    }

    void requestFrame() {
        if (!active) return;
        requested = true;
        failures = 0;
        main.removeCallbacks(tick);
        main.post(tick);
    }

    private void sample() {
        if (!active || !host.isAttachedToWindow() || !host.isShown()
                || host.getWindowVisibility() != View.VISIBLE || failures >= 5
                || (!moving && !requested)) return;
        if (!pending && surface.getHolder().getSurface().isValid()) {
            pending = true;
            try {
                PixelCopy.request(surface, capture, result -> {
                    pending = false;
                    if (!active) return;
                    ready = result == PixelCopy.SUCCESS;
                    if (ready) {
                        requested = false;
                        failures = 0;
                        blur(capture, blurred);
                    } else failures++;
                    host.invalidate();
                }, main);
            } catch (IllegalArgumentException unavailable) {
                failures++;
                pending = ready = false;
                host.invalidate();
            }
        }
        main.postDelayed(tick, FRAME_INTERVAL_MS);
    }

    void draw(Canvas canvas, View panel, int radius) {
        Bitmap frame = ready ? blurred : poster;
        if (frame == null || !active) return;
        int restore = canvas.save();
        bounds.set(panel.getLeft(), panel.getTop(), panel.getRight(), panel.getBottom());
        clip.reset();
        clip.addRoundRect(bounds, radius, radius, Path.Direction.CW);
        canvas.clipPath(clip);
        // The video surface and control layer share the same origin inside the player root.
        bounds.set(surface.getLeft(), surface.getTop(), surface.getRight(), surface.getBottom());
        if (!bounds.contains(panel.getLeft(), panel.getTop(), panel.getRight(), panel.getBottom())
                && !bounds.isEmpty()) {
            // In the black bars, extend the frame's colors into the controls as ambient light.
            float scale = Math.max(host.getWidth() / bounds.width(), host.getHeight() / bounds.height());
            float horizontal = bounds.width() * scale / 2;
            float vertical = bounds.height() * scale / 2;
            float centerX = host.getWidth() / 2f, centerY = host.getHeight() / 2f;
            bounds.set(centerX - horizontal, centerY - vertical, centerX + horizontal, centerY + vertical);
        }
        canvas.drawBitmap(frame, null, bounds, paint);
        canvas.restoreToCount(restore);
    }
}
