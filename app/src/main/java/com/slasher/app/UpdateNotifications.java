package com.slasher.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

final class UpdateNotifications {
    static final String CHANNEL = "slasher_app_updates";
    static final String RELEASES = "https://github.com/XxThe-CryomancerxX/slasher-updates/releases";
    private static final int ID = 0x534C16;

    static boolean eligible(UpdateRelease release, long installed, int sdk, long lastNotified) {
        return release != null && release.newerThan(installed, sdk) && release.code > lastNotified
                && release.name.matches("[0-9]+\\.[0-9]+\\.[0-9]+")
                && release.url.toString().equals(RELEASES + "/download/v" + release.name + "/Slasher-" + release.name + ".apk");
    }

    static NotificationManager manager(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Atualizações do Slasher",
                    NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("Novas versões estáveis do aplicativo");
            manager.createNotificationChannel(channel);
        }
        return manager;
    }

    static synchronized void post(Context context, UpdateRelease release) {
        SharedPreferences prefs = context.getSharedPreferences("slasher_updates_v1", Context.MODE_PRIVATE);
        if (!eligible(release, BuildConfig.VERSION_CODE, Build.VERSION.SDK_INT, prefs.getLong("notifiedVersion", 0))) return;
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager manager = manager(context);
        if (manager == null || !manager.areNotificationsEnabled()
                || manager.getNotificationChannel(CHANNEL).getImportance() == NotificationManager.IMPORTANCE_NONE) return;
        Intent open = new Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES + "/tag/v" + release.name));
        PendingIntent action = PendingIntent.getActivity(context, ID, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Slasher " + release.name + " disponível")
                .setContentText("Toque para abrir a página oficial da atualização.")
                .setContentIntent(action).setAutoCancel(true).setOnlyAlertOnce(true).build();
        try {
            manager.notify(ID, notification);
            prefs.edit().putLong("notifiedVersion", release.code).apply();
        } catch (SecurityException permissionChanged) {
            // Leave the release eligible if the permission changes.
        }
    }

    static void clear(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(ID);
    }
}
