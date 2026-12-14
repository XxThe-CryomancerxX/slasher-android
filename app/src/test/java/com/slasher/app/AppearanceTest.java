package com.slasher.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class AppearanceTest {
    @Test public void extremeCustomAccentsStayReadableInBothModes() {
        for (boolean dark : new boolean[]{true, false}) {
            for (String color : new String[]{"#000000", "#ffffff", "#00ff00", "#0000ff", ""}) {
                Appearance palette = new Appearance(dark, color);
                assertTrue(contrast(palette.accent, palette.raised) >= 4.5);
                assertTrue(contrast(palette.accent, palette.onAccent) >= 4.5);
            }
        }
    }

    @Test public void malformedOrMissingAccentsFallBackToTheOriginalColors() {
        assertEquals("#55a7ff", Appearance.validAccent("#55A7FF"));
        assertEquals("", Appearance.validAccent("#abc"));
        assertEquals("", Appearance.validAccent(null));
        assertEquals(new Appearance(true, "").accent, new Appearance(true, "invalid").accent);
    }

    @Test public void backgroundIsIndependentAndKeepsTextReadable() {
        for (boolean dark : new boolean[]{true, false}) {
            Appearance base = new Appearance(dark, "");
            Appearance tinted = new Appearance(dark, "", true, "#338bff");
            assertNotEquals(base.background, tinted.background);
            assertEquals(base.accent, tinted.accent);
            assertTrue(contrast(tinted.text, tinted.background) >= 4.5);
            assertEquals(base.background, new Appearance(dark, "", false, "invalid").background);
        }
    }

    private static double contrast(int first, int second) {
        double a = Appearance.luminance(first), b = Appearance.luminance(second);
        return (Math.max(a, b) + .05) / (Math.min(a, b) + .05);
    }
}
