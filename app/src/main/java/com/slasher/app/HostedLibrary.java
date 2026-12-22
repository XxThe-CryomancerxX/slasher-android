// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import com.slasher.app.data.AccountDao.TransferRow;
import com.slasher.app.data.TrackRow;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Transfers portable operations between the current profile's database and the hosted library. */
final class HostedLibrary {
    static final int MAX_RESPONSE = 2 * 1024 * 1024;
    private static final int PAGE_SIZE = 32;
    private static final String PUSH_CURSOR = "hostedPushCursor";
    private static final String PULL_CURSOR = "hostedPullCursor";
    private static final String COMPLETED_AT = "hostedCompletedAt";
    private static final String REJECTED = "hostedRejected";
    private static final long MAX_INTEGER = 9_007_199_254_740_991L;
    private final Context context;
    private final OperationStore store;
    private final Set<String> checkedTracks = new HashSet<>();

    interface Exchange {
        JSONObject request(JSONObject data) throws IOException, GeneralSecurityException, JSONException;
    }

    HostedLibrary(Context context, String scope) {
        this.context = context.getApplicationContext();
        store = new OperationStore(context, scope);
    }

    boolean synchronize(Exchange exchange, Runnable onMerge)
            throws IOException, GeneralSecurityException, JSONException {
        long push = Long.parseLong(store.setting(PUSH_CURSOR, "0"));
        long pull = Long.parseLong(store.setting(PULL_CURSOR, "0"));
        for (int page = 0; page < 8; page++) {
            if (!isCurrent()) return false;
            List<TransferRow> rows = store.dao.transferPage(push, PAGE_SIZE);
            JSONArray outgoing = new JSONArray();
            int bytes = 512;
            int skipped = 0;
            for (TransferRow row : rows) {
                SyncOperation local = SyncOperation.from(row.operation);
                JSONObject operation = portable(local);
                if (operation != null) {
                    int size = operation.toString().getBytes(StandardCharsets.UTF_8).length + 1;
                    if (size >= MAX_RESPONSE - 512) skipped++;
                    else {
                        if (bytes + size >= MAX_RESPONSE) break;
                        bytes += size;
                        confirmDependencies(local, operation.getJSONObject("payload"));
                        outgoing.put(operation);
                    }
                }
                push = row.localRowId;
            }
            JSONObject response = exchange.request(Jsons.of("cursor", pull, "operations", outgoing));
            if (!isCurrent()) return false;
            JSONArray incoming = response.getJSONArray("operations");
            long nextPull = response.getLong("cursor");
            boolean more = response.getBoolean("more");
            int rejected = response.getInt("rejected");
            if (incoming.length() > PAGE_SIZE || nextPull < pull || (more && nextPull == pull)
                    || rejected < 0 || rejected > outgoing.length())
                throw new IOException("Invalid library cursor");

            String epoch = store.setting("epoch", "initial");
            List<SyncOperation> remote = new ArrayList<>();
            for (int i = 0; i < incoming.length(); i++) {
                JSONObject value = incoming.getJSONObject(i);
                SyncOperation operation = SyncOperation.from(Jsons.put(value, "epoch", epoch));
                if (store.dao.operation(operation.id()) == null) remote.add(operation);
            }
            long acknowledged = push;
            int issues = rejected + skipped;
            store.db.runInTransaction(() -> {
                store.applyRemote(remote, "hosted");
                for (SyncOperation operation : remote) {
                    if ("track".equals(operation.entityType)) {
                        store.setSetting("hostedTrack:" + operation.entityId, "1");
                    }
                }
                if (issues > 0) store.setSetting(REJECTED, "1");
                store.setSetting(PUSH_CURSOR, Long.toString(acknowledged));
                store.setSetting(PULL_CURSOR, Long.toString(nextPull));
            });
            if (!remote.isEmpty()) onMerge.run();
            pull = nextPull;
            if (!more && store.dao.transferPage(push, 1).isEmpty()) {
                store.setSetting(COMPLETED_AT, Long.toString(System.currentTimeMillis()));
                return true;
            }
        }
        return false;
    }

    private boolean isCurrent() { return store.scope.equals(AccountStore.scope(context)); }

    String restoreStatus() {
        long push = Long.parseLong(store.setting(PUSH_CURSOR, "0"));
        long last = Long.parseLong(store.setting(COMPLETED_AT, "0"));
        long pending = store.dao.transferCount(push);
        long missing = 0;
        MediaFileStore media = new MediaFileStore(context);
        for (int offset = 0;; offset += 200) {
            List<TrackRow> tracks = store.dao.tracksPage(offset, 200);
            for (TrackRow track : tracks) {
                if (!track.id.startsWith("youtube:") && media.preferred(track.id) == null) missing++;
            }
            if (tracks.size() < 200) break;
        }
        String time = last == 0 ? "Sem sincronização concluída"
                : "Última sincronização concluída em " + java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(last));
        return time + "\n" + pending + " registros aguardando processamento"
                + "\n" + missing + " referências sem arquivo neste aparelho";
    }

    boolean hasRejected() { return "1".equals(store.setting(REJECTED, "")); }

    private void confirmDependencies(SyncOperation operation, JSONObject metadata) {
        if ("delete".equals(operation.kind)) return;
        if ("track".equals(operation.entityType)) {
            if (checkedTracks.add(operation.entityId)) store.setSetting("hostedTrack:" + operation.entityId, "1");
            return;
        }
        if ("listen".equals(operation.entityType)) {
            JSONObject songs = metadata.optJSONObject("songsByKey");
            if (songs != null) for (Iterator<String> keys = songs.keys(); keys.hasNext();) rememberTrack(keys.next());
        } else if ("member".equals(operation.entityType) || "favorite".equals(operation.entityType)
                || "setting".equals(operation.entityType)) {
            rememberTrack(metadata.optString("trackKey"));
        }
    }

    private void rememberTrack(String key) {
        if (!trackKey(key) || !checkedTracks.add(key) || "1".equals(store.setting("hostedTrack:" + key, ""))) return;
        store.db.runInTransaction(() -> {
            TrackRow track = store.dao.track(key);
            if (track == null) return;
            store.commit("track", key, "upsert", Jsons.put(Jsons.object(track.payload), "profileSaved", true));
            store.setSetting("hostedTrack:" + key, "1");
        });
    }

    static JSONObject portable(SyncOperation operation) {
        if (operation.sequence > MAX_INTEGER || operation.logicalCounter > MAX_INTEGER
                || operation.entityId.matches("(?s).*\\p{Cntrl}.*")
                || !operation.kind.matches("upsert|delete|replace")) return null;
        JSONObject data = operation.payload;
        JSONObject clean;
        switch (operation.entityType) {
            case "track":
                if (!trackKey(operation.entityId) || !data.optBoolean("profileSaved")) return null;
                clean = fields(data, "id", "trackKey", "title", "artist", "artistId", "album",
                        "mime", "durationMs", "addedAt", "source", "missing", "sha256");
                break;
            case "collection":
                clean = fields(data, "id", "type", "name", "description", "addedAt", "createdAt", "updatedAt");
                break;
            case "member":
                if (!"delete".equals(operation.kind) && (!trackKey(data.optString("trackKey"))
                        || data.optString("collectionId").isEmpty())) return null;
                clean = fields(data, "id", "collectionId", "trackKey", "anchorId", "rank", "addedAt");
                break;
            case "favorite":
                if (!trackKey(operation.entityId)) return null;
                clean = fields(data, "trackKey", "enabled");
                break;
            case "setting":
                if ("recoveryAudio".equals(operation.entityId)) {
                    clean = fields(data, "trackKey", "positionMs");
                } else if (operation.entityId.matches("recoveryMedia:[a-f0-9]{64}")) {
                    clean = RecoveryMedia.portable(data);
                    if (clean == null) return null;
                } else return null;
                break;
            case "listen":
                try {
                    JSONObject summary = ArchiveFormat.listen(operation.entityId, data);
                    clean = fields(summary, "writerId", "month", "revision", "listenedMs", "plays");
                    Jsons.put(clean, "songsByKey", summary.optJSONObject("songsByKey"));
                } catch (IllegalArgumentException | ArithmeticException | java.time.DateTimeException malformed) {
                    return null;
                }
                break;
            default:
                return null;
        }
        return new SyncOperation("initial", operation.writerId, operation.sequence, operation.logicalCounter,
                operation.entityType, operation.entityId, operation.kind, clean).json();
    }

    private static boolean trackKey(String value) {
        return value.matches("youtube:[A-Za-z0-9_-]{11}|(?:file|legacy):[a-f0-9]{64}");
    }

    private static JSONObject fields(JSONObject source, String... fields) {
        JSONObject result = new JSONObject();
        for (String field : fields) {
            Object value = source.opt(field);
            if (value instanceof String) {
                String text = (String) value;
                Jsons.put(result, field, text.length() <= 4096 ? text : text.substring(0, 4096));
            } else if (value instanceof Boolean) {
                Jsons.put(result, field, value);
            } else if (value instanceof Number) {
                long number = ((Number) value).longValue();
                Jsons.put(result, field, Math.max(-MAX_INTEGER, Math.min(number, MAX_INTEGER)));
            }
        }
        return result;
    }
}
