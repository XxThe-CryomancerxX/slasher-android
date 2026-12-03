// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import org.json.*;
import java.util.*;
import java.security.*;

public final class SyncSegment {
    public final String epoch;
    public final String writerId;
    public final String segmentId;
    public final long segmentIndex;
    public final long logicalCounterBase;
    public final List<SyncOperation> operations;
    public final String hash;
    public final String previousHash;

    public SyncSegment(String epoch, String writerId, String segmentId, long segmentIndex, long logicalCounterBase, List<SyncOperation> operations, String previousHash) {
        this.epoch = epoch;
        this.writerId = writerId;
        this.segmentId = segmentId;
        this.segmentIndex = segmentIndex;
        this.logicalCounterBase = logicalCounterBase;
        this.operations = Collections.unmodifiableList(new ArrayList<>(operations));
        this.previousHash = previousHash;
        this.hash = computeHash();
    }

    private String computeHash() {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(epoch.getBytes("UTF-8"));
            digest.update(writerId.getBytes("UTF-8"));
            digest.update(segmentId.getBytes("UTF-8"));
            digest.update(Long.toString(segmentIndex).getBytes("UTF-8"));
            digest.update(Long.toString(logicalCounterBase).getBytes("UTF-8"));
            for (SyncOperation op : operations) {
                digest.update(op.json().toString().getBytes("UTF-8"));
            }
            if (previousHash != null) {
                digest.update(previousHash.getBytes("UTF-8"));
            }
            byte[] hashBytes = digest.digest();
            StringBuilder sb = new StringBuilder();
            for (byte b : hashBytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException("Failed to compute segment hash", e);
        }
    }

    public boolean verifyHash() {
        return hash.equals(computeHash());
    }

    public JSONObject json() {
        JSONArray opsArray = new JSONArray();
        for (SyncOperation op : operations) {
            opsArray.put(op.json());
        }
        return Jsons.of(
            "epoch", epoch,
            "writerId", writerId,
            "segmentId", segmentId,
            "segmentIndex", segmentIndex,
            "logicalCounterBase", logicalCounterBase,
            "operations", opsArray,
            "hash", hash,
            "previousHash", previousHash
        );
    }

    public static SyncSegment from(JSONObject json) throws JSONException {
        String epoch = json.getString("epoch");
        String writerId = json.getString("writerId");
        String segmentId = json.getString("segmentId");
        long segmentIndex = json.getLong("segmentIndex");
        long logicalCounterBase = json.getLong("logicalCounterBase");
        String hash = json.getString("hash");
        String previousHash = json.optString("previousHash", null);

        List<SyncOperation> ops = new ArrayList<>();
        JSONArray opsArray = json.getJSONArray("operations");
        for (int i = 0; i < opsArray.length(); i++) {
            ops.add(SyncOperation.from(opsArray.getJSONObject(i)));
        }

        SyncSegment segment = new SyncSegment(epoch, writerId, segmentId, segmentIndex, logicalCounterBase, ops, previousHash);
        if (!segment.hash.equals(hash)) {
            throw new IllegalArgumentException("Segment hash mismatch");
        }
        return segment;
    }
}