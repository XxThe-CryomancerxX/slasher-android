package com.slasher.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.app.DownloadManager;

public final class DownloadCompleteReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent){
        if(intent==null||!DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction()))return;
        long downloadId=intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID,-1);
        PendingResult pending=goAsync();
        new Thread(()->{try{DownloadRepository repo=new DownloadRepository(context);if(repo.ownsDownload(downloadId))repo.refreshAndSchedule();}finally{pending.finish();}},"slasher-queue").start();
    }
}
