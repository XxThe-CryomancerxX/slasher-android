// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import com.slasher.app.GenreMetadata.Style;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Creates distinct, bounded playlists from the playable library and scoped listening weights. */
final class GenreMixes {
    static final int MIN_TRACKS = 3;
    static final int MAX_TRACKS = 12;
    private static final int MAX_STYLES = 8;
    private static final Comparator<Track> RECORDING_PREFERENCE = Comparator
            .comparing((Track track) -> track.originalMetadata.size() == 1)
            .thenComparingDouble(track -> track.originalHeard)
            .thenComparing(track -> track.json.optBoolean("favorite"))
            .thenComparing(track -> track.json.optBoolean("downloaded"))
            .thenComparing(track -> track.key, Comparator.reverseOrder());

    private GenreMixes() { }

    static JSONArray build(List<JSONObject> candidates, Map<String, Double> history,
                           Set<String> hiddenTracks, Set<String> hiddenArtists, String day) {
        Map<String, Track> recordings = new LinkedHashMap<>();
        for (JSONObject candidate : candidates) {
            if (!visible(candidate, hiddenTracks, hiddenArtists)) continue;
            Track track = new Track(candidate, history);
            recordings.merge(track.recording, track, GenreMixes::mergeRecording);
        }
        Map<String, ArtistEvidence> evidence = new HashMap<>();
        for (Track track : recordings.values()) {
            if (track.artist.isEmpty() || track.metadata.isEmpty()) continue;
            evidence.computeIfAbsent(track.artist, key -> new ArtistEvidence()).add(track.metadata);
        }

        Map<Style, List<Track>> byStyle = new EnumMap<>(Style.class);
        for (Track track : recordings.values()) {
            Style style = track.classify(evidence.get(track.artist));
            if (style != null) byStyle.computeIfAbsent(style, key -> new ArrayList<>()).add(track);
        }
        List<Style> styles = new ArrayList<>(byStyle.keySet());
        styles.removeIf(style -> byStyle.get(style).size() < MIN_TRACKS);
        styles.sort(Comparator.<Style>comparingDouble(style -> affinity(byStyle.get(style)))
                .reversed().thenComparing(style -> style.id));

        JSONArray result = new JSONArray();
        for (Style style : styles.subList(0, Math.min(MAX_STYLES, styles.size()))) {
            result.put(group(style.id, style.label, byStyle.get(style), day));
        }
        if (result.length() == 0 && recordings.size() >= MIN_TRACKS) {
            List<Track> library = new ArrayList<>(recordings.values());
            result.put(Jsons.of("id", "library", "label", "Da sua biblioteca",
                    "mixes", new JSONArray().put(playlist("library", "Seleção da biblioteca", "",
                            sequence(library, artistAffinity(library), day, false, MAX_TRACKS), true))));
        }
        return result;
    }

    private static Track mergeRecording(Track a, Track b) {
        Track selected = RECORDING_PREFERENCE.compare(a, b) >= 0 ? a : b;
        Track other = selected == a ? b : a;
        selected.metadata.addAll(other.metadata);
        selected.heard = Math.max(selected.heard, other.heard);
        selected.favorite |= other.favorite;
        return selected;
    }

    static boolean visible(JSONObject track, Set<String> hiddenTracks, Set<String> hiddenArtists) {
        if (track == null || track.optBoolean("missing")
                || !track.optString("mime", "audio/*").startsWith("audio/")) return false;
        String uri = track.optString("uri");
        if (!uri.startsWith("content://") && !OnlineTrack.isOnlineUri(uri)) return false;
        String key = track.optString("trackKey");
        return !key.isEmpty() && !hiddenTracks.contains(key)
                && !hiddenArtists.contains(TrackKeys.artistKey(track))
                && !hiddenArtists.contains("name:" + Jsons.folded(track.optString("artist")));
    }

    private static JSONObject group(String id, String label, List<Track> tracks, String day) {
        Map<String, Double> affinity = artistAffinity(tracks);
        boolean two = tracks.size() >= MIN_TRACKS * 2;
        int limit = two ? Math.min(MAX_TRACKS, tracks.size() / 2) : tracks.size();
        List<Track> first = sequence(tracks, affinity, day + id, false, limit);
        boolean familiar = first.stream().anyMatch(track -> track.heard > 0);
        String firstVariant = familiar ? "Para revisitar" : "Seleção";
        JSONArray mixes = new JSONArray().put(playlist(id + "-selection", label + " · " + firstVariant,
                firstVariant, first, false));
        if (two) {
            List<Track> others = new ArrayList<>(tracks);
            others.removeAll(first);
            List<Track> second = sequence(others, affinity, day + id, true, Math.min(MAX_TRACKS, others.size()));
            boolean mostlyNew = second.stream().filter(track -> track.heard == 0).count() * 2 >= second.size();
            String variant = mostlyNew ? "Para explorar" : "Outra seleção";
            mixes.put(playlist(id + "-explore", label + " · " + variant, variant, second, false));
        }
        return Jsons.of("id", id, "label", label, "mixes", mixes);
    }

    private static JSONObject playlist(String id, String name, String variant, List<Track> tracks, boolean library) {
        boolean approximate = !library && tracks.stream().anyMatch(track -> track.metadata.size() != 1);
        boolean heard = !library && tracks.stream().anyMatch(track -> track.heard > 0);
        JSONArray items = new JSONArray();
        for (Track track : tracks) items.put(track.json);
        return Jsons.of("id", id, "name", name, "variant", variant, "basis", heard ? "history" : "library",
                "approximate", approximate, "items", items);
    }

    private static List<Track> sequence(List<Track> candidates, Map<String, Double> affinity,
                                        String day, boolean exploration, int limit) {
        List<Track> available = new ArrayList<>(candidates);
        available.sort(Comparator.comparing(track -> track.key));
        Map<String, Integer> artists = new HashMap<>();
        Map<String, Integer> albums = new HashMap<>();
        List<Track> result = new ArrayList<>();
        String previousArtist = "";
        while (!available.isEmpty() && result.size() < limit) {
            Track best = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (Track track : available) {
                double artistTaste = Math.min(3, Math.log1p(affinity.getOrDefault(track.artist, 0d)));
                double score = exploration
                        ? (track.heard == 0 ? 7 : -Math.min(5, track.heard)) + artistTaste * .4
                        : Math.min(12, track.heard) + artistTaste + (track.favorite ? 2 : 0);
                if (track.metadata.size() == 1) score += 2;
                if (!track.performer.isEmpty()) {
                    score -= artists.getOrDefault(track.performer, 0) * 3d;
                    if (track.performer.equals(previousArtist)) score -= 25;
                }
                if (!track.album.isEmpty()) score -= albums.getOrDefault(track.album, 0) * 2d;
                score += Math.floorMod((track.key + day).hashCode(), 251) / 502d;
                if (score > bestScore) {
                    best = track;
                    bestScore = score;
                }
            }
            if (best == null) break;
            available.remove(best);
            result.add(best);
            previousArtist = best.performer;
            if (!best.performer.isEmpty()) artists.merge(best.performer, 1, Integer::sum);
            if (!best.album.isEmpty()) albums.merge(best.album, 1, Integer::sum);
        }
        return result;
    }

    private static Map<String, Double> artistAffinity(List<Track> tracks) {
        Map<String, Double> affinity = new HashMap<>();
        for (Track track : tracks) {
            if (!track.artist.isEmpty()) {
                double weight = track.heard * (track.metadata.size() == 1 ? 1 : .45);
                affinity.merge(track.artist, weight + (track.favorite ? .75 : 0), Double::sum);
            }
        }
        return affinity;
    }

    private static double affinity(List<Track> tracks) {
        return tracks.stream().mapToDouble(track -> Math.min(8, track.heard)
                * (track.metadata.size() == 1 ? 1 : .45)).sum()
                + tracks.stream().filter(track -> track.favorite).count() * .25
                + tracks.size() * .03;
    }

    private static final class ArtistEvidence {
        Style style;
        int matching;
        boolean conflicting;
        void add(Set<Style> genres) {
            if (genres.size() != 1) {
                conflicting = true;
                return;
            }
            Style single = genres.iterator().next();
            if (style == null) style = single;
            if (style == single) matching++;
            else conflicting = true;
        }
        Style consensus() { return matching >= 2 && !conflicting ? style : null; }
    }

    private static final class Track {
        final JSONObject json;
        final String key, artist, performer, album, recording;
        final Set<Style> originalMetadata;
        final Set<Style> metadata = EnumSet.noneOf(Style.class);
        final double originalHeard;
        double heard;
        boolean favorite;

        Track(JSONObject json, Map<String, Double> history) {
            this.json = json;
            key = json.optString("trackKey");
            String name = GenreMetadata.fold(json.optString("artist").replaceFirst("(?i) - Topic$", ""));
            boolean unknown = name.isEmpty() || name.equals("various artists") || name.equals("varios artistas")
                    || name.equals("artista desconhecido") || name.equals("unknown artist") || name.equals("artista nao informado");
            performer = unknown ? "" : name;
            artist = unknown ? "" : TrackKeys.artistKey(json);
            String release = GenreMetadata.fold(json.optString("album"));
            album = performer.isEmpty() || release.isEmpty() ? "" : performer + ':' + release;
            String title = GenreMetadata.fold(json.optString("title"));
            recording = performer.isEmpty() || title.isEmpty() || title.equals("musica") || title.equals("musica sem titulo")
                    ? key : performer + ':' + title;
            originalMetadata = GenreMetadata.metadata(json);
            metadata.addAll(originalMetadata);
            originalHeard = history.getOrDefault(key, 0d);
            heard = originalHeard;
            favorite = json.optBoolean("favorite");
        }

        Style classify(ArtistEvidence evidence) {
            if (!metadata.isEmpty()) return metadata.size() == 1 ? metadata.iterator().next() : null;
            Set<Style> hints = GenreMetadata.titleHints(json.optString("title"));
            Style consensus = evidence == null ? null : evidence.consensus();
            if (hints.isEmpty()) return consensus;
            if (hints.size() != 1) return null;
            Style hint = hints.iterator().next();
            return consensus == null || consensus == hint ? hint : null;
        }
    }
}
