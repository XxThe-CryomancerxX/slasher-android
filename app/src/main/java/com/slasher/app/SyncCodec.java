// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import org.json.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;

public final class SyncCodec {
    private static final int MAX_SEGMENT_SIZE = 4 * 1024 * 1024; // 4 MiB
    private static final int MAX_OPERATIONS_PER_SEGMENT = 10000;

    public static byte[] encode(SyncSegment segment) throws Exception {
        JSONObject json = segment.json();
        String jsonString = json.toString();
        byte[] data = jsonString.getBytes(StandardCharsets.UTF_8);
        if (data.length > MAX_SEGMENT_SIZE) {
            throw new IOException("Segment exceeds maximum size of 4 MiB");
        }
        if (segment.operations.size() > MAX_OPERATIONS_PER_SEGMENT) {
            throw new IOException("Segment exceeds maximum operations of 10000");
        }

        // Compress with gzip
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gzos = new GZIPOutputStream(baos)) {
            gzos.write(data);
        }
        return baos.toByteArray();
    }

    public static SyncSegment decode(byte[] data) throws Exception {
        return decode(new ByteArrayInputStream(data));
    }

    static SyncSegment decode(InputStream compressed) throws IOException, JSONException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPInputStream gis = new GZIPInputStream(compressed)) {
            byte[] buffer = new byte[8192];
            int len;
            while ((len = gis.read(buffer)) != -1) {
                if (len > MAX_SEGMENT_SIZE - baos.size()) {
                    throw new IOException("Segment exceeds maximum size of 4 MiB");
                }
                baos.write(buffer, 0, len);
            }
        }
        String jsonString = baos.toString(StandardCharsets.UTF_8.name());
        JSONObject json = new JSONObject(jsonString);
        if (json.getJSONArray("operations").length() > MAX_OPERATIONS_PER_SEGMENT) {
            throw new IOException("Segment exceeds maximum operations of 10000");
        }
        return SyncSegment.from(json);
    }

    public static List<SyncSegment> decodeAll(byte[] data) throws Exception {
        // For now, assume single segment per payload
        // In production, this would handle multiple concatenated segments
        return Collections.singletonList(decode(data));
    }
}
