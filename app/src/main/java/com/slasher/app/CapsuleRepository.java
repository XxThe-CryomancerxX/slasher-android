// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.*;

/**
 * Repository for time capsules: monthly playlists, listening recaps, and trends.
 * Uses account-scoped listening history to generate capsules.
 */
public final class CapsuleRepository {
    private final Context context;
    private final String scope;
    private final ListeningStore listeningStore;
    private final LibraryStore libraryStore;
    private final OperationStore operationStore;

    public CapsuleRepository(Context context, String scope) {
        this.context = context.getApplicationContext();
        this.scope = scope;
        this.listeningStore = new ListeningStore(context, scope);
        this.libraryStore = new LibraryStore(context, scope);
        this.operationStore = new OperationStore(context, scope);
    }

    /**
     * Gets the capsule for a specific month (YYYY-MM format).
     * Returns listening summary, top tracks, top artists, and trends.
     */
    public JSONObject getCapsule(String yearMonth) {
        try {
            // Validate format
            if (!yearMonth.matches("\\d{4}-\\d{2}")) {
                return Jsons.of("error", "Invalid month format. Use YYYY-MM");
            }

            // Get listening data for the month
            JSONArray months = listeningStore.months();
            JSONObject monthData = monthBucket(months, yearMonth);

            if (monthData == null) {
                return Jsons.of("month", yearMonth, "exists", false,
                    "totalMs", 0, "totalPlays", 0, "trackCount", 0, "artistCount", 0,
                    "topTracks", new JSONArray(), "topArtists", new JSONArray(),
                    "trends", new JSONArray(), "generatedAt", System.currentTimeMillis());
            }

            // Extract top tracks
            JSONObject songsByKey = monthData.optJSONObject("songsByKey");
            List<TrackStat> trackStats = new ArrayList<>();
            if (songsByKey != null) {
                for (java.util.Iterator<String> it = songsByKey.keys(); it.hasNext(); ) {
                    String key = it.next();
                    JSONObject song = songsByKey.optJSONObject(key);
                    if (song != null) {
                        trackStats.add(trackStat(key, song));
                    }
                }
            }

            // Sort by listening time
            trackStats.sort((a, b) -> Long.compare(b.ms, a.ms));

            // Build top tracks array
            JSONArray topTracks = new JSONArray();
            for (int i = 0; i < Math.min(50, trackStats.size()); i++) {
                TrackStat t = trackStats.get(i);
                topTracks.put(Jsons.of(
                    "rank", i + 1,
                    "trackKey", t.trackKey,
                    "title", t.title,
                    "artist", t.artist,
                    "artistId", t.artistId,
                    "ms", t.ms,
                    "plays", t.plays
                ));
            }

            // Aggregate by artist
            Map<String, ArtistStat> artistMap = new HashMap<>();
            for (TrackStat t : trackStats) {
                if (t.artistId.isEmpty()) continue;
                artistMap.computeIfAbsent(t.artistId, k -> new ArtistStat(k, t.artist))
                    .add(t.ms, t.plays);
            }

            List<ArtistStat> artistStats = new ArrayList<>(artistMap.values());
            artistStats.sort((a, b) -> Long.compare(b.ms, a.ms));

            // Build top artists array
            JSONArray topArtists = new JSONArray();
            for (int i = 0; i < Math.min(20, artistStats.size()); i++) {
                ArtistStat a = artistStats.get(i);
                topArtists.put(Jsons.of(
                    "rank", i + 1,
                    "artistId", a.artistId,
                    "artist", a.artist,
                    "ms", a.ms,
                    "plays", a.plays,
                    "trackCount", a.trackCount
                ));
            }

            // Calculate trends (compare with previous month if available)
            JSONArray trends = calculateTrends(months, yearMonth, trackStats, artistStats);

            return Jsons.of(
                "month", yearMonth,
                "exists", true,
                "totalMs", monthData.optLong("listenedMs"),
                "totalPlays", monthData.optLong("plays"),
                "trackCount", trackStats.size(),
                "artistCount", artistStats.size(),
                "topTracks", topTracks,
                "topArtists", topArtists,
                "trends", trends,
                "generatedAt", System.currentTimeMillis()
            );

        } catch (Exception e) {
            return Jsons.of("error", "Failed to generate capsule: " + e.getMessage());
        }
    }

    /**
     * Gets available capsule months.
     */
    public JSONObject getAvailableMonths() {
        try {
            JSONArray months = listeningStore.months();
            JSONArray result = new JSONArray();
            for (int i = 0; i < months.length(); i++) {
                JSONObject m = months.optJSONObject(i);
                if (m != null) {
                    result.put(m.optString("key"));
                }
            }
            return Jsons.of("months", result);
        } catch (Exception e) {
            return Jsons.of("months", new JSONArray(), "error", "Failed to get months");
        }
    }

    /**
     * Gets the current month's capsule (in progress).
     */
    public JSONObject getCurrentCapsule() {
        java.time.ZoneId zone = java.time.ZoneId.of(operationStore.setting(
                "reportingTimezone", java.time.ZoneId.systemDefault().getId()));
        String currentMonth = java.time.YearMonth.now(zone).toString();
        return getCapsule(currentMonth);
    }

    /**
     * Generates a monthly playlist from capsule top tracks.
     */
    public JSONObject generateMonthlyPlaylist(String yearMonth, int limit) {
        try {
            JSONObject capsule = getCapsule(yearMonth);
            if (!capsule.optBoolean("exists")) {
                return Jsons.of("ok", false, "error", "No listening data for this month");
            }

            JSONArray topTracks = capsule.optJSONArray("topTracks");
            if (topTracks == null || topTracks.length() == 0) {
                return Jsons.of("ok", false, "error", "No tracks in capsule");
            }

            // Create playlist name
            String playlistName = "Cápsula " + yearMonth.substring(5) + "/" + yearMonth.substring(0, 4);

            // Build track URIs from library
            JSONArray trackUris = new JSONArray();
            int count = 0;
            for (int i = 0; i < topTracks.length() && count < limit; i++) {
                JSONObject track = topTracks.optJSONObject(i);
                if (track == null) continue;

                String trackKey = track.optString("trackKey");
                if (!trackKey.isEmpty()) {
                    // Find the track in library to get URI
                    JSONObject libTrack = libraryStore.track(trackKey);
                    if (libTrack != null) {
                        String uri = libTrack.optString("uri");
                        if (!uri.isEmpty()) {
                            trackUris.put(uri);
                            count++;
                        }
                    }
                }
            }

            if (trackUris.length() == 0) {
                return Jsons.of("ok", false, "error", "No matching tracks in library");
            }

            // Create collection
            String playlistId = "playlist:" + System.currentTimeMillis();
            SyncOperation op = operationStore.commit("collection", playlistId,
                "upsert", Jsons.of(
                    "type", "playlist",
                    "name", playlistName,
                    "trackUris", trackUris,
                    "createdAt", System.currentTimeMillis(),
                    "source", "capsule:" + yearMonth
                ));

            return Jsons.of("ok", true, "playlistId", op.entityId,
                "trackCount", trackUris.length(), "name", playlistName);

        } catch (Exception e) {
            return Jsons.of("ok", false, "error", "Failed to create playlist: " + e.getMessage());
        }
    }

    /**
     * Generates a shareable recap for a capsule.
     */
    public JSONObject generateRecap(String yearMonth) {
        try {
            JSONObject capsule = getCapsule(yearMonth);
            if (!capsule.optBoolean("exists")) {
                return Jsons.of("ok", false, "error", "No data for this month");
            }

            // Build shareable summary
            long totalMs = capsule.optLong("totalMs");
            int trackCount = capsule.optInt("trackCount");
            int artistCount = capsule.optInt("artistCount");
            JSONArray topTracks = capsule.optJSONArray("topTracks");
            JSONArray topArtists = capsule.optJSONArray("topArtists");

            StringBuilder summary = new StringBuilder();
            summary.append("🎵 Slasher Recap - ").append(yearMonth).append("\n\n");
            summary.append("⏱ ").append(formatDuration(totalMs)).append(" de música\n");
            summary.append("🎶 ").append(trackCount).append(" faixas · ").append(artistCount).append(" artistas\n\n");

            summary.append("🏆 Top 5 faixas:\n");
            for (int i = 0; i < Math.min(5, topTracks.length()); i++) {
                JSONObject t = topTracks.optJSONObject(i);
                if (t != null) {
                    summary.append(i + 1).append(". ").append(t.optString("title"))
                        .append(" — ").append(t.optString("artist")).append("\n");
                }
            }

            summary.append("\n🎤 Top 3 artistas:\n");
            for (int i = 0; i < Math.min(3, topArtists.length()); i++) {
                JSONObject a = topArtists.optJSONObject(i);
                if (a != null) {
                    summary.append(i + 1).append(". ").append(a.optString("artist"))
                        .append(" (").append(formatDuration(a.optLong("ms"))).append(")\n");
                }
            }

            summary.append("\n#SlasherRecap #MusicCapsule");

            return Jsons.of("ok", true, "text", summary.toString(),
                "month", yearMonth, "totalMs", totalMs, "trackCount", trackCount);

        } catch (Exception e) {
            return Jsons.of("ok", false, "error", "Failed to generate recap: " + e.getMessage());
        }
    }

    private static JSONObject monthBucket(JSONArray months, String yearMonth) {
        for (int i = 0; i < months.length(); i++) {
            JSONObject month = months.optJSONObject(i);
            if (month != null && yearMonth.equals(month.optString("key"))) return month;
        }
        return null;
    }

    private TrackStat trackStat(String key, JSONObject bucket) {
        JSONObject metadata = libraryStore.track(key);
        String title = metadata == null ? "Unknown" : metadata.optString("title", "Unknown");
        String artist = metadata == null ? "" : metadata.optString("artist");
        String artistId = metadata == null ? "" : metadata.optString("artistId");
        if (artistId.isEmpty() && !artist.isEmpty()) artistId = "name:" + artist.toLowerCase(Locale.ROOT);
        return new TrackStat(key, title, artist.isEmpty() ? "Unknown" : artist, artistId,
                bucket.optLong("listenedMs"), bucket.optInt("plays"));
    }

    private JSONArray calculateTrends(JSONArray months, String yearMonth,
                                    List<TrackStat> currentTracks, List<ArtistStat> currentArtists) {
        JSONArray trends = new JSONArray();
        try {
            // Parse year-month to get previous month
            int year = Integer.parseInt(yearMonth.substring(0, 4));
            int month = Integer.parseInt(yearMonth.substring(5, 7));
            java.time.YearMonth ym = java.time.YearMonth.of(year, month);
            java.time.YearMonth prevYm = ym.minusMonths(1);
            String prevMonth = prevYm.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM"));

            JSONObject prevMonthData = monthBucket(months, prevMonth);

            if (prevMonthData == null) {
                return trends; // No previous month data
            }

            // Parse previous month tracks
            JSONObject prevSongs = prevMonthData.optJSONObject("songsByKey");
            Map<String, Long> prevTrackMs = new HashMap<>();
            Map<String, Long> prevArtistMs = new HashMap<>();

            if (prevSongs != null) {
                for (java.util.Iterator<String> it = prevSongs.keys(); it.hasNext(); ) {
                    String key = it.next();
                    JSONObject song = prevSongs.optJSONObject(key);
                    if (song != null) {
                        TrackStat previous = trackStat(key, song);
                        prevTrackMs.put(key, previous.ms);
                        if (!previous.artistId.isEmpty()) {
                            prevArtistMs.merge(previous.artistId, previous.ms, Jsons::add);
                        }
                    }
                }
            }

            // Track trends: new entries, biggest gains
            for (TrackStat t : currentTracks) {
                Long prevMs = prevTrackMs.get(t.trackKey);
                if (prevMs == null) {
                    // New track this month
                    trends.put(Jsons.of("type", "new_track", "trackKey", t.trackKey,
                        "title", t.title, "artist", t.artist, "ms", t.ms));
                } else if (prevMs > 0 && t.ms > prevMs * 1.5) {
                    // Significant increase (50% more)
                    trends.put(Jsons.of("type", "rising_track", "trackKey", t.trackKey,
                        "title", t.title, "artist", t.artist,
                        "currentMs", t.ms, "previousMs", prevMs,
                        "changePct", Math.round((t.ms - prevMs) * 100.0 / prevMs)));
                }
            }

            // Artist trends
            for (ArtistStat a : currentArtists) {
                Long prevMs = prevArtistMs.get(a.artistId);
                if (prevMs == null) {
                    trends.put(Jsons.of("type", "new_artist", "artistId", a.artistId,
                        "artist", a.artist, "ms", a.ms));
                } else if (prevMs > 0 && a.ms > prevMs * 1.5) {
                    trends.put(Jsons.of("type", "rising_artist", "artistId", a.artistId,
                        "artist", a.artist,
                        "currentMs", a.ms, "previousMs", prevMs,
                        "changePct", Math.round((a.ms - prevMs) * 100.0 / prevMs)));
                }
            }

            // Overall listening trend
            long currentTotal = currentTracks.stream().mapToLong(t -> t.ms).sum();
            long prevTotal = prevTrackMs.values().stream().mapToLong(Long::longValue).sum();
            if (prevTotal > 0) {
                double changePct = (currentTotal - prevTotal) * 100.0 / prevTotal;
                trends.put(Jsons.of("type", "listening_volume", "currentMs", currentTotal,
                    "previousMs", prevTotal, "changePct", Math.round(changePct)));
            }

        } catch (Exception ignored) {
            // Trends are best-effort
        }
        return trends;
    }

    private String formatDuration(long ms) {
        long minutes = ms / 60000;
        long hours = minutes / 60;
        if (hours > 0) {
            return hours + "h " + (minutes % 60) + "min";
        }
        return minutes + "min";
    }

    private static class TrackStat {
        final String trackKey;
        final String title;
        final String artist;
        final String artistId;
        final long ms;
        final int plays;

        TrackStat(String trackKey, String title, String artist, String artistId, long ms, int plays) {
            this.trackKey = trackKey;
            this.title = title;
            this.artist = artist;
            this.artistId = artistId;
            this.ms = ms;
            this.plays = plays;
        }
    }

    private static class ArtistStat {
        final String artistId;
        final String artist;
        long ms = 0;
        int plays = 0;
        int trackCount = 0;

        ArtistStat(String artistId, String artist) {
            this.artistId = artistId;
            this.artist = artist;
        }

        void add(long ms, int plays) {
            this.ms += ms;
            this.plays += plays;
            this.trackCount++;
        }
    }
}
