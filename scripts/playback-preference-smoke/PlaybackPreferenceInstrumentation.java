// QA-only instrumentation. Never packaged in Slasher. Uses original synthesized audio over loopback.
package com.slasher.qa;

import android.app.*;
import android.content.*;
import android.media.MediaMetadata;
import android.media.session.*;
import android.net.Uri;
import android.os.*;
import android.service.notification.StatusBarNotification;
import com.slasher.app.*;
import java.io.File;
import java.lang.reflect.Field;
import java.util.concurrent.Future;
import org.json.*;

public final class PlaybackPreferenceInstrumentation extends Instrumentation {
    private static final String A="https://www.youtube.com/watch?v=jNQXAC9IVRw",B="https://www.youtube.com/watch?v=abcdefghijk";
    private final JSONArray checks=new JSONArray();
    private PlaybackService service;
    private Context context;
    private Bundle arguments;
    private long handoffPosition;
    private final ServiceConnection connection=new ServiceConnection(){
        public void onServiceConnected(ComponentName n,IBinder binder){service=((PlaybackService.LocalBinder)binder).getService();}
        public void onServiceDisconnected(ComponentName n){service=null;}
    };
    @Override public void onCreate(Bundle args){super.onCreate(args);arguments=args;start();}
    private void check(boolean condition,String name)throws Exception{
        checks.put(new JSONObject().put("name",name).put("result",condition?"PASS":"FAIL"));
        if(!condition)throw new AssertionError(name);
    }
    private Object field(String name)throws Exception{Field f=PlaybackService.class.getDeclaredField(name);f.setAccessible(true);return f.get(service);}
    private void set(String name,Object value)throws Exception{Field f=PlaybackService.class.getDeclaredField(name);f.setAccessible(true);f.set(service,value);}
    private void main(Runnable r){runOnMainSync(r);}
    private void waitFor(java.util.concurrent.Callable<Boolean> condition,String name)throws Exception{
        long deadline=SystemClock.elapsedRealtime()+20000;
        while(SystemClock.elapsedRealtime()<deadline){if(condition.call())return;Thread.sleep(100);}
        throw new AssertionError("Timed out: "+name+" "+PlaybackService.nowPlaying());
    }
    private MediaController controller()throws Exception{return ((MediaSession)field("session")).getController();}
    private void records(String status,String source,String file)throws Exception{
        JSONArray rows=new JSONArray();
        if(status!=null)rows.put(new JSONObject().put("id","qa-download").put("status",status).put("mime","audio/mpeg").put("sourcePage",source).put("fileName",file).put("mediaTitle","Maré de teste").put("artist","Slasher QA").put("createdAt",System.currentTimeMillis()));
        context.getSharedPreferences("slasher_v1",0).edit().putString("downloads",rows.toString()).commit();
    }
    private void completedDuringProgressBurst(JSONObject report)throws Exception{
        final long durationMs=4000;
        java.util.concurrent.atomic.AtomicLong started=new java.util.concurrent.atomic.AtomicLong();
        java.util.concurrent.atomic.AtomicInteger updates=new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<Throwable> failure=new java.util.concurrent.atomic.AtomicReference<>();
        Thread burst=new Thread(()->{
            try{
                JSONObject completed=new JSONObject().put("id","qa-download").put("status","completed").put("mime","audio/mpeg").put("sourcePage",A).put("fileName","player-audio-01.mp3").put("mediaTitle","Maré de teste").put("artist","Slasher QA").put("createdAt",System.currentTimeMillis());
                started.set(SystemClock.elapsedRealtime());
                while(SystemClock.elapsedRealtime()-started.get()<durationMs){
                    int update=updates.incrementAndGet();
                    JSONObject unrelated=new JSONObject().put("id","qa-unrelated-running").put("status","running").put("mime","audio/mpeg").put("sourcePage",B).put("fileName","qa-unrelated.mp3").put("downloaded",update*4096L).put("total",10000000L);
                    JSONArray rows=new JSONArray().put(completed).put(unrelated);
                    if(!context.getSharedPreferences("slasher_v1",0).edit().putString("downloads",rows.toString()).commit())throw new AssertionError("Progress fixture could not persist");
                    Thread.sleep(100);
                }
            }catch(Throwable error){failure.set(error);}
        },"qa-unrelated-download-progress");
        burst.start();
        try{
            waitFor(()->service.playbackUri().startsWith("content://")&&serviceEngine().getDuration()>50000,"Download handoff while another transfer reports progress");
            long delay=SystemClock.elapsedRealtime()-started.get();boolean whileProgressContinues=burst.isAlive();
            report.put("concurrentProgressBurst",new JSONObject().put("durationMs",durationMs).put("updateIntervalMs",100).put("updatesAtHandoff",updates.get()).put("handoffDelayMs",delay).put("handoffDuringBurst",whileProgressContinues));
            check(whileProgressContinues&&delay<2500&&updates.get()>=2,"Completed-song handoff is not starved by unrelated download progress");
        }finally{burst.join(6000);}
        if(failure.get()!=null)throw new AssertionError("Unrelated progress fixture failed",failure.get());
    }
    private long playCount()throws Exception{
        JSONArray rows=new JSONArray(context.getSharedPreferences("slasher_music_v1",0).getString("history","[]"));
        long count=0;for(int i=0;i<rows.length();i++)count+=rows.optJSONObject(i).optLong("playCount");return count;
    }
    private void queue(String uri,boolean autoplay)throws Exception{
        JSONObject track=new JSONObject().put("uri",uri).put("title","Maré de teste").put("artist","Slasher QA").put("mime","audio/*");
        Intent intent=new Intent(context,PlaybackService.class).setAction(PlaybackService.ACTION_QUEUE).setData(Uri.parse(uri)).putExtra("accountScope","guest").putExtra("autoplay",autoplay).putExtra("queue",new JSONArray().put(track).toString());
        main(()->context.startForegroundService(intent));
        waitFor(()->PlaybackService.nowPlaying().optString("uri").equals(uri),"Queue selected");
    }
    private void fixtureStream(boolean autoplay)throws Exception{
        // Only the provider-resolution boundary is substituted. Native engine, service, session,
        // download listener, decoder, audio focus and source handoff remain production code.
        Future<?> task=(Future<?>)field("streamTask");if(task!=null)task.cancel(true);
        set("sourceGeneration",(Integer)field("sourceGeneration")+1);set("pendingOnline",false);
        main(()->{service.observe(snapshot->{});PlaybackEngine engine=serviceEngine();engine.beginResolving(0,autoplay);engine.setResolvedAudioSource(arguments.getString("streamUrl"),java.util.Collections.emptyMap());});
        waitFor(()->serviceEngine().getDuration()>50000,"Original streaming fixture decoded");
        if(autoplay)waitFor(()->serviceEngine().isPlaying(),"Fixture is playing");
    }
    private PlaybackEngine serviceEngine(){try{return (PlaybackEngine)field("engine");}catch(Exception e){throw new RuntimeException(e);}}
    private void shell(String command,File save)throws Exception{
        try(ParcelFileDescriptor descriptor=getUiAutomation().executeShellCommand(command);java.io.InputStream input=new ParcelFileDescriptor.AutoCloseInputStream(descriptor)){
            if(save!=null)try(java.io.FileOutputStream output=new java.io.FileOutputStream(save)){byte[] buffer=new byte[8192];int count;while((count=input.read(buffer))!=-1)output.write(buffer,0,count);}
            else while(input.read()!=-1){}
        }
    }
    private void screenshot(String command,String name,File directory)throws Exception{
        shell(command,null);
        if(command.contains("expand-settings"))waitFor(()->{
            android.view.accessibility.AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
            if(root==null)return false;
            try{return "com.android.systemui".contentEquals(root.getPackageName());}finally{root.recycle();}
        },"System media panel becomes the active window");
        Thread.sleep(1000);android.graphics.Bitmap bitmap=getUiAutomation().takeScreenshot();
        if(bitmap==null)throw new AssertionError("System screenshot unavailable");
        try(java.io.FileOutputStream output=new java.io.FileOutputStream(new File(directory,name))){bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output);}finally{bitmap.recycle();}
    }
    @Override public void onStart(){
        JSONObject report=new JSONObject();Bundle result=new Bundle();
        try{
            context=getTargetContext();
            check("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE),"Disposable emulator only");
            // This AVD is created/owned by this runner; repeat runs start from empty QA music data.
            File[] preferences=new File(context.getDataDir(),"shared_prefs").listFiles();
            if(preferences!=null)for(File file:preferences){String name=file.getName();if(name.endsWith(".xml")&&(name.startsWith("slasher_music_")||name.startsWith("slasher_listening_")))context.getSharedPreferences(name.substring(0,name.length()-4),0).edit().clear().commit();}
            context.getSharedPreferences("slasher_v1",0).edit().putString("settings","{\"automaticLyrics\":false}").commit();records(null,"","");
            JSONObject track=new JSONObject().put("uri",A).put("title","Maré de teste").put("artist","Slasher QA");MusicRepository repository=new MusicRepository(context,"guest");repository.registerOnlineTrack(track);
            String list=repository.createCollection("playlist","Offline handoff QA").optString("id");repository.addToCollection(list,A);
            Intent player=new Intent(context,PlayerActivity.class).setData(Uri.parse(A)).putExtra("title","Maré de teste").putExtra("mime","audio/*").putExtra("autoplay",false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivitySync(player);main(()->context.bindService(new Intent(context,PlaybackService.class),connection,Context.BIND_AUTO_CREATE));
            waitFor(()->service!=null,"Music service bound");fixtureStream(true);
            waitFor(()->serviceEngine().getPosition()>5500,"Real audible fixture time");
            MediaController controls=controller();controls.getTransportControls().pause();waitFor(()->!serviceEngine().wantsPlayback(),"Pause via session");
            main(()->{service.setSpeed(1.5f);service.toggleRepeat();service.toggleShuffle();service.seek(12000);});Thread.sleep(500);
            long before=playCount();records("converting",A,"player-audio-01.mp3");Thread.sleep(700);
            check(service.playbackUri().equals(A),"Unfinished conversion keeps the stream");
            completedDuringProgressBurst(report);Thread.sleep(300);
            handoffPosition=serviceEngine().getPosition();
            check(Math.abs(handoffPosition-12000)<750,"Paused handoff preserves playback position");check(!serviceEngine().wantsPlayback()&&!serviceEngine().isPlaying(),"Paused handoff never starts audio");
            check(serviceEngine().getSpeed()==1.5f&&(Boolean)field("repeat")&&(Boolean)field("shuffle"),"Handoff preserves speed repeat and shuffle");
            check(PlaybackService.nowPlaying().optString("uri").equals(A)&&PlaybackService.nowPlaying().optBoolean("downloaded"),"Downloaded decoder keeps canonical now-playing identity");
            check(repository.playbackContext(list,A).optJSONArray("queue").length()==1,"Playlist membership survives download");
            check(playCount()==before,"Source handoff never adds a history play");
            controls.getTransportControls().play();waitFor(()->serviceEngine().isPlaying(),"Resume local playback");Thread.sleep(2000);
            check(playCount()==before,"Resume after handoff keeps one history play");
            controls.getTransportControls().pause();Thread.sleep(500);
            JSONObject capsule=new ListeningHistory(context,"guest").state().optJSONObject("currentSummary");
            check(capsule.optLong("plays")==1&&capsule.optLong("listenedMs")>=6000&&capsule.optLong("listenedMs")<12000,"Monthly capsule keeps one audible listen across source handoff");
            report.put("capsuleAfterHandoff",capsule);records(null,"","");
            queue(A,true); // Same-queue shortcut would retain the decoder; use retry to check fresh selection.
            main(()->service.retry());fixtureStream(false);
            check(service.playbackUri().equals(A),"Removed download allows streaming again with same playlist identity");
            queue(B,true);fixtureStream(true);main(()->service.seek(18000));Thread.sleep(500);long playingBefore=serviceEngine().getPosition();
            records("completed",B,"player-audio-02.mp3");waitFor(()->service.playbackUri().endsWith("player-audio-02.mp3")&&serviceEngine().isPlaying(),"Playing download handoff");
            int playingAfter=serviceEngine().getPosition();report.put("playingHandoffStartMs",playingBefore).put("playingHandoffEndMs",playingAfter);
            check(Math.abs(playingAfter-playingBefore)<2000,"Playing handoff resumes at the current position");
            waitFor(()->controller().getMetadata().getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)!=null,"Embedded cover in media session");
            PlaybackState state=controls.getPlaybackState();
            check((state.getActions()&PlaybackState.ACTION_SEEK_TO)!=0&&(state.getActions()&PlaybackState.ACTION_SKIP_TO_PREVIOUS)!=0,"System controls expose scrubbing and restart/previous");
            check(state.getExtras().getBoolean("android.media.playback.ALWAYS_RESERVE_SPACE_FOR.ACTION_SKIP_TO_NEXT"),"Android 13+ reserves the next-button slot");
            check(state.getCustomActions().size()==2&&state.getCustomActions().get(0).getAction().equals("slasher.music.shuffle")&&state.getCustomActions().get(1).getAction().equals("slasher.music.repeat"),"System controls expose correctly ordered shuffle and repeat");
            MediaMetadata metadata=controls.getMetadata();check(metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)>50000&&metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE).equals("Slasher QA"),"Lock-screen metadata contains real duration and artist");
            StatusBarNotification[] notifications=context.getSystemService(NotificationManager.class).getActiveNotifications();Notification media=null;for(StatusBarNotification item:notifications)if(item.getNotification().extras.containsKey(Notification.EXTRA_MEDIA_SESSION))media=item.getNotification();
            check(media!=null&&Notification.CATEGORY_TRANSPORT.equals(media.category)&&media.actions.length==5&&media.getLargeIcon()!=null,"Posted notification has session artwork and five media actions");
            controls.getTransportControls().sendCustomAction("slasher.music.shuffle",null);Thread.sleep(300);check((Boolean)field("shuffle"),"Shuffle notification command reaches live queue");
            main(()->service.retry());waitFor(()->service.playbackUri().endsWith("player-audio-02.mp3")&&serviceEngine().isPlaying(),"Fresh play prefers downloaded source");
            check(PlaybackService.nowPlaying().optBoolean("downloaded")&&!PlaybackService.nowPlaying().optBoolean("requiresNetwork"),"Fresh canonical playback selects the completed local download");
            waitFor(()->controller().getMetadata().getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)!=null,"Offline retry cover ready");
            File evidence=context.getExternalFilesDir("qa");evidence.mkdirs();
            shell("dumpsys media_session",new File(evidence,"media-session.txt"));shell("dumpsys notification --noredact",new File(evidence,"notification.txt"));
            screenshot("cmd statusbar collapse","native-player.png",evidence);
            screenshot("cmd statusbar expand-settings","quick-settings.png",evidence);
            check(new File(evidence,"quick-settings.png").length()>0,"Captured real Android system media panel");
            report.put("result","PASS").put("handoffPositionMs",handoffPosition).put("androidApi",Build.VERSION.SDK_INT);
        }catch(Throwable failure){try{report.put("result","FAIL").put("error",failure.toString());}catch(Exception ignored){}android.util.Log.e("SlasherQA","Native preference regression",failure);}
        try{report.put("checks",checks).put("nowPlaying",PlaybackService.nowPlaying()).put("scope","Real API34 emulator/decoder/session/notification. Original synthesized loopback stream replaces provider resolution only; no Samsung-device rendering claim.");}catch(Exception ignored){}
        result.putString("report",report.toString());finish("PASS".equals(report.optString("result"))?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
}
