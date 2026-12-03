// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

/** A persisted sequential network queue; lyric failure never blocks audio publication/playback. */
public final class LyricsJobService extends JobService {
    private static final int JOB_ID=0x534C04;
    private static final ReentrantLock RUNNING=new ReentrantLock();
    private AtomicBoolean stopped;
    private Thread worker;
    public static void schedule(Context context){
        JobScheduler scheduler=context.getSystemService(JobScheduler.class);if(scheduler==null||scheduler.getPendingJob(JOB_ID)!=null||!LyricsRepository.hasPending(context))return;
        boolean wifi=new DownloadRepository(context).settings().optBoolean("wifiOnly");
        JobInfo.Builder builder=new JobInfo.Builder(JOB_ID,new ComponentName(context,LyricsJobService.class)).setPersisted(true).setRequiresStorageNotLow(true)
                .setRequiredNetworkType(wifi?JobInfo.NETWORK_TYPE_UNMETERED:JobInfo.NETWORK_TYPE_ANY).setBackoffCriteria(10_000,JobInfo.BACKOFF_POLICY_EXPONENTIAL);
        long delay=LyricsRepository.delayUntilNext(context);if(delay>0)builder.setMinimumLatency(delay);scheduler.schedule(builder.build());
    }
    public static void reschedule(Context context){JobScheduler scheduler=context.getSystemService(JobScheduler.class);if(scheduler!=null)scheduler.cancel(JOB_ID);schedule(context);}
    @Override public boolean onStartJob(JobParameters params){
        AtomicBoolean stop=new AtomicBoolean(false);stopped=stop;
        worker=new Thread(()->{boolean locked=false,retry=false;try{locked=RUNNING.tryLock();if(!locked){retry=true;return;}retry=LyricsRepository.processPending(this,stop);}finally{if(locked)RUNNING.unlock();if(!stop.get()){try{new DownloadRepository(this).recoverLyricsDownloads();}catch(RuntimeException ignored){}jobFinished(params,retry);LyricsRepository.reschedule(this);}}},"slasher-lyrics");worker.start();return true;
    }
    @Override public boolean onStopJob(JobParameters params){if(stopped!=null)stopped.set(true);if(worker!=null)worker.interrupt();return true;}
}
