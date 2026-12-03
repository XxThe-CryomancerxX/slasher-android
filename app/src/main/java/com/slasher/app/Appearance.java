package com.slasher.app;

import android.content.Context;
import android.content.res.Configuration;
import org.json.JSONObject;

/** Device-wide appearance shared by the library and the native players. */
final class Appearance {
    final boolean dark;
    final int background, surface, raised, text, muted, accent, onAccent;

    static Appearance get(Context context) {
        return get(context, false);
    }

    static Appearance get(Context context, boolean forceDark) {
        JSONObject settings = new DownloadRepository(context).settings();
        String mode = settings.optString("theme");
        boolean dark = !"light".equals(mode) && (!"system".equals(mode) || systemDark(context));
        return new Appearance(forceDark || dark, settings.optString("accent"));
    }

    static boolean systemDark(Context context) {
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    Appearance(boolean dark, String customAccent) {
        this.dark = dark;
        background = dark ? 0xff10100f : 0xfff8f7f4;
        surface = dark ? 0xff191917 : 0xffffffff;
        raised = dark ? 0xff252523 : 0xffefede8;
        text = dark ? 0xfff6f6f6 : 0xff21211d;
        muted = dark ? 0xffbebdb5 : 0xff5c5a51;
        String color = validAccent(customAccent);
        accent = color.isEmpty() ? (dark ? 0xfffa8765 : 0xffa54127)
                : accessibleAccent(0xff000000 | Integer.parseInt(color.substring(1), 16), dark);
        onAccent = dark ? 0xff10100f : 0xffffffff;
    }

    static String validAccent(String value) {
        return value != null && value.matches("#[0-9a-fA-F]{6}") ? value.toLowerCase(java.util.Locale.ROOT) : "";
    }

    private static int accessibleAccent(int color, boolean dark) {
        int target = dark ? 255 : 0;
        int result = color;
        for (int step = 0; step <= 20; step++) {
            int red = blend((color >> 16) & 255, target, step);
            int green = blend((color >> 8) & 255, target, step);
            int blue = blend(color & 255, target, step);
            result = 0xff000000 | (red << 16) | (green << 8) | blue;
            double luminance = luminance(result);
            if (dark ? luminance >= .39 : luminance <= .14) break;
        }
        return result;
    }

    private static int blend(int value, int target, int step) {
        return (int) Math.round(value + (target - value) * step / 20.0);
    }

    static double luminance(int color) {
        return .2126 * linear((color >> 16) & 255) + .7152 * linear((color >> 8) & 255)
                + .0722 * linear(color & 255);
    }

    private static double linear(int channel) {
        double value = channel / 255.0;
        return value <= .04045 ? value / 12.92 : Math.pow((value + .055) / 1.055, 2.4);
    }
}
