// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import java.util.function.Consumer;

/** Monotonic audible wall time. Media position is only a stall signal, never a duration. */
public final class AudibleListeningClock {
    public static final long MAX_SAMPLE_GAP_MS = 5_000;
    public static final long FLUSH_INTERVAL_MS = 10_000;
    public static final long QUALIFIED_PLAY_MS = 5_000;
    public static final class Delta {
        public final long wallStartMs, durationMs;
        public final boolean countPlay;
        Delta(long start, long duration, boolean play) { wallStartMs = start; durationMs = duration; countPlay = play; }
    }
    private final Consumer<Delta> sink;
    private long elapsed = -1, wall, position, pendingStart, pendingDuration, listened;
    private boolean audible, counted;

    public AudibleListeningClock(Consumer<Delta> sink) {
        if (sink == null) throw new IllegalArgumentException("A listening sink is required");
        this.sink = sink;
    }

    public void sample(long elapsedNow, long wallNow, boolean audibleNow, long positionNow) {
        long delta = elapsed < 0 ? 0 : elapsedNow - elapsed;
        boolean clockChanged = elapsed >= 0 && Math.abs((wallNow - wall) - delta) > 2_000;
        if (clockChanged || delta < 0 || delta > MAX_SAMPLE_GAP_MS) flush();
        // Equal positions mean stalled/no audible progress. A native loop may wrap backwards.
        if (audible && delta > 0 && delta <= MAX_SAMPLE_GAP_MS && positionNow != position) {
            long start = clockChanged ? Math.max(0, wallNow - delta) : wall;
            if (pendingDuration > 0 && Math.abs(start - (pendingStart + pendingDuration)) > 2) flush();
            if (pendingDuration == 0) pendingStart = start;
            pendingDuration += delta; listened += delta;
        } else if (audible && delta > 0) flush();
        elapsed = elapsedNow; wall = Math.max(0, wallNow); position = Math.max(0, positionNow); audible = audibleNow;
        if (!audibleNow || pendingDuration >= FLUSH_INTERVAL_MS) flush();
    }

    /** A seek starts a new anchor, while retaining the session's qualified-play decision. */
    public void resetAnchor(long elapsedNow, long wallNow, boolean audibleNow, long positionNow) {
        flush(); elapsed = elapsedNow; wall = Math.max(0, wallNow); position = Math.max(0, positionNow); audible = audibleNow;
    }

    /** A coordinator measured this single audible output interval; never credit each decoder. */
    public void creditAudibleInterval(long wallStartMs,long durationMs) {
        if(durationMs<=0||durationMs>MAX_SAMPLE_GAP_MS)return;
        if(pendingDuration>0&&Math.abs(wallStartMs-(pendingStart+pendingDuration))>2)flush();
        if(pendingDuration==0)pendingStart=Math.max(0,wallStartMs);
        pendingDuration+=durationMs;listened+=durationMs;
        if(pendingDuration>=FLUSH_INTERVAL_MS)flush();
    }

    public void flush() {
        if (pendingDuration <= 0) return;
        boolean play = !counted && listened >= QUALIFIED_PLAY_MS;
        if (play) counted = true;
        Delta delta = new Delta(pendingStart, pendingDuration, play);
        pendingDuration = 0;
        sink.accept(delta);
    }
}
