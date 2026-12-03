// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

/** A persisted sequential network queue; lyric failure never blocks audio publication/playback. */
public final class LyricsJobService extends JobService {
    private static final int JOB_ID=0x534C04;
    private static final ReentrantLock RUNNING=new ReentrantLock();
    private static final AtomicBoolean SCHEDULE_RETRY=new AtomicBoolean();
    private AtomicBoolean stopped;
    private Thread worker;
    public static synchronized void schedule(Context context){
        JobScheduler scheduler=context.getSystemService(JobScheduler.class);if(scheduler==null||scheduler.getPendingJob(JOB_ID)!=null||!LyricsRepository.hasPending(context))return;
        boolean wifi=new DownloadRepository(context).settings().optBoolean("wifiOnly");
        JobInfo.Builder builder=new JobInfo.Builder(JOB_ID,new ComponentName(context,LyricsJobService.class)).setPersisted(true).setRequiresStorageNotLow(true)
                .setRequiredNetworkType(wifi?JobInfo.NETWORK_TYPE_UNMETERED:JobInfo.NETWORK_TYPE_ANY).setBackoffCriteria(10_000,JobInfo.BACKOFF_POLICY_EXPONENTIAL);
        long delay=LyricsRepository.delayUntilNext(context);if(delay>0)builder.setMinimumLatency(delay);
        try{
            if(scheduler.schedule(builder.build())==JobScheduler.RESULT_FAILURE) retryScheduling(context);
        }catch(IllegalStateException quotaExceeded){
            retryScheduling(context);
        }
    }
    public static synchronized void reschedule(Context context){JobScheduler scheduler=context.getSystemService(JobScheduler.class);if(scheduler!=null)scheduler.cancel(JOB_ID);schedule(context);}
    private static void retryScheduling(Context context){
        if(!SCHEDULE_RETRY.compareAndSet(false,true))return;
        Context app=context.getApplicationContext();
        new Handler(Looper.getMainLooper()).postDelayed(()->{
            SCHEDULE_RETRY.set(false);
            LyricsRepository.schedule(app);
        },65_000);
    }
    @Override public boolean onStartJob(JobParameters params){
        AtomicBoolean stop=new AtomicBoolean(false);stopped=stop;
        worker=new Thread(()->{
            boolean locked=false,retry=false;
            try{
                locked=RUNNING.tryLock();
                if(!locked){retry=true;return;}
                retry=LyricsRepository.processPending(this,stop);
            }finally{
                if(locked)RUNNING.unlock();
                if(!stop.get()){
                    try{new DownloadRepository(this).recoverLyricsDownloads();}catch(RuntimeException ignored){}
                    jobFinished(params,retry);
                    // Android owns retries after a failed batch. Recheck only after normal completion
                    // in case a new request was queued while the job was finishing.
                    if(!retry)new Handler(getMainLooper()).postDelayed(()->LyricsRepository.schedule(this),1000);
                }
            }
        },"slasher-lyrics");worker.start();return true;
    }
    @Override public boolean onStopJob(JobParameters params){if(stopped!=null)stopped.set(true);if(worker!=null)worker.interrupt();return true;}
}
