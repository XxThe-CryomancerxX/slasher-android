package com.slasher.app;

import java.net.URI;
import org.junit.Test;
import static org.junit.Assert.*;

public class UpdateNotificationsTest {
    @Test public void onlyNewCompatibleOfficialReleasesQualify() {
        UpdateRelease release = release("https://github.com/XxThe-CryomancerxX/slasher-updates/releases/download/v3.5.0/Slasher-3.5.0.apk");
        assertTrue(UpdateNotifications.eligible(release, 341, 26, 0));
        assertFalse(UpdateNotifications.eligible(release, 350, 26, 0));
        assertFalse(UpdateNotifications.eligible(release, 341, 25, 0));
        assertFalse(UpdateNotifications.eligible(release, 341, 26, 350));
        assertFalse(UpdateNotifications.eligible(release("https://example.org/Slasher-3.5.0.apk"), 341, 26, 0));
    }

    private UpdateRelease release(String url) {
        return UpdateRelease.parse(Jsons.of("schema", 1, "packageName", "com.slasher.app",
                "versionCode", 350, "versionName", "3.5.0", "minSdk", 26, "size", 100,
                "sha256", "a".repeat(64), "apk", url).toString(),
                URI.create("https://example.org/slasher-update.json"), "com.slasher.app");
    }
}
