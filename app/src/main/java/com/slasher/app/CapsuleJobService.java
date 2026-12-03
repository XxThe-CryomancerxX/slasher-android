// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;

/** Publishes the latest completed listening month. Android may defer background job delivery. */
public final class CapsuleJobService extends JobService {
    private static final int JOB_ID=0x534C05,NOTICE_ID=0x534C15;
    private static final String CHANNEL="slasher_monthly_capsules";
    private volatile Thread worker;
    public static void schedule(Context context){
        android.app.job.JobScheduler scheduler=context.getSystemService(android.app.job.JobScheduler.class);if(scheduler==null||scheduler.getPendingJob(JOB_ID)!=null)return;
        scheduler.schedule(new JobInfo.Builder(JOB_ID,new ComponentName(context,CapsuleJobService.class)).setPersisted(true).setPeriodic(24*60*60*1000L,6*60*60*1000L).setRequiresStorageNotLow(true).build());
    }
    public static boolean notificationsEnabled(Context context){
        NotificationManager manager=context.getSystemService(NotificationManager.class);NotificationChannel channel=manager==null?null:manager.getNotificationChannel(CHANNEL);return manager!=null&&manager.areNotificationsEnabled()&&(channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE)&&(Build.VERSION.SDK_INT<33||context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED);
    }
    public static void clearNotice(Context context){NotificationManager manager=context.getSystemService(NotificationManager.class);if(manager!=null)manager.cancel(NOTICE_ID);}
    public static String channelId(){return CHANNEL;}
    public static synchronized void check(Context context){
        if(Thread.currentThread().isInterrupted()||!notificationsEnabled(context))return;String scope=AccountStore.scope(context);JSONObject state=new ListeningHistory(context,scope).state();JSONArray months=state.optJSONArray("months");if(months==null)return;
        SharedPreferences prefs=context.getSharedPreferences("slasher_capsule_notices_"+scope,Context.MODE_PRIVATE);String last=prefs.getString("lastMonth","");JSONObject latest=null;
        for(int i=0;i<months.length();i++){JSONObject month=months.optJSONObject(i);if(month!=null&&month.optBoolean("closed")&&month.optLong("listenedMs")>0&&month.optString("key").compareTo(last)>0&&(latest==null||month.optString("key").compareTo(latest.optString("key"))>0))latest=month;}
        if(latest==null||!scope.equals(AccountStore.scope(context))||Thread.currentThread().isInterrupted())return;
        NotificationManager manager=context.getSystemService(NotificationManager.class);NotificationChannel channel=new NotificationChannel(CHANNEL,"Cápsulas mensais",NotificationManager.IMPORTANCE_DEFAULT);channel.setDescription("Sua retrospectiva de música no fim de cada mês");channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);manager.createNotificationChannel(channel);
        Intent open=new Intent(context,MainActivity.class).putExtra("openCapsule",true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending=PendingIntent.getActivity(context,NOTICE_ID,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        String title=latest.optString("title",latest.optString("key"));long minutes=latest.optLong("listenedMs")/60000;
        Notification notice=new Notification.Builder(context,CHANNEL).setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Sua cápsula de "+title+" está pronta").setContentText((minutes==0?"Menos de 1 min":minutes+" min")+" de música. Reveja suas faixas e seu artista em destaque.").setContentIntent(pending).setAutoCancel(true).setCategory(Notification.CATEGORY_RECOMMENDATION).setVisibility(Notification.VISIBILITY_PRIVATE).build();
        try{if(!scope.equals(AccountStore.scope(context)))return;manager.notify(NOTICE_ID,notice);prefs.edit().putString("lastMonth",latest.optString("key")).apply();}catch(SecurityException permissionRevoked){}
    }
    @Override public boolean onStartJob(JobParameters parameters){worker=new Thread(()->{boolean retry=false;try{check(this);}catch(RuntimeException unavailable){retry=true;}finally{if(!Thread.currentThread().isInterrupted())jobFinished(parameters,retry);}},"slasher-capsule");worker.start();return true;}
    @Override public boolean onStopJob(JobParameters parameters){Thread running=worker;if(running!=null)running.interrupt();return true;}
}
