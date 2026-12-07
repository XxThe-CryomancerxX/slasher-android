// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** A shared playlist uses public recordings both people can open. */
final class SocialMix {
    private static final int MAX_TRACKS = 20;

    static JSONArray personalTaste(Context context, String scope) {
        LibraryStore library = new LibraryStore(context, scope);
        Map<String, Double> weights = new ListeningStore(context, scope).onlineListeningTotals();
        JSONArray own = new JSONArray();
        weights.keySet().stream().filter(SocialMix::online)
                .sorted(Comparator.<String>comparingDouble(weights::get).reversed().thenComparing(key -> key))
                .limit(80).forEach(key -> {
                    JSONObject track = library.track(key);
                    if (track != null) own.put(track);
                });
        return own;
    }

    static JSONArray preview(Context context, String scope, JSONArray friend) {
        JSONObject exclusions = new DiscoveryRepository(context, scope).exclusions();
        Set<String> excludedTracks = values(exclusions.optJSONArray("tracks"));
        Set<String> excludedArtists = values(exclusions.optJSONArray("artists"));
        return sequence(personalTaste(context, scope), friend, excludedTracks, excludedArtists);
    }

    static JSONArray sequence(JSONArray own, JSONArray friend, Set<String> excludedTracks) {
        return sequence(own, friend, excludedTracks, Set.of());
    }

    private static JSONArray sequence(JSONArray own, JSONArray friend, Set<String> excludedTracks,
            Set<String> excludedArtists) {
        Map<String, JSONObject> first = portable(own, excludedTracks, excludedArtists);
        Map<String, JSONObject> second = portable(friend, excludedTracks, excludedArtists);
        JSONArray output = new JSONArray();
        if (first.isEmpty() || second.isEmpty()) return output;
        Iterator<String> shared = first.keySet().iterator();
        while (shared.hasNext() && output.length() < 4) {
            String key = shared.next();
            if (!second.containsKey(key)) continue;
            output.put(first.get(key));
            shared.remove();
            second.remove(key);
        }
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < output.length(); i++) seen.add(output.optJSONObject(i).optString("trackKey"));
        Iterator<JSONObject> a = first.values().iterator();
        Iterator<JSONObject> b = second.values().iterator();
        while (output.length() < MAX_TRACKS && (a.hasNext() || b.hasNext())) {
            append(output, a, seen);
            append(output, b, seen);
        }
        return output;
    }

    static JSONObject save(Context context, String scope, String friend, JSONArray tracks) {
        if (tracks.length() == 0) return Jsons.of("ok", false,
                "error", "Os dois perfis precisam de faixas compatíveis no histórico.");
        LibraryStore library = new LibraryStore(context, scope);
        JSONArray keys = new JSONArray();
        for (int i = 0; i < tracks.length(); i++) keys.put(tracks.optJSONObject(i).optString("trackKey"));
        String savedKey = "socialMix:" + Jsons.digest(friend + "\n" + keys.toString());
        return library.db.runInTransaction(() -> {
            if (!scope.equals(AccountStore.scope(context))) throw new IllegalStateException("Account changed");
            String existingId = library.operations.setting(savedKey, "");
            com.slasher.app.data.CollectionRow existing = library.dao.collection(existingId);
            if (existing != null && !existing.deleted) return Jsons.of("ok", true, "id", existingId);
            JSONObject collection = library.mutate("collection.create",
                    Jsons.of("type", "playlist", "name", "Mix com @" + friend));
            if (!collection.optBoolean("ok")) return collection;
            String id = collection.optString("id");
            for (int i = 0; i < tracks.length(); i++) {
                JSONObject track = tracks.optJSONObject(i);
                String key = track.optString("trackKey");
                if (library.dao.track(key) == null && !library.mutate("track.upsert", track).optBoolean("ok"))
                    throw new IllegalStateException("Invalid shared track");
                if (!library.mutate("member.add", Jsons.of("collectionId", id, "trackKey", key)).optBoolean("ok"))
                    throw new IllegalStateException("Invalid shared playlist");
            }
            library.operations.setSetting(savedKey, id);
            return collection;
        });
    }

    private static void append(JSONArray output, Iterator<JSONObject> source, Set<String> seen) {
        while (output.length() < MAX_TRACKS && source.hasNext()) {
            JSONObject track = source.next();
            if (seen.add(track.optString("trackKey"))) {
                output.put(track);
                return;
            }
        }
    }

    private static Map<String, JSONObject> portable(JSONArray input, Set<String> excludedTracks,
            Set<String> excludedArtists) {
        Map<String, JSONObject> output = new LinkedHashMap<>();
        if (input == null) return output;
        for (int i = 0; i < Math.min(80, input.length()); i++) {
            JSONObject track = input.optJSONObject(i);
            if (track == null) continue;
            String key = track.optString("trackKey");
            if (!online(key) || excludedTracks.contains(key)
                    || excludedArtists.contains(SuggestionRanker.artist(track))) continue;
            JSONObject clean = OnlineTrack.clean(Jsons.of("uri", "https://www.youtube.com/watch?v=" + key.substring(8),
                    "title", track.optString("title"), "artist", track.optString("artist"),
                    "artistId", track.optString("artistId")));
            output.putIfAbsent(key, Jsons.put(clean, "trackKey", key));
        }
        return output;
    }

    private static boolean online(String key) { return key.matches("youtube:[A-Za-z0-9_-]{11}"); }

    private static Set<String> values(JSONArray array) {
        Set<String> values = new LinkedHashSet<>();
        if (array != null) for (int i = 0; i < array.length(); i++) values.add(array.optString(i));
        return values;
    }
}
