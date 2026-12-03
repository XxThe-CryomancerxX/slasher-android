// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

/** Persisted network job; range requests never occupy the activity thread. */
public final class NetworkJobService extends JobService {
    private static final int JOB_ID=0x534C03;
    private static final ReentrantLock NETWORK=new ReentrantLock();
    private static final ConcurrentHashMap<String,Thread> ATTEMPTS=new ConcurrentHashMap<>();
    private Thread worker;
    private AtomicBoolean stopped;
    static void registerAttempt(String id,String attempt){ATTEMPTS.put(id+":"+attempt,Thread.currentThread());}
    static void unregisterAttempt(String id,String attempt){ATTEMPTS.remove(id+":"+attempt,Thread.currentThread());}
    static void cancelAttempt(String id,String attempt){Thread thread=ATTEMPTS.get(id+":"+attempt);if(thread!=null)thread.interrupt();}
    public static void schedule(Context context){
        JobScheduler scheduler=context.getSystemService(JobScheduler.class);
        if(scheduler==null||scheduler.getPendingJob(JOB_ID)!=null)return;
        boolean wifi=new DownloadRepository(context).settings().optBoolean("wifiOnly");
        JobInfo job=new JobInfo.Builder(JOB_ID,new ComponentName(context,NetworkJobService.class))
                .setPersisted(true).setRequiresStorageNotLow(true)
                .setRequiredNetworkType(wifi?JobInfo.NETWORK_TYPE_UNMETERED:JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(10_000,JobInfo.BACKOFF_POLICY_LINEAR).build();
        scheduler.schedule(job);
    }
    public static void reschedule(Context context){
        JobScheduler scheduler=context.getSystemService(JobScheduler.class);if(scheduler!=null)scheduler.cancel(JOB_ID);
        schedule(context);
    }
    @Override public boolean onStartJob(JobParameters params){
        AtomicBoolean stop=new AtomicBoolean(false);stopped=stop;
        worker=new Thread(()->{
            boolean locked=false,retry=false;
            try{locked=NETWORK.tryLock(2,TimeUnit.SECONDS);if(!locked||stop.get()){retry=true;return;}new DownloadRepository(this).processNetworkTransfers(stop);retry=new DownloadRepository(this).hasPendingNetwork();}
            catch(InterruptedException interrupted){Thread.currentThread().interrupt();retry=true;}
            finally{
                if(locked)NETWORK.unlock();
                if(!stop.get()){
                    jobFinished(params,retry);
                    if(!retry)new android.os.Handler(getMainLooper()).post(()->new Thread(()->{if(new DownloadRepository(this).hasPendingNetwork())schedule(this);},"slasher-network-recheck").start());
                }
            }
        },"slasher-network");
        worker.start();return true;
    }
    @Override public boolean onStopJob(JobParameters params){if(stopped!=null)stopped.set(true);if(worker!=null)worker.interrupt();return true;}
}
