// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

/** Temporary, window-local refresh preference for non-video UI. Android retains the final vote. */
final class MotionFrame extends FrameLayout {
    private static final int IDLE_MS = 600;
    private final Window window;
    private final Runnable idle = this::release;
    private final ViewTreeObserver.OnScrollChangedListener scrolling = this::motion;
    private long nextCheck;
    private float requested;

    MotionFrame(Window window) {
        super(window.getContext());
        this.window = window;
    }

    static void showContent(Dialog dialog, View content) {
        MotionFrame frame = new MotionFrame(dialog.getWindow());
        frame.addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        dialog.setContentView(frame);
    }

    static void animation(View view) {
        for (View node = view; node != null; node = node.getParent() instanceof View parent ? parent : null) {
            if (node instanceof MotionFrame frame) {
                frame.motion();
                return;
            }
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (Build.VERSION.SDK_INT >= 31) getViewTreeObserver().addOnScrollChangedListener(scrolling);
    }

    @Override protected void onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= 31) getViewTreeObserver().removeOnScrollChangedListener(scrolling);
        release();
        super.onDetachedFromWindow();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) release();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() != MotionEvent.ACTION_CANCEL) motion();
        return super.dispatchTouchEvent(event);
    }

    private void motion() {
        // Older releases do not advertise seamless alternatives. Keep their default policy.
        if (Build.VERSION.SDK_INT < 31 || !hasWindowFocus()) return;
        long now = SystemClock.uptimeMillis();
        if (now < nextCheck) return;
        nextCheck = now + 150; // Avoid checking the power policy or rescheduling on every move.
        PowerManager power = getContext().getSystemService(PowerManager.class);
        if (!ValueAnimator.areAnimatorsEnabled() || power == null || power.isPowerSaveMode()) {
            release();
            return;
        }
        if (requested == 0) {
            WindowManager.LayoutParams params = window.getAttributes();
            Display display = getDisplay();
            if (display == null || params.preferredDisplayModeId != 0 || params.preferredRefreshRate != 0) return;
            Display.Mode mode = display.getMode();
            requested = rate(mode.getRefreshRate(), mode.getAlternativeRefreshRates());
            if (requested == 0) return;
            params.preferredRefreshRate = requested;
            window.setAttributes(params);
        }
        removeCallbacks(idle);
        postDelayed(idle, IDLE_MS);
    }

    private void release() {
        removeCallbacks(idle);
        if (requested == 0) return;
        WindowManager.LayoutParams params = window.getAttributes();
        if (params.preferredRefreshRate == requested) {
            params.preferredRefreshRate = 0;
            window.setAttributes(params);
        }
        requested = 0;
    }

    static float rate(float current, float[] seamless) {
        // Never request a downgrade, another resolution or a synthetic rate (e.g. 120 on 90 Hz).
        if (!(current > 0 && current <= 120)) return 0;
        float best = current;
        for (float candidate : seamless) {
            if (candidate > best && candidate <= 120) best = candidate;
        }
        return best >= 61 ? best : 0; // Treat fractional 60 Hz modes as standard refresh.
    }
}
