// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Iterator;

/** Audio preferences are shared across this device's music outputs. */
public final class AudioSettings {
    public static final String PREFERENCES = "slasher_audio_device_v1";
    private static final String[] PRESET_NAMES = {"Plano", "Graves", "Voz", "Detalhes", "Equilibrado"};
    private static final int[][] PRESETS = {
            {0, 0, 0, 0, 0},
            {600, 300, 0, -100, -100},
            {-300, -100, 350, 320, 0},
            {-150, 0, 0, 280, 480},
            {260, 100, -100, 100, 240},
    };
    private static final int MAX_PRESETS = 12;
    private static final int MAX_PRESET_NAME = 40;
    private final SharedPreferences prefs;

    public AudioSettings(Context context) { prefs = context.getSharedPreferences(PREFERENCES, 0); }

    public int crossfadeSeconds() { return Math.max(0, Math.min(10, prefs.getInt("crossfadeSeconds", 0))); }
    public void setCrossfadeSeconds(int value) {
        prefs.edit().putInt("crossfadeSeconds", Math.max(0, Math.min(10, value))).apply();
    }
    public boolean equalizerEnabled() { return prefs.getBoolean("equalizerEnabled", false); }
    void setEqualizerEnabled(boolean value) { prefs.edit().putBoolean("equalizerEnabled", value).apply(); }

    int[] levels() {
        JSONObject saved = Jsons.object(prefs.getString("bands", "{}"));
        int[] levels = new int[EqualizerFilter.bandCount()];
        for (int index = 0; index < levels.length; index++) {
            levels[index] = EqualizerFilter.clamp(saved.optInt(Integer.toString(index)));
        }
        return levels;
    }

    void setBand(int index, int level) {
        if (index < 0 || index >= EqualizerFilter.bandCount()) return;
        int[] gains = levels();
        gains[index] = EqualizerFilter.clamp(level);
        saveLevels(gains);
    }

    void selectPreset(int index) {
        if (index >= 0 && index < PRESETS.length) saveLevels(PRESETS[index]);
    }

    boolean savePreset(String name) {
        String key = presetName(name);
        if (key.isEmpty()) return false;
        JSONObject custom = customPresets();
        if (!custom.has(key) && custom.length() >= MAX_PRESETS) return false;
        JSONArray gains = new JSONArray();
        for (int level : levels()) gains.put(level);
        Jsons.put(custom, key, gains);
        prefs.edit().putString("customPresets", custom.toString()).apply();
        return true;
    }

    void loadPreset(String name) {
        JSONArray saved = customPresets().optJSONArray(presetName(name));
        if (saved == null || saved.length() != EqualizerFilter.bandCount()) return;
        int[] gains = new int[saved.length()];
        for (int index = 0; index < gains.length; index++) gains[index] = EqualizerFilter.clamp(saved.optInt(index));
        saveLevels(gains);
    }

    void removePreset(String name) {
        JSONObject custom = customPresets();
        if (custom.remove(presetName(name)) != null) prefs.edit().putString("customPresets", custom.toString()).apply();
    }

    JSONObject equalizerStatus() {
        JSONArray bands = new JSONArray();
        int[] gains = levels();
        for (int index = 0; index < gains.length; index++) {
            bands.put(Jsons.of("index", index, "centerHz", EqualizerFilter.frequency(index), "level", gains[index]));
        }
        return Jsons.of("available", true, "enabled", equalizerEnabled(), "bands", bands);
    }

    static JSONArray presetNames() {
        JSONArray names = new JSONArray();
        for (String name : PRESET_NAMES) names.put(name);
        return names;
    }

    JSONArray customNames() {
        JSONArray names = new JSONArray();
        Iterator<String> keys = customPresets().keys();
        while (keys.hasNext()) names.put(keys.next());
        return names;
    }

    private JSONObject customPresets() { return Jsons.object(prefs.getString("customPresets", "{}")); }

    private void saveLevels(int[] gains) {
        JSONObject saved = new JSONObject();
        for (int index = 0; index < gains.length; index++) Jsons.put(saved, Integer.toString(index), gains[index]);
        prefs.edit().putString("bands", saved.toString()).apply();
    }

    private static String presetName(String raw) {
        String name = raw.replaceAll("[\\p{Cntrl}]", " ").trim();
        return name.substring(0, Math.min(MAX_PRESET_NAME, name.length())).trim();
    }
}
