// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.net.Uri;
import android.provider.OpenableColumns;
import com.slasher.app.data.DeviceDatabase;
import com.slasher.app.data.MediaFileRow;
import com.slasher.app.data.SettingRow;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Account records contain playback metadata. The device index owns file addresses. */
final class RecoveryMedia {
    private static final String MEDIA = "recoveryMedia:";
    private static final String AUDIO_POSITION = "recoveryAudio";
    private final Context context;
    private final String scope;
    private final OperationStore store;

    RecoveryMedia(Context context, String scope) {
        this.context = context.getApplicationContext();
        this.scope = scope;
        this.store = new OperationStore(context,scope);
    }

    static String source(String input) {
        if (input == null || input.length() > 4096) return "";
        try { return OnlineTrack.canonicalUri(input); } catch (IllegalArgumentException unsupported) { }
        try {
            URI url = new URI(input);
            if ("https".equalsIgnoreCase(url.getScheme()) && url.getHost() != null
                    && url.getRawUserInfo() == null && url.getRawQuery() == null
                    && url.getRawFragment() == null) return url.toASCIIString();
        } catch (Exception malformed) { }
        return "";
    }

    static JSONObject portable(JSONObject input) {
        String hash = input.optString("sha256"), mime = input.optString("mime");
        if (!hash.matches("[a-f0-9]{64}") || !(mime.startsWith("audio/") || mime.startsWith("video/"))) return null;
        String key = TrackKeys.canonical(Jsons.of("trackKey",input.optString("trackKey"),"sha256",hash));
        String title = input.optString("title","Mídia");
        String link = source(input.optString("sourcePage"));
        return Jsons.of("id","recovery:"+hash,"trackKey",key,"sha256",hash,"mime",mime,
                "title",title.substring(0,Math.min(300,title.length())),"sourcePage",link,
                "size",Math.max(0,input.optLong("size")),"addedAt",Math.max(0,input.optLong("addedAt")),
                "positionMs",Math.max(0,Math.min(Integer.MAX_VALUE,input.optLong("positionMs"))));
    }

    void remember(JSONObject data, Integer position) {
        if ("guest".equals(scope)) return;
        JSONObject row = portable(data);
        if (row == null) return;
        String id = MEDIA + row.optString("sha256");
        JSONObject previous = Jsons.object(store.setting("setting:"+id,""));
        if (row.optString("sourcePage").isEmpty()) Jsons.put(row,"sourcePage",source(previous.optString("sourcePage")));
        if (position == null && previous.has("positionMs")) Jsons.put(row,"positionMs",previous.optInt("positionMs"));
        if (position != null) Jsons.put(row,"positionMs",Math.max(0,position));
        int priorPosition = previous.optInt("positionMs",-1), nextPosition = row.optInt("positionMs");
        if (previous.has("id") && priorPosition / 5000 == nextPosition / 5000
                && (priorPosition == 0) == (nextPosition == 0)
                && row.optString("sourcePage").equals(previous.optString("sourcePage"))) return;
        Jsons.put(row,"addedAt",System.currentTimeMillis());
        store.commit("setting",id,"upsert",row);
    }

    void rememberAudio(String key, long position) {
        if ("guest".equals(scope) || key == null || key.isEmpty()) return;
        JSONObject previous = audio();
        if (key.equals(previous.optString("trackKey"))
                && previous.optLong("positionMs") / 15000 == position / 15000) return;
        store.commit("setting",AUDIO_POSITION,"upsert",Jsons.of("trackKey",
                TrackKeys.canonical(Jsons.of("trackKey",key)),"positionMs",position));
    }

    void rememberImport(Uri uri) {
        if (!scope.startsWith("slasher_")) return;
        String title = uri.getLastPathSegment();
        try (android.database.Cursor row = context.getContentResolver().query(
                uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (row != null && row.moveToFirst() && !row.isNull(0)) title = row.getString(0);
        } catch (RuntimeException unavailable) {
            // A readable provider stream can still be indexed without a display name.
        }
        String mime = context.getContentResolver().getType(uri);
        if (mime == null || "application/octet-stream".equals(mime)) {
            if (title == null || title.lastIndexOf('.') < 0) return;
            mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                    title.substring(title.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT));
        }
        if (mime == null || !(mime.startsWith("audio/") || mime.startsWith("video/"))) return;
        JSONObject metadata = new MediaFileStore(context).index(uri);
        if (title != null && metadata.optString("title").equals(uri.getLastPathSegment())) Jsons.put(metadata, "title", title);
        Jsons.put(metadata, "mime", mime);
        remember(metadata, null);
        if (mime.startsWith("audio/")) {
            JSONObject track = TrackKeys.portable(metadata);
            store.commit("track", track.optString("trackKey"), "upsert", Jsons.put(track, "profileSaved", true));
        }
    }

    JSONObject audio() { return Jsons.object(store.setting("setting:"+AUDIO_POSITION,"")); }

    int videoPosition(Uri uri) {
        MediaFileRow row = DeviceDatabase.open(context).deviceDao().mediaByUri(uri.toString());
        if (row == null || row.sha256.isEmpty()) return 0;
        return Math.max(0,Jsons.object(store.setting("setting:"+MEDIA+row.sha256,"")).optInt("positionMs"));
    }

    private List<JSONObject> records() {
        List<JSONObject> out = new ArrayList<>();
        for (SettingRow saved : store.dao.settingsMatching("setting:"+MEDIA+"%",10000)) {
            JSONObject row = portable(Jsons.object(saved.value));
            if (row != null) out.add(row);
        }
        return out;
    }

    JSONArray missingFiles(JSONArray deviceFiles) {
        List<String> visible = new ArrayList<>();
        for (int i = 0; i < deviceFiles.length(); i++) {
            JSONObject file = deviceFiles.optJSONObject(i);
            if (file != null) visible.add(file.optString("uri"));
        }
        Set<String> hashes = new HashSet<>();
        for (int i=0;i<visible.size();i+=200) {
            hashes.addAll(DeviceDatabase.open(context).deviceDao()
                    .hashesForUris(visible.subList(i,Math.min(visible.size(),i+200))));
        }
        List<JSONObject> rows = records();
        rows.sort(Comparator.comparingLong((JSONObject row)->row.optLong("addedAt")).reversed());
        JSONArray output = new JSONArray();
        for (JSONObject row : rows) {
            if (output.length() >= 500) break;
            if (!hashes.contains(row.optString("sha256"))) output.put(Jsons.put(row,"missing",true));
        }
        return output;
    }

    boolean relink(JSONArray deviceFiles) {
        Map<String, JSONObject> byHash = new HashMap<>();
        Set<Long> sizes = new HashSet<>();
        for (JSONObject record : records()) {
            byHash.put(record.optString("sha256"),record);
            if (record.optLong("size") > 0) sizes.add(record.optLong("size"));
        }
        if (byHash.isEmpty()) return false;
        boolean changed = false;
        MediaFileStore files = new MediaFileStore(context);
        for (int i = 0; i < deviceFiles.length(); i++) {
            if (Thread.currentThread().isInterrupted() || !scope.equals(AccountStore.scope(context))) break;
            JSONObject candidate = deviceFiles.optJSONObject(i);
            if (candidate == null || !sizes.contains(candidate.optLong("size"))) continue;
            Uri uri = Uri.parse(candidate.optString("uri"));
            try {
                JSONObject indexed = files.indexed(uri);
                if (indexed == null) {
                    indexed = files.index(uri);
                    changed = true;
                }
                JSONObject reference = byHash.get(indexed.optString("sha256"));
                if (reference == null || !scope.equals(AccountStore.scope(context))) continue;
                String key = reference.optString("trackKey");
                if (!key.equals(indexed.optString("trackKey")) || !indexed.has("mime")) {
                    Jsons.put(indexed,"mime",reference.optString("mime"));
                    files.publish(key,uri,indexed);
                    changed = true;
                }
            } catch (RuntimeException unreadable) { /* A missing grant leaves the saved reference available. */ }
        }
        return changed;
    }
}
