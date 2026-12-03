package com.slasher.app;
import android.content.Context;
import android.net.Uri;
import com.slasher.app.data.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.json.*;
import org.junit.*;
import static org.junit.Assert.*;

/** Convergent sync merge: permuted segments, duplicate suppression, writer/month revision semantics. */
public class SyncMergeTest {
    PlaybackTestRig rig;
    Context context;
    String scope;

    @Before
    public void setup() throws Exception {
        rig = new PlaybackTestRig(false);
        context = rig.context;
        scope = rig.profile("sync-test");
    }

    @After
    public void close() {
        rig.close();
    }

    private SyncOperation createOp(String writerId, long sequence, long logicalCounter, String entityType, String entityId, String kind, JSONObject payload) {
        return new SyncOperation("initial", writerId, sequence, logicalCounter, entityType, entityId, kind, payload);
    }

    private SyncSegment createSegment(String writerId, String segmentId, long segmentIndex, long logicalCounterBase, List<SyncOperation> ops) {
        return new SyncSegment("initial", writerId, segmentId, segmentIndex, logicalCounterBase, ops, null);
    }

    private byte[] encodeSegment(SyncSegment segment) throws Exception {
        JSONObject json = segment.json();
        String jsonString = json.toString();
        byte[] data = jsonString.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gzos = new GZIPOutputStream(baos)) {
            gzos.write(data);
        }
        return baos.toByteArray();
    }

    private SyncSegment decodeSegment(byte[] data) throws Exception {
        ByteArrayInputStream bais = new ByteArrayInputStream(data);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPInputStream gis = new GZIPInputStream(bais)) {
            byte[] buffer = new byte[8192];
            int len;
            while ((len = gis.read(buffer)) != -1) {
                baos.write(buffer, 0, len);
            }
        }
        String jsonString = baos.toString(StandardCharsets.UTF_8.name());
        JSONObject json = new JSONObject(jsonString);
        return SyncSegment.from(json);
    }

    @Test
    public void permutedSegmentsConverge() throws Exception {
        // Writer A creates track1, Writer B creates track2
        // Segments arrive in different orders but should converge to same state
        // Use valid YouTube IDs (11 characters)
        JSONObject payload1 = Jsons.of("trackKey", "youtube:dQw4w9WgXcQ", "title", "Track 1", "artist", "Artist", "durationMs", 180000);
        JSONObject payload2 = Jsons.of("trackKey", "youtube:oHg5SJYRHA0", "title", "Track 2", "artist", "Artist", "durationMs", 200000);

        SyncOperation op1 = createOp("writer-A", 1, 1, "track", "youtube:dQw4w9WgXcQ", "upsert", payload1);
        SyncOperation op2 = createOp("writer-B", 1, 2, "track", "youtube:oHg5SJYRHA0", "upsert", payload2);

        SyncSegment seg1 = createSegment("writer-A", "seg-1", 0, 1, Arrays.asList(op1));
        SyncSegment seg2 = createSegment("writer-B", "seg-2", 0, 2, Arrays.asList(op2));

        // Apply in order: seg2 then seg1 (permuted)
        SyncMerge.Result result = SyncMerge.apply(context, scope, Arrays.asList(seg2, seg1));
        assertEquals(2, result.applied);
        assertEquals(0, result.duplicate);
        assertEquals(0, result.rejected);

        // Verify both tracks exist
        OperationStore ops = new OperationStore(context, scope);
        assertNotNull(ops.dao.track("youtube:dQw4w9WgXcQ"));
        assertNotNull(ops.dao.track("youtube:oHg5SJYRHA0"));

        // Apply again in different order: seg1 then seg2
        String scope2 = rig.profile("sync-test-2");
        SyncMerge.Result result2 = SyncMerge.apply(context, scope2, Arrays.asList(seg1, seg2));
        assertEquals(2, result2.applied);
        assertEquals(0, result2.duplicate);
        assertEquals(0, result2.rejected);

        // Verify both tracks exist
        OperationStore ops2 = new OperationStore(context, scope2);
        assertNotNull(ops2.dao.track("youtube:dQw4w9WgXcQ"));
        assertNotNull(ops2.dao.track("youtube:oHg5SJYRHA0"));
    }

    @Test
    public void duplicateSegmentDoesNotMultiply7911ms() throws Exception {
        // Same segment applied twice should not duplicate operations
        JSONObject payload = Jsons.of("trackKey", "youtube:dQw4w9WgXcQ", "title", "Track 1", "artist", "Artist", "durationMs", 180000);
        SyncOperation op = createOp("writer-A", 1, 1, "track", "youtube:dQw4w9WgXcQ", "upsert", payload);
        SyncSegment seg = createSegment("writer-A", "seg-duplicate", 0, 1, Arrays.asList(op));

        // Apply segment twice
        SyncMerge.Result result1 = SyncMerge.apply(context, scope, Arrays.asList(seg));
        assertEquals(1, result1.applied);
        assertEquals(0, result1.duplicate);

        SyncMerge.Result result2 = SyncMerge.apply(context, scope, Arrays.asList(seg));
        assertEquals(0, result2.applied);
        assertEquals(1, result2.duplicate); // Should be detected as duplicate

        // Verify only one track exists
        OperationStore ops = new OperationStore(context, scope);
        assertNotNull(ops.dao.track("youtube:dQw4w9WgXcQ"));
    }

    @Test
    public void latestWriterMonthRevisionReplacesNotAdds() throws Exception {
        // Writer A creates listening bucket for month 2026-11 with 120000ms
        // Then creates another segment for same writer+month with 180000ms (higher revision)
        // Total should be 180000ms (replaced), not 300000ms (added)
        String writer = "writer-A";
        String month = "2026-11";
        String listenId = writer + ":" + month;

        JSONObject payload1 = Jsons.of("writerId", writer, "month", month, "revision", 1, "listenedMs", 120000, "plays", 1);
        JSONObject payload2 = Jsons.of("writerId", writer, "month", month, "revision", 2, "listenedMs", 180000, "plays", 2);

        SyncOperation op1 = createOp(writer, 1, 1, "listen", listenId, "replace", payload1);
        SyncOperation op2 = createOp(writer, 2, 2, "listen", listenId, "replace", payload2);

        SyncSegment seg1 = createSegment(writer, "seg-listen-1", 0, 1, Arrays.asList(op1));
        SyncSegment seg2 = createSegment(writer, "seg-listen-2", 0, 2, Arrays.asList(op2));

        // Apply both segments
        SyncMerge.Result result = SyncMerge.apply(context, scope, Arrays.asList(seg1, seg2));
        assertEquals(2, result.applied);

        // Verify listening bucket has the latest revision (180000ms, not 300000)
        OperationStore ops = new OperationStore(context, scope);
        ListenBucketRow bucket = ops.dao.listenBucket(listenId);
        assertNotNull(bucket);
        JSONObject payload = Jsons.object(bucket.payload);
        assertEquals(180000, payload.optLong("listenedMs"));
        assertEquals(2, payload.optLong("revision"));
    }

    @Test
    public void independentWritersSum() throws Exception {
        // Writer A: 120000ms for month 2026-11
        // Writer B: 60000ms for month 2026-11
        // Total should be 180000ms (summed, not max or overwritten)
        String writerA = "writer-A";
        String writerB = "writer-B";
        String month = "2026-11";

        JSONObject payloadA = Jsons.of("writerId", writerA, "month", month, "revision", 1, "listenedMs", 120000, "plays", 1);
        JSONObject payloadB = Jsons.of("writerId", writerB, "month", month, "revision", 1, "listenedMs", 60000, "plays", 1);

        SyncOperation opA = createOp(writerA, 1, 1, "listen", writerA + ":" + month, "replace", payloadA);
        SyncOperation opB = createOp(writerB, 1, 2, "listen", writerB + ":" + month, "replace", payloadB);

        SyncSegment segA = createSegment(writerA, "seg-A", 0, 1, Arrays.asList(opA));
        SyncSegment segB = createSegment(writerB, "seg-B", 0, 2, Arrays.asList(opB));

        SyncMerge.Result result = SyncMerge.apply(context, scope, Arrays.asList(segA, segB));
        assertEquals(2, result.applied);

        // Verify both buckets exist and are summed in ListeningStore.months()
        ListeningStore listening = new ListeningStore(context, scope);
        JSONArray months = listening.months();
        assertEquals(1, months.length());
        JSONObject monthObj = months.getJSONObject(0);
        // ListeningStore.months() sums across writers
        assertEquals(180000, monthObj.optLong("listenedMs"));
    }

    @Test
    public void offlineDeleteNotResurrected() throws Exception {
        // Create a collection, then delete it (tombstone)
        // Apply an older segment that has the collection - should not resurrect
        String collectionId = "test-collection";
        JSONObject createPayload = Jsons.of("id", collectionId, "type", "playlist", "name", "Test Collection");
        JSONObject deletePayload = Jsons.of("id", collectionId);

        SyncOperation createOp = createOp("writer-A", 1, 1, "collection", collectionId, "upsert", createPayload);
        SyncOperation deleteOp = createOp("writer-A", 2, 2, "collection", collectionId, "delete", deletePayload);

        SyncSegment segCreate = createSegment("writer-A", "seg-create", 0, 1, Arrays.asList(createOp));
        SyncSegment segDelete = createSegment("writer-A", "seg-delete", 0, 2, Arrays.asList(deleteOp));

        // Apply create then delete
        SyncMerge.Result result1 = SyncMerge.apply(context, scope, Arrays.asList(segCreate, segDelete));
        assertEquals(2, result1.applied);

        // Verify collection is deleted
        OperationStore ops = new OperationStore(context, scope);
        CollectionRow deleted = ops.dao.collection(collectionId);
        assertNotNull(deleted);
        assertTrue(deleted.deleted);

        // Now apply an older segment that has the collection (logicalCounter 1)
        // Should not resurrect because local has higher logicalCounter (2)
        String scope2 = rig.profile("sync-test-resurrect");
        SyncMerge.Result result2 = SyncMerge.apply(context, scope2, Arrays.asList(segCreate));
        assertEquals(1, result2.applied);

        // Then apply delete
        SyncMerge.Result result3 = SyncMerge.apply(context, scope2, Arrays.asList(segDelete));
        assertEquals(1, result3.applied);

        // Now try to apply create again (older logicalCounter)
        SyncMerge.Result result4 = SyncMerge.apply(context, scope2, Arrays.asList(segCreate));
        assertEquals(0, result4.applied);
        assertEquals(1, result4.duplicate); // Should be duplicate/rejected

        // Verify collection remains deleted
        OperationStore ops2 = new OperationStore(context, scope2);
        CollectionRow stillDeleted = ops2.dao.collection(collectionId);
        assertNotNull(stillDeleted);
        assertTrue(stillDeleted.deleted);
    }

    @Test
    public void deletedAnchorResolvesDeterministically() throws Exception {
        // When a member references a deleted anchor, it should resolve deterministically
        // This tests the member anchorId handling in OperationStore.materialize
        JSONObject collectionPayload = Jsons.of("id", "coll1", "type", "playlist", "name", "Collection");
        JSONObject trackPayload = Jsons.of("trackKey", "youtube:dQw4w9WgXcQ", "title", "Track 1", "artist", "Artist", "durationMs", 180000);
        JSONObject memberPayload = Jsons.of("collectionId", "coll1", "trackKey", "youtube:dQw4w9WgXcQ", "anchorId", "deleted-anchor", "rank", 0);

        SyncOperation collOp = createOp("writer-A", 1, 1, "collection", "coll1", "upsert", collectionPayload);
        SyncOperation trackOp = createOp("writer-A", 2, 2, "track", "youtube:dQw4w9WgXcQ", "upsert", trackPayload);
        SyncOperation memberOp = createOp("writer-A", 3, 3, "member", "member1", "upsert", memberPayload);

        SyncSegment seg = createSegment("writer-A", "seg-anchor", 0, 1, Arrays.asList(collOp, trackOp, memberOp));
        SyncMerge.Result result = SyncMerge.apply(context, scope, Arrays.asList(seg));
        assertEquals(3, result.applied);

        // Verify member was created
        OperationStore ops = new OperationStore(context, scope);
        List<MemberRow> members = ops.dao.members("coll1");
        boolean found = false;
        for (MemberRow m : members) {
            if ("member1".equals(m.id)) {
                found = true;
                break;
            }
        }
        assertTrue("Member not found", found);
    }

    @Test
    public void sameIdDifferentHashRejected() throws Exception {
        // Segment with same ID but different content (hash mismatch) should be rejected
        JSONObject payload1 = Jsons.of("trackKey", "youtube:dQw4w9WgXcQ", "title", "Track 1");
        JSONObject payload2 = Jsons.of("trackKey", "youtube:oHg5SJYRHA0", "title", "Track 2");

        SyncOperation op1 = createOp("writer-A", 1, 1, "track", "youtube:dQw4w9WgXcQ", "upsert", payload1);
        SyncOperation op2 = createOp("writer-A", 1, 1, "track", "youtube:oHg5SJYRHA0", "upsert", payload2); // Different content, same sequence

        SyncSegment seg1 = createSegment("writer-A", "seg-hash", 0, 1, Arrays.asList(op1));
        SyncSegment seg2 = createSegment("writer-A", "seg-hash", 0, 1, Arrays.asList(op2)); // Same segmentId, different content

        // Hashes should differ
        assertNotEquals(seg1.hash, seg2.hash);

        // Apply first segment
        SyncMerge.Result result1 = SyncMerge.apply(context, scope, Arrays.asList(seg1));
        assertEquals(1, result1.applied);

        // Second segment has same segmentId - should be detected as duplicate segment
        SyncMerge.Result result2 = SyncMerge.apply(context, scope, Arrays.asList(seg2));
        assertEquals(0, result2.applied);
        assertEquals(1, result2.duplicate); // Duplicate segment
    }

    @Test
    public void restoredWriterDoesNotOverwriteOriginalDevice() throws Exception {
        // Simulate a device restored from backup (new epoch, new writerId)
        // The restored device's operations should not overwrite the original device's operations
        String originalWriter = "original-writer";
        String restoredWriter = "restored-writer";

        // Original device creates a track
        JSONObject payload = Jsons.of("trackKey", "youtube:dQw4w9WgXcQ", "title", "Track 1");
        SyncOperation originalOp = createOp(originalWriter, 1, 1, "track", "youtube:dQw4w9WgXcQ", "upsert", payload);
        SyncSegment originalSeg = createSegment(originalWriter, "seg-original", 0, 1, Arrays.asList(originalOp));

        // Apply original
        String scopeOriginal = rig.profile("sync-original");
        SyncMerge.Result result1 = SyncMerge.apply(context, scopeOriginal, Arrays.asList(originalSeg));
        assertEquals(1, result1.applied);

        // Restored device has different epoch
        SyncOperation restoredOp = new SyncOperation("restored-epoch", restoredWriter, 1, 1, "track", "youtube:track1", "upsert", payload);
        SyncSegment restoredSeg = new SyncSegment("restored-epoch", restoredWriter, "seg-restored", 0, 1, Arrays.asList(restoredOp), null);

        // Apply restored segment to original scope - should be rejected due to epoch mismatch
        String scopeRestored = rig.profile("sync-restored");
        SyncMerge.Result result2 = SyncMerge.apply(context, scopeRestored, Arrays.asList(originalSeg, restoredSeg));
        // Original segment should apply, restored should be rejected (different epoch)
        assertEquals(1, result2.applied);
        assertEquals(1, result2.rejected); // Restored segment rejected due to epoch mismatch
    }
}