// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.net.URI;
import java.text.Normalizer;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Durable monthly audible-wall-time aggregates. The playback sampler supplies audible deltas. */
public final class ListeningHistory {
    private static final Object LOCK = new Object();
    private static final int MAX_MONTHS = 1200, MAX_DETAILS = 2000, TOP_SONGS = 20;
    private static final long MAX_DELTA_MS = 7L * 24 * 60 * 60 * 1000;
    private static final DateTimeFormatter TITLE = DateTimeFormatter.ofPattern("LLLL 'de' yyyy", new Locale("pt", "BR"));
    private final Context context;
    private final String preferencesName;
    private final SharedPreferences index;
    private final String capturedScope;

    public ListeningHistory(Context context) { this(context, AccountStore.scope(context)); }

    /** Captured scope never changes even if login/logout happens before a worker finishes. */
    public ListeningHistory(Context context, String capturedScope) {
        this.context = context.getApplicationContext();
        this.capturedScope = capturedScope;
        preferencesName = MusicRepository.scopedPreferences("slasher_listening_v1", capturedScope);
        index = this.context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE);
    }

    /**
     * Records real elapsed audible time, not media position or speed-scaled duration.
     * countPlay marks one audible start; checkpoints and month splits do not add starts.
     * The caller runs this on its persistence worker and consumes countPlay only on success.
     */
    public boolean record(JSONObject track, long wallStartEpochMs, long audibleDurationMs, boolean countPlay) {
        try {
            if (!LegacyMigration.ensureImported(context, capturedScope).complete) return false;
            String key = TrackKeys.canonical(track);
            LibraryStore library = new LibraryStore(context, capturedScope);
            if (library.track(key) == null) library.mutate("track.upsert", track);
            new ListeningStore(context, capturedScope).append(java.util.UUID.randomUUID().toString(),
                    key, wallStartEpochMs, audibleDurationMs, countPlay);
            return true;
        } catch (Exception invalid) { return false; }
    }

    boolean recordInZone(JSONObject input, long start, long duration, boolean countPlay, ZoneId zone) {
        final JSONObject track = track(input);
        if (track == null || start < 0 || duration < 0 || duration > MAX_DELTA_MS || zone == null) return false;
        if (duration == 0) return true;
        final long end;
        try { end = Math.addExact(start, duration); }
        catch (ArithmeticException invalid) { return false; }
        synchronized (LOCK) {
            // Exact snapshots make a cross-month checkpoint atomic and replayable.
            // Once the journal commits, returning true is safe even if materialization fails.
            if (!recoverPending()) return false;
            LinkedHashMap<String, JSONObject> changed = new LinkedHashMap<>();
            long cursor = start; boolean first = true;
            while (cursor < end) {
                YearMonth month;
                long boundary;
                try {
                    month = YearMonth.from(Instant.ofEpochMilli(cursor).atZone(zone));
                    if (month.getYear() < 1970 || month.getYear() > 9999) return false;
                    boundary = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
                } catch (RuntimeException invalid) { return false; }
                long until = Math.min(end, boundary);
                if (until <= cursor) return false;
                changed.put(month.toString(), updatedData(month.toString(), track, until - cursor, countPlay && first));
                first = false; cursor = until;
            }
            TreeSet<String> monthKeys = keys(); monthKeys.addAll(changed.keySet());
            while (monthKeys.size() > MAX_MONTHS) monthKeys.pollFirst();
            if (!monthKeys.containsAll(changed.keySet())) return false;
            JSONArray journal = new JSONArray();
            for (Map.Entry<String, JSONObject> entry : changed.entrySet()) {
                JSONObject item = new JSONObject(); put(item, "month", entry.getKey()); put(item, "data", entry.getValue()); journal.put(item);
            }
            String previousKeys = index.getString("months", "[]"), previousPending = index.getString("pending", "[]");
            boolean accepted = index.edit().putString("months", new JSONArray(monthKeys).toString()).putString("pending", journal.toString()).commit();
            if (!accepted) {
                index.edit().putString("months", previousKeys).putString("pending", previousPending).apply();
                return false;
            }
            recoverPending();
            return true;
        }
    }

    public JSONObject state() {
        if (!LegacyMigration.ensureImported(context, capturedScope).complete)
            throw new IllegalStateException("Sua cápsula está sendo recuperada.");
        JSONArray buckets = new ListeningStore(context, capturedScope).months();
        JSONArray months = new JSONArray();
        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.of(new OperationStore(context, capturedScope).setting("reportingTimezone", ZoneId.systemDefault().getId()));
        String current = YearMonth.from(Instant.ofEpochMilli(now).atZone(zone)).toString();
        JSONObject currentSummary = null;
        LibraryStore library = new LibraryStore(context, capturedScope);
        for (int i = 0; i < buckets.length(); i++) {
            JSONObject bucket = buckets.optJSONObject(i), data = Jsons.copy(bucket);
            JSONArray songs = new JSONArray();
            JSONObject byKey = bucket.optJSONObject("songsByKey");
            LinkedHashMap<String, JSONObject> artistTotals = new LinkedHashMap<>();
            if (byKey != null) for (java.util.Iterator<String> keys = byKey.keys(); keys.hasNext();) {
                String key = keys.next();
                JSONObject amount = byKey.optJSONObject(key), metadata = library.track(key);
                JSONObject song = metadata == null ? Jsons.copy(amount) : Jsons.copy(metadata);
                put(song, "listenedMs", amount.optLong("listenedMs"));
                put(song, "plays", amount.optLong("plays"));
                songs.put(song);
                String artist = song.optString("artist");
                if (!artist.isEmpty()) {
                    JSONObject row = artistTotals.get(artist);
                    if (row == null) { row = Jsons.of("name", artist, "listenedMs", 0L); artistTotals.put(artist, row); }
                    put(row, "listenedMs", Jsons.add(row.optLong("listenedMs"), amount.optLong("listenedMs")));
                }
            }
            put(data, "songs", songs);
            put(data, "artists", new JSONArray(artistTotals.values()));
            JSONObject row = summary(bucket.optString("key"), data, now, zone);
            months.put(row);
            if (current.equals(bucket.optString("key"))) currentSummary = row;
        }
        if (currentSummary == null) {
            currentSummary = summary(current, null, now, zone);
            JSONArray withCurrent = new JSONArray(); withCurrent.put(currentSummary);
            for (int i = 0; i < months.length(); i++) withCurrent.put(months.opt(i));
            months = withCurrent;
        }
        return Jsons.of("currentMonth", current, "currentMonthKey", current, "currentSummary", currentSummary,
                "months", months, "timezone", zone.getId());
    }

    JSONObject stateAt(long now, ZoneId zone) {
        YearMonth current = YearMonth.from(Instant.ofEpochMilli(now).atZone(zone));
        String currentKey = current.toString();
        synchronized (LOCK) {
            recoverPending();
            LinkedHashMap<String, JSONObject> pending = pending();
            TreeSet<String> keys = keys(); keys.add(currentKey);
            JSONArray months = new JSONArray(); JSONObject currentSummary = null;
            for (String key : keys.descendingSet()) {
                if (key.compareTo(currentKey) > 0) continue;
                JSONObject stored = pending.containsKey(key) ? pending.get(key) : stored(key);
                if (stored == null && !key.equals(currentKey)) continue;
                JSONObject row = summary(key, stored, now, zone);
                if (key.equals(currentKey)) currentSummary = row;
                months.put(row);
            }
            JSONObject result = new JSONObject(); put(result, "currentMonth", currentKey);
            put(result, "currentMonthKey", currentKey); put(result, "currentSummary", currentSummary);
            put(result, "months", months); put(result, "timezone", zone.getId());
            return result;
        }
    }

    private JSONObject updatedData(String month, JSONObject track, long delta, boolean countPlay) {
        JSONObject value = stored(month);
        if (value == null) value = new JSONObject();
        put(value, "listenedMs", add(value.optLong("listenedMs"), delta));
        put(value, "plays", add(value.optLong("plays"), countPlay ? 1 : 0));
        LinkedHashMap<String, JSONObject> songs = songs(value.optJSONArray("songs"));
        JSONObject song = songs.get(track.optString("uri"));
        if (song == null && songs.size() < MAX_DETAILS) { song = copy(track); songs.put(track.optString("uri"), song); }
        if (song == null) put(value, "detailTruncated", true);
        else {
            for (String key : new String[]{"title", "artist", "artworkPath", "artworkUrl", "thumbnailPath", "source"})
                if (!track.optString(key).isEmpty()) put(song, key, track.optString(key));
            put(song, "listenedMs", add(song.optLong("listenedMs"), delta));
            put(song, "plays", add(song.optLong("plays"), countPlay ? 1 : 0));
        }
        put(value, "songs", new JSONArray(songs.values()));
        LinkedHashMap<String, JSONObject> artists = artists(value.optJSONArray("artists"));
        String artist = track.optString("artist");
        if (!artist.isEmpty()) {
            String key = artistKey(artist); JSONObject row = artists.get(key);
            if (row == null && artists.size() < MAX_DETAILS) { row = new JSONObject(); put(row, "name", artist); artists.put(key, row); }
            if (row == null) put(value, "detailTruncated", true);
            else { put(row, "listenedMs", add(row.optLong("listenedMs"), delta)); put(row, "name", artist); }
        }
        put(value, "artists", new JSONArray(artists.values()));
        return value;
    }

    private LinkedHashMap<String, JSONObject> pending() {
        LinkedHashMap<String, JSONObject> result = new LinkedHashMap<>(); JSONArray data;
        try { data = new JSONArray(index.getString("pending", "[]")); } catch (Exception invalid) { return result; }
        for (int i = 0; i < Math.min(data.length(), 2); i++) {
            JSONObject row = data.optJSONObject(i); if (row == null) continue;
            String month = row.optString("month"); JSONObject value = row.optJSONObject("data");
            if (month.matches("[0-9]{4}-(?:0[1-9]|1[0-2])") && value != null && value.has("listenedMs")) result.put(month, value);
        }
        return result;
    }
    private boolean recoverPending() {
        LinkedHashMap<String, JSONObject> journal = pending();
        if (journal.isEmpty()) return true;
        for (Map.Entry<String, JSONObject> item : journal.entrySet())
            if (!saveString(monthPreferences(item.getKey()), "data", item.getValue().toString())) return false;
        return saveString(index, "pending", "[]");
    }

    private JSONObject summary(String key, JSONObject stored, long now, ZoneId zone) {
        YearMonth month = YearMonth.parse(key);
        long starts = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
        long ends = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
        boolean closed = now >= ends;
        JSONObject data = stored == null ? new JSONObject() : stored;
        long listened = Math.max(0, data.optLong("listenedMs"));
        JSONObject result = new JSONObject();
        put(result, "key", key); put(result, "title", month.atDay(1).format(TITLE));
        put(result, "closed", closed); put(result, "listenedMs", listened); put(result, "minutes", listened / 60000d);
        put(result, "plays", Math.max(0, data.optLong("plays"))); put(result, "daysInMonth", month.lengthOfMonth());
        put(result, "startedAt", starts); put(result, "endsAt", ends);
        double progress = Math.max(0, Math.min(1, (now - (double) starts) / (ends - (double) starts)));
        put(result, "progress", progress); put(result, "progressPercent", progress * 100);
        boolean truncated = data.optBoolean("detailTruncated"); put(result, "detailTruncated", truncated);
        List<JSONObject> ordered = new ArrayList<>(songs(data.optJSONArray("songs")).values());
        ordered.sort(Comparator.<JSONObject>comparingLong(row -> row.optLong("listenedMs")).reversed()
                .thenComparing(Comparator.<JSONObject>comparingLong(row -> row.optLong("plays")).reversed())
                .thenComparing(row -> row.optString("uri")));
        JSONArray top = new JSONArray();
        if (!truncated) for (int i = 0; i < Math.min(TOP_SONGS, ordered.size()); i++) top.put(copy(ordered.get(i)));
        put(result, "topSongs", top);
        JSONObject principal = null;
        if (!truncated) for (JSONObject artist : artists(data.optJSONArray("artists")).values()) {
            if (artist.optLong("listenedMs") <= 0) continue;
            if (principal == null || artist.optLong("listenedMs") > principal.optLong("listenedMs")
                    || artist.optLong("listenedMs") == principal.optLong("listenedMs")
                    && artistKey(artist.optString("name")).compareTo(artistKey(principal.optString("name"))) < 0) principal = copy(artist);
        }
        put(result, "topArtist", principal == null ? JSONObject.NULL : principal);
        return result;
    }

    private JSONObject stored(String month) {
        String raw = monthPreferences(month).getString("data", "");
        if (raw == null || raw.isEmpty()) return null;
        try { JSONObject data = new JSONObject(raw); return data.has("listenedMs") ? data : null; }
        catch (Exception invalid) { return null; }
    }
    private SharedPreferences monthPreferences(String key) { return context.getSharedPreferences(preferencesName + "_" + key, Context.MODE_PRIVATE); }
    private TreeSet<String> keys() {
        TreeSet<String> result = new TreeSet<>(); JSONArray list;
        try { list = new JSONArray(index.getString("months", "[]")); } catch (Exception invalid) { return result; }
        for (int i = 0; i < list.length() && i < MAX_MONTHS * 2; i++) {
            String key = list.optString(i); if (!key.matches("[0-9]{4}-(?:0[1-9]|1[0-2])")) continue;
            try { YearMonth parsed = YearMonth.parse(key); if (parsed.getYear() >= 1970) result.add(key); } catch (RuntimeException invalid) { }
        }
        while (result.size() > MAX_MONTHS) result.pollFirst(); return result;
    }
    private static LinkedHashMap<String, JSONObject> songs(JSONArray input) {
        LinkedHashMap<String, JSONObject> result = new LinkedHashMap<>(); if (input == null) return result;
        for (int i = 0; i < input.length() && i < MAX_DETAILS * 2 && result.size() < MAX_DETAILS; i++) {
            JSONObject row = input.optJSONObject(i), clean = track(row); if (clean == null) continue;
            put(clean, "listenedMs", Math.max(0, row.optLong("listenedMs"))); put(clean, "plays", Math.max(0, row.optLong("plays")));
            result.putIfAbsent(clean.optString("uri"), clean);
        }
        return result;
    }
    private static LinkedHashMap<String, JSONObject> artists(JSONArray input) {
        LinkedHashMap<String, JSONObject> result = new LinkedHashMap<>(); if (input == null) return result;
        for (int i = 0; i < input.length() && i < MAX_DETAILS * 2 && result.size() < MAX_DETAILS; i++) {
            JSONObject row = input.optJSONObject(i); if (row == null) continue;
            String name = OnlineTrack.text(row.optString("name"), 160); if (name.isEmpty()) continue;
            JSONObject clean = new JSONObject(); put(clean, "name", name); put(clean, "listenedMs", Math.max(0, row.optLong("listenedMs")));
            result.putIfAbsent(artistKey(name), clean);
        }
        return result;
    }
    private static JSONObject track(JSONObject input) {
        if (input == null) return null;
        String uri = input.optString("uri"); if (uri.length() > 4096) return null;
        try {
            if (!OnlineTrack.isOnlineUri(uri)) {
                URI source = new URI(uri);
                if (!"content".equals(source.getScheme()) || source.getRawAuthority() == null || source.getRawAuthority().isEmpty()
                        || source.getRawUserInfo() != null) return null;
            }
        } catch (Exception invalid) { return null; }
        JSONObject result = new JSONObject(); put(result, "uri", uri);
        String title = OnlineTrack.text(input.optString("title"), 300);
        put(result, "title", title.isEmpty() ? "Música sem título" : title); put(result, "artist", OnlineTrack.text(input.optString("artist"), 160));
        if (OnlineTrack.isOnlineUri(uri)) {
            JSONObject online = OnlineTrack.clean(input); put(result, "source", "youtube");
            for (String key : new String[]{"thumbnailPath", "artworkUrl"}) if (online.has(key)) put(result, key, online.optString(key));
        }
        String art = input.optString("artworkPath");
        if (art.matches("https://slasher\\.local/artwork/[0-9a-f]{64}")) put(result, "artworkPath", art);
        return result;
    }
    private static String artistKey(String name) { return Normalizer.normalize(name, Normalizer.Form.NFC).toLowerCase(Locale.ROOT); }
    private static long add(long value, long delta) { long safe = Math.max(0, value); return delta > Long.MAX_VALUE - safe ? Long.MAX_VALUE : safe + delta; }
    private static boolean saveString(SharedPreferences preferences, String key, String value) {
        String previous = preferences.getString(key, "");
        boolean saved = preferences.edit().putString(key, value).commit();
        if (!saved) preferences.edit().putString(key, previous).apply();
        return saved;
    }
    private static JSONObject copy(JSONObject value) { try { return new JSONObject(value.toString()); } catch (JSONException invalid) { return new JSONObject(); } }
    private static void put(JSONObject value, String key, Object entry) { try { value.put(key, entry); } catch (JSONException invalid) { throw new IllegalStateException(invalid); } }
}
