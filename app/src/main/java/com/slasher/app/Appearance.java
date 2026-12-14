package com.slasher.app;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Typeface;
import org.json.JSONObject;

/** Device-wide appearance shared by the library and the native players. */
final class Appearance {
    final boolean dark, reducedTransparency;
    final int background, surface, raised, text, muted, accent, onAccent, outline;

    static Appearance get(Context context) {
        return get(context, false);
    }

    static Appearance get(Context context, boolean forceDark) {
        JSONObject settings = new DownloadRepository(context).settings();
        String mode = settings.optString("theme");
        boolean dark = !"light".equals(mode) && (!"system".equals(mode) || systemDark(context));
        return new Appearance(forceDark || dark, settings.optString("accent"),
                settings.optBoolean("reducedTransparency"), settings.optString("background"));
    }

    static boolean systemDark(Context context) {
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    Appearance(boolean dark, String customAccent) {
        this(dark, customAccent, false, "");
    }

    Appearance(boolean dark, String customAccent, boolean reducedTransparency, String tint) {
        this.dark = dark;
        this.reducedTransparency = reducedTransparency;
        String valid = validAccent(tint);
        int base = dark ? 8 : 246;
        int rgb = valid.isEmpty() ? base * 0x010101 : Integer.parseInt(valid.substring(1), 16);
        background = 0xff000000 | blend(rgb >> 16, base, 17) << 16
                | blend((rgb >> 8) & 255, base, 17) << 8 | blend(rgb & 255, base, 17);
        surface = dark ? 0xff171717 : 0xffffffff;
        raised = dark ? 0xff262626 : 0xffebebeb;
        text = dark ? 0xfff8f8f8 : 0xff212121;
        muted = dark ? 0xffc6c6c6 : 0xff575757;
        outline = dark ? 0xff777777 : 0xff828282;
        String color = validAccent(customAccent);
        accent = color.isEmpty() ? (dark ? 0xfffa8765 : 0xffa54127)
                : accessibleAccent(0xff000000 | Integer.parseInt(color.substring(1), 16), dark);
        onAccent = dark ? background : 0xffffffff;
    }

    static Typeface interfaceTypeface(Context context) {
        try {
            return Typeface.createFromAsset(context.getAssets(), "fonts/Inter.ttf");
        } catch (RuntimeException missingFont) {
            return Typeface.DEFAULT;
        }
    }

    static Typeface displayTypeface(Context context) {
        Typeface display = new Typeface.Builder(context.getAssets(), "fonts/BricolageGrotesque.ttf")
                .setFontVariationSettings("'wght' 730, 'opsz' 24").build();
        return display == null ? Typeface.DEFAULT_BOLD : display;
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
