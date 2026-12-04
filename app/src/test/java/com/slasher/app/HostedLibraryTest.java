package com.slasher.app;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public final class HostedLibraryTest {
    @Test public void mediaReferencePreservesPositionWithoutDevicePath() {
        String hash = "a".repeat(64);
        JSONObject wire = HostedLibrary.portable(new SyncOperation("old-epoch", "device", 1, 1,
                "setting", "recoveryMedia:" + hash, "upsert", Jsons.of(
                "sha256", hash, "mime", "video/mp4", "sourcePage", "https://example.org/file.mp4",
                "uri", "content://media/external/video/media/1", "positionMs", 30000)));
        JSONObject payload = wire.optJSONObject("payload");
        assertEquals("initial", wire.optString("epoch"));
        assertEquals("https://example.org/file.mp4", payload.optString("sourcePage"));
        assertEquals(30000, payload.optLong("positionMs"));
        assertFalse(payload.has("uri"));
    }

    @Test public void playlistDeletesRemainPortableAndDeviceSettingsStayLocal() {
        JSONObject delete = HostedLibrary.portable(new SyncOperation("initial", "device", 2, 2,
                "member", "member-1", "delete", new JSONObject()));
        assertEquals("delete", delete.optString("kind"));
        assertNull(HostedLibrary.portable(new SyncOperation("initial", "device", 3, 3,
                "setting", "cacheUri", "upsert", Jsons.of("value", "file:///private"))));
    }

    @Test public void aDeviceDiscoveredTrackDoesNotEnterAnAccountWithoutAnExplicitSave() {
        String key = "file:" + "a".repeat(64);
        JSONObject metadata = Jsons.of("trackKey", key, "title", "Device track", "uri", "content://media/1");
        assertNull(HostedLibrary.portable(new SyncOperation("initial", "device", 1, 1,
                "track", key, "upsert", metadata)));
        JSONObject saved = HostedLibrary.portable(new SyncOperation("initial", "device", 2, 2,
                "track", key, "upsert", Jsons.put(metadata, "profileSaved", true))).optJSONObject("payload");
        assertEquals("Device track", saved.optString("title"));
        assertFalse(saved.has("uri"));
        assertFalse(saved.has("profileSaved"));
    }
}
