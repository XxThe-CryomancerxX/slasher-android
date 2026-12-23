// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.util.Log;
import com.google.api.services.drive.Drive;
import com.google.api.services.drive.model.File;
import com.google.api.services.drive.model.FileList;
import com.slasher.app.data.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.*;

/**
 * Coordinates Google Drive synchronization for a single account scope.
 * Handles: open sync, edits sync, manual sync, periodic reconciliation,
 * and cloud data deletion with epoch quarantine.
 */
public final class SyncCoordinator {
    private static final String TAG = "SyncCoordinator";
    private static final String REMOTE_REVISION = "lastRemoteRevision";
    private static final String REMOTE_FOLDER = "driveFolderId";

    private static final Object IO_LOCK = new Object();
    private static final Map<String, Long> SCHEDULED_EDITS = new HashMap<>();
    private final Context context;
    private final DriveFactory driveFactory;

    interface DriveFactory {
        Drive open(AuthorizedDriveSession session) throws java.io.IOException, java.security.GeneralSecurityException;
    }

    public SyncCoordinator(Context context) {
        this(context, DriveSegmentApi::createDriveService);
    }

    SyncCoordinator(Context context, DriveFactory driveFactory) {
        this.context = context.getApplicationContext();
        this.driveFactory = driveFactory;
    }

    /**
     * Result of a sync operation.
     */
    public static final class SyncResult {
        public final boolean success;
        public final boolean retryable;
        public final String error;
        public final String errorCode;
        public final int uploaded;
        public final int downloaded;
        public final int applied;
        public final int conflicts;

        private SyncResult(boolean success, boolean retryable, String error, String errorCode,
                          int uploaded, int downloaded, int applied, int conflicts) {
            this.success = success;
            this.retryable = retryable;
            this.error = error;
            this.errorCode = errorCode;
            this.uploaded = uploaded;
            this.downloaded = downloaded;
            this.applied = applied;
            this.conflicts = conflicts;
        }

        public JSONObject json() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("success", success);
                obj.put("retryable", retryable);
                if (error != null) obj.put("error", error);
                if (errorCode != null) obj.put("errorCode", errorCode);
                obj.put("uploaded", uploaded);
                obj.put("downloaded", downloaded);
                obj.put("applied", applied);
                obj.put("conflicts", conflicts);
            } catch (Exception e) {
                // Should not happen
            }
            return obj;
        }

        public static SyncResult success(int uploaded, int downloaded, int applied, int conflicts) {
            return new SyncResult(true, false, null, null, uploaded, downloaded, applied, conflicts);
        }

        public static SyncResult retryableError(String error, String errorCode) {
            return new SyncResult(false, true, error, errorCode, 0, 0, 0, 0);
        }

        public static SyncResult authFailed(String error) {
            return new SyncResult(false, false, error, "auth_failed", 0, 0, 0, 0);
        }

        public static SyncResult conflict(String error) {
            return new SyncResult(false, false, error, "conflict", 0, 0, 0, 0);
        }

        public static SyncResult quarantined(String error) {
            return new SyncResult(false, false, error, "quarantined", 0, 0, 0, 0);
        }
    }

    /**
     * Performs initial sync on app open.
     * Discovers remote segments and merges any new operations.
     */
    public SyncResult openSync(String scope) {
        Log.i(TAG, "Open sync for scope: " + scope);
        return performSync(scope, "open");
    }

    /**
     * Performs sync after local edits.
     * Uploads pending operations and merges any remote changes.
     */
    public SyncResult syncEdits(String scope) {
        Log.i(TAG, "Edits sync for scope: " + scope);
        return performSync(scope, "edits");
    }

    /**
     * Performs manual user-triggered sync.
     */
    public SyncResult syncNow(String scope) {
        Log.i(TAG, "Manual sync for scope: " + scope);
        return performSync(scope, "manual");
    }

    /**
     * Performs periodic background reconciliation.
     */
    public SyncResult periodicReconciliation(String scope) {
        Log.i(TAG, "Periodic reconciliation for scope: " + scope);
        return performSync(scope, "periodic");
    }

    /**
     * Core sync logic shared by all trigger types.
     */
    private SyncResult performSync(String scope, String trigger) {
        synchronized (IO_LOCK) {
            if (!scope.equals(AccountStore.scope(context))) return SyncResult.authFailed("A conta mudou.");
            OperationStore ops = new OperationStore(context, scope);
            if (!"true".equals(ops.setting("driveConnected", "false"))) {
                return SyncResult.authFailed("Autorize o Google Drive para sincronizar seus dados.");
            }
            ops.setSetting("drivePhase", "syncing");
            SyncResult result;
            try {
                AuthorizedDriveSession session = getValidSession(scope);
                if (session == null) {
                    String subject = AccountStore.getSubject(context);
                    session = subject == null ? null : DriveAuthorizer.refresh(context, subject);
                    if (session != null && scope.equals(AccountStore.scope(context))
                            && "true".equals(ops.setting("driveConnected", "false"))) DriveSessionHolder.setSession(session);
                }
                result = session == null ? SyncResult.authFailed("Autorize o Google Drive novamente.")
                        : sync(scope, trigger, ops, session);
            } catch (Exception failure) {
                result = SyncResult.retryableError(
                        "O Drive está indisponível. Confira a conexão e a configuração do Google Drive.",
                        "sync_exception");
            }
            ops.setSetting("drivePhase", result.success ? "ready" : result.errorCode);
            ops.setSetting("driveError", result.success ? "" : result.error);
            return result;
        }
    }

    private SyncResult sync(String scope, String trigger, OperationStore ops, AuthorizedDriveSession session)
            throws java.io.IOException, java.security.GeneralSecurityException {
        if (!active(scope, session)) return SyncResult.authFailed("A conta mudou.");
        Drive drive = driveFactory.open(session);
        String folder = DriveSegmentApi.findSyncFolder(drive);
        if (!active(scope, session)) return SyncResult.authFailed("A conta mudou.");
        String knownFolder = ops.setting(REMOTE_FOLDER, "");
        if ((!knownFolder.isEmpty() && !knownFolder.equals(folder))
                || (folder == null && !ops.setting("lastSync", "").isEmpty())) {
            return SyncResult.conflict("A pasta do backup mudou ou não está disponível. Confira o Drive antes de recomeçar a sincronização.");
        }
        if (folder == null) folder = DriveSegmentApi.createSyncFolder(drive);
        if (!active(scope, session)) return SyncResult.authFailed("A conta mudou.");
        ops.setSetting(REMOTE_FOLDER, folder);
        List<DriveSegmentApi.Remote> remoteSegments = listAllRemoteSegments(drive, folder);
        if (remoteSegments == null) return SyncResult.retryableError(
                "Não foi possível consultar o backup do Google Drive.", "list_failed");
        if (!active(scope, session)) return SyncResult.authFailed("A conta mudou.");

        SyncResult download = downloadAndApplyRemoteSegments(drive, session, scope, remoteSegments);
        if (!download.success) return download;

        int uploaded = 0;
        while (active(scope, session) && uploaded < 30) {
            List<SyncOperation> pending = ops.pending(1000);
            if (pending.isEmpty()) break;
            int count = uploadPendingOperations(drive, folder, session, scope, pending);
            if (count < 0) return SyncResult.retryableError(
                    "Os dados foram mantidos neste aparelho. O Drive não concluiu o envio.", "upload_failed");
            if (count == 0) break;
            uploaded += count;
        }
        if (!active(scope, session)) return SyncResult.authFailed("A conta mudou.");
        ops.setSetting("lastSync", Long.toString(System.currentTimeMillis()));
        ops.setSetting("lastSyncTrigger", trigger);
        if (!ops.pending(1).isEmpty()) scheduleAfterEdit(context, scope, ops.setting("epoch", "initial"));
        return SyncResult.success(uploaded, download.downloaded, download.applied, download.conflicts);
    }

    private boolean active(String scope, AuthorizedDriveSession session) {
        return !Thread.currentThread().isInterrupted() && getValidSession(scope) == session;
    }

    static void scheduleAfterEdit(Context context, String scope, String epoch) {
        if (scope.equals("guest") || !scope.equals(AccountStore.scope(context))) return;
        synchronized (SCHEDULED_EDITS) {
            long now = android.os.SystemClock.elapsedRealtime();
            Long scheduled = SCHEDULED_EDITS.get(scope);
            if (scheduled != null && now - scheduled < 20000) return;
            SCHEDULED_EDITS.put(scope, now);
        }
        try {
            DriveSyncWorker.scheduleEditsSync(context, scope, epoch);
        } catch (RuntimeException unavailable) {
            synchronized (SCHEDULED_EDITS) { SCHEDULED_EDITS.remove(scope); }
        }
    }

    /**
     * Gets a valid Drive session from the memory-only holder.
     * Returns null if no valid session (expired, account switched, or not authorized).
     */
    private AuthorizedDriveSession getValidSession(String scope) {
        String currentSubject = AccountStore.getSubject(context);
        if (currentSubject == null || !AccountStore.scopeForSubject(currentSubject).equals(scope)) {
            return null;
        }
        return DriveSessionHolder.getValidSession(currentSubject);
    }

    /**
     * Lists all remote segments with pagination.
     */
    private List<DriveSegmentApi.Remote> listAllRemoteSegments(Drive drive, String folder) {
        List<DriveSegmentApi.Remote> allSegments = new ArrayList<>();
        String cursor = null;

        try {
            do {
                DriveSegmentApi.Page page = DriveSegmentApi.list(drive, folder, cursor);
                if (page != null && page.records != null) {
                    allSegments.addAll(page.records);
                }
                cursor = page != null ? page.nextCursor : null;
            } while (cursor != null && !cursor.isEmpty());

            return allSegments;
        } catch (Exception e) {
            Log.e(TAG, "Failed to list remote segments", e);
            return null;
        }
    }

    /**
     * Uploads pending operations as segments.
     */
    private int uploadPendingOperations(Drive drive, String folder, AuthorizedDriveSession session,
                                        String scope, List<SyncOperation> pending) {
        OperationStore ops = new OperationStore(context, scope);
        String epoch = ops.setting("epoch", "initial");
        int uploaded = 0;
        for (int offset = 0; offset < pending.size();) {
            SyncOperation first = pending.get(offset);
            List<SyncOperation> batch = new ArrayList<>();
            int bytes = 0;
            while (offset < pending.size()) {
                SyncOperation next = pending.get(offset);
                int size = next.json().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length + 1;
                if (!first.writerId.equals(next.writerId) || !first.epoch.equals(next.epoch)
                        || bytes + size > 3 * 1024 * 1024) break;
                batch.add(next);
                bytes += size;
                offset++;
            }
            if (batch.isEmpty() || !active(scope, session)) return -1;
            if (!epoch.equals(first.epoch)) {
                ops.dao.quarantine(batch.stream().map(SyncOperation::id).collect(java.util.stream.Collectors.toList()));
                continue;
            }
            SyncSegment segment = createSegment(epoch,batch);
            try {
                DriveSegmentApi.upload(drive, folder, segment);
                ops.dao.acknowledge(batch.stream().map(SyncOperation::id).collect(java.util.stream.Collectors.toList()));
                uploaded++;
            } catch (Exception failure) {
                return -1;
            }
        }
        return uploaded;
    }

    /**
     * Downloads remote segments and applies them via SyncMerge.
     */
    private SyncResult downloadAndApplyRemoteSegments(Drive drive, AuthorizedDriveSession session, String scope,
                                                      List<DriveSegmentApi.Remote> remoteSegments) {
        OperationStore ops = new OperationStore(context, scope);

        // The old cursor advanced during iteration and could skip older files in a
        // newest-first listing. Replay them once under the corrected cursor.
        long previousRevision = Long.parseLong(ops.setting(REMOTE_REVISION, "0"));
        long latestRevision = previousRevision;
        boolean incomplete = false;

        List<SyncSegment> segmentsToApply = new ArrayList<>();

        for (DriveSegmentApi.Remote remote : remoteSegments) {
            if (!active(scope, session)) return SyncResult.authFailed("A conta mudou.");
            if (remote.revision > 0 && remote.revision < previousRevision) {
                continue;
            }

            try {
                SyncSegment segment = DriveSegmentApi.download(drive, remote.fileId);
                if (segment == null || !segment.verifyHash()) {
                    incomplete = true;
                    continue;
                }
                segmentsToApply.add(segment);
                latestRevision = Math.max(latestRevision, remote.revision);
            } catch (Exception e) {
                Log.e(TAG, "Failed to download segment: " + remote.fileId, e);
                incomplete = true;
            }
        }

        if (incomplete) {
            return SyncResult.retryableError("Não foi possível baixar todos os dados do Drive.", "download_failed");
        }
        if (!active(scope, session)) return SyncResult.authFailed("A conta mudou.");
        SyncMerge.Result applied = segmentsToApply.isEmpty() ? null
                : SyncMerge.restore(context, scope, segmentsToApply);
        if (latestRevision > previousRevision) ops.setSetting(REMOTE_REVISION, Long.toString(latestRevision));
        return SyncResult.success(0, segmentsToApply.size(), applied == null ? 0 : applied.applied,
                applied == null ? 0 : applied.duplicate);
    }

    /**
     * Creates a sync segment from operations.
     */
    static SyncSegment createSegment(String epoch, List<SyncOperation> operations) {
        SyncOperation first = operations.get(0), last = operations.get(operations.size() - 1);
        String segmentId = "v2-" + Jsons.digest(epoch + "|" + first.id() + "|" + last.id());
        return new SyncSegment(epoch, first.writerId, segmentId, first.sequence,
                first.logicalCounter, operations, null);
    }

    /**
     * Gets the current epoch for the scope.
     */
    public String getCurrentEpoch(String scope) {
        OperationStore ops = new OperationStore(context, scope);
        return ops.setting("epoch", "initial");
    }

    /**
     * Sets a new epoch (used for reset/quarantine).
     */
    public void setNewEpoch(String scope) {
        setNewEpoch(new OperationStore(context, scope));
    }

    private static void setNewEpoch(OperationStore ops) {
        String newEpoch = "epoch-" + System.currentTimeMillis() + "-" + UUID.randomUUID().toString().substring(0, 8);
        ops.setSetting("epoch", newEpoch);
    }

    /**
     * Disconnects Drive sync for the scope.
     * Keeps both local and cloud data intact.
     */
    public SyncResult disconnect(String scope) {
        Log.i(TAG, "Disconnecting Drive sync for scope: " + scope);

        // Cancel any pending work
        DriveSyncWorker.cancelAll(context, scope);

        // Clear session from memory-only holder
        DriveSessionHolder.clearSession();

        // Keep local data, don't delete cloud data
        // Just mark sync as disconnected
        OperationStore ops = new OperationStore(context, scope);
        ops.setSetting("driveConnected", "false");
        ops.setSetting("drivePhase", "disconnected");
        ops.setSetting("driveError", "");
        ops.setSetting("driveDisconnectedAt", Long.toString(System.currentTimeMillis()));

        return SyncResult.success(0, 0, 0, 0);
    }

    /**
     * Deletes cloud data for the scope (reset).
     * Retains minimal epoch marker for quarantine.
     */
    public SyncResult deleteCloudData(String scope) {
        synchronized (IO_LOCK) {
            AuthorizedDriveSession session = getValidSession(scope);
            if (session == null) return SyncResult.authFailed("Autorize o Google Drive para apagar o backup.");
            OperationStore ops = new OperationStore(context, scope);
            try {
                Drive drive = driveFactory.open(session);
                String folderId = DriveSegmentApi.findSyncFolder(drive);
                if (!active(scope, session)) return SyncResult.authFailed("A conta mudou.");
                String knownFolder = ops.setting(REMOTE_FOLDER, "");
                if (folderId != null && !knownFolder.isEmpty() && !knownFolder.equals(folderId)) {
                    return SyncResult.conflict("A pasta do backup mudou. Confira o Drive antes de apagar os dados.");
                }
                if (folderId != null) {
                    Drive.Files.List request = drive.files().list()
                            .setSpaces("appDataFolder")
                            .setQ("'" + folderId + "' in parents and trashed=false")
                            .setFields("files(id),nextPageToken")
                            .setPageSize(1000);
                    List<File> children = new ArrayList<>();
                    String page = null;
                    do {
                        if (!active(scope, session)) return SyncResult.authFailed("A conta mudou.");
                        FileList list = request.setPageToken(page).execute();
                        if (list.getFiles() != null) children.addAll(list.getFiles());
                        page = list.getNextPageToken();
                    } while (page != null && !page.isEmpty());
                    for (File child : children) {
                        if (!active(scope, session)) return SyncResult.authFailed("A conta mudou.");
                        drive.files().delete(child.getId()).execute();
                    }
                    if (!active(scope, session)) return SyncResult.authFailed("A conta mudou.");
                    drive.files().delete(folderId).execute();
                }
                finishCloudReset(ops);
                return SyncResult.success(0, 0, 0, 0);
            } catch (Exception e) {
                return SyncResult.retryableError("O Drive não concluiu a exclusão do backup.", "delete_failed");
            }
        }
    }

    private static void finishCloudReset(OperationStore ops) {
        ops.db.runInTransaction(() -> {
            setNewEpoch(ops);
            ops.setSetting(REMOTE_FOLDER, "");
            ops.setSetting(REMOTE_REVISION, "0");
            ops.setSetting("lastSync", "");
        });
    }

    /**
     * Gets sync status for the scope.
     */
    public JSONObject status(String scope) {
        JSONObject status = new JSONObject();
        try {
            OperationStore ops = new OperationStore(context, scope);
            status.put("scope", scope);
            status.put("epoch", ops.setting("epoch", "initial"));
            status.put("writerId", ops.writerId());
            status.put("logicalCounter", ops.setting("logicalCounter", "0"));
            status.put("lastSync", ops.setting("lastSync", "0"));
            status.put("lastSyncTrigger", ops.setting("lastSyncTrigger", "none"));
            status.put("lastRemoteCounter", ops.setting(REMOTE_REVISION, "0"));
            status.put("driveConnected", Boolean.parseBoolean(ops.setting("driveConnected", "false")));
            status.put("phase", ops.setting("drivePhase", "disconnected"));
            status.put("message", ops.setting("driveError", ""));
        } catch (Exception e) {
            try {
                status.put("error", e.getMessage());
            } catch (Exception ignored) {}
        }
        return status;
    }

    /**
     * Enables Drive sync for the scope (called from UI after authorization).
     */
    void enable(String scope, AuthorizedDriveSession session) {
        if (!scope.equals(AccountStore.scope(context)) || !scope.equals(AccountStore.scopeForSubject(session.subject))) return;
        OperationStore ops = new OperationStore(context, scope);
        DriveSessionHolder.setSession(session);
        ops.setSetting("driveConnected", "true");
        ops.setSetting("drivePhase", "syncing");
        ops.setSetting("driveError", "");
        DriveSyncWorker.scheduleOpenSync(context, scope, ops.setting("epoch", "initial"));
        DriveSyncWorker.schedulePeriodic(context, scope);
    }

    boolean shouldReconnect(String scope) {
        return !"false".equals(new OperationStore(context, scope).setting("driveConnected", ""));
    }

}
