// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import androidx.media3.session.MediaLibraryService;
import androidx.media3.session.MediaLibraryService.MediaLibrarySession;
import androidx.media3.session.MediaSession;
import androidx.media3.common.Player;
import androidx.media3.common.MediaItem;
import androidx.media3.common.C;
import com.google.common.util.concurrent.*;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.CancellationException;
import org.json.JSONArray;
import org.json.JSONObject;

/** The one music player. Activities observe it; Android owns its foreground lifetime. */
@OptIn(markerClass = UnstableApi.class)
public final class PlaybackService extends MediaLibraryService implements PlaybackEngine.Listener {
    public static final String ACTION_QUEUE="com.slasher.app.music.QUEUE";
    public static final String ACTION_PLAY="com.slasher.app.music.PLAY";
    public static final String ACTION_PAUSE="com.slasher.app.music.PAUSE";
    public static final String ACTION_TOGGLE="com.slasher.app.music.TOGGLE";
    public static final String ACTION_NEXT="com.slasher.app.music.NEXT";
    public static final String ACTION_PREVIOUS="com.slasher.app.music.PREVIOUS";
    public static final String ACTION_STOP="com.slasher.app.music.STOP";
    private static final String ACTION_SHUFFLE="com.slasher.app.music.SHUFFLE",ACTION_REPEAT="com.slasher.app.music.REPEAT";
    public static final String EXTRA_ATTACH="attachExisting";
    private static final String CHANNEL="slasher_music_playback";
    private static final int NOTIFICATION_ID=0x534C10;
    private static final String REPEAT_ACTION="slasher.music.repeat";
    private static final String STOP_ACTION="slasher.music.stop";
    private static final String SHUFFLE_ACTION="slasher.music.shuffle";
    private static volatile PlaybackService live;
    private long playbackIntentRevision;
    private static volatile String cachedNowPlaying="{}";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService work=Executors.newSingleThreadExecutor();
    private final ExecutorService streamWork=Executors.newFixedThreadPool(2);
    private final ExecutorService currentSourceWork=Executors.newSingleThreadExecutor();
    private final ExecutorService radioWork=Executors.newSingleThreadExecutor();
    private final ExecutorService historyWork=Executors.newSingleThreadExecutor();
    private final Set<Observer> observers=Collections.newSetFromMap(new WeakHashMap<>());
    private final ArrayList<Track> tracks=new ArrayList<>();
    private final ArrayList<Integer> order=new ArrayList<>();
    private final LocalBinder binder=new LocalBinder();
    private PlaybackEngine engine;
    private MediaLibrarySession session;
    private NativeSessionPlayer sessionPlayer;
    private String buttonState="";
    private final ExecutorService libraryWork=Executors.newSingleThreadExecutor();
    private QueueSnapshot savedQueue=new QueueSnapshot(new JSONObject());
    private JSONArray sessionWindow=new JSONArray();
    private NotificationManager notifications;
    private Future<?> metadataTask,streamTask,radioTask;
    private volatile long radioRevision;
    private volatile int sourceGeneration;
    private volatile boolean destroyed;
    private int cursor,recordedGeneration=-1;
    private boolean repeat,shuffle,foreground,stopping;
    private String title="Slasher",artist="",album="",error;
    private Bitmap artwork,notificationArtwork;
    private long lastSaved;
    private String queueScope="guest";
    private String fullQueueId="",activeEntryId="";private int queueEditGeneration;
    private AudibleListeningClock listeningClock;
    private PowerManager.WakeLock resolvingWakeLock;
    private boolean pendingOnline;
    private String playbackUri="";
    private SharedPreferences downloadPreferences,mediaIndexPreferences;
    private final java.util.concurrent.atomic.AtomicBoolean downloadCheckScheduled=new java.util.concurrent.atomic.AtomicBoolean();
    private final Runnable downloadChanged=()->{downloadCheckScheduled.set(false);checkDownloadedSource();};
    private final SharedPreferences.OnSharedPreferenceChangeListener downloadListener=(preferences,key)->{
        // Progress for a different download must not move an already scheduled completion check.
        if(("downloads".equals(key)||"revision".equals(key))&&downloadCheckScheduled.compareAndSet(false,true))main.postDelayed(downloadChanged,250);
    };

    private SleepTimerController sleepTimer;private String sleepEntryId="";
    private CrossfadeCoordinator crossfade;private AudioSettings audioSettings;private PlaybackEngine secondary;
    private SharedPreferences audioPreferences;private java.util.concurrent.Future<?> preloadTask;private int fadeGeneration;private long fadeWallOffset;
    private String fadeAttemptEntry="",fadeNextUri="";private JSONObject fadeNext;private ArtworkStore.Metadata fadeArtwork;
    private final SharedPreferences.OnSharedPreferenceChangeListener audioListener=(prefs,key)->main.post(this::applyAudioSettings);

    public interface Observer { void onMusicChanged(Snapshot snapshot); }
    public final class LocalBinder extends Binder { public PlaybackService getService(){return PlaybackService.this;} }
    private static final class Track {
        final String uri;
        final boolean online;
        String title,mime,artist,album,artworkUrl,thumbnailPath;
        final JSONObject genreMetadata = new JSONObject();
        String artistId;
        long durationMs;
        Track(String uri,String title,String mime){this(reference(uri,title,mime));}
        Track(JSONObject row){
            uri=row.optString("uri");online=OnlineTrack.isOnlineUri(uri);
            JSONObject metadata=online?OnlineTrack.clean(row):row;
            title=clean(metadata.optString("title"),300);mime=clean(metadata.optString("mime"),128);
            artist=clean(metadata.optString("artist"),160);album=clean(metadata.optString("album"),160);
            durationMs=Math.min(Integer.MAX_VALUE,Math.max(0,metadata.optLong("durationMs")));
            artworkUrl=online?ArtworkStore.checkedArtworkUrl(metadata.optString("artworkUrl")):"";
            thumbnailPath=online?metadata.optString("thumbnailPath"):"";
            artistId=metadata.optString("artistId");
            GenreMetadata.copy(metadata, genreMetadata);
        }
        private static JSONObject reference(String uri,String title,String mime){JSONObject out=new JSONObject();put(out,"uri",uri);put(out,"title",title);put(out,"mime",mime);return out;}
        void resolved(OnlineAudioResolver.Result value){
            if(!value.title.isEmpty())title=clean(value.title,300);if(!value.artist.isEmpty())artist=clean(value.artist,160);
            album=clean(value.album,160);mime=value.mime;durationMs=Math.min(Integer.MAX_VALUE,Math.max(0,value.durationMs));artworkUrl=ArtworkStore.checkedArtworkUrl(value.artworkUrl);
            JSONObject source = OnlineTrack.clean(Jsons.of("uri", uri, "uploaderUrl", value.uploaderUrl,
                    "genreTags", value.genreTags));
            if (source.has("artistId")) artistId = source.optString("artistId");
            GenreMetadata.copy(source, genreMetadata);
        }
        JSONObject json(){JSONObject out=new JSONObject();put(out,"uri",uri);put(out,"title",title);put(out,"mime",mime);put(out,"artist",artist);put(out,"album",album);put(out,"durationMs",durationMs);if(online){put(out,"source","youtube");put(out,"remote",true);put(out,"requiresNetwork",true);put(out,"artworkUrl",artworkUrl);put(out,"thumbnailPath",thumbnailPath);}if(!artistId.isEmpty())put(out,"artistId",artistId);GenreMetadata.copy(genreMetadata,out);return out;}
    }
    public static final class Snapshot {
        public final PlaybackEngine engine;
        public final JSONArray queue;
        public final int[] order;
        public final int cursor;
        public final boolean repeat,shuffle,stopped,originForbidden;
        public final String title,artist,album,error,playbackUri;
        public final Bitmap artwork;
        Snapshot(PlaybackSnapshot value){engine=value.engine;queue=value.queue;order=value.order;cursor=value.cursor;repeat=value.repeat;shuffle=value.shuffle;stopped=value.stopped;originForbidden=value.originForbidden;title=value.title;artist=value.artist;album=value.album;error=value.error;playbackUri=value.playbackUri;artwork=value.artwork;}
        Snapshot(PlaybackService service){
            engine=service.engine;queue=service.queueJson();order=new int[service.order.size()];for(int i=0;i<order.length;i++)order[i]=service.order.get(i);
            cursor=service.cursor;repeat=service.repeat;shuffle=service.shuffle;stopped=service.stopping;originForbidden=engine.isOriginForbidden();title=service.title;artist=service.artist;album=service.album;error=service.error;artwork=service.artwork;playbackUri=service.playbackUri;
        }
    }
    public static JSONObject nowPlaying(){return DownloadRepository.object(cachedNowPlaying);}
    public static boolean isRunning(){return live!=null&&!live.destroyed&&!live.stopping;}
    /** Called from the archive worker: stop output and drain old position/listening writes first. */
    static void prepareForArchiveRestore(String scope)throws java.io.IOException {
        PlaybackService service=live;if(service==null)return;
        if(Looper.myLooper()==service.main.getLooper())throw new IllegalStateException("Restore must run on a worker.");
        java.util.concurrent.FutureTask<Void> stop=new java.util.concurrent.FutureTask<>(()->{if(live==service){if(!scope.equals(service.queueScope))throw new IllegalStateException("A conta mudou.");service.stopMusic();}return null;});
        service.main.post(stop);
        try{stop.get(10,java.util.concurrent.TimeUnit.SECONDS);try{service.historyWork.submit(()->{}).get(10,java.util.concurrent.TimeUnit.SECONDS);}catch(java.util.concurrent.RejectedExecutionException closing){if(!service.historyWork.awaitTermination(10,java.util.concurrent.TimeUnit.SECONDS))throw new java.util.concurrent.TimeoutException();}}
        catch(Exception failed){if(failed instanceof InterruptedException)Thread.currentThread().interrupt();throw new java.io.IOException("Não foi possível pausar a reprodução antes de restaurar.",failed);}
    }
    /** Account changes stop the existing service without starting a new foreground notification. */
    public static void stopExisting(Context context){PlaybackService service=live;if(service==null)return;if(Looper.myLooper()==service.main.getLooper())service.stopMusic();else service.main.post(service::stopMusic);}
    public static void pauseExisting(Context context){PlaybackService service=live;if(service!=null)service.main.post(()->{if(!service.destroyed&&service.engine!=null){service.pausePlayback();}});}
    static Runnable pauseForRecap(String scope){
        PlaybackService service=live;
        if(service==null||!service.sessionActive()||!scope.equals(service.queueScope)||!service.engine.wantsPlayback())return ()->{};
        service.cancelFade();
        service.pausePlayback();
        long revision=service.playbackIntentRevision;
        int generation=service.sourceGeneration;
        return ()->{
            if(service.sessionActive()&&scope.equals(service.queueScope)&&revision==service.playbackIntentRevision
                    &&generation==service.sourceGeneration)service.requestPlay();
        };
    }
    public static void command(Context context,String action){
        if(!(ACTION_PLAY.equals(action)||ACTION_PAUSE.equals(action)||ACTION_TOGGLE.equals(action)||ACTION_NEXT.equals(action)||ACTION_PREVIOUS.equals(action)||ACTION_STOP.equals(action)))return;
        context.startForegroundService(authorize(context,new Intent(context,PlaybackService.class).setAction(action).putExtra("accountScope",AccountStore.scope(context))));
    }
    public static Intent openIntent(Context context){
        JSONObject now=nowPlaying();String uri=now.optString("uri"),scope=now.optString("scope");
        if(uri.isEmpty())return new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return new Intent(context,PlayerActivity.class).setData(Uri.parse(uri)).setAction("com.slasher.app.music.OPEN."+scope).putExtra("accountScope",scope).putExtra(EXTRA_ATTACH,true).putExtra("mime","audio/mpeg")
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    @Override public void onCreate(){
        super.onCreate();queueScope=AccountStore.scope(this);live=this;engine=new PlaybackEngine(this,this,true,true);
        notifications=getSystemService(NotificationManager.class);
        if(notifications!=null){NotificationChannel channel=new NotificationChannel(CHANNEL,"Reprodução de música",NotificationManager.IMPORTANCE_LOW);channel.setDescription("Controles da música em reprodução, inclusive na tela bloqueada");channel.setSound(null,null);channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);notifications.createNotificationChannel(channel);}
        sessionPlayer=new NativeSessionPlayer(this,engine);
        session=new MediaLibrarySession.Builder(this,sessionPlayer,new PlaybackLibrarySession(this,libraryWork,queueScope)).build();
        addSession(session);
        restoreFromStore(false);
        downloadPreferences=getSharedPreferences("slasher_v1",MODE_PRIVATE);downloadPreferences.registerOnSharedPreferenceChangeListener(downloadListener);mediaIndexPreferences=getSharedPreferences("slasher_media_index_v1",MODE_PRIVATE);mediaIndexPreferences.registerOnSharedPreferenceChangeListener(downloadListener);
        sleepTimer=new SleepTimerController(SystemClock::elapsedRealtime,this::expireSleepTimer);setupAudio();main.post(ticker);
    }
    @Override public IBinder onBind(Intent intent){return intent!=null&&intent.getAction()!=null?super.onBind(intent):binder;}
    @Override public boolean onUnbind(Intent intent){if(intent==null||intent.getAction()==null){observers.clear();return false;}return super.onUnbind(intent);}
    public void observe(Observer observer){if(observer==null||destroyed)return;observers.add(observer);observer.onMusicChanged(new Snapshot(this));}
    public void removeObserver(Observer observer){observers.remove(observer);}
    public String playbackUri(){return playbackUri;}

    @Override public MediaLibrarySession onGetSession(MediaSession.ControllerInfo controller){return sessionActive()?session:null;}
    @Override public void onUpdateNotification(MediaSession mediaSession,boolean startInForegroundRequired){
        if(destroyed||stopping)return;if(startInForegroundRequired)promote();else if(current()!=null&&notifications!=null)notifications.notify(NOTIFICATION_ID,notification());
    }
    @Override public void onTaskRemoved(Intent rootIntent){if(engine==null||!engine.wantsPlayback())stopMusic();}
    boolean sessionActive(){return !destroyed&&!stopping&&queueScope.equals(AccountStore.scope(this));}
    static Intent authorize(Context context,Intent intent){
        synchronized(PlaybackService.class){SharedPreferences prefs=context.getSharedPreferences("slasher_service_auth",MODE_PRIVATE);String nonce=prefs.getString("commandNonce","");if(nonce.isEmpty()){nonce=java.util.UUID.randomUUID().toString()+java.util.UUID.randomUUID();if(!prefs.edit().putString("commandNonce",nonce).commit())throw new IllegalStateException("Não foi possível autorizar o controle de reprodução.");}return intent.putExtra("slasherCommandNonce",nonce);}
    }
    private boolean authorized(Intent intent){String nonce=getSharedPreferences("slasher_service_auth",MODE_PRIVATE).getString("commandNonce","");return intent!=null&&!nonce.isEmpty()&&nonce.equals(intent.getStringExtra("slasherCommandNonce"));}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(stopping){stopSelf(startId);return START_NOT_STICKY;}
        String action=intent==null?"":intent.getAction();
        if(action==null||!action.startsWith("com.slasher.app.music."))return super.onStartCommand(intent,flags,startId);
        if(!authorized(intent)){if(!foreground&&tracks.isEmpty())stopSelf(startId);return START_NOT_STICKY;}
        promote();String incomingScope=intent.getStringExtra("accountScope");if(incomingScope!=null&&!incomingScope.equals(AccountStore.scope(this))){if(tracks.isEmpty()||!sessionActive())stopMusic();return START_NOT_STICKY;}
        if(ACTION_STOP.equals(action)){stopMusic();return START_NOT_STICKY;}
        if(ACTION_QUEUE.equals(action)){if(intent.getBooleanExtra(EXTRA_ATTACH,false)&&!tracks.isEmpty())publish(true);else initialize(intent);}
        else if(tracks.isEmpty())restoreFromStore(ACTION_PLAY.equals(action)||ACTION_TOGGLE.equals(action));
        else if(ACTION_PLAY.equals(action))requestPlay();else if(ACTION_PAUSE.equals(action))pausePlayback();else if(ACTION_TOGGLE.equals(action))toggle();else if(ACTION_NEXT.equals(action))next();else if(ACTION_PREVIOUS.equals(action))previous();else if(ACTION_SHUFFLE.equals(action))toggleShuffle();else if(ACTION_REPEAT.equals(action))toggleRepeat();
        return START_NOT_STICKY;
    }
    private void initialize(Intent intent){
        final String scope=intent.getStringExtra("accountScope")==null?AccountStore.scope(this):intent.getStringExtra("accountScope");if(!scope.equals(AccountStore.scope(this)))return;
        cancelRadio();
        final int token=++queueEditGeneration;final Intent request=new Intent(intent);
        libraryWork.execute(()->{try{ensureQueueImported(scope);QueueStore queues=new QueueStore(this,scope);QueueSnapshot saved=queues.current();String id=request.getStringExtra("queueId");
            if(id==null||id.isEmpty()||!id.equals(saved.queueId)){
                JSONArray input=Jsons.array(request.getStringExtra("queue"));if(input.length()==0)input.put(Jsons.of("uri",request.getDataString(),"title",request.getStringExtra("title"),"mime",request.getStringExtra("mime")));
                JSONArray logical=new JSONArray();String selected="";for(int i=0;i<input.length();i++){JSONObject row=input.optJSONObject(i);if(row==null||!validUri(row.optString("uri")))continue;JSONObject item=canonicalInput(row);logical.put(item);if(row.optString("uri").equals(request.getDataString()))selected=TrackKeys.canonical(item);}
                saved=queues.replace(logical,selected);queues.edit(Jsons.of("action","position","positionMs",Math.max(0,request.getIntExtra("position",0))));saved=queues.current();
            }
            postQueue(scope,token,saved,queues.window(saved.queueId,Math.max(0,saved.globalIndex-20),50),request.getBooleanExtra("autoplay",true),true);
        }catch(Exception failed){queueFailure(scope,token,"Não foi possível preparar esta fila.");}});
    }
    private JSONObject canonicalInput(JSONObject row){
        JSONObject item=Jsons.copy(row);String uri=row.optString("uri");
        if(uri.startsWith("content://")){com.slasher.app.data.MediaFileRow known=com.slasher.app.data.DeviceDatabase.open(this).deviceDao().mediaByUri(uri);if(known==null){JSONObject indexed=new MediaFileStore(this).index(Uri.parse(uri));for(java.util.Iterator<String> keys=indexed.keys();keys.hasNext();){String key=keys.next();if(!item.has(key)||"trackKey".equals(key))Jsons.put(item,key,indexed.opt(key));}}else Jsons.put(item,"trackKey",known.trackKey);}
        return TrackKeys.portable(item);
    }
    void ensureQueueImported(String scope){
        if(!LegacyMigration.ensureImported(this,scope).complete)throw new IllegalStateException("A biblioteca está sendo recuperada.");OperationStore operations=new OperationStore(this,scope);
        operations.db.runInTransaction(()->{if(!operations.setting("legacyQueueImported","").isEmpty())return;QueueStore queues=new QueueStore(this,scope);if(queues.current().total==0){JSONObject last=Jsons.object(operations.setting("legacyLast","{}"));JSONArray rows=last.optJSONArray("queue");if(rows!=null&&rows.length()>0){JSONArray tracks=new JSONArray();String selected="";for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row==null)continue;try{JSONObject clean=canonicalInput(row);tracks.put(clean);if(row.optString("uri").equals(last.optString("uri")))selected=TrackKeys.canonical(clean);}catch(Exception unreadable){JSONObject reference=Jsons.of("uri",row.optString("uri"),"title",row.optString("title","Música indisponível"),"missing",true);try{tracks.put(TrackKeys.portable(reference));}catch(Exception invalid){}}}if(tracks.length()>0){queues.replace(tracks,selected);queues.edit(Jsons.of("action","position","positionMs",Math.max(0,last.optLong("position"))));queues.edit(Jsons.of("action","repeat","repeatMode",last.optBoolean("repeat")?"one":"off"));queues.edit(Jsons.of("action","speed","speed",last.optDouble("speed",1d)));}}}operations.setSetting("legacyQueueImported","1");});
    }
    private void restoreFromStore(boolean autoplay){cancelRadio();final String scope=queueScope;final int token=++queueEditGeneration;libraryWork.execute(()->{try{ensureQueueImported(scope);QueueStore queues=new QueueStore(this,scope);QueueSnapshot saved=queues.current();postQueue(scope,token,saved,queues.window(saved.queueId,Math.max(0,saved.globalIndex-20),50),autoplay,false);}catch(Exception failed){queueFailure(scope,token,"Não foi possível recuperar a fila salva.");}});}
    private void queueFailure(String scope,int token,String message){main.post(()->{if(token!=queueEditGeneration||!sessionActive()||!scope.equals(queueScope))return;error=message;engine.pause();publish(true);});}
    private void postQueue(String scope,int token,QueueSnapshot saved,JSONArray window,boolean autoplay,boolean force){main.post(()->{
        if(token!=queueEditGeneration||!sessionActive()||!scope.equals(queueScope))return;
        JSONObject selected=null;for(int i=0;i<window.length();i++){JSONObject row=window.optJSONObject(i);if(saved.currentEntryId.equals(row.optString("entryId")))selected=row;}
        if(sleepTimer!=null&&sleepTimer.endOfSong()&&!sleepEntryId.equals(saved.currentEntryId))sleepTimer.cancel();savedQueue=saved;sessionWindow=window;fullQueueId=saved.queueId;boolean keep=activeEntryId.equals(saved.currentEntryId)&&current()!=null;activeEntryId=saved.currentEntryId;
        if(selected==null){tracks.clear();order.clear();sessionPlayer.queue(saved,window);updateCached();updateSessionExtras();return;}
        String uri=selected.optString("uri");if(uri.isEmpty()){uri="content://"+getPackageName()+".files/missing-"+Jsons.digest(saved.currentTrackKey)+".mp3";Jsons.put(selected,"uri",uri);}
        tracks.clear();order.clear();cursor=0;for(int i=0;i<window.length();i++){JSONObject row=window.optJSONObject(i);if(row.optString("uri").isEmpty())continue;try{Track item=new Track(row);tracks.add(item);order.add(tracks.size()-1);if(saved.currentEntryId.equals(row.optString("entryId")))cursor=tracks.size()-1;}catch(Exception invalid){}}
        repeat=!"off".equals(saved.repeatMode);shuffle=saved.shuffle;sessionPlayer.queue(saved,window);engine.setLooping(false);engine.setSpeed(saved.speed);
        if(keep&&!force){publish(true);return;}
        if(keep&&autoplay&&saved.positionMs==0&&engine.getState()==PlaybackEngine.State.ENDED&&engine.prepared()){
            beginListen(current());
            engine.seekTo(0);
            engine.play();
            sessionPlayer.notifyTrackRestart();
            publish(true);
            return;
        }
        Track track=current();if(track==null)return;engine.setLogicalTrack(Jsons.put(track.json(),"trackKey",saved.currentTrackKey));
        if(autoplay)load((int)Math.min(Integer.MAX_VALUE,saved.positionMs),true);
        else{flushListening();listeningClock=null;title=track.title;artist=track.artist;album=track.album;playbackUri=track.uri;engine.restorePaused((int)Math.min(Integer.MAX_VALUE,saved.positionMs));publish(true);}
    });}
    void controllerItems(java.util.List<MediaItem> items,int index,long position){
        if(!sessionActive()||items.isEmpty()||items.size()>200)return;MediaItem selected=items.get(Math.max(0,Math.min(items.size()-1,index<0?0:index)));Bundle extras=selected.mediaMetadata.extras;String entry=extras==null?"":extras.getString("entryId","");if(!entry.isEmpty()){selectEntry(entry,position==C.TIME_UNSET?0:position);return;}
        final String scope=queueScope;final int token=++queueEditGeneration;libraryWork.execute(()->{try{String kind=extras==null?"":extras.getString("kind","");JSONArray tracks=new JSONArray();LibraryStore library=new LibraryStore(this,scope);
            if(kind.startsWith("collection:")||"favorites".equals(kind)){for(int offset=0;;){JSONObject page=library.page(kind,"","title",offset,200);JSONArray rows=page.optJSONArray("items");for(int i=0;i<rows.length();i++)tracks.put(rows.optJSONObject(i));offset=page.optInt("nextOffset",-1);if(offset<0)break;}}
            else for(MediaItem item:items){JSONObject track=library.track(item.mediaId);if(track==null)throw new IllegalArgumentException();tracks.put(track);}
            QueueStore queues=new QueueStore(this,scope);QueueSnapshot saved=queues.replace(tracks,selected.mediaId);if(position!=C.TIME_UNSET)queues.edit(Jsons.of("action","position","positionMs",Math.max(0,position)));saved=queues.current();postQueue(scope,token,saved,queues.window(saved.queueId,Math.max(0,saved.globalIndex-20),50),true,true);
        }catch(Exception failed){queueFailure(scope,token,"Esta música não está mais na biblioteca.");}});
    }
    void clientCommand(String name,JSONObject args){if(!sessionActive())return;switch(name){case "play":requestPlay();break;case "pause":pausePlayback();break;case "toggle":toggle();break;case "next":next();break;case "previous":previous();break;case "seek":seek(args.optInt("positionMs"));break;case "stop":stopMusic();break;case "speed":setSpeed((float)args.optDouble("speed",1));break;case "repeat":setRepeatMode(args.optInt("repeatMode"));break;case "shuffle":setShuffleEnabled(args.optBoolean("enabled"));break;case "queueEdit":queueCommand(args,engine.wantsPlayback(),false);break;case "queueChanged":restoreFromStore(engine.wantsPlayback());break;case "retry":retry();break;case "toggleRepeat":toggleRepeat();break;case "toggleShuffle":toggleShuffle();break;case "sleepTimer":configureSleepTimer(args);break;case "audio":configureAudio(args);break;case "select":selectEntry(args.optString("entryId"),0);break;default:break;}}
    void selectEntry(String id,long position){queueCommand(Jsons.of("action","select","entryId",id,"positionMs",Math.max(0,position)),engine.wantsPlayback(),true);}
    private void queueCommand(JSONObject command,boolean autoplay,boolean force){
        playbackIntentRevision++;
        if (java.util.Set.of("next", "previous", "advance", "select", "add", "playNext", "remove", "clear", "move", "moveBy", "shuffle").contains(command.optString("action"))) {
            cancelRadio();
        }
        cancelFade();
        final String scope=queueScope,id=fullQueueId,entry=activeEntryId;final int token=++queueEditGeneration,at=engine.getPosition();
        libraryWork.execute(()->{try{QueueStore queues=new QueueStore(this,scope);QueueSnapshot before=queues.current();if(!id.isEmpty()&&!id.equals(before.queueId))return;if(entry.equals(before.currentEntryId))queues.edit(Jsons.of("action","position","positionMs",at));QueueSnapshot saved=queues.edit(command);if("select".equals(command.optString("action"))&&command.has("positionMs")){queues.edit(Jsons.of("action","position","positionMs",command.optLong("positionMs")));saved=queues.current();}postQueue(scope,token,saved,queues.window(saved.queueId,Math.max(0,saved.globalIndex-20),50),autoplay,force||"advance".equals(command.optString("action"))&&saved.positionMs==0);}catch(Exception failed){queueFailure(scope,token,"Não foi possível atualizar a fila.");}});
    }
    private static boolean validUri(String uri){return uri!=null&&uri.length()<=4096&&(OnlineTrack.isOnlineUri(uri)||("content".equals(Uri.parse(uri).getScheme())&&uri.startsWith("content://")&&uri.chars().noneMatch(c->c<=32||c==127)));}
    private Track current(){return tracks.isEmpty()||order.isEmpty()||cursor<0||cursor>=order.size()?null:tracks.get(order.get(cursor));}
    private JSONArray queueJson(){JSONArray array=new JSONArray();for(Track track:tracks)array.put(track.json());return array;}
    private void beginListen(Track track){
        flushListening();listeningClock=null;
        final String capturedScope=queueScope;
        final ListeningHistory listeningHistory=new ListeningHistory(this,capturedScope);
        // These flags are confined to historyWork; a failed durable write cannot consume the play start.
        final boolean[] qualified={false},counted={false};
        listeningClock=new AudibleListeningClock(delta->{
            JSONObject reference=track.json();ArtworkStore.enrich(this,reference);
            historyWork.execute(()->{
                qualified[0]|=delta.countPlay;
                boolean count=qualified[0]&&!counted[0];
                if(listeningHistory.record(reference,delta.wallStartMs,delta.durationMs,count)&&count)counted[0]=true;
            });
        });
    }
    private void cancelRadio() {
        radioRevision++;
        if (radioTask != null) radioTask.cancel(true);
        radioTask = null;
    }

    private void load(int position,boolean autoplay){
        cancelRadio();
        if(autoplay&&sleepTimer!=null&&sleepTimer.expired())sleepTimer.cancel();
        Track track=current();if(track==null)return;
        cancelFade();beginListen(track);
        final String capturedScope=queueScope;
        engine.setLogicalTrack(Jsons.put(track.json(),"trackKey",savedQueue.currentTrackKey));
        final int generation=++sourceGeneration;error=null;title=track.title.isEmpty()?"Música":track.title;artist=track.artist;album=track.album.isEmpty()?(track.online?"YouTube · Online":"Áudio local"):track.album;artwork=notificationArtwork=null;
        playbackUri=track.uri;
        if(metadataTask!=null)metadataTask.cancel(true);
        if(streamTask!=null)streamTask.cancel(true);
        pendingOnline=track.online;
        if(track.online){
            engine.beginResolving(position,autoplay);
            // Resolve only the current canonical reference. Expiring CDN URLs never enter queue/state storage.
            streamTask=currentSourceWork.submit(()->{
                if(!activeSource(generation))return;
                try{
                    MusicStart start=MusicStart.take(this,capturedScope,track.uri);
                    if(!activeSource(generation))return;
                    JSONObject downloaded=start.local;
                    if(downloaded!=null){main.post(()->{if(activeSource(generation)){
                        useDownloadedSource(downloaded,generation);
                        prepareRadio(track.json(),null,sourceGeneration);
                    }});return;}
                    OnlineAudioResolver.Result resolved=start.online;
                    if(!activeSource(generation))return;
                    main.post(()->{
                        if(!activeSource(generation))return;
                        track.resolved(resolved);title=track.title;artist=track.artist;album=track.album.isEmpty()?"YouTube · Online":track.album;
                        engine.setResolvedAudioSource(resolved.url,resolved.headers);
                        updateQueue();publish(true);
                        final JSONObject reference=track.json();
                        prepareRadio(reference,resolved,generation);
                        metadataTask=work.submit(()->{
                            if(!activeSource(generation))return;
                            new MusicRepository(this,capturedScope).registerOnlineTrack(reference);
                            if(!activeSource(generation))return;
                            ArtworkStore.Metadata metadata=ArtworkStore.readOnline(this,reference);
                            postArtwork(metadata,generation,true);
                        });
                    });
                }catch(CancellationException canceled){/* A replaced source cannot affect the new decoder. */}
                catch(Exception failure){
                    if(!activeSource(generation))return;
                    main.post(()->{if(activeSource(generation))engine.resolutionFailed(streamFailure(failure));});
                }
            });
            publish(true);return;
        }
        String trackKey = savedQueue.currentTrackKey;
        engine.beginResolving(position, autoplay);
        streamTask = currentSourceWork.submit(() -> {
            if (!activeSource(generation)) return;
            Uri localUri;
            try {
                localUri = resolveLocalTrackUri(track, trackKey);
            } catch (RuntimeException unavailable) {
                localUri = null;
            }
            Uri resolved = localUri;
            main.post(() -> {
                if (!activeSource(generation)) return;
                if (resolved == null) {
                    engine.resolutionFailed("Este arquivo não está mais disponível. O download pode ter sido movido ou excluído.");
                    return;
                }
                playbackUri = resolved.toString();
                engine.setResolvedLocalSource(resolved);
                metadataTask = work.submit(() -> {
                    if (activeSource(generation)) postArtwork(ArtworkStore.read(this, resolved), generation, false);
                });
                publish(true);
            });
        });
        publish(true);
    }

    // Called after handing the current source to the engine. Never wait for discovery to start audio.
    private void prepareRadio(JSONObject seed, OnlineAudioResolver.Result source, int generation){
        if(savedQueue.total!=1)return;
        String scope=queueScope,id=fullQueueId,entry=activeEntryId;
        cancelRadio();
        long revision = radioRevision;
        radioTask=radioWork.submit(()->{
            try {
                QueueStore queues=new QueueStore(this,scope);
                JSONArray search=queues.pendingRadio(id);
                if(search==null || !activeSource(generation) || revision!=radioRevision)return;
                JSONArray related=null;
                if(source!=null && source.related!=null){
                    try { related=MediaSearch.results("",source.related,false).optJSONArray("items"); }
                    catch(Exception ignored){ /* Local and search candidates remain available. */ }
                }
                DiscoveryRepository discovery=new DiscoveryRepository(this,scope);
                java.util.List<JSONObject> picks=discovery.searchRadio(seed,search,related,id);
                if(picks.isEmpty() && source!=null && activeSource(generation) && revision==radioRevision){
                    String artist=LyricsLookup.track(seed.optString("title"),seed.optString("artist"),"",0).artist;
                    if(!artist.isEmpty()){
                        JSONArray more=MediaSearch.searchYoutube(artist+" official audio").optJSONArray("items");
                        if(more!=null)for(int i=0;i<more.length();i++)search.put(more.optJSONObject(i));
                        picks=discovery.searchRadio(seed,search,related,id);
                    }
                }
                final java.util.List<JSONObject> ready=picks;
                main.post(()->{
                    if(revision!=radioRevision||!activeSource(generation)||!id.equals(fullQueueId)||!entry.equals(activeEntryId))return;
                    int token=queueEditGeneration;
                    libraryWork.execute(()->{
                        if(revision!=radioRevision||!activeSource(generation))return;
                        try {
                            QueueSnapshot saved=queues.finishRadio(id,entry,ready);
                            if(saved!=null)postQueue(scope,token,saved,queues.window(id,0,50),false,false);
                        } catch(RuntimeException unavailable){android.util.Log.w("Slasher","Radio queue unavailable");}
                    });
                });
            } catch(Exception unavailable){android.util.Log.w("Slasher","Radio suggestions unavailable");}
        });
    }

    private Uri resolveLocalTrackUri(Track track, String trackKey) {
        Uri uri = Uri.parse(track.uri);
        if (isUriAccessible(uri)) return uri;
        JSONObject alternative = new MediaFileStore(this).readable(trackKey);
        return alternative == null ? null : Uri.parse(alternative.optString("uri"));
    }

    private boolean isUriAccessible(Uri uri) {
        if (uri == null) return false;
        try (android.os.ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(uri, "r")) {
            return pfd != null;
        } catch (Exception e) {
            return false;
        }
    }
    private void configureSleepTimer(JSONObject args){
        if(sleepTimer==null)return;String kind=args.optString("kind","elapsed");
        if("cancel".equals(kind)){sleepTimer.cancel();sleepEntryId="";}
        else if("endOfSong".equals(kind)){cancelFade();sleepEntryId=activeEntryId;sleepTimer.start(0,true);}
        else{long duration=Math.max(250,Math.min(86400000L,args.optLong("durationMs",1800000)));sleepEntryId="";sleepTimer.start(SystemClock.elapsedRealtime()+duration,false);}
        publish(true);
    }
    private void expireSleepTimer(){++queueEditGeneration;pausePlayback();savePosition();}
    private JSONObject sleepTimerState(){return sleepTimer==null?Jsons.of("active",false):Jsons.of("active",sleepTimer.active(),"expired",sleepTimer.expired(),"kind",sleepTimer.expired()?"expired":sleepTimer.endOfSong()?"endOfSong":sleepTimer.active()?"elapsed":"none","remainingMs",sleepTimer.remainingMs());}
    private void setupAudio(){
        audioSettings=new AudioSettings(this);
        crossfade=new CrossfadeCoordinator(new CrossfadeCoordinator.Sink(){
            public void startIncoming(){if(secondary!=null)secondary.play();}
            public void volumes(float outgoing,float incoming){boolean swapped=crossfade!=null&&crossfade.switched();if(engine!=null)engine.setVolume(swapped&&crossfade.active()?incoming:outgoing);if(secondary!=null)secondary.setVolume(swapped?outgoing:incoming);}
            public void handoff(){handoffFade();}
            public void stopSecondary(){releaseSecondary();if(listeningClock!=null&&engine!=null)listeningClock.resetAnchor(SystemClock.elapsedRealtime(),System.currentTimeMillis(),engine.isAudiblePlayback(),engine.getPosition());}
            public void pauseBoth(){if(secondary!=null)secondary.pause();if(engine!=null)engine.pause();}
            public void credit(boolean incoming,long elapsedStart,long duration){if(listeningClock!=null)listeningClock.creditAudibleInterval(fadeWallOffset+elapsedStart,duration);}
        });
        audioPreferences=getSharedPreferences(AudioSettings.PREFERENCES,MODE_PRIVATE);audioPreferences.registerOnSharedPreferenceChangeListener(audioListener);applyAudioSettings();
    }
    private void configureAudio(JSONObject args){
        if(audioSettings==null)return;
        if(args.has("crossfadeSeconds"))audioSettings.setCrossfadeSeconds(args.optInt("crossfadeSeconds"));
        if(args.has("equalizerEnabled"))audioSettings.setEqualizerEnabled(args.optBoolean("equalizerEnabled"));
        if(args.has("band"))audioSettings.setBand(args.optInt("band",-1),args.optInt("level"));
        if(args.has("preset"))audioSettings.selectPreset(args.optInt("preset",-1));
    }
    private void applyAudioSettings(){
        if(destroyed||audioSettings==null)return;
        int seconds=audioSettings.crossfadeSeconds();
        if(crossfade.durationSeconds()!=seconds)crossfade.setDurationSeconds(seconds);
        boolean enabled=audioSettings.equalizerEnabled();
        int[] bands=audioSettings.levels();
        engine.setEqualizer(enabled,bands);
        engine.requirePcm(seconds>0||enabled);
        if(secondary!=null)secondary.setEqualizer(enabled,bands);
        if(seconds==0)cancelFade();
        scheduleFade();
        updateCached();
    }
    private void scheduleFade() {
        main.removeCallbacks(fadeTicker);
        if (destroyed || stopping || crossfade == null || engine == null) return;
        if (crossfade.active()) {
            main.postDelayed(fadeTicker, 16);
            return;
        }
        if (!engine.isPlaying() || !engine.isAudiblePlayback() || engine.getDuration() <= 0
                || audioSettings.crossfadeSeconds() <= 0 || "one".equals(savedQueue.repeatMode)
                || savedQueue.total < 2 || (sleepTimer != null && sleepTimer.endOfSong())
                || (savedQueue.globalIndex >= savedQueue.total - 1 && !"all".equals(savedQueue.repeatMode))) return;
        long beforeBlend = remainingMusicWallMs() - audioSettings.crossfadeSeconds() * 1000L;
        if (secondary != null && secondary.prepared()) {
            if (remainingMusicWallMs() >= 200) main.postDelayed(fadeTicker, Math.max(12, beforeBlend));
        } else if (!fadeAttemptEntry.equals(activeEntryId) && preloadTask == null) {
            main.postDelayed(fadeTicker, Math.max(1, beforeBlend - 20_000));
        }
    }

    private final Runnable fadeTicker=new Runnable(){public void run(){if(destroyed||stopping)return;
        if(crossfade.active()){
            if(secondary==null||!engine.wantsPlayback()||!engine.isAudiblePlayback()||!(secondary.isPlaying()||crossfade.switched()&&secondary.getState()==PlaybackEngine.State.ENDED)){cancelFade();}
            else crossfade.tick(SystemClock.elapsedRealtime(),true);
            if(!crossfade.active())updateCached();
        }else if(audioSettings.crossfadeSeconds()>0&&engine.isPlaying()&&engine.getDuration()>0&&remainingMusicWallMs()<=audioSettings.crossfadeSeconds()*1000+20000){
            maybePrepareFade();
            if(!(sleepTimer!=null&&sleepTimer.endOfSong())&&secondary!=null&&secondary.prepared()&&remainingMusicWallMs()<=audioSettings.crossfadeSeconds()*1000&&engine.getDuration()>engine.getPosition()){
                startBlend(remainingMusicWallMs());
            }
        }
        scheduleFade();
    }};
    private boolean startBlend(long availableMs){
        if(secondary==null || !secondary.prepared() || !engine.isAudiblePlayback()
                || crossfade.active() || availableMs<200 || "one".equals(savedQueue.repeatMode))return false;
        flushListening();
        long now=SystemClock.elapsedRealtime();
        if(listeningClock!=null)listeningClock.resetAnchor(now,System.currentTimeMillis(),false,engine.getPosition());
        fadeWallOffset=System.currentTimeMillis()-now;
        boolean started=crossfade.tryStart(now,true,true,false,false,availableMs);
        updateCached();
        scheduleFade();
        return started;
    }
    private long remainingMusicWallMs(){return Math.max(0,Math.round((engine.getDuration()-engine.getPosition())/(double)engine.getSpeed()));}
    private void maybePrepareFade(){
        if(sleepTimer!=null&&sleepTimer.endOfSong())return;
        if(secondary!=null||preloadTask!=null||"one".equals(savedQueue.repeatMode)||fadeAttemptEntry.equals(activeEntryId)||savedQueue.total<2)return;
        final QueueSnapshot before=savedQueue;int next=before.globalIndex+1;if(next>=before.total){if(!"all".equals(before.repeatMode))return;next=0;}final int index=next;final int token=++fadeGeneration;final String scope=queueScope;fadeAttemptEntry=activeEntryId;
        preloadTask=streamWork.submit(()->{try{
            JSONArray rows=new QueueStore(this,scope).window(before.queueId,index,1);JSONObject row=rows.optJSONObject(0);if(row==null)return;JSONObject metadata=Jsons.copy(row);String key=row.optString("trackKey"),uri=row.optString("uri");JSONObject local=new MediaFileStore(this).preferred(key);java.util.Map<String,String> headers=java.util.Collections.emptyMap();
            String source=local==null?uri:local.optString("uri");
            if(local==null&&OnlineTrack.isOnlineUri(uri)){OnlineAudioResolver.Result resolved=OnlineAudioResolver.resolve(uri);source=resolved.url;headers=resolved.headers;Jsons.put(metadata,"title",resolved.title);Jsons.put(metadata,"artist",resolved.artist);Jsons.put(metadata,"artworkUrl",resolved.artworkUrl);}
            final String address=source;final java.util.Map<String,String> requestHeaders=headers;
            main.post(()->{if(!sessionActive()||token!=fadeGeneration||!scope.equals(queueScope)||!before.currentEntryId.equals(activeEntryId)||!engine.wantsPlayback())return;preloadTask=null;
                fadeNext=metadata;fadeNextUri=address.startsWith("content://")?address:uri;fadeArtwork=null;secondary=new PlaybackEngine(this,new PlaybackEngine.Listener(){public void onPrepared(int d,int w,int h){scheduleFade();}public void onStateChanged(PlaybackEngine.State state){}public void onError(String message){releaseSecondary();}public void onCompletion(){}},false,true);
                secondary.setEqualizer(audioSettings.equalizerEnabled(),audioSettings.levels());secondary.requirePcm(true);secondary.setLogicalTrack(metadata);secondary.setVolume(0);secondary.setSpeed(engine.getSpeed());
                if(address.startsWith("content://"))secondary.setSource(Uri.parse(address),0,false);else{secondary.beginResolving(0,false);secondary.setResolvedAudioSource(address,requestHeaders);}
            });
            // Artwork must never delay preparing the second decoder.
            ArtworkStore.Metadata cover=address.startsWith("content://")?ArtworkStore.read(this,Uri.parse(address)):ArtworkStore.readOnline(this,metadata);
            main.post(()->{
                if(!sessionActive() || !scope.equals(queueScope))return;
                if(token==fadeGeneration)fadeArtwork=cover;
                if(metadata.optString("entryId").equals(activeEntryId)){
                    int active=sourceGeneration;
                    work.execute(()->postArtwork(cover,active,!address.startsWith("content://")));
                }
            });
        }catch(Exception unavailable){main.post(()->{if(token==fadeGeneration)preloadTask=null;});}});
    }
    private void handoffFade(){
        if(secondary==null||fadeNext==null){cancelFade();return;}JSONObject selected=Jsons.copy(fadeNext);final String entry=selected.optString("entryId"),id=fullQueueId,scope=queueScope;final int token=++queueEditGeneration;final int incomingPosition=secondary.getPosition();
        if(metadataTask!=null)metadataTask.cancel(true);if(streamTask!=null)streamTask.cancel(true);flushListening();beginListen(new Track(selected));
        activeEntryId=entry;JSONObject state=savedQueue.json();put(state,"currentEntryId",entry);put(state,"currentTrackKey",selected.optString("trackKey"));put(state,"globalIndex",savedQueue.globalIndex+1>=savedQueue.total?0:savedQueue.globalIndex+1);put(state,"positionMs",secondary.getPosition());savedQueue=new QueueSnapshot(state);
        boolean found=false;for(int i=0;i<sessionWindow.length();i++)if(entry.equals(sessionWindow.optJSONObject(i).optString("entryId")))found=true;
        if(!found)sessionWindow=new JSONArray().put(selected);tracks.clear();order.clear();cursor=0;for(int i=0;i<sessionWindow.length();i++){JSONObject row=sessionWindow.optJSONObject(i);tracks.add(new Track(row));order.add(i);if(entry.equals(row.optString("entryId")))cursor=i;}
        title=selected.optString("title","Música");artist=selected.optString("artist");album=selected.optString("album","YouTube · Online");playbackUri=fadeNextUri;pendingOnline=false;error=null;++sourceGeneration;recordedGeneration=sourceGeneration;
        artwork=fadeArtwork==null?null:fadeArtwork.artwork;notificationArtwork=smallArtwork(artwork);engine.adoptPrepared(secondary);updateQueue();publish(true);
        recordPlayback(current(),scope);
        libraryWork.execute(()->{try{QueueStore queues=new QueueStore(this,scope);QueueSnapshot current=queues.current();if(!id.equals(current.queueId))return;queues.edit(Jsons.of("action","select","entryId",entry));QueueSnapshot changed=queues.edit(Jsons.of("action","position","positionMs",incomingPosition));
            main.post(()->{if(!sessionActive()||token!=queueEditGeneration||!entry.equals(activeEntryId))return;savedQueue=changed;final QueueSnapshot captured=changed;libraryWork.execute(()->{JSONArray page=queues.window(captured.queueId,Math.max(0,captured.globalIndex-20),50);main.post(()->{if(token!=queueEditGeneration||!entry.equals(activeEntryId)||!sessionActive())return;sessionWindow=page;updateQueue();updateCached();});});});
        }catch(Exception failed){main.post(()->{if(token==queueEditGeneration){cancelFade();pausePlayback();error="Não foi possível salvar a transição da fila.";publish(true);}});}});
    }
    private Bitmap smallArtwork(Bitmap image){if(image==null)return null;float scale=Math.min(1,512f/Math.max(image.getWidth(),image.getHeight()));return scale==1?image:Bitmap.createScaledBitmap(image,Math.max(1,Math.round(image.getWidth()*scale)),Math.max(1,Math.round(image.getHeight()*scale)),true);}
    private void releaseSecondary(){++fadeGeneration;if(preloadTask!=null)preloadTask.cancel(true);preloadTask=null;if(secondary!=null)secondary.release();secondary=null;fadeNext=null;fadeArtwork=null;fadeNextUri="";}
    private void cancelFade(){main.removeCallbacks(fadeTicker);boolean wasActive=crossfade!=null&&crossfade.active();if(crossfade!=null)crossfade.cancel();fadeAttemptEntry="";if(wasActive)updateCached();}
    @Override public void onFocusSuspended(){cancelFade();}
    private boolean activeSource(int generation){return !destroyed&&!stopping&&generation==sourceGeneration&&queueScope.equals(AccountStore.scope(this))&&!Thread.currentThread().isInterrupted();}
    private JSONObject preferredDownload(String uri){return preferredDownload(this,uri);}
    static JSONObject preferredDownload(Context context,String uri){
        String key=TrackKeys.canonical(Jsons.of("uri",uri));MediaFileStore files=new MediaFileStore(context);JSONObject local=files.preferred(key);if(local!=null)return local;JSONObject legacy=new DownloadRepository(context).downloadedAudio(uri);if(legacy!=null){files.publish(key,Uri.parse(legacy.optString("uri")),legacy);return files.preferred(key);}return null;
    }
    private void checkDownloadedSource(){
        Track track=current();if(track==null||!track.online||!track.uri.equals(playbackUri)||destroyed||stopping)return;
        final int generation=sourceGeneration;
        streamWork.submit(()->{
            if(!activeSource(generation))return;
            JSONObject downloaded=preferredDownload(track.uri);
            if(downloaded!=null)main.post(()->{if(activeSource(generation)&&track.uri.equals(playbackUri))useDownloadedSource(downloaded,generation);});
        });
    }
    /** A decoder handoff is still the same listen: keep its clock, queue and qualified-play flag. */
    private void useDownloadedSource(JSONObject downloaded,int generation){
        if(!activeSource(generation))return;
        cancelFade();int position=engine.getPosition();boolean autoplay=engine.wantsPlayback();
        flushListening();if(listeningClock!=null)listeningClock.resetAnchor(SystemClock.elapsedRealtime(),System.currentTimeMillis(),false,position);
        boolean alreadyRecorded=recordedGeneration==generation;
        final int localGeneration=++sourceGeneration;if(alreadyRecorded)recordedGeneration=localGeneration;
        if(streamTask!=null)streamTask.cancel(true);if(metadataTask!=null)metadataTask.cancel(true);
        pendingOnline=false;releaseResolvingWake();playbackUri=downloaded.optString("uri");error=null;
        final String key=TrackKeys.canonical(Jsons.of("uri",current().uri));
        streamWork.submit(()->{if(activeSource(localGeneration))new SourcePreference(this,engine).handoff(key);});
        final String localUri=playbackUri;
        metadataTask=work.submit(()->{if(!activeSource(localGeneration))return;postArtwork(ArtworkStore.read(this,Uri.parse(localUri)),localGeneration,false);});
        publish(true);
    }
    private void postArtwork(ArtworkStore.Metadata metadata,int generation,boolean online){
        if(!activeSource(generation))return;
        Bitmap notificationImage=metadata.artwork;
        if(notificationImage!=null&&(notificationImage.getWidth()>512||notificationImage.getHeight()>512)){
            float scale=Math.min(512f/notificationImage.getWidth(),512f/notificationImage.getHeight());notificationImage=Bitmap.createScaledBitmap(notificationImage,Math.max(1,Math.round(notificationImage.getWidth()*scale)),Math.max(1,Math.round(notificationImage.getHeight()*scale)),true);
        }
        final Bitmap thumbnail=notificationImage;
        main.post(()->{if(!activeSource(generation))return;title=clean(metadata.title,300).isEmpty()?title:clean(metadata.title,300);artist=clean(metadata.artist,160).isEmpty()&&online?artist:clean(metadata.artist,160);album=clean(metadata.album,160).isEmpty()?(online?"YouTube · Online":"Áudio local"):clean(metadata.album,160);artwork=metadata.artwork;notificationArtwork=thumbnail;Track track=current();if(track!=null){track.title=title;track.artist=artist;track.album=clean(metadata.album,160);if(metadata.durationMs>0)track.durationMs=metadata.durationMs;}publish(true);});
    }
    private static String streamFailure(Exception failure){
        if(failure instanceof java.net.UnknownHostException||failure instanceof java.net.ConnectException)return "Sem conexão para ouvir esta música. Verifique sua internet e tente novamente.";
        if(failure instanceof java.net.SocketTimeoutException)return "A música demorou para responder. Verifique sua conexão e tente novamente.";
        String message=clean(failure.getMessage(),350);return message.isEmpty()?"Não foi possível ouvir esta música online. Tente novamente para atualizar o link.":message;
    }
    public void applyQueueEdit(QueueSnapshot snapshot){if(snapshot.queueId.equals(fullQueueId))restoreFromStore(engine.wantsPlayback());}
    void requestPlay(){if(!sessionActive())return;playbackIntentRevision++;if(sleepTimer!=null){sleepTimer.tick();if(sleepTimer.expired())sleepTimer.cancel();}Track track=current();if(track==null){restoreFromStore(true);return;}if(!engine.prepared()||engine.getState()==PlaybackEngine.State.ERROR||engine.getState()==PlaybackEngine.State.ENDED)load(engine.getState()==PlaybackEngine.State.ENDED?0:engine.getPosition(),true);else{engine.play();publish(true);}}
    void pausePlayback(){playbackIntentRevision++;if(crossfade!=null)crossfade.pauseAll();engine.pause();cancelFade();publish(true);}
    public void toggle(){if(engine.isPlaying()||engine.wantsPlayback())pausePlayback();else requestPlay();}
    public void seek(int position){cancelFade();flushListening();engine.seekTo(position);if(listeningClock!=null)listeningClock.resetAnchor(SystemClock.elapsedRealtime(),System.currentTimeMillis(),false,engine.getPosition());publish(false);}
    public void next(){
        if (sessionActive() && engine.isAudiblePlayback() && engine.getPosition() < 15_000
                && !savedQueue.currentTrackKey.isEmpty()
                && (savedQueue.globalIndex + 1 < savedQueue.total || "all".equals(savedQueue.repeatMode))) {
            String scope = queueScope;
            String key = savedQueue.currentTrackKey;
            historyWork.execute(() -> new DiscoveryRepository(this, scope).recordEarlySkip(key));
        }
        boolean canAdvance=savedQueue.globalIndex+1<savedQueue.total || "all".equals(savedQueue.repeatMode);
        if(canAdvance && audioSettings.crossfadeSeconds()>0 && engine.isAudiblePlayback() && !crossfade.active()){
            if(startBlend(Math.min(420,remainingMusicWallMs())))return;
            // No prepared decoder yet. Soften the cut without waiting for network resolution.
            cancelFade();
            int token=fadeGeneration;
            long started=SystemClock.elapsedRealtime();
            main.post(new Runnable(){
                @Override public void run(){
                    if(token!=fadeGeneration || !sessionActive())return;
                    float fraction=Math.min(1f,(SystemClock.elapsedRealtime()-started)/120f);
                    engine.setVolume((float)Math.cos(fraction*Math.PI/2));
                    if(fraction<1f)main.postDelayed(this,16);
                    else{
                        engine.pause();
                        queueCommand(Jsons.of("action","next"),true,false);
                    }
                }
            });
            return;
        }
        queueCommand(Jsons.of("action","next"),engine.wantsPlayback(),false);
    }
    public void previous(){if(engine.getPosition()>3000)seek(0);else queueCommand(Jsons.of("action","previous"),engine.wantsPlayback(),false);}
    public void select(int index){if(index>=0&&index<sessionWindow.length())selectEntry(sessionWindow.optJSONObject(index).optString("entryId"),0);}
    public void setSpeed(float speed){engine.setSpeed(speed);queueCommand(Jsons.of("action","speed","speed",speed),engine.wantsPlayback(),false);}
    void setRepeatMode(int mode){queueCommand(Jsons.of("action","repeat","repeatMode",mode==Player.REPEAT_MODE_ONE?"one":mode==Player.REPEAT_MODE_ALL?"all":"off"),engine.wantsPlayback(),false);}
    void setShuffleEnabled(boolean enabled){queueCommand(Jsons.of("action","shuffle","enabled",enabled),engine.wantsPlayback(),false);}
    public void toggleRepeat(){queueCommand(Jsons.of("action","cycleRepeat"),engine.wantsPlayback(),false);}
    public void toggleShuffle(){setShuffleEnabled(!savedQueue.shuffle);}
    public void retry(){if(current()!=null)load(0,true);}
    public void stopMusic(){if(sleepTimer!=null)sleepTimer.cancel();cancelFade();
        if(stopping)return;flushListening();listeningClock=null;pendingOnline=false;releaseResolvingWake();stopping=true;savePosition();++sourceGeneration;if(metadataTask!=null)metadataTask.cancel(true);if(streamTask!=null)streamTask.cancel(true);
        engine.release();tracks.clear();order.clear();cachedNowPlaying="{}";if(session!=null){removeSession(session);session.release();session=null;}
        for(Observer observer:new ArrayList<>(observers))observer.onMusicChanged(new Snapshot(this));observers.clear();
        stopForeground(STOP_FOREGROUND_REMOVE);foreground=false;if(notifications!=null)notifications.cancel(NOTIFICATION_ID);stopSelf();
    }
    @Override public void onPrepared(int duration,int width,int height){
        pendingOnline=false;
        releaseResolvingWake();
        if(audioSettings.crossfadeSeconds()>0 && engine.wantsPlayback() && !crossfade.active()){
            int token=fadeGeneration;
            engine.setVolume(.05f);
            main.post(new Runnable(){
                long began;
                @Override public void run(){
                    if(!sessionActive() || token!=fadeGeneration || crossfade.active())return;
                    if(!engine.wantsPlayback()){engine.setVolume(1);return;}
                    long now=SystemClock.elapsedRealtime();
                    if(began==0)began=now;
                    float fraction=Math.min(1f,(now-began)/160f);
                    engine.setVolume(.05f+.95f*(float)Math.sin(fraction*Math.PI/2));
                    if(fraction<1f)main.postDelayed(this,16);
                }
            });
        }
        publish(true);
    }
    @Override public void onStateChanged(PlaybackEngine.State state){
        if(destroyed||stopping)return;
        sampleListening();
        if(state==PlaybackEngine.State.PLAYING)error=null;
        if(state==PlaybackEngine.State.PLAYING&&recordedGeneration!=sourceGeneration){
            recordedGeneration=sourceGeneration;
            recordPlayback(current(),queueScope);
        }
        publish(true);
    }
    private void recordPlayback(Track track,String scope){
        if(track==null)return;
        int duration=engine.getDuration();
        JSONObject reference=Jsons.put(track.json(),"durationMs",duration>0?duration:track.durationMs);
        historyWork.execute(()->{
            new MusicRepository(this,scope).recordPlay(track.uri);
            LyricsRepository.scheduleForPlayback(this,scope,reference);
        });
    }
    @Override public void onError(String message){pendingOnline=false;releaseResolvingWake();error=clean(message,600);publish(true);}
    @Override public void onCompletion(){if(!sessionActive())return;if(sleepTimer!=null&&sleepTimer.onTrackEnded())return;queueCommand(Jsons.of("action","advance"),true,false);}
    @Override public void onPlaybackIntentCanceled(){cancelFade();publish(true);}
    @Override public void onAudibleStateChanged(){
        if(!destroyed&&!stopping){sampleListening();scheduleFade();}
    }

    private final Runnable ticker=new Runnable(){@Override public void run(){
        if(destroyed||stopping)return;if(sleepTimer!=null)sleepTimer.tick();
        if(current()!=null){sampleListening();updateState();updateCached();if(SystemClock.elapsedRealtime()-lastSaved>5000){savePosition();lastSaved=SystemClock.elapsedRealtime();}}
        main.postDelayed(this,1000);
    }};
    private void sampleListening(){if(crossfade!=null&&crossfade.active())return;if(listeningClock!=null&&engine!=null)listeningClock.sample(SystemClock.elapsedRealtime(),System.currentTimeMillis(),engine.isAudiblePlayback(),engine.getPosition());}
    private void flushListening(){sampleListening();if(listeningClock!=null)listeningClock.flush();}
    private void publish(boolean notification){
        if(destroyed||stopping)return;scheduleFade();updateState();updateMetadata();updateCached();
        updateResolvingWake();
        boolean audible=engine.isPlaying()||engine.wantsPlayback()||engine.getState()==PlaybackEngine.State.ENDED&&(savedQueue.globalIndex<savedQueue.total-1||!"off".equals(savedQueue.repeatMode));
        if(audible&&!foreground)promote();else if(!audible&&foreground){stopForeground(STOP_FOREGROUND_DETACH);foreground=false;}
        if(notification&&current()!=null&&notifications!=null)notifications.notify(NOTIFICATION_ID,notification());
        Snapshot snapshot=new Snapshot(this);for(Observer observer:new ArrayList<>(observers))observer.onMusicChanged(snapshot);
        savePosition();
    }
    private void updateResolvingWake(){
        if(!pendingOnline||!engine.wantsPlayback()||engine.getState()!=PlaybackEngine.State.LOADING){releaseResolvingWake();return;}
        try{
            if(resolvingWakeLock==null){PowerManager power=getSystemService(PowerManager.class);if(power==null)return;resolvingWakeLock=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Slasher:online-prepare");resolvingWakeLock.setReferenceCounted(false);}
            if(!resolvingWakeLock.isHeld())resolvingWakeLock.acquire(90_000);
        }catch(RuntimeException unavailable){releaseResolvingWake();}
    }
    private void releaseResolvingWake(){if(resolvingWakeLock!=null)try{if(resolvingWakeLock.isHeld())resolvingWakeLock.release();}catch(RuntimeException ignored){}}
    private void updateCached(){
        Track track=current();if(track==null){cachedNowPlaying="{}";return;}JSONObject out=track.json();put(out,"scope",queueScope);put(out,"playbackUri",playbackUri);boolean downloaded=track.online&&!playbackUri.equals(track.uri);put(out,"downloaded",downloaded);put(out,"requiresNetwork",track.online&&!downloaded);put(out,"active",true);put(out,"title",title);put(out,"artist",artist);put(out,"album",album);put(out,"playing",engine.isPlaying());put(out,"wantsPlayback",engine.wantsPlayback());put(out,"status",engine.getState().name().toLowerCase(java.util.Locale.ROOT));put(out,"position",engine.getPosition());put(out,"duration",engine.getDuration());put(out,"speed",engine.getSpeed());put(out,"bufferedPercent",engine.getBufferedPercent());put(out,"error",error==null?"":error);put(out,"originForbidden",engine.isOriginForbidden());ArtworkStore.enrich(this,out);put(out,"positionMs",engine.getPosition());put(out,"queueId",fullQueueId);put(out,"currentEntryId",activeEntryId);put(out,"currentTrackKey",savedQueue.currentTrackKey);put(out,"queueTotal",savedQueue.total);put(out,"globalIndex",savedQueue.globalIndex);put(out,"repeatMode",savedQueue.repeatMode);put(out,"shuffle",savedQueue.shuffle);put(out,"queue",sessionWindow);put(out,"crossfadeActive",crossfade!=null&&crossfade.active());put(out,"secondaryPlaying",secondary!=null&&secondary.isPlaying());if(audioSettings!=null)put(out,"equalizer",audioSettings.equalizerStatus());put(out,"crossfadeSeconds",audioSettings==null?0:audioSettings.crossfadeSeconds());put(out,"sleepTimer",sleepTimerState());cachedNowPlaying=out.toString();updateSessionExtras();
    }
    private void updateState(){if(sessionPlayer!=null&&sessionActive())sessionPlayer.refresh();}
    private void updateMetadata(){if(session==null||current()==null)return;JSONObject display=current().json();put(display,"title",title);put(display,"artist",artist);put(display,"album",album);put(display,"trackKey",savedQueue.currentTrackKey);engine.setLogicalTrack(display);engine.setArtwork(notificationArtwork);session.setSessionActivity(openPendingIntent());updateButtons();updateSessionExtras();}
    private void updateButtons(){
        if(session==null)return;String key=savedQueue.repeatMode+":"+savedQueue.shuffle;if(key.equals(buttonState))return;buttonState=key;
        String nextRepeat=QueueStore.nextRepeatMode(savedQueue.repeatMode);
        int repeatMode="one".equals(nextRepeat)?Player.REPEAT_MODE_ONE:"all".equals(nextRepeat)?Player.REPEAT_MODE_ALL:Player.REPEAT_MODE_OFF;
        java.util.List<androidx.media3.session.CommandButton> buttons=java.util.Arrays.asList(
            new androidx.media3.session.CommandButton.Builder(savedQueue.shuffle?androidx.media3.session.CommandButton.ICON_SHUFFLE_ON:androidx.media3.session.CommandButton.ICON_SHUFFLE_OFF).setDisplayName(savedQueue.shuffle?"Desativar aleatório":"Ativar aleatório").setPlayerCommand(Player.COMMAND_SET_SHUFFLE_MODE,!savedQueue.shuffle).setSlots(androidx.media3.session.CommandButton.SLOT_BACK_SECONDARY,androidx.media3.session.CommandButton.SLOT_OVERFLOW).build(),
            new androidx.media3.session.CommandButton.Builder("one".equals(savedQueue.repeatMode)?androidx.media3.session.CommandButton.ICON_REPEAT_ONE:"all".equals(savedQueue.repeatMode)?androidx.media3.session.CommandButton.ICON_REPEAT_ALL:androidx.media3.session.CommandButton.ICON_REPEAT_OFF).setDisplayName("one".equals(savedQueue.repeatMode)?"Repetir faixa":"all".equals(savedQueue.repeatMode)?"Repetir fila":"Ativar repetição").setPlayerCommand(Player.COMMAND_SET_REPEAT_MODE,repeatMode).setSlots(androidx.media3.session.CommandButton.SLOT_FORWARD_SECONDARY,androidx.media3.session.CommandButton.SLOT_OVERFLOW).build());
        session.setMediaButtonPreferences(buttons);
    }
    private void updateQueue(){if(sessionPlayer!=null)sessionPlayer.queue(savedQueue,sessionWindow);}
    private void updateSessionExtras(){if(session==null)return;Bundle extras=new Bundle();extras.putString("scope",queueScope);extras.putString("snapshot",cachedNowPlaying);session.setSessionExtras(extras);}
    private PendingIntent openPendingIntent(){return PendingIntent.getActivity(this,0,openIntent(this),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    private PendingIntent action(String action,int request){return PendingIntent.getForegroundService(this,request,authorize(this,new Intent(this,PlaybackService.class).setAction(action).setData(Uri.parse("slasher://music/"+queueScope+"/"+request)).putExtra("accountScope",queueScope)),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    private Notification notification(){
        boolean playing=engine!=null&&(engine.isPlaying()||engine.wantsPlayback());Notification.Builder builder=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_notification_music).setColor(0xFF10C99E).setColorized(true).setContentTitle(title.isEmpty()?"Slasher":title).setContentText(artist.isEmpty()?album:artist).setContentIntent(openPendingIntent()).setDeleteIntent(action(ACTION_STOP,4)).setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(Notification.CATEGORY_TRANSPORT).setOnlyAlertOnce(true).setOngoing(playing).setShowWhen(false);
        if(Build.VERSION.SDK_INT>=31)builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if(notificationArtwork!=null)builder.setLargeIcon(notificationArtwork);
        builder.addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous,"Anterior",action(ACTION_PREVIOUS,1)).build());
        builder.addAction(new Notification.Action.Builder(playing?android.R.drawable.ic_media_pause:android.R.drawable.ic_media_play,playing?"Pausar":"Reproduzir",action(ACTION_TOGGLE,2)).build());
        builder.addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next,"Próxima",action(ACTION_NEXT,3)).build());
        builder.addAction(new Notification.Action.Builder(shuffle?R.drawable.ic_media_shuffle_on:R.drawable.ic_media_shuffle,shuffle?"Desativar aleatório":"Ativar aleatório",action(ACTION_SHUFFLE,5)).build());
        builder.addAction(new Notification.Action.Builder("one".equals(savedQueue.repeatMode)?R.drawable.ic_media_repeat_one:R.drawable.ic_media_repeat,"one".equals(savedQueue.repeatMode)?"Repetir fila":repeat?"Desativar repetição":"Repetir faixa",action(ACTION_REPEAT,6)).build());
        return builder.setStyle(new Notification.MediaStyle().setMediaSession(session.getPlatformToken()).setShowActionsInCompactView(0,1,2)).build();
    }
    private void promote(){if(destroyed||stopping)return;if(Build.VERSION.SDK_INT>=29)startForeground(NOTIFICATION_ID,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);else startForeground(NOTIFICATION_ID,notification());foreground=true;}
    private void savePosition(){
        if(current()==null||engine==null)return;
        final String capturedScope=queueScope,queueId=fullQueueId,entryId=activeEntryId;final int capturedPosition=engine.getPosition();
        if(!queueId.isEmpty()&&!entryId.isEmpty())try{historyWork.execute(()->{QueueStore queues=new QueueStore(this,capturedScope);QueueSnapshot saved=queues.current();if(queueId.equals(saved.queueId)&&entryId.equals(saved.currentEntryId)){
            queues.edit(Jsons.of("action","position","positionMs",capturedPosition));
            if(!"guest".equals(capturedScope))new RecoveryMedia(this,capturedScope).rememberAudio(saved.currentTrackKey,capturedPosition);
        }});}catch(java.util.concurrent.RejectedExecutionException closing){}
        JSONObject state=new JSONObject();put(state,"uri",current().uri);put(state,"queue",queueJson());put(state,"position",engine.getPosition());put(state,"repeat",repeat);put(state,"speed",engine.getSpeed());getSharedPreferences(servicePreferences(queueScope),MODE_PRIVATE).edit().putString("last",state.toString()).apply();
    }
    @Override public void onDestroy(){
        if(sleepTimer!=null)sleepTimer.cancel();cancelFade();if(audioPreferences!=null)audioPreferences.unregisterOnSharedPreferenceChangeListener(audioListener);flushListening();listeningClock=null;pendingOnline=false;releaseResolvingWake();savePosition();destroyed=true;if(downloadPreferences!=null)downloadPreferences.unregisterOnSharedPreferenceChangeListener(downloadListener);if(mediaIndexPreferences!=null)mediaIndexPreferences.unregisterOnSharedPreferenceChangeListener(downloadListener);++sourceGeneration;main.removeCallbacksAndMessages(null);if(metadataTask!=null)metadataTask.cancel(true);if(streamTask!=null)streamTask.cancel(true);work.shutdownNow();streamWork.shutdownNow();currentSourceWork.shutdownNow();cancelRadio();radioWork.shutdownNow();libraryWork.shutdownNow();historyWork.shutdown();observers.clear();if(engine!=null)engine.release();if(session!=null){removeSession(session);session.release();session=null;}stopForeground(STOP_FOREGROUND_REMOVE);if(notifications!=null)notifications.cancel(NOTIFICATION_ID);if(live==this)live=null;cachedNowPlaying="{}";super.onDestroy();
    }
    private static String servicePreferences(String scope){return "guest".equals(scope)?"slasher_music_service_v1":"slasher_music_service_v1_"+scope;}
    private static float validSpeed(float speed){for(float value:new float[]{.5f,.75f,1f,1.25f,1.5f,2f})if(speed==value)return speed;return 1f;}
    private static String clean(String text,int length){if(text==null)return "";String value=text.replaceAll("[\\p{Cntrl}]"," ").trim();return value.length()>length?value.substring(0,length):value;}
    private static void put(JSONObject object,String name,Object value){DownloadRepository.put(object,name,value);}
}
