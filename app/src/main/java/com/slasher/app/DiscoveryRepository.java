// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import com.slasher.app.data.CollectionRow;
import com.slasher.app.data.MemberRow;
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
    private final MediaFileStore files;
    private final ListeningStore listening;
    private final OperationStore operations;
    private final SuggestionRanker ranker = new SuggestionRanker();

    public DiscoveryRepository(Context context, String scope) {
        library = new LibraryStore(context, scope);
        files = new MediaFileStore(context);
        listening = new ListeningStore(context, scope);
        operations = library.operations;
    }

    public JSONObject dailyMix(String date) {
        String day = LocalDate.parse(date).toString();
        JSONArray items = new JSONArray(recommend(null, day, SuggestionRanker.DAILY_MIX_SIZE));
        return Jsons.of("items", items, "count", items.length(), "date", day,
                "mixMode", mixMode(), "hasSkipFeedback", !skippedRecently().isEmpty());
    }

    public JSONObject genreMixes(String date) {
        String day = LocalDate.parse(date).toString();
        Map<String, Double> history = listening.tasteWeights();
        Map<String, JSONObject> pool = new LinkedHashMap<>();

        JSONObject favorites = library.page("favorites", "", "recent", 0, 100);
        List<String> mostHeard = new ArrayList<>(history.keySet());
        mostHeard.sort(Comparator.<String>comparingDouble(history::get).reversed().thenComparing(key -> key));
        addPage(pool, favorites);
        for (int offset = 0; offset >= 0 && offset < 400;) {
            JSONObject page = library.page("tracks", "", "recent", offset, 200);
            addPage(pool, page);
            offset = page.optInt("nextOffset", -1);
        }

        for (String key : mostHeard.subList(0, Math.min(100, mostHeard.size()))) {
            if (!pool.containsKey(key)) add(pool, library.track(key));
        }
        Set<String> hiddenTracks = hidden(TRACK_EXCLUSION), hiddenArtists = hidden(ARTIST_EXCLUSION);
        Set<String> artists = new HashSet<>();
        for (String key : mostHeard) {
            JSONObject track = pool.get(key);
            if (!GenreMixes.visible(track, hiddenTracks, hiddenArtists)) continue;
            String artist = SuggestionRanker.artist(track);
            if (!artist.isEmpty() && artists.add(artist)) {
                addPage(pool, library.page("artist:" + artist, "", "title", 0, 20));
                if (artists.size() == 6) break;
            }
        }

        addIndexedGenres(pool, hiddenTracks, hiddenArtists, 50);
        JSONArray groups = GenreMixes.build(new ArrayList<>(pool.values()), history, hiddenTracks, hiddenArtists, day);
        return Jsons.of("date", day, "groups", groups);
    }

    JSONArray genreQueue(JSONObject mix, String startKey) {
        JSONArray tracks = currentMixTracks(mix);
        if (startKey.isEmpty()) return tracks;
        for (int i = 0; i < tracks.length(); i++) {
            if (!startKey.equals(tracks.optJSONObject(i).optString("trackKey"))) continue;
            JSONArray queue = new JSONArray();
            for (int j = 0; j < tracks.length(); j++) queue.put(tracks.optJSONObject((i + j) % tracks.length()));
            return queue;
        }
        throw new IllegalArgumentException("Esta faixa já não está neste mix.");
    }

    JSONObject saveGenreMix(JSONObject mix) {
        return library.db.runInTransaction(() -> {
            JSONArray tracks = currentMixTracks(mix);
            String title = mix.optString("name");
            List<String> keys = new ArrayList<>();
            for (int i = 0; i < tracks.length(); i++) keys.add(tracks.optJSONObject(i).optString("trackKey"));
            String id = "playlist-style-" + Jsons.digest(mix.optString("id") + ':' + String.join(",", keys));
            CollectionRow existing = library.dao.collection(id);
            if (existing != null) {
                if (!existing.deleted && matchesPlaylist(id, keys)) return Jsons.of("ok", true, "id", id);
                id = "playlist-" + java.util.UUID.randomUUID();
            }
            requireSaved(library.mutate("collection.create", Jsons.of("id", id, "type", "playlist", "name", title)));
            for (String key : keys) {
                requireSaved(library.mutate("member.add", Jsons.of("collectionId", id, "trackKey", key)));
            }
            return Jsons.of("ok", true, "id", id);
        });
    }

    private boolean matchesPlaylist(String id, List<String> keys) {
        List<MemberRow> saved = library.dao.memberPage(id, 0, keys.size() + 1);
        if (saved.size() != keys.size()) return false;
        for (int i = 0; i < keys.size(); i++) {
            if (!keys.get(i).equals(saved.get(i).trackKey)) return false;
        }
        return true;
    }

    private JSONArray currentMixTracks(JSONObject mix) {
        JSONArray saved = mix == null ? null : mix.optJSONArray("items");
        if (saved == null || saved.length() < GenreMixes.MIN_TRACKS || saved.length() > GenreMixes.MAX_TRACKS) {
            throw new IllegalArgumentException("Atualize os mixes e tente novamente.");
        }
        Set<String> hiddenTracks = hidden(TRACK_EXCLUSION), hiddenArtists = hidden(ARTIST_EXCLUSION);
        JSONArray tracks = new JSONArray();
        for (int i = 0; i < saved.length(); i++) {
            JSONObject track = library.track(saved.optJSONObject(i).optString("trackKey"));
            if (!GenreMixes.visible(track, hiddenTracks, hiddenArtists)) {
                throw new IllegalArgumentException("Uma faixa mudou. Atualize os mixes e tente novamente.");
            }
            tracks.put(track);
        }
        return tracks;
    }

    private static void requireSaved(JSONObject result) {
        if (!result.optBoolean("ok")) throw new IllegalArgumentException(result.optString("error"));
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
                return new JSONArray();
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

    List<JSONObject> searchRadio(JSONObject seed, JSONArray search, JSONArray related, String rotation) {
        Map<String,JSONObject> pool=new LinkedHashMap<>();
        Set<String> links=new HashSet<>();
        Set<String> tracks=hidden(TRACK_EXCLUSION), artists=hidden(ARTIST_EXCLUSION);
        addPage(pool,library.page("favorites","","recent",0,100));
        addPage(pool,library.page("tracks","","recent",0,160));
        SearchRadio.collect(pool,related,links);
        SearchRadio.collect(pool,search,null);
        addIndexedGenres(pool,tracks,artists,4);
        return SearchRadio.rank(seed,pool.values(),links,tracks,artists,listening.tasteWeights(),rotation);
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
            if (artist.isEmpty() || !GenreMixes.visible(track, hiddenTracks, hiddenArtists)
                    || hiddenArtists.contains("name:" + GenreMetadata.performer(track))) continue;
            double weight = history.getOrDefault(key, 0d) + (track.optBoolean("favorite") ? 4d : 0d);
            if (weight > 0) affinity.merge(artist, weight, Double::sum);
        }
        List<String> artists = new ArrayList<>(affinity.keySet());
        artists.sort(Comparator.<String>comparingDouble(affinity::get).reversed().thenComparing(key -> key));
        if (seed != null) {
            String artist = SuggestionRanker.artist(seed);
            if (!artist.isEmpty()) {
                artists.remove(artist);
                addPage(pool, library.page("artist:" + artist, "", "title", 0, 40));
            }
        }
        for (String artist : artists.subList(0, Math.min(6, artists.size()))) {
            addPage(pool, library.page("artist:" + artist, "", "title", 0, 18));
        }
        // Keep the seed in the evidence pool; the ranker omits its recording from the results.
        if (seed != null) add(pool, seed);
        addIndexedGenres(pool, hiddenTracks, hiddenArtists, 12);
        if (seed != null) seed = pool.getOrDefault(seed.optString("trackKey"), seed);
        boolean daily = seed == null && !day.isEmpty();
        return ranker.sequence(new ArrayList<>(pool.values()), seed, day, hiddenTracks, hiddenArtists,
                Collections.emptySet(), history, affinity, limit, daily ? mixMode() : "",
                daily ? skippedRecently() : Set.of(),
                daily ? listening.previouslyHeard(pool.keySet()) : history.keySet());
    }

    String mixMode() {
        return "discovery".equals(operations.setting("dailyMixMode", "")) ? "discovery" : "familiar";
    }

    void setMixMode(String mode) {
        if (!Set.of("familiar", "discovery").contains(mode)) throw new IllegalArgumentException("Invalid mix mode");
        operations.setSetting("dailyMixMode", mode);
    }

    void recordEarlySkip(String key) {
        long now = System.currentTimeMillis();
        operations.db.runInTransaction(() -> {
            String setting = "dailyMixSkip:" + key;
            JSONObject previous = Jsons.object(operations.setting(setting, "{}"));
            int count = previous.optLong("until") > now ? previous.optInt("count") : 0;
            operations.setSetting(setting, Jsons.of("until", now + 7L * 24 * 60 * 60 * 1000,
                    "count", Math.min(2, count + 1)).toString());
        });
    }

    void resetSkips() {
        operations.db.runInTransaction(() -> {
            for (SettingRow row : operations.dao.settingsMatching("dailyMixSkip:%", 10000))
                operations.setSetting(row.key, "");
        });
    }

    private Set<String> skippedRecently() {
        long now = System.currentTimeMillis();
        Set<String> skipped = new HashSet<>();
        for (SettingRow row : operations.dao.settingsMatching("dailyMixSkip:%", 10000)) {
            JSONObject feedback = Jsons.object(row.value);
            if (feedback.optLong("until") > now && feedback.optInt("count") >= 2)
                skipped.add(row.key.substring("dailyMixSkip:".length()));
        }
        return skipped;
    }

    private void addIndexedGenres(Map<String, JSONObject> pool, Set<String> hiddenTracks,
                                  Set<String> hiddenArtists, int probeLimit) {
        int olderFiles = 0;
        for (JSONObject track : pool.values()) {
            if (GenreMixes.visible(track, hiddenTracks, hiddenArtists)
                    && track.optString("genre").isEmpty() && track.optBoolean("downloaded")) {
                String genre = files.indexedGenre(track, false);
                if (genre == null && olderFiles < probeLimit) {
                    olderFiles++;
                    genre = files.indexedGenre(track, true);
                }
                if (genre != null && !genre.isEmpty()) Jsons.put(track, "genre", genre);
            }
        }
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
