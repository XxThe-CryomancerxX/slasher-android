// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.Context;
import com.slasher.app.data.*;
import java.util.*;
import org.json.*;

public final class SyncMerge {
    public static final class Result {
        public final int applied;
        public final int duplicate;
        public final int rejected;
        public final String epoch;
        public final long logicalCounter;
        public final String writerId;

        public Result(int applied, int duplicate, int rejected, String epoch, long logicalCounter, String writerId) {
            this.applied = applied;
            this.duplicate = duplicate;
            this.rejected = rejected;
            this.epoch = epoch;
            this.logicalCounter = logicalCounter;
            this.writerId = writerId;
        }
    }

    /** A fresh install learns the generation of this account's complete Drive backup. */
    static Result restore(Context context, String scope, List<SyncSegment> segments) {
        OperationStore ops = new OperationStore(context, scope);
        if (ops.setting("epoch", "").isEmpty() && ops.setting("lastSync", "").isEmpty()) {
            String newest = "initial";
            for (SyncSegment segment : segments) {
                // Reset IDs contain a 13-digit millisecond timestamp before the unique suffix.
                if (segment.epoch.matches("epoch-[0-9]{13}-[0-9a-f]{8}") && segment.verifyHash()
                        && ("initial".equals(newest) || segment.epoch.compareTo(newest) > 0)) {
                    newest = segment.epoch;
                }
            }
            final String epoch = newest;
            ops.db.runInTransaction(() -> {
                if (!ops.setting("epoch", "").isEmpty() || !ops.setting("lastSync", "").isEmpty()) return;
                if (!"initial".equals(epoch)) ops.dao.moveFreshPendingToEpoch(epoch);
                ops.setSetting("epoch", epoch);
            });
        }
        return apply(context, scope, segments);
    }

    public static Result apply(Context context, String scope, List<SyncSegment> segments) {
        OperationStore ops = new OperationStore(context, scope);
        String currentEpoch = ops.setting("epoch", "initial");
        String currentWriterId = ops.writerId();
        long currentLogicalCounter = Long.parseLong(ops.setting("logicalCounter", "0"));

        // Sort segments by logicalCounterBase, then writerId, then segmentIndex
        List<SyncSegment> sorted = new ArrayList<>(segments);
        sorted.sort(Comparator
            .comparingLong((SyncSegment s) -> s.logicalCounterBase)
            .thenComparing(s -> s.writerId)
            .thenComparingLong(s -> s.segmentIndex));

        int applied = 0;
        int duplicate = 0;
        int rejected = 0;

        Set<String> seenOperationIds = new HashSet<>();
        Set<String> seenSegmentIds = new HashSet<>();

        for (SyncSegment segment : sorted) {
            // Verify segment integrity
            if (!segment.verifyHash()) {
                rejected += segment.operations.size();
                continue;
            }

            // Check epoch matches
            if (!segment.epoch.equals(currentEpoch)) {
                rejected += segment.operations.size();
                continue;
            }

            // Check for duplicate segment
            if (seenSegmentIds.contains(segment.segmentId)) {
                duplicate += segment.operations.size();
                continue;
            }
            seenSegmentIds.add(segment.segmentId);

            // Apply operations in order
            for (SyncOperation op : segment.operations) {
                // Check for duplicate operation
                String opId = op.id();
                if (seenOperationIds.contains(opId)) {
                    duplicate++;
                    continue;
                }

                // Check if operation already exists in local outbox
                if (ops.dao.operation(opId) != null) {
                    duplicate++;
                    seenOperationIds.add(opId);
                    continue;
                }

                // Validate operation
                try {
                    OperationStore.validate(op);
                } catch (IllegalArgumentException e) {
                    rejected++;
                    continue;
                }

                // Apply the operation
                ops.db.runInTransaction(() -> {
                    ops.dao.insertOperation(op.row("received"));
                    ops.materialize(op);
                    long counter = Math.max(Long.parseLong(ops.setting("logicalCounter", "0")), op.logicalCounter);
                    ops.setSetting("logicalCounter", Long.toString(counter));
                });

                applied++;
                seenOperationIds.add(opId);
                currentLogicalCounter = Math.max(currentLogicalCounter, op.logicalCounter);
            }
        }

        return new Result(applied, duplicate, rejected, currentEpoch, currentLogicalCounter, currentWriterId);
    }

    // Merge listening buckets from multiple segments
    public static Result applyListening(Context context, String scope, List<SyncSegment> segments) {
        ListeningStore listening = new ListeningStore(context, scope);
        OperationStore ops = new OperationStore(context, scope);
        String currentEpoch = ops.setting("epoch", "initial");

        // Sort segments
        List<SyncSegment> sorted = new ArrayList<>(segments);
        sorted.sort(Comparator
            .comparingLong((SyncSegment s) -> s.logicalCounterBase)
            .thenComparing(s -> s.writerId)
            .thenComparingLong(s -> s.segmentIndex));

        int applied = 0;
        int duplicate = 0;
        int rejected = 0;

        Set<String> seenSegmentIds = new HashSet<>();

        for (SyncSegment segment : sorted) {
            if (!segment.verifyHash() || !segment.epoch.equals(currentEpoch)) {
                rejected += segment.operations.size();
                continue;
            }

            if (seenSegmentIds.contains(segment.segmentId)) {
                duplicate += segment.operations.size();
                continue;
            }
            seenSegmentIds.add(segment.segmentId);

            for (SyncOperation op : segment.operations) {
                if (!"listen".equals(op.entityType)) continue;

                String opId = op.id();
                if (ops.dao.operation(opId) != null) {
                    duplicate++;
                    continue;
                }

                try {
                    OperationStore.validate(op);
                } catch (IllegalArgumentException e) {
                    rejected++;
                    continue;
                }

                // For listening, we need to merge by writerId+month, keeping the latest revision
                ops.db.runInTransaction(() -> {
                    ops.dao.insertOperation(op.row("received"));
                    ops.materialize(op);
                    long counter = Math.max(Long.parseLong(ops.setting("logicalCounter", "0")), op.logicalCounter);
                    ops.setSetting("logicalCounter", Long.toString(counter));
                });

                applied++;
            }
        }

        return new Result(applied, duplicate, rejected, currentEpoch, Long.parseLong(ops.setting("logicalCounter", "0")), ops.writerId());
    }
}
