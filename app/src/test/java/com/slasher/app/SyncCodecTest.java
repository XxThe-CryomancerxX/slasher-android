package com.slasher.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.zip.GZIPOutputStream;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public final class SyncCodecTest {
    private final SyncSegment segment = new SyncSegment(
            "epoch", "writer", "segment", 0, 1, Collections.emptyList(), null);

    @Test public void firstSegmentRoundTripsWithoutAPreviousHash() throws Exception {
        assertEquals(segment.hash, SyncCodec.decode(SyncCodec.encode(segment)).hash);
    }

    @Test public void rejectsValidSegmentWithTooMuchDecompressedData() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
            gzip.write(segment.json().toString().getBytes(StandardCharsets.UTF_8));
            byte[] padding = new byte[8192];
            java.util.Arrays.fill(padding, (byte) ' ');
            for (int block = 0; block < 512; block++) gzip.write(padding);
        }
        assertThrows(IOException.class, () -> SyncCodec.decode(bytes.toByteArray()));
    }
}
