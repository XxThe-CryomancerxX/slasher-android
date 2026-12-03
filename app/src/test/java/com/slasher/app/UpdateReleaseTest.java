package com.slasher.app;

import java.net.URI;
import org.junit.Test;
import static org.junit.Assert.*;

public class UpdateReleaseTest {
    private static final URI FEED = URI.create("https://releases.example/slasher/latest.json");
    private static final String HASH = "a".repeat(64);

    @Test public void acceptsVersionedApkLinkAndIgnoresCurrentOrOlderReleases() throws Exception {
        UpdateRelease latest = UpdateRelease.parse(manifest("340", "Slasher-3.4.0.apk"), FEED, "com.slasher.app");
        assertEquals(340, latest.code);
        assertEquals("https://releases.example/slasher/Slasher-3.4.0.apk", latest.url.toString());
        assertTrue(latest.newerThan(330, 26));
        assertFalse(latest.newerThan(340, 34));
        assertFalse(latest.newerThan(330, 25));
    }

    @Test public void rejectsUnsafeUrlsAndMalformedMetadata() throws Exception {
        for (String link : new String[]{"http://example.com/app.apk", "https://name:secret@example.com/a.apk",
                "file:///tmp/app.apk", "//other.example/a.apk#fragment"}) {
            reject(manifest("340", link));
        }
        reject(manifest("1.5", "app.apk"));
        reject(manifest("340", "app.apk").replace(HASH, "unknown"));
        reject(manifest("340", "app.apk").replace("com.slasher.app", "another.app"));
        reject(manifest("340", "app.apk").replace("12345", "9000000000"));
    }

    private static String manifest(String code, String url) {
        return "{\"schema\":1,\"packageName\":\"com.slasher.app\",\"versionCode\":" + code
                + ",\"versionName\":\"3.4.0\",\"minSdk\":26,\"size\":12345,\"sha256\":\"" + HASH
                + "\",\"apk\":\"" + url + "\"}";
    }

    private static void reject(String json) throws Exception {
        try {
            UpdateRelease.parse(json, FEED, "com.slasher.app");
            fail("Invalid release accepted");
        } catch (IllegalArgumentException expected) {}
    }
}
