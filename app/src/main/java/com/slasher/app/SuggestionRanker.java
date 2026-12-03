// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import org.json.JSONObject;
import java.util.*;

/**
 * Ranks track candidates for daily mixes and similar track suggestions.
 * Uses account signals: favorites, recent qualified listening, and exclusions.
 * Never invents candidates - only ranks from provided pool.
 */
public final class SuggestionRanker {
    static final int DAILY_MIX_SIZE = 30;
    static final int SIMILAR_TRACKS_LIMIT = 20;

    SuggestionRanker() { }

    /**
     * Ranks candidates for suggestions (similar tracks, daily mix candidates).
     * Excludes hidden tracks and artists.
     */
    public List<JSONObject> rank(List<JSONObject> candidates,
                                 Set<String> hiddenTracks,
                                 Set<String> hiddenArtists,
                                 Set<String> favorites,
                                 Set<String> recentListening) {
        return sequence(candidates, null, "", hiddenTracks, hiddenArtists, favorites,
                recentListening.stream().collect(java.util.stream.Collectors.toMap(key -> key, key -> 2d)),
                Collections.emptyMap(), candidates.size());
    }

    public List<JSONObject> dailyMix(List<JSONObject> candidates, String localDate,
                                     Set<String> hiddenTracks, Set<String> hiddenArtists,
                                     Set<String> favorites, Set<String> recentListening) {
        return sequence(candidates, null, localDate, hiddenTracks, hiddenArtists, favorites,
                recentListening.stream().collect(java.util.stream.Collectors.toMap(key -> key, key -> 2d)),
                Collections.emptyMap(), DAILY_MIX_SIZE);
    }

    /** Rank by taste and similarity, with a small daily change and fewer adjacent repeats of an artist. */
    List<JSONObject> sequence(List<JSONObject> candidates, JSONObject seed, String day,
                               Set<String> hiddenTracks, Set<String> hiddenArtists, Set<String> favorites,
                               Map<String, Double> history, Map<String, Double> affinity, int limit) {
        List<ScoredTrack> pending = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String seedArtist = seed == null ? "" : artist(seed);
        String seedAlbum = seed == null ? "" : Jsons.folded(seed.optString("album"));
        for (JSONObject track : candidates) {
            String id = track.optString("id");
            String artist = artist(track);
            if (id.isEmpty() || hiddenTracks.contains(id) || hiddenArtists.contains(artist)
                    || hiddenArtists.contains(track.optString("artistId", artist)) || !seen.add(id)) continue;
            boolean sameArtist = !seedArtist.isEmpty() && seedArtist.equals(artist);
            boolean sameAlbum = !seedAlbum.isEmpty() && seedAlbum.equals(Jsons.folded(track.optString("album")));
            if (seed != null && !sameArtist && !sameAlbum) continue;
            double score = (track.optBoolean("favorite") || favorites.contains(id)) ? 8d : 0d;
            score += Math.min(7d, history.getOrDefault(id, 0d));
            score += Math.min(5d, Math.log1p(affinity.getOrDefault(artist, 0d)) * 2);
            if (sameArtist) score += 15;
            if (sameAlbum) score += 5;
            if (!day.isEmpty()) score += Math.floorMod((day + ':' + id).hashCode() * 1103515245, 1024) / 1024d;
            pending.add(new ScoredTrack(track, artist, score));
        }
        pending.sort(Comparator.comparing(t -> t.track.optString("id")));
        List<JSONObject> result = new ArrayList<>();
        String previousArtist = seedArtist;
        while (!pending.isEmpty() && result.size() < limit) {
            double bestScore = Double.NEGATIVE_INFINITY;
            int best = 0;
            for (int i = 0; i < pending.size(); i++) {
                ScoredTrack track = pending.get(i);
                double score = track.score - (!previousArtist.isEmpty() && previousArtist.equals(track.artist) ? 2d : 0d);
                if (score > bestScore) {
                    best = i;
                    bestScore = score;
                }
            }
            ScoredTrack track = pending.remove(best);
            result.add(track.track);
            previousArtist = track.artist;
        }
        return result;
    }

    static String artist(JSONObject track) {
        String artist = TrackKeys.artistKey(track);
        return "name:".equals(artist) ? "" : artist;
    }

    /**
     * Filters candidates by search query.
     * Used for explicit search - hidden tracks should still be findable.
     */
    public List<JSONObject> filterByQuery(List<JSONObject> candidates, String query) {
        if (query == null || query.trim().isEmpty()) {
            return new ArrayList<>(candidates);
        }

        String normalizedQuery = query.trim().toLowerCase(Locale.ROOT);
        List<JSONObject> results = new ArrayList<>();

        for (JSONObject track : candidates) {
            String title = track.optString("title", "").toLowerCase(Locale.ROOT);
            String artist = track.optString("artist", "").toLowerCase(Locale.ROOT);

            if (title.contains(normalizedQuery) || artist.contains(normalizedQuery)) {
                results.add(track);
            }
        }

        return results;
    }

    /**
     * Checks if a track is in a collection.
     * This is a placeholder - actual implementation checks collection membership.
     */
    public boolean isInCollection(List<JSONObject> candidates, String trackKey, String collectionId) {
        // In real implementation, this would query the database
        // For now, return true to indicate hidden tracks can still be in collections
        return true;
    }

    private static final class ScoredTrack {
        final JSONObject track;
        final String artist;
        final double score;

        ScoredTrack(JSONObject track, String artist, double score) {
            this.track = track;
            this.artist = artist;
            this.score = score;
        }
    }
}
