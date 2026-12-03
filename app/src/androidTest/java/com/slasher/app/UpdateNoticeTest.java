package com.slasher.app;

import android.Manifest;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.test.core.app.ApplicationProvider;
import java.net.URI;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public class UpdateNoticeTest {
    @Test public void onlyOneNoticeIsPostedPerNewVersion() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        assumeTrue(Build.VERSION.SDK_INT < 33
                || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED);
        SharedPreferences prefs = context.getSharedPreferences("slasher_updates_v1", Context.MODE_PRIVATE);
        long previous = prefs.getLong("notifiedVersion", 0);
        NotificationManager manager = UpdateNotifications.manager(context);
        assumeTrue(manager.areNotificationsEnabled());
        try {
            prefs.edit().remove("notifiedVersion").commit();
            long code = BuildConfig.VERSION_CODE + 1L;
            UpdateRelease latest = future("9.0.1", code);
            UpdateNotifications.post(context, latest);
            PlaybackTestRig.until(() -> count(manager) == 1, "first update notice");
            assertEquals(code, prefs.getLong("notifiedVersion", 0));
            UpdateNotifications.clear(context);
            PlaybackTestRig.until(() -> count(manager) == 0, "notice dismissed");
            UpdateNotifications.post(context, latest);
            assertEquals(0, count(manager));
            UpdateNotifications.post(context, future("9.0.2", code + 1));
            PlaybackTestRig.until(() -> count(manager) == 1, "next release notice");
        } finally {
            UpdateNotifications.clear(context);
            prefs.edit().putLong("notifiedVersion", previous).commit();
        }
    }

    private static UpdateRelease future(String name, long code) {
        String apk = UpdateNotifications.RELEASES + "/download/v" + name + "/Slasher-" + name + ".apk";
        return UpdateRelease.parse(Jsons.of("schema", 1, "packageName", BuildConfig.APPLICATION_ID,
                "versionCode", code, "versionName", name, "minSdk", 26, "size", 100,
                "sha256", "a".repeat(64), "apk", apk).toString(),
                URI.create(UpdateNotifications.RELEASES + "/latest/download/slasher-update.json"),
                BuildConfig.APPLICATION_ID);
    }

    private static long count(NotificationManager manager) {
        return java.util.Arrays.stream(manager.getActiveNotifications())
                .filter(item -> UpdateNotifications.CHANNEL.equals(item.getNotification().getChannelId())).count();
    }
}
