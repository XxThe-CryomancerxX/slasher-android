package com.slasher.app;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class EqualizerFilterTest {
    private static final int RATE = 48_000;

    @Test public void flatCurvePreservesSamples() {
        EqualizerFilter filter = new EqualizerFilter(RATE, 2, new int[EqualizerFilter.bandCount()]);
        assertEquals(20_000, filter.apply(20_000, 0), 0);
        assertEquals(-32_768, filter.apply(-32_768, 1), 0);
    }

    @Test public void bassBoostChangesTheToneBalanceAndLeavesHeadroom() {
        EqualizerFilter filter = new EqualizerFilter(RATE, 2, new int[]{600, 0, 0, 0, 0});
        double bassPower = 0;
        double treblePower = 0;
        for (int i = 0; i < RATE; i++) {
            double bass = filter.apply(24_000 * Math.sin(2 * Math.PI * 60 * i / RATE), 0);
            double treble = filter.apply(24_000 * Math.sin(2 * Math.PI * 3600 * i / RATE), 1);
            assertTrue(Math.abs(bass) < 32768);
            if (i < RATE / 4) continue;
            bassPower += bass * bass;
            treblePower += treble * treble;
        }
        assertTrue("Bass should gain about 6 dB relative to treble", bassPower / treblePower > 3.6);
    }

    @Test public void channelsKeepIndependentFilterHistory() {
        EqualizerFilter filter = new EqualizerFilter(RATE, 2, new int[]{900, 400, 0, 0, 0});
        filter.apply(15_000, 0);
        assertTrue(Math.abs(filter.apply(0, 0)) > 0.1);
        assertEquals(0, filter.apply(0, 1), 0);
    }

    @Test public void trebleBandOutsideTheSampleRangeIsBypassed() {
        EqualizerFilter filter = new EqualizerFilter(8000, 1, new int[]{0, 0, 0, 0, 1200});
        assertEquals(512.0, filter.apply(512.0, 0), 0);
    }
}
