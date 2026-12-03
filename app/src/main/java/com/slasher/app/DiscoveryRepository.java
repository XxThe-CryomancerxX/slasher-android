// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import com.slasher.app.data.SettingRow;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Builds playable recommendations from the captured profile's music and listening history. */
public final class DiscoveryRepository {
    private static final String TRACK_EXCLUSION = "exclusion:track:";
    private static final String ARTIST_EXCLUSION = "exclusion:artist:";
    private final LibraryStore library;
    private final ListeningStore listening;
    private final OperationStore operations;
    private final SuggestionRanker ranker = new SuggestionRanker();

    public DiscoveryRepository(Context context, String scope) {
        library = new LibraryStore(context, scope);
        listening = new ListeningStore(context, scope);
        operations = library.operations;
    }

    public JSONObject dailyMix(String date) {
        String day = LocalDate.parse(date).toString();
        JSONArray items = new JSONArray(recommend(null, day, SuggestionRanker.DAILY_MIX_SIZE));
        return Jsons.of("items", items, "count", items.length(), "date", day);
    }

    public JSONObject similar(String trackKey) {
        JSONObject seed = library.track(trackKey);
        JSONArray items = seed == null ? new JSONArray()
                : new JSONArray(recommend(seed, "", SuggestionRanker.SIMILAR_TRACKS_LIMIT));
        return Jsons.of("items", items, "count", items.length(), "trackKey", trackKey);
    }

    JSONArray queue(String date, String seedKey, String startKey) {
        if (seedKey.isEmpty()) {
            JSONArray items = dailyMix(date).optJSONArray("items");
            if (!startKey.isEmpty()) {
                // Preview rows start at the selected track and continue through the full mix.
                for (int i = 0; i < items.length(); i++) {
                    if (!startKey.equals(items.optJSONObject(i).optString("trackKey"))) continue;
                    JSONArray ordered = new JSONArray();
                    for (int j = 0; j < items.length(); j++) ordered.put(items.optJSONObject((i + j) % items.length()));
                    return ordered;
                }
            }
            return items;
        }
        JSONObject seed = library.track(seedKey);
        if (!playable(seed)) return new JSONArray();
        JSONArray queue = new JSONArray().put(seed);
        for (JSONObject item : recommend(seed, "", SuggestionRanker.SIMILAR_TRACKS_LIMIT)) queue.put(item);
        return queue;
    }

    public JSONObject hideTrack(String trackKey, boolean hide) { return hide(TRACK_EXCLUSION, trackKey, hide); }

    public JSONObject hideArtist(String artistId, boolean hide) { return hide(ARTIST_EXCLUSION, artistId, hide); }

    public JSONObject exclusions() {
        return Jsons.of("tracks", new JSONArray(hidden(TRACK_EXCLUSION)),
                "artists", new JSONArray(hidden(ARTIST_EXCLUSION)));
    }

    private JSONObject hide(String prefix, String id, boolean hide) {
        if (id == null || id.trim().isEmpty() || id.length() > 440) {
            return Jsons.of("ok", false, "error", "Referência inválida.");
        }
        String key = prefix + id;
        operations.commit("setting", key, hide ? "upsert" : "delete", Jsons.of("key", key, "value", "hidden"));
        return Jsons.of("ok", true);
    }

    private Set<String> hidden(String prefix) {
        String storedPrefix = "setting:" + prefix;
        Set<String> values = new HashSet<>();
        for (SettingRow row : operations.dao.settingsMatching(storedPrefix + "%", 10000)) {
            if (row.key.startsWith(storedPrefix)) values.add(row.key.substring(storedPrefix.length()));
        }
        return values;
    }

    private List<JSONObject> recommend(JSONObject seed, String day, int limit) {
        Map<String, JSONObject> pool = new LinkedHashMap<>();
        Map<String, Double> history = listening.tasteWeights();
        addPage(pool, library.page("favorites", "", "recent", 0, 100));
        addPage(pool, library.page("tracks", "", "recent", 0, 160));
        List<String> mostHeard = new ArrayList<>(history.keySet());
        mostHeard.sort(Comparator.<String>comparingDouble(history::get).reversed().thenComparing(key -> key));
        for (String key : mostHeard.subList(0, Math.min(60, mostHeard.size()))) {
            if (!pool.containsKey(key)) add(pool, library.track(key));
        }

        Set<String> hiddenTracks = hidden(TRACK_EXCLUSION);
        Set<String> hiddenArtists = hidden(ARTIST_EXCLUSION);
        Map<String, Double> affinity = new HashMap<>();
        for (JSONObject track : pool.values()) {
            String artist = SuggestionRanker.artist(track);
            String key = track.optString("trackKey");
            if (artist.isEmpty() || hiddenArtists.contains(artist) || hiddenTracks.contains(key)) continue;
            double weight = history.getOrDefault(key, 0d) + (track.optBoolean("favorite") ? 4d : 0d);
            if (weight > 0) affinity.merge(artist, weight, Double::sum);
        }
        List<String> artists = new ArrayList<>(affinity.keySet());
        artists.sort(Comparator.<String>comparingDouble(affinity::get).reversed().thenComparing(key -> key));
        if (seed != null) {
            String artist = SuggestionRanker.artist(seed);
            if (!artist.isEmpty()) {
                addPage(pool, library.page("artist:" + artist, "", "title", 0, 40));
            }
        }
        for (String artist : artists.subList(0, Math.min(6, artists.size()))) {
            addPage(pool, library.page("artist:" + artist, "", "title", 0, 18));
        }
        if (seed != null) pool.remove(seed.optString("trackKey"));
        return ranker.sequence(new ArrayList<>(pool.values()), seed, day, hiddenTracks, hiddenArtists,
                Collections.emptySet(), history, affinity, limit);
    }

    private static void addPage(Map<String, JSONObject> tracks, JSONObject page) {
        JSONArray rows = page.optJSONArray("items");
        if (rows == null) return;
        for (int i = 0; i < rows.length(); i++) add(tracks, rows.optJSONObject(i));
    }

    private static void add(Map<String, JSONObject> tracks, JSONObject track) {
        if (!playable(track)) return;
        tracks.putIfAbsent(track.optString("trackKey"), track);
    }

    private static boolean playable(JSONObject track) {
        return track != null && !track.optString("trackKey").isEmpty() && !track.optBoolean("missing")
                && track.optString("mime", "audio/mp4").startsWith("audio/")
                && !track.optString("uri").isEmpty();
    }
}
