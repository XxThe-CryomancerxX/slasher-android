// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

/** A persisted OS job finishes MP3 encoding and MP4 muxing after the activity is closed. */
public final class ConversionJobService extends JobService {
    private static final int JOB_ID = 0x534C02;
    private static final ReentrantLock ENCODING = new ReentrantLock();
    private Thread worker;
    private AtomicBoolean stopped;

    public static void schedule(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null || scheduler.getPendingJob(JOB_ID) != null) return;
        JobInfo job = new JobInfo.Builder(JOB_ID,
                new ComponentName(context, ConversionJobService.class))
                .setPersisted(true)
                .setRequiresStorageNotLow(true)
                .setOverrideDeadline(0)
                .setBackoffCriteria(10_000, JobInfo.BACKOFF_POLICY_LINEAR)
                .build();
        scheduler.schedule(job);
    }

    @Override public boolean onStartJob(JobParameters params) {
        AtomicBoolean stop = new AtomicBoolean(false);
        stopped = stop;
        worker = new Thread(() -> {
            boolean locked = false;
            boolean retry = false;
            try {
                locked = ENCODING.tryLock(2, TimeUnit.SECONDS);
                if (!locked || stop.get()) { retry = true; return; }
                new DownloadRepository(this).processConversions();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                retry = true;
            } finally {
                if (locked) ENCODING.unlock();
                if (!stop.get()) {
                    jobFinished(params, retry);
                    // JobServiceEngine queues jobFinished on the main looper. Recheck
                    // after that message retires this job, closing the last-item race.
                    new android.os.Handler(getMainLooper()).post(() -> new Thread(()->{if(new DownloadRepository(this).hasPendingConversions())schedule(this);},"slasher-conversion-recheck").start());
                }
            }
        }, "slasher-media");
        worker.start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        if (stopped != null) stopped.set(true);
        if (worker != null) worker.interrupt();
        return true;
    }

    static void notifyCompleted(Context context, String title, String id, String format) {
        if (!new DownloadRepository(context).settings().optBoolean("notifications", true)) return;
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        // Preserve existing Android notification-channel preferences across upgrades.
        String channel = "slasher_mp3_complete";
        manager.createNotificationChannel(new NotificationChannel(channel,
                "Mídia concluída", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open = PendingIntent.getActivity(context, 0,
                new Intent(context, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(context, channel)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText(format + " pronto na biblioteca do Slasher.")
                .setAutoCancel(true)
                .setContentIntent(open)
                .build();
        manager.notify(id.hashCode(), notification);
    }
}
