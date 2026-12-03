// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.json.JSONArray;
import org.json.JSONObject;

/** Calendar-period stats from all audible listening buckets, before any display limits. */
final class ListeningRecap {
    private static final int RANK_SIZE = 5;
    private static final Comparator<Amount> RANK = Comparator.comparingLong((Amount row) -> row.listenedMs)
            .reversed().thenComparing(Comparator.comparingLong((Amount row) -> row.plays).reversed())
            .thenComparing(row -> row.key);

    private ListeningRecap() {}

    static YearMonth firstMonth(String period, YearMonth current) {
        if (period == null || !period.matches("[0-9]{4}(?:-(?:0[1-9]|1[0-2]))?"))
            throw new IllegalArgumentException("Período inválido.");
        YearMonth start = YearMonth.parse(period.length() == 4 ? period + "-01" : period);
        if (start.getYear() < 1970 || start.isAfter(current))
            throw new IllegalArgumentException("Período indisponível.");
        return start;
    }

    static YearMonth lastMonth(String period, YearMonth start) {
        return period.length() == 4 ? start.withMonth(12) : start;
    }

    static JSONObject summarize(String period, YearMonth current, JSONArray history,
                                Function<Set<String>, Map<String, JSONObject>> loadMetadata) {
        YearMonth start = firstMonth(period, current), end = lastMonth(period, start);
        Map<String, JSONObject> buckets = new HashMap<>();
        for (int i = 0; i < history.length(); i++) {
            JSONObject row = history.optJSONObject(i);
            if (row != null) buckets.put(row.optString("key"), row);
        }

        Map<String, Amount> songs = new HashMap<>();
        JSONArray months = new JSONArray();
        long total = 0, plays = 0, peak = 0;
        String peakMonth = "";
        for (YearMonth month = start; !month.isAfter(current) && !month.isAfter(end); month = month.plusMonths(1)) {
            String key = month.toString();
            JSONObject bucket = buckets.get(key);
            long listened = bucket == null ? 0 : Math.max(0, bucket.optLong("listenedMs"));
            total = Jsons.add(total, listened);
            if (bucket != null) {
                plays = Jsons.add(plays, bucket.optLong("plays"));
                addSongs(songs, bucket.optJSONObject("songsByKey"));
            }
            if (listened > peak) { peak = listened; peakMonth = key; }
            months.put(Jsons.of("key", key, "listenedMs", listened));
        }

        Map<String, JSONObject> metadata = loadMetadata.apply(songs.keySet());
        List<Amount> ordered = ranked(songs);
        Map<String, Amount> artists = new LinkedHashMap<>();
        JSONArray topTracks = new JSONArray();
        long identifiedMs = 0;
        for (Amount song : ordered) {
            JSONObject details = metadata.get(song.key);
            if (details == null || details.optString("title").trim().isEmpty()) continue;
            identifiedMs = Jsons.add(identifiedMs, song.listenedMs);
            String artistName = details.optString("artist").trim();
            String artistKey = Jsons.folded(artistName).replaceAll("\\s+", " ");
            if (!artistKey.isEmpty()) {
                Amount artist = artists.computeIfAbsent(artistKey, key -> new Amount(key, artistName));
                artist.add(song.listenedMs, song.plays);
            }
            if (topTracks.length() < RANK_SIZE) {
                topTracks.put(Jsons.of("trackKey", song.key, "title", details.optString("title"),
                        "artist", artistName, "listenedMs", song.listenedMs, "plays", song.plays));
            }
        }
        JSONArray topArtists = new JSONArray();
        for (Amount artist : ranked(artists)) {
            if (topArtists.length() == RANK_SIZE) break;
            topArtists.put(Jsons.of("name", artist.name, "listenedMs", artist.listenedMs, "plays", artist.plays));
        }
        return Jsons.of("period", period, "closed", end.isBefore(current), "listenedMs", total, "plays", plays,
                "trackCount", songs.size(), "artistCount", artists.size(), "detailsIncomplete", identifiedMs < total,
                "topTracks", topTracks, "topArtists", topArtists, "months", months, "peakMonth", peakMonth);
    }

    private static void addSongs(Map<String, Amount> songs, JSONObject batch) {
        if (batch == null) return;
        for (java.util.Iterator<String> keys = batch.keys(); keys.hasNext();) {
            String key = keys.next();
            JSONObject row = batch.optJSONObject(key);
            if (row != null && row.optLong("listenedMs") > 0) {
                songs.computeIfAbsent(key, id -> new Amount(id, ""))
                        .add(row.optLong("listenedMs"), row.optLong("plays"));
            }
        }
    }

    private static List<Amount> ranked(Map<String, Amount> amounts) {
        List<Amount> rows = new ArrayList<>(amounts.values());
        rows.sort(RANK);
        return rows;
    }

    private static final class Amount {
        final String key, name;
        long listenedMs, plays;

        Amount(String key, String name) { this.key = key; this.name = name; }

        void add(long duration, long starts) {
            listenedMs = Jsons.add(listenedMs, duration);
            plays = Jsons.add(plays, starts);
        }
    }
}
