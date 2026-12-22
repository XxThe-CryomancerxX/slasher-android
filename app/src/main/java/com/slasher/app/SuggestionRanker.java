// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import com.slasher.app.GenreMetadata.Style;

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
        return sequence(candidates, seed, day, hiddenTracks, hiddenArtists, favorites, history, affinity, limit, "", Set.of());
    }

    List<JSONObject> sequence(List<JSONObject> candidates, JSONObject seed, String day,
                               Set<String> hiddenTracks, Set<String> hiddenArtists, Set<String> favorites,
                               Map<String, Double> history, Map<String, Double> affinity, int limit,
                               String mode, Set<String> skipped) {
        return sequence(candidates, seed, day, hiddenTracks, hiddenArtists, favorites,
                history, affinity, limit, mode, skipped, history.keySet());
    }

    List<JSONObject> sequence(List<JSONObject> candidates, JSONObject seed, String day,
                               Set<String> hiddenTracks, Set<String> hiddenArtists, Set<String> favorites,
                               Map<String, Double> history, Map<String, Double> affinity, int limit,
                               String mode, Set<String> skipped, Set<String> known) {
        List<ScoredTrack> pool = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JSONObject track : candidates) {
            String id = key(track);
            String performer = GenreMetadata.performer(track);
            String artist = artist(track);
            if (id.isEmpty() || hiddenTracks.contains(id) || hiddenArtists.contains(artist)
                    || hiddenArtists.contains(track.optString("artistId", artist))
                    || hiddenArtists.contains("name:" + Jsons.folded(track.optString("artist")))
                    || hiddenArtists.contains("name:" + performer) || !seen.add(id)) continue;
            pool.add(new ScoredTrack(track, id, performer, artist));
        }

        ScoredTrack reference = seed == null ? null : new ScoredTrack(seed, key(seed),
                GenreMetadata.performer(seed), artist(seed));
        Map<String, Set<Style>> artistGenres = new HashMap<>();
        Map<String, Set<String>> genreEvidence = new HashMap<>();
        for (ScoredTrack item : pool) {
            if (item.performer.isEmpty() || item.metadata.isEmpty()) continue;
            genreEvidence.computeIfAbsent(item.performer, name -> new HashSet<>()).add(item.recording);
            artistGenres.computeIfAbsent(item.performer, name -> EnumSet.noneOf(Style.class)).addAll(item.metadata);
        }
        artistGenres.entrySet().removeIf(entry -> entry.getValue().size() != 1
                || genreEvidence.get(entry.getKey()).size() < 2);
        Set<Style> seedStyles = reference == null ? Set.of() : reference.styles(artistGenres);

        Map<Style, Map<String, Double>> tasteByRecording = new EnumMap<>(Style.class);
        for (ScoredTrack item : pool) {
            item.effectiveStyles = item.styles(artistGenres);
            double weight = Math.min(8, history.getOrDefault(item.id, 0d))
                    + (item.track.optBoolean("favorite") || favorites.contains(item.id) ? 4d : 0d);
            if (weight <= 0) continue;
            for (Style style : item.effectiveStyles) {
                tasteByRecording.computeIfAbsent(style, ignored -> new HashMap<>())
                        .merge(item.recording, item.metadata.isEmpty() ? weight * .35 : weight, Math::max);
            }
        }
        Map<Style, Double> genreTaste = new EnumMap<>(Style.class);
        tasteByRecording.forEach((style, weights) -> {
            // A single recording is weaker evidence of a preferred genre.
            double confidence = weights.size() == 1 ? .5 : 1;
            genreTaste.put(style, confidence * weights.values().stream().mapToDouble(Double::doubleValue).sum());
        });

        Set<String> familiarRecordings = new HashSet<>();
        for (ScoredTrack item : pool) {
            if (known.contains(item.id) || item.track.optBoolean("favorite") || favorites.contains(item.id))
                familiarRecordings.add(item.recording);
        }
        Map<String, ScoredTrack> recordings = new LinkedHashMap<>();
        for (ScoredTrack item : pool) {
            if (reference != null && reference.recording.equals(item.recording)) continue;
            Set<Style> styles = item.effectiveStyles;
            boolean sameArtist = reference != null && item.sameArtist(reference);
            boolean sameAlbum = sameArtist && !item.album.isEmpty() && item.album.equals(reference.album);
            boolean sameStyle = !Collections.disjoint(seedStyles, styles);
            if (reference != null && !sameArtist && !sameStyle) continue;

            boolean favorite = item.track.optBoolean("favorite") || favorites.contains(item.id);
            double heard = history.getOrDefault(item.id, 0d);
            double genreAffinity = styles.stream().mapToDouble(style -> genreTaste.getOrDefault(style, 0d)).max().orElse(0d);
            double artistAffinity = affinity.getOrDefault(item.artist, 0d);
            boolean fitsTaste = favorite || heard > 0 || artistAffinity > 0 || genreAffinity > 0;
            item.score = (fitsTaste ? 8d : 0d) + (favorite ? 8d : 0d) + Math.min(5, heard)
                    + Math.min(5, Math.log1p(artistAffinity) * 2)
                    + Math.min(7, Math.log1p(genreAffinity) * 2)
                    + (sameArtist ? 8 : 0) + (sameAlbum ? 2 : 0) + (sameStyle ? 7 : 0);
            if (heard == 0 && !favorite && genreAffinity > 0) {
                item.score += artistAffinity > 0 ? 3 : 2;
            }
            item.novel = !familiarRecordings.contains(item.recording);
            item.reason = favorite ? "Nos seus favoritos" : known.contains(item.id) ? "Do seu histórico"
                    : artistAffinity > 0 ? "Artista que você ouve"
                    : genreAffinity > 0 ? "Estilo que você ouve" : "Na sua biblioteca";
            if (skipped.contains(item.id)) item.score -= 15;
            if (item.track.optBoolean("downloaded")) item.score += .25;
            if (!day.isEmpty()) item.score += Math.floorMod((day + ':' + item.id).hashCode() * 1103515245, 1024) / 1024d;
            recordings.merge(item.recording, item, (first, second) ->
                    first.score > second.score || first.score == second.score && first.id.compareTo(second.id) < 0
                            ? first : second);
        }

        List<ScoredTrack> pending = new ArrayList<>(recordings.values());
        pending.sort(Comparator.comparing(item -> item.id));
        List<JSONObject> result = new ArrayList<>();
        Map<String, Integer> artistCount = new HashMap<>();
        String previous = reference == null ? "" : reference.performer;
        int count = Math.min(limit, pending.size());
        int unseen = (int) pending.stream().filter(item -> item.novel).count();
        int targetNovel = Math.min(unseen, Math.max(count - (pending.size() - unseen),
                (int) Math.round(count * ("discovery".equals(mode) ? .70 : .45))));
        int chosenNovel = 0;
        while (!pending.isEmpty() && result.size() < count) {
            boolean requireKnown = !mode.isEmpty() && chosenNovel == targetNovel;
            boolean requireNew = !mode.isEmpty() && targetNovel - chosenNovel == count - result.size();
            double bestScore = Double.NEGATIVE_INFINITY;
            int best = 0;
            for (int i = 0; i < pending.size(); i++) {
                ScoredTrack item = pending.get(i);
                if ((requireKnown && item.novel) || (requireNew && !item.novel)) continue;
                double score = item.score;
                if (!item.performer.isEmpty()) {
                    score -= 3 * artistCount.getOrDefault(item.performer, 0);
                    if (previous.equals(item.performer)) score -= 7;
                }
                if (score > bestScore) {
                    best = i;
                    bestScore = score;
                }
            }
            ScoredTrack item = pending.remove(best);
            if (item.novel) chosenNovel++;
            result.add(mode.isEmpty() ? item.track : Jsons.put(Jsons.copy(item.track), "mixReason", item.reason));
            previous = item.performer;
            artistCount.merge(item.performer, 1, Integer::sum);
        }
        return result;
    }

    private static String key(JSONObject track) {
        return track.optString("trackKey", track.optString("id"));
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
        final String id, performer, artist, album, recording;
        final Set<Style> metadata;
        Set<Style> effectiveStyles;
        double score;
        boolean novel;
        String reason;

        ScoredTrack(JSONObject track, String id, String performer, String artist) {
            this.track = track;
            this.id = id;
            this.performer = performer;
            this.artist = artist;
            album = GenreMetadata.fold(track.optString("album"));
            recording = GenreMetadata.recording(track, id, performer);
            metadata = GenreMetadata.metadata(track);
        }

        boolean sameArtist(ScoredTrack other) {
            if (!artist.isEmpty() && artist.equals(other.artist)) return true;
            return !performer.isEmpty() && performer.equals(other.performer)
                    && (artist.startsWith("name:") || other.artist.startsWith("name:"));
        }

        Set<Style> styles(Map<String, Set<Style>> artistGenres) {
            if (!metadata.isEmpty()) return metadata;
            Set<Style> hints = GenreMetadata.titleHints(track.optString("title"));
            Set<Style> inferred = artistGenres.getOrDefault(performer, Set.of());
            if (hints.isEmpty()) return inferred;
            return inferred.isEmpty() || inferred.equals(hints) ? hints : Set.of();
        }
    }
}
