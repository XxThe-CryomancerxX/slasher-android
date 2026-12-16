// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import java.io.IOException;
import java.net.URLEncoder;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Normalizes search metadata and only synchronizes lyrics against a close duration match. */
final class LyricsLookup {
    private static final String MEDIA_TAG = "(?:(?:official\\s+)?(?:music\\s+video|video|audio|lyrics?|lyrics?\\s+video)"
            + "|official|v[ií]deo oficial|clipe oficial|[aá]udio oficial|v[ií]deo com letra|letra|letra e m[uú]sica|letra e tradu[çc][ãa]o|official visualizer"
            + "|official (?:hd|4k) video|letra oficial|visualizer oficial|v[ií]deo letra|legendado|tradu[çc][ãa]o"
            + "|visualizer|official clip|videoclipe oficial|official audio|[aá]udio|hd|4k|1080p|720p)";
    private static final Pattern MEDIA_LABEL = Pattern.compile("(?iu)\\s*[\\[(]" + MEDIA_TAG + "[\\])]\\s*");
    private static final Pattern MEDIA_TRAILER = Pattern.compile("(?iu)\\s*(?:[|–—]|\\s-\\s)\\s*" + MEDIA_TAG + "$");
    private static final Pattern RECORDING_TRAILER = Pattern.compile(
            "(?:live|ao vivo|remaster(?:ed|izado)?|remix|radio edit|acoustic|acustico|instrumental|demo|cover)(?: .*)?");
    private static final Pattern FEATURING = Pattern.compile(
            "(?iu)\\s*[\\[(]\\s*(?:feat\\.?|ft\\.?|featuring|part\\.?)\\s+[^)\\]]+[)\\]]"
                    + "|\\s+\\b(?:feat\\.?|ft\\.?|featuring|part\\.?)\\s+[^()\\[\\]]+");

    private LyricsLookup() {}

    static final class Track {
        final String title, artist, album;
        final long durationMs;

        Track(String title, String artist, String album, long durationMs) {
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.durationMs = durationMs;
        }

        boolean hasDuration() { return durationMs >= 1000 && durationMs <= 3_600_000; }

        Track withoutCredits() {
            return new Track(withoutGuest(title), withoutGuest(artist), album, durationMs);
        }

        String fingerprint() {
            return normalize(title) + "|" + normalize(artist) + "|" + normalize(album) + "|" + durationMs / 1000;
        }
    }

    static Track track(String rawTitle, String rawArtist, String album, long durationMs) {
        String title = cleanTitle(rawTitle);
        String artist = cleanArtist(rawArtist);
        String[] names = title.split("\\s*[–—]\\s*|\\s+-\\s+", 2);
        if (names.length == 2 && (artist.isEmpty() || artistMatches(artist, names[0]))
                && !RECORDING_TRAILER.matcher(normalize(names[1])).matches()
                && !normalize(names[0]).isEmpty() && !normalize(names[1]).isEmpty()) {
            artist = names[0].trim();
            title = names[1].trim();
        }
        return new Track(title, artist, album.trim(), durationMs);
    }

    static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKD).toLowerCase(Locale.ROOT)
                .replaceAll("\\p{M}+", "").replaceAll("['’]", "")
                .replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    static String displayTitle(String original,String artist){
        String value=MEDIA_LABEL.matcher(original).replaceAll(" ").trim();
        value=MEDIA_TRAILER.matcher(value).replaceFirst("").trim();
        String[] pair=value.split("\\s+[–—-]\\s+",2);
        if(pair.length==2 && artist.equalsIgnoreCase(pair[0]) && !pair[1].isEmpty()
                && !RECORDING_TRAILER.matcher(normalize(pair[1])).matches())value=pair[1];
        return value.isEmpty()?original:value;
    }

    private static String cleanTitle(String raw) {
        String value = raw.replace('_', ' ').trim().replaceFirst("(?i)\\.(mp3|m4a|aac|wav|flac|ogg|opus|wma|mp4|mkv|webm|mov|avi|m4v)$", "");
        value = value.replaceFirst("^\\d{1,3}\\s*[-._]\\s*", "");
        value = MEDIA_LABEL.matcher(value).replaceAll(" ").replaceAll("\\s+", " ").trim();
        String previous;
        do {
            previous = value;
            value = MEDIA_TRAILER.matcher(value).replaceFirst("").trim();
        } while (!previous.equals(value));
        return value;
    }

    private static String cleanArtist(String raw) {
        String artist = raw.trim().replaceFirst("(?iu)\\s*[-–—]\\s*topic$", "")
                .replaceFirst("(?<=\\p{L})VEVO$", "").trim();
        String name = normalize(artist);
        switch (name) {
            case "": case "unknown": case "unknown artist": case "artista desconhecido":
            case "artista nao informado": case "various artists": return "";
            default: return artist;
        }
    }

    private static String withoutGuest(String text) { return FEATURING.matcher(text).replaceAll("").trim(); }

    private static boolean artistMatches(String expected, String actual) {
        String a = normalize(withoutGuest(cleanArtist(expected)));
        String b = normalize(withoutGuest(cleanArtist(actual)));
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b)) return true;
        return leadArtist(expected).equals(b) || leadArtist(actual).equals(a);
    }

    private static String leadArtist(String text) {
        return normalize(leadArtistDisplay(text));
    }

    static String leadArtistDisplay(String text) {
        return withoutGuest(cleanArtist(text)).split("(?iu)\\s+(?:&|×|x)\\s+|,\\s+", 2)[0].trim();
    }

    @FunctionalInterface
    interface Provider {
        Object get(String path) throws Exception;
    }

    static JSONObject find(Track track, boolean inferVideoArtist, Provider primary, Provider secondary) throws Exception {
        IOException primaryFailure = null;
        try {
            JSONObject result = find(track, inferVideoArtist, primary);
            if (result != null) return Jsons.put(result, "source", "LRCLIB");
        } catch (IOException unavailable) {
            primaryFailure = unavailable;
        }
        try {
            JSONObject fallback = findPlain(track, inferVideoArtist, secondary);
            if (fallback != null) return fallback;
        } catch (IOException unavailable) {
            if (primaryFailure == null) throw unavailable;
            primaryFailure.addSuppressed(unavailable);
        }
        if (primaryFailure != null) throw primaryFailure;
        return null;
    }

    static JSONObject find(Track track, boolean inferVideoArtist, Provider provider) throws Exception {
        if (track.title.isEmpty()) return null;
        if (track.artist.isEmpty()) return findUncredited(track, provider);
        Track search = withVideoCredits(track, inferVideoArtist);
        JSONObject credited = findCredited(search, provider);
        if (credited != null) return credited;
        Track simplified = search.withoutCredits();
        String words = normalize(leadArtistDisplay(simplified.artist) + " " + simplified.title);
        Object related = provider.get("/api/search?q=" + encode(words));
        JSONObject match = related instanceof JSONArray ? select((JSONArray) related, search, false) : null;
        if (match != null || search == track) return match;
        // A dash can belong to the song title. Retain the original metadata as a last resort.
        Object original = provider.get("/api/search?track_name=" + encode(track.title)
                + "&artist_name=" + encode(track.artist));
        return original instanceof JSONArray ? select((JSONArray) original, track, false) : null;
    }

    private static Track withVideoCredits(Track track, boolean inferVideoArtist) {
        // A public video uploader may be unrelated to the performer named in its title.
        if (inferVideoArtist) {
            Track parsed = track(track.title, "", track.album, track.durationMs);
            if (!parsed.artist.isEmpty()) return parsed;
        }
        return track;
    }

    private static JSONObject findPlain(Track track, boolean inferVideoArtist, Provider provider) throws Exception {
        Track search = withVideoCredits(track, inferVideoArtist).withoutCredits();
        if (normalize(search.artist).isEmpty() || normalize(search.title).isEmpty()) return null;
        String path = "/v1/" + encode(search.artist).replace("+", "%20")
                + "/" + encode(search.title).replace("+", "%20");
        Object result = provider.get(path);
        if (!(result instanceof JSONObject)) return null;
        String plain;
        try {
            plain = LyricsDocument.parse(lyric((JSONObject) result, "lyrics")).plainLyrics;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
        return plain.isEmpty() ? null : Jsons.of("plainLyrics", plain, "source", "lyrics.ovh");
    }

    private static JSONObject findCredited(Track track, Provider provider) throws Exception {
        String fields = "track_name=" + encode(track.title) + "&artist_name=" + encode(track.artist);
        JSONArray candidates = new JSONArray();
        if (track.hasDuration()) {
            String signature = fields + "&duration=" + track.durationMs / 1000.0;
            if (!track.album.isEmpty()) signature += "&album_name=" + encode(track.album);
            Object result = provider.get("/api/get?" + signature);
            if (result instanceof JSONObject) {
                JSONObject exact = select(new JSONArray().put(result), track, true);
                if (exact != null) {
                    if (!lyric(exact, "syncedLyrics").isEmpty()) return exact;
                    candidates.put(exact);
                }
            }
        }
        Object matches;
        try {
            matches = provider.get("/api/search?" + fields);
        } catch (IOException unavailable) {
            // Preserve an already validated plain match if the enrichment request fails.
            if (candidates.length() > 0) return candidates.getJSONObject(0);
            throw unavailable;
        }
        if (matches instanceof JSONArray) {
            JSONArray rows = (JSONArray) matches;
            int limit = Math.min(20 - candidates.length(), rows.length());
            for (int i = 0; i < limit; i++) candidates.put(rows.opt(i));
        }
        JSONObject best = select(candidates, track, false);
        Track simple = track.withoutCredits();
        String artist = leadArtistDisplay(simple.artist);
        if (best == null && candidates.length() == 0 && !artist.isEmpty() && !simple.title.isEmpty()
                && (!simple.title.equals(track.title) || !artist.equals(track.artist))) {
            Object stripped = provider.get("/api/search?track_name=" + encode(simple.title)
                    + "&artist_name=" + encode(artist));
            if (stripped instanceof JSONArray) return select((JSONArray) stripped, track, false);
        }
        return best;
    }

    private static JSONObject findUncredited(Track track, Provider provider) throws Exception {
        if (!track.hasDuration()) return null;
        Object result = provider.get("/api/search?track_name=" + encode(track.title));
        if (!(result instanceof JSONArray)) return null;
        JSONArray rows = (JSONArray) result;
        String titleKey = normalize(withoutGuest(track.title));
        String artist = "";
        JSONObject match = null;
        for (int i = 0; i < Math.min(20, rows.length()); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null || !titleKey.equals(rowTitle(row))) continue;
            double distance = Math.abs(row.optDouble("duration") - track.durationMs / 1000.0);
            String candidateArtist = cleanArtist(row.optString("artistName"));
            if (!Double.isFinite(distance) || distance > 2 || candidateArtist.isEmpty()) continue;
            if (!artist.isEmpty() && !artistMatches(artist, candidateArtist)) return null;
            artist = candidateArtist;
            Track credited = new Track(track.title, artist, track.album, track.durationMs);
            JSONObject candidate = select(new JSONArray().put(row), credited, true);
            if (candidate == null || candidate.optBoolean("instrumental")) continue;
            if (match != null && !lyric(candidate, "plainLyrics").equals(lyric(match, "plainLyrics"))) return null;
            match = candidate;
        }
        if (match != null) match.remove("syncedLyrics");
        return match;
    }

    private static String encode(String value) throws java.io.UnsupportedEncodingException {
        return URLEncoder.encode(value, "UTF-8");
    }

    static JSONObject select(JSONArray rows, Track track, boolean exactOnly) {
        JSONObject best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        String bestPlain = "";
        boolean ambiguous = false;
        String titleKey = normalize(withoutGuest(track.title));
        String albumKey = normalize(track.album);
        if (titleKey.isEmpty() || track.artist.isEmpty()) return null;
        for (int i = 0; i < Math.min(20, rows.length()); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null || !titleKey.equals(rowTitle(row))
                    || !artistMatches(track.artist, row.optString("artistName"))) continue;
            double seconds = row.optDouble("duration", Double.NaN);
            boolean validDuration = Double.isFinite(seconds) && seconds >= 1 && seconds <= 3600;
            double distance = track.hasDuration() && validDuration
                    ? Math.abs(seconds - track.durationMs / 1000.0) : Double.POSITIVE_INFINITY;
            if (track.hasDuration() && distance > (exactOnly ? 2 : 8)) continue;
            boolean timed = distance <= 2;
            boolean instrumental = row.optBoolean("instrumental");
            if (instrumental && !timed) continue;
            boolean sameAlbum = !albumKey.isEmpty() && albumKey.equals(normalize(row.optString("albumName")));
            JSONObject candidate = Jsons.of("id",row.optLong("id"),"artistName",row.optString("artistName"),
                    "duration",row.opt("duration"),"instrumental",instrumental);
            String plain = lyric(row, "plainLyrics");
            String lrc = lyric(row, "syncedLyrics");
            boolean synced = false;
            if (!lrc.isEmpty()) try {
                LyricsDocument document = LyricsDocument.parse(lrc);
                synced = document.isSynced() && !document.plainLyrics.isEmpty();
                if (plain.isEmpty() && synced) plain = document.plainLyrics;
            } catch (IllegalArgumentException ignored) {
                // Plain lyrics can still be used when the provider's timestamps are malformed.
            }
            if (!instrumental && !plain.isEmpty()) try {
                plain = LyricsDocument.parse(plain).plainLyrics;
            } catch (IllegalArgumentException ignored) {
                plain = "";
            }
            if (!instrumental && plain.isEmpty()) continue;
            boolean keepSync = !instrumental && timed && synced;
            if (keepSync) Jsons.put(candidate, "syncedLyrics", lrc);
            Jsons.put(candidate, "trackName", row.optString("trackName", row.optString("name")));
            Jsons.put(candidate, "albumName", row.optString("albumName"));
            if (!instrumental) Jsons.put(candidate, "plainLyrics", plain);
            double score = (sameAlbum ? 12 : 0) + (timed ? 30 : 0) + (keepSync ? 8 : 0)
                    + (instrumental ? -3 : 0) - (Double.isFinite(distance) ? distance : 0);
            if (score > bestScore) {
                best = candidate;
                bestScore = score;
                bestPlain = plain;
                ambiguous = false;
            } else if (score == bestScore && !bestPlain.equals(plain)) {
                ambiguous = true;
            } else if (!track.hasDuration() && score == bestScore &&
                    best != null && Math.abs(best.optDouble("duration") - seconds) > 2) {
                ambiguous = true;
            }
        }
        return ambiguous ? null : best;
    }

    private static String rowTitle(JSONObject row) {
        return normalize(withoutGuest(cleanTitle(row.optString("trackName", row.optString("name")))));
    }

    private static String lyric(JSONObject row, String field) { return row.isNull(field) ? "" : row.optString(field).trim(); }
}
