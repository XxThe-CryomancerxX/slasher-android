package com.slasher.app;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public final class RecoveryMediaTest {
    @Test public void portableDownloadKeepsStableSourceAndDropsDeviceAndSignedAddresses() {
        String hash = "a".repeat(64);
        JSONObject row = RecoveryMedia.portable(
                Jsons.of("mime","video/mp4","sha256",hash,"title","A video","size",42,
                        "uri","content://media/external/video/media/2",
                        "sourcePage","https://www.youtube.com/watch?v=abcdefghijk&list=private",
                        "url","https://example.com/video?token=secret"));
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk",row.optString("sourcePage"));
        assertEquals(hash,row.optString("sha256"));
        assertFalse(row.has("uri"));
        assertFalse(row.toString().contains("secret"));
    }

    @Test public void signedDirectUrlIsNeverBackedUp() {
        assertEquals("",RecoveryMedia.source("https://example.com/video.mp4?token=secret"));
        assertEquals("https://example.com/video.mp4",RecoveryMedia.source("https://example.com/video.mp4"));
    }

    @Test public void driveCredentialMustMatchSignedInSubject() {
        long expiry = System.currentTimeMillis() + 60000;
        assertThrows(SecurityException.class,()->DriveAuthorizer.bind("account-a","account-b","token",expiry));
        assertEquals("account-a",DriveAuthorizer.bind("account-a","account-a","token",expiry).subject);
    }
}
