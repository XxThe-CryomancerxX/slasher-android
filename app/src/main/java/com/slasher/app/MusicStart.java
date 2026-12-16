// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;

/** A single short-lived handoff from a tap to the service. No stream address is persisted. */
final class MusicStart {
    final JSONObject local;
    final OnlineAudioResolver.Result online;
    private static final AtomicReference<Request> pending = new AtomicReference<>();

    private MusicStart(Context context,String uri) throws Exception {
        local=PlaybackService.preferredDownload(context,uri);
        online=local==null?OnlineAudioResolver.resolve(uri):null;
    }

    private static final class Request extends FutureTask<MusicStart> {
        final String scope,uri;
        Request(Context context,String scope,String uri){
            super(()->new MusicStart(context,uri));
            this.scope=scope;
            this.uri=uri;
        }
    }

    static void prime(Context context,String scope,String uri,Executor executor){
        Request next=new Request(context.getApplicationContext(),scope,uri);
        Request previous=pending.getAndSet(next);
        if(previous!=null)previous.cancel(true);
        executor.execute(next);
        new Handler(Looper.getMainLooper()).postDelayed(()->{
            if(pending.compareAndSet(next,null))next.cancel(true);
        },30000);
    }

    static MusicStart take(Context context,String scope,String uri) throws Exception {
        Request request=pending.get();
        if(request==null || !scope.equals(request.scope) || !uri.equals(request.uri)
                || !pending.compareAndSet(request,null))return new MusicStart(context,uri);
        // If the activity worker was busy, start here. FutureTask only executes once.
        request.run();
        try { return request.get(); }
        catch(InterruptedException interrupted){
            request.cancel(true);
            Thread.currentThread().interrupt();
            throw interrupted;
        } catch(ExecutionException failed){
            if(failed.getCause() instanceof Exception)throw (Exception)failed.getCause();
            throw failed;
        }
    }
}
