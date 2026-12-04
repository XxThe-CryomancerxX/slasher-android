// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Data;
import androidx.work.Constraints;
import androidx.work.NetworkType;
import org.json.JSONObject;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * WorkManager worker for Google Drive synchronization.
 * Handles serialized per-account sync jobs: open, edits, manual sync, and periodic reconciliation.
 */
public final class DriveSyncWorker extends Worker {
    private static final String TAG = "DriveSyncWorker";

    // Work tags
    public static final String TAG_SYNC = "slasher-drive-sync";
    public static final String TAG_PERIODIC = "slasher-drive-periodic";

    // Input data keys
    public static final String KEY_SCOPE = "scope";
    public static final String KEY_TRIGGER = "trigger"; // "manual", "periodic", "open", "edits"
    public static final String KEY_EPOCH = "epoch";

    // Trigger types
    public static final String TRIGGER_MANUAL = "manual";
    public static final String TRIGGER_PERIODIC = "periodic";
    public static final String TRIGGER_OPEN = "open";
    public static final String TRIGGER_EDITS = "edits";

    // Status keys for output
    public static final String KEY_STATUS = "status";
    public static final String KEY_LAST_SUCCESS = "lastSuccess";
    public static final String KEY_RETRY_COUNT = "retryCount";
    public static final String KEY_ERROR = "error";

    // Status values
    public static final String STATUS_SUCCESS = "success";
    public static final String STATUS_RETRY = "retry";
    public static final String STATUS_AUTH_FAILED = "auth_failed";
    public static final String STATUS_QUARANTINED = "quarantined";
    public static final String STATUS_CONFLICT = "conflict";

    // Periodic work interval (24 hours with 6 hour flex)
    private static final long PERIODIC_INTERVAL_MS = 24 * 60 * 60 * 1000L;
    private static final long PERIODIC_FLEX_MS = 6 * 60 * 60 * 1000L;

    // Max retry count
    private static final int MAX_RETRIES = 3;

    private final SyncCoordinator coordinator;
    private final String scope;
    private final String trigger;
    private final String epoch;

    public DriveSyncWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
        this.scope = getInputData().getString(KEY_SCOPE);
        this.trigger = getInputData().getString(KEY_TRIGGER);
        this.epoch = getInputData().getString(KEY_EPOCH);
        this.coordinator = new SyncCoordinator(context);
    }

    @NonNull
    @Override
    public Result doWork() {
        if (!AccountStore.configured()) return Result.success();
        if (scope == null || scope.equals("guest") || !scope.equals(AccountStore.scope(getApplicationContext()))) {
            return Result.failure();
        }

        try {
            // Verify epoch matches current account epoch (quarantine old epochs)
            String currentEpoch = coordinator.getCurrentEpoch(scope);
            if (epoch != null && !epoch.equals(currentEpoch)) {
                return Result.success();
            }

            // Perform sync based on trigger type
            SyncCoordinator.SyncResult result;
            switch (trigger != null ? trigger : TRIGGER_PERIODIC) {
                case TRIGGER_MANUAL:
                    result = coordinator.syncNow(scope);
                    break;
                case TRIGGER_OPEN:
                    result = coordinator.openSync(scope);
                    break;
                case TRIGGER_EDITS:
                    result = coordinator.syncEdits(scope);
                    break;
                case TRIGGER_PERIODIC:
                default:
                    result = coordinator.periodicReconciliation(scope);
                    break;
            }

            if (result.success) {
                return Result.success();
            } else {
                int retryCount = getRunAttemptCount();
                if (retryCount < MAX_RETRIES && result.retryable) {
                    Log.i(TAG, "Sync failed, scheduling retry " + (retryCount + 1) + "/" + MAX_RETRIES + ": " + result.error);
                    return Result.retry();
                }
                return Result.success();
            }
        } catch (Exception e) {
            Log.e(TAG, "Sync worker exception", e);
            // WorkManager will retry with exponential backoff
            return getRunAttemptCount() < MAX_RETRIES ? Result.retry() : Result.success();
        }
    }

    /**
     * Schedules a manual sync for the given scope.
     */
    public static void scheduleManualSync(Context context, String scope, String epoch) {
        if (scope == null || scope.equals("guest")) return;

        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(DriveSyncWorker.class)
            .setInputData(new Data.Builder()
                .putString(KEY_SCOPE, scope)
                .putString(KEY_TRIGGER, TRIGGER_MANUAL)
                .putString(KEY_EPOCH, epoch)
                .build())
            .setConstraints(new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build())
            .addTag(TAG_SYNC + ":" + scope)
            .build();

        WorkManager.getInstance(context.getApplicationContext())
            .enqueueUniqueWork(TAG_SYNC + ":" + scope, ExistingWorkPolicy.APPEND_OR_REPLACE, request);
    }

    /**
     * Schedules an edits sync for the given scope (called after local changes).
     */
    public static void scheduleEditsSync(Context context, String scope, String epoch) {
        if (scope == null || scope.equals("guest")) return;

        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(DriveSyncWorker.class)
            .setInputData(new Data.Builder()
                .putString(KEY_SCOPE, scope)
                .putString(KEY_TRIGGER, TRIGGER_EDITS)
                .putString(KEY_EPOCH, epoch)
                .build())
            .setConstraints(new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build())
            .setInitialDelay(20, TimeUnit.SECONDS)
            .addTag(TAG_SYNC + ":" + scope)
            .build();

        WorkManager.getInstance(context.getApplicationContext())
            .enqueueUniqueWork(TAG_SYNC + ":" + scope, ExistingWorkPolicy.APPEND_OR_REPLACE, request);
    }

    /**
     * Schedules the open sync for the given scope (called on app start).
     */
    public static void scheduleOpenSync(Context context, String scope, String epoch) {
        if (scope == null || scope.equals("guest")) return;

        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(DriveSyncWorker.class)
            .setInputData(new Data.Builder()
                .putString(KEY_SCOPE, scope)
                .putString(KEY_TRIGGER, TRIGGER_OPEN)
                .putString(KEY_EPOCH, epoch)
                .build())
            .setConstraints(new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build())
            .addTag(TAG_SYNC + ":" + scope)
            .build();

        WorkManager.getInstance(context.getApplicationContext())
            .enqueueUniqueWork(TAG_SYNC + ":" + scope, ExistingWorkPolicy.APPEND_OR_REPLACE, request);
    }

    /**
     * Schedules periodic reconciliation work.
     */
    public static void schedulePeriodic(Context context, String scope) {
        if (scope == null || scope.equals("guest")) return;

        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(DriveSyncWorker.class,
            PERIODIC_INTERVAL_MS, TimeUnit.MILLISECONDS, PERIODIC_FLEX_MS, TimeUnit.MILLISECONDS)
            .setInputData(new Data.Builder()
                .putString(KEY_SCOPE, scope)
                .putString(KEY_TRIGGER, TRIGGER_PERIODIC)
                .build())
            .setConstraints(new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build())
            .addTag(TAG_PERIODIC + ":" + scope)
            .build();

        WorkManager.getInstance(context.getApplicationContext())
            .enqueueUniquePeriodicWork(TAG_PERIODIC + ":" + scope, ExistingPeriodicWorkPolicy.UPDATE, request);
    }

    /**
     * Cancels all sync work for the given scope.
     */
    public static void cancelAll(Context context, String scope) {
        if (scope == null) return;
        WorkManager workManager = WorkManager.getInstance(context.getApplicationContext());
        workManager.cancelUniqueWork(TAG_SYNC + ":" + scope);
        workManager.cancelUniqueWork(TAG_PERIODIC + ":" + scope);
    }

    /**
     * Gets the last sync status for the given scope.
     */
    public static JSONObject getStatus(Context context, String scope) {
        JSONObject status = new JSONObject();
        try {
            WorkManager workManager = WorkManager.getInstance(context.getApplicationContext());
            // Note: Getting work info requires async, so we return basic info
            status.put("scope", scope);
            status.put("scheduled", true);
        } catch (Exception e) {
            try {
                status.put("error", e.getMessage());
            } catch (Exception ignored) {}
        }
        return status;
    }
}
