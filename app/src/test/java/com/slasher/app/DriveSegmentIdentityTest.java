package com.slasher.app;

import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public final class DriveSegmentIdentityTest {
    @Test public void successiveSyncsDoNotReplaceEarlierHistory() {
        SyncSegment first = segment(1);
        SyncSegment next = segment(2);

        assertNotEquals(first.segmentId, next.segmentId);
        assertEquals(first.segmentId, segment(1).segmentId);
    }

    private SyncSegment segment(long sequence) {
        SyncOperation operation = new SyncOperation("initial", "device", sequence, sequence,
                "favorite", "youtube:abcdefghijk", "upsert", Jsons.of("favorite", true));
        return SyncCoordinator.createSegment("initial",Collections.singletonList(operation));
    }
}
