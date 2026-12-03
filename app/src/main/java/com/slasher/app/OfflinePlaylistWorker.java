package com.slasher.app;
import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.*;
import com.slasher.app.data.*;
import java.util.*;
import java.util.concurrent.*;
/** Durable follow-up for device pins. The small live kick makes a foreground edit immediate. */
public final class OfflinePlaylistWorker extends Worker {
 private static final ExecutorService LIVE=Executors.newSingleThreadExecutor();
 private static final Set<String> ACTIVE=ConcurrentHashMap.newKeySet();
 public OfflinePlaylistWorker(@NonNull Context context,@NonNull WorkerParameters params){super(context,params);}
 private static String key(String scope,String collection){return "slasher-offline-"+Jsons.digest(scope+"|"+collection);}
 public static void schedule(Context context,String scope,String collection){Context app=context.getApplicationContext();OfflinePinRow pin=DeviceDatabase.open(app).deviceDao().pin("pin:"+Jsons.digest(scope+"|"+collection));if(pin==null||!pin.pinned)return;String key=key(scope,collection);OneTimeWorkRequest request=new OneTimeWorkRequest.Builder(OfflinePlaylistWorker.class).setInputData(new Data.Builder().putString("scope",scope).putString("collection",collection).build()).addTag("slasher-offline").build();WorkManager.getInstance(app).enqueueUniqueWork(key,ExistingWorkPolicy.REPLACE,request);if(ACTIVE.add(key))LIVE.execute(()->{try{if(scope.equals(AccountStore.scope(app)))new OfflinePlaylistController(app).reconcile(scope,collection);}catch(Exception unavailable){/* The persistent worker retains the request for retry. */}finally{ACTIVE.remove(key);}});}
 public static void schedulePinned(Context context,String scope){int offset=0;List<OfflinePinRow> page;do{page=DeviceDatabase.open(context).deviceDao().pinned(scope,offset,200);for(OfflinePinRow pin:page)schedule(context,scope,pin.collectionId);offset+=page.size();}while(page.size()==200);}
 @NonNull @Override public Result doWork(){String scope=getInputData().getString("scope"),collection=getInputData().getString("collection");if(scope==null||collection==null||!scope.equals(AccountStore.scope(getApplicationContext())))return Result.success();try{new OfflinePlaylistController(getApplicationContext()).reconcile(scope,collection);return Result.success();}catch(IllegalArgumentException changedAccount){return Result.success();}catch(Exception unavailable){return Result.retry();}}
}
