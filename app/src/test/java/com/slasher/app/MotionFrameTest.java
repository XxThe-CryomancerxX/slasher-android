// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class MotionFrameTest {
    @Test public void onlyRequestsASeamlessAdvertisedRate() {
        assertEquals(90f, MotionFrame.rate(60f, new float[]{90f, 48f}), 0f);
        assertEquals(119.88f, MotionFrame.rate(59.94f, new float[]{119.88f, 90f}), 0f);
        assertEquals(120f, MotionFrame.rate(90f, new float[]{144f, 120f, 60f}), 0f);
    }

    @Test public void leavesStandardAndUnsupportedDisplaysAlone() {
        assertEquals(0f, MotionFrame.rate(60f, new float[0]), 0f);
        assertEquals(0f, MotionFrame.rate(59.94f, new float[]{60.01f, 144f}), 0f);
        assertEquals(0f, MotionFrame.rate(Float.NaN, new float[]{120f}), 0f);
    }

    @Test public void neverAsksAnAlreadyFastScreenToSlowDown() {
        assertEquals(120f, MotionFrame.rate(120f, new float[0]), 0f);
        assertEquals(120f, MotionFrame.rate(120f, new float[]{90f, 60f}), 0f);
        assertEquals(0f, MotionFrame.rate(144f, new float[]{120f, 90f}), 0f);
    }
}
