// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.widget.Toast;
import android.widget.EditText;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import com.slasher.app.MediaFileStore;
import com.slasher.app.OnlineTrack;

/** Music observes the foreground service; video keeps its own foreground/PiP engine. */
public final class PlayerActivity extends ComponentActivity implements PlaybackEngine.Listener,PlayerUi.Listener,PlaybackService.Observer {
    private static final String[] SPEED_LABELS={"0,5×","0,75×","Normal · 1×","1,25×","1,5×","2×"};
    private static final float[] SPEEDS={.5f,.75f,1f,1.25f,1.5f,2f};
    private final Handler handler=new Handler(Looper.getMainLooper());
    private static final ExecutorService VIDEO_RECOVERY=Executors.newSingleThreadExecutor();
    private final ExecutorService videoResolver = Executors.newSingleThreadExecutor();
    private java.util.concurrent.Future<?> videoResolution;
    private final ExecutorService metadataWorker=Executors.newSingleThreadExecutor();
    private final ArrayList<Item> items=new ArrayList<>();
    private final ArrayList<Integer> order=new ArrayList<>();
    private PlaybackEngine engine;
    private PlaybackClient musicClient;
    private MediaSession videoSession;
    private VideoSubtitleController videoSubtitles;private boolean pipRequested,wasPip;private static final int PICK_SUBTITLE=4081;
    private boolean musicMode,musicBound,musicInitializing,musicStartAccepted;
    private PlayerUi ui;
    private LyricsPanel lyricsPanel;
    private QueuePanel queuePanel;
    private AlertDialog dialog;
    private int cursor;
    private String videoScope;
    private volatile int metadataGeneration;
    private volatile boolean destroyed;
    private java.util.concurrent.Future<?> metadataTask;
    private boolean audio,dark,foreground,resumeWhenForeground,repeat,shuffle,fullscreen,fill,controlsVisible=true;
    private final OnBackPressedCallback fullscreenBack = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            fullscreen();
        }
    };
    private String displayTitle="Mídia",artist="",detail="";
    private String playbackError;
    private boolean playbackOriginForbidden;
    private Bitmap artwork,musicArtwork;
    private String musicArtworkKey="";
    private long lastBookmark,lastRouteRead;
    private float speed=1f;
    private static final class Item {
        final Uri uri;final String title,mime;final JSONObject metadata;
        Item(String uri,String title,String mime){this(itemJson(uri,title,mime));}
        Item(JSONObject data){metadata=!data.optString("mime").startsWith("video/")&&OnlineTrack.isOnlineUri(data.optString("uri"))?OnlineTrack.clean(data):data;for(String key:new String[]{"entryId","trackKey","sourceCollectionMemberId"})if(data.has(key))Jsons.put(metadata,key,data.opt(key));this.uri=Uri.parse(metadata.optString("uri"));this.title=clean(metadata.optString("title"),300);this.mime=metadata.optString("mime");}
        private static JSONObject itemJson(String uri,String title,String mime){JSONObject row=new JSONObject();DownloadRepository.put(row,"uri",uri);DownloadRepository.put(row,"title",title);DownloadRepository.put(row,"mime",mime);return row;}
    }
    private final Runnable tick=new Runnable(){@Override public void run(){
        if(destroyed||!foreground||engine==null||ui==null)return;
        ui.setProgress(engine.getPosition(),engine.getBufferedPercent());ui.setVideoSize(engine.getWidth(),engine.getHeight());
        if(audio&&System.currentTimeMillis()-lastRouteRead>=1000){ui.setOutputRoute(engine.getOutputRouteLabel());lastRouteRead=System.currentTimeMillis();}
        if(!audio&&engine.isPlaying()&&System.currentTimeMillis()-lastBookmark>5000){saveBookmark();lastBookmark=System.currentTimeMillis();}
        handler.postDelayed(this,250);
    }};
    private final Runnable hideControls=()->{
        if(destroyed||audio||ui==null||engine==null||!engine.isPlaying())return;
        AccessibilityManager access=(AccessibilityManager)getSystemService(ACCESSIBILITY_SERVICE);
        if((access!=null&&access.isTouchExplorationEnabled())||dialog!=null&&dialog.isShowing())return;
        if(ui.isSeeking()){scheduleHide();return;}controlsVisible=false;ui.setControlsVisible(false);
    };

    @Override public void onCreate(Bundle state){
        dark=isDark();setTheme(dark?R.style.PlayerThemeDark:R.style.PlayerThemeLight);super.onCreate(state);setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        Uri uri=getIntent().getData();String account=getIntent().getStringExtra("accountScope");if(account!=null&&!account.equals(AccountStore.scope(this))||uri==null||!validItemUri(uri.toString(),getIntent().getStringExtra("mime"))){finish();return;}
        readQueue(uri,state);if(items.isEmpty()){finish();return;}
        if(state!=null){repeat=state.getBoolean("repeat");shuffle=state.getBoolean("shuffle");fullscreen=state.getBoolean("fullscreen");fill=state.getBoolean("fill");speed=validSpeed(state.getFloat("speed",1f));}
        audio=kindIsAudio(current());musicMode=audio;videoScope=AccountStore.scope(this);
        getOnBackPressedDispatcher().addCallback(this, fullscreenBack);
        int position=state==null?getIntent().getIntExtra("position",readBookmark()):Math.max(0,state.getInt("position"));boolean play=state==null?getIntent().getBooleanExtra("autoplay",true):state.getBoolean("playing",true);
        if(musicMode){buildUi();startMusic(position,play,state!=null&&PlaybackService.isRunning());}
        else{PlaybackService.pauseExisting(this);EmbeddedSubtitleTimeline timeline=new EmbeddedSubtitleTimeline();engine=new PlaybackEngine(this,this,timeline);videoSubtitles=new VideoSubtitleController(this,engine,timeline);engine.setSpeed(speed);engine.setLooping(repeat);ensureVideoSession();buildUi();resumeWhenForeground=play;load(position,play);}
    }
    private JSONArray queueJson(){JSONArray queue=new JSONArray();for(Item item:items)queue.put(item.metadata);return queue;}
    private void startMusic(int position,boolean autoplay,boolean attach){
        if(items.isEmpty())return;musicInitializing=true;
        Intent request=new Intent(this,PlaybackService.class).setAction(PlaybackService.ACTION_QUEUE).setData(current().uri)
                .putExtra("queue",queueJson().toString()).putExtra("title",current().title).putExtra("mime",current().mime)
                .putExtra("queueId",getIntent().getStringExtra("queueId")).putExtra("currentEntryId",getIntent().getStringExtra("currentEntryId")).putExtra("position",position).putExtra("autoplay",autoplay).putExtra("repeat",repeat).putExtra("speed",speed).putExtra("accountScope",getIntent().getStringExtra("accountScope")==null?AccountStore.scope(this):getIntent().getStringExtra("accountScope"))
                .putExtra(PlaybackService.EXTRA_ATTACH,attach||getIntent().getBooleanExtra(PlaybackService.EXTRA_ATTACH,false));
        try{startForegroundService(PlaybackService.authorize(this,request));musicStartAccepted=true;if(foreground)bindMusic();}catch(RuntimeException unavailable){musicStartAccepted=false;musicInitializing=false;playbackError="Não foi possível iniciar a reprodução. Abra a música novamente.";ui.setError(playbackError,()->startMusic(position,autoplay,attach));}
    }
    private void bindMusic(){
        if(!musicMode||musicBound||destroyed||!musicStartAccepted)return;String scope=getIntent().getStringExtra("accountScope");if(scope==null)scope=AccountStore.scope(this);musicBound=true;musicInitializing=true;musicClient=new PlaybackClient(this,scope);final PlaybackClient captured=musicClient;
        captured.connect(state->{if(destroyed||captured!=musicClient)return;if(!captured.scope.equals(AccountStore.scope(this))){finish();return;}if(state.optBoolean("connected")&&captured.engine()!=null&&state.optJSONArray("queue")!=null&&state.optJSONArray("queue").length()>0)onMusicChanged(new PlaybackService.Snapshot(new PlaybackSnapshot(captured,state)));else if(state.optBoolean("stopped"))finish();});
    }
    private void unbindMusic(){if(musicClient!=null)musicClient.close();musicClient=null;musicBound=false;}
    private void music(String command,JSONObject args){if(musicClient!=null)musicClient.command(command,args);}
    @Override public void onMusicChanged(PlaybackService.Snapshot snapshot){
        if(destroyed||!musicMode)return;
        if(snapshot.queue.length()==0){if(snapshot.stopped||!musicInitializing)finish();return;}
        musicInitializing=false;engine=snapshot.engine;items.clear();order.clear();
        for(int i=0;i<snapshot.queue.length();i++){JSONObject row=snapshot.queue.optJSONObject(i);if(row!=null)items.add(new Item(row));}
        for(int index:snapshot.order)order.add(index);cursor=snapshot.cursor;repeat=snapshot.repeat;shuffle=snapshot.shuffle;
        speed=engine.getSpeed();displayTitle=snapshot.title;artist=snapshot.artist;detail=snapshot.album;updateMusicArtwork(snapshot);
        if(ui==null)buildUi();
        ui.setTitle(displayTitle,artist,detail);ui.setArtwork(artwork);ui.setSleepTimer(musicClient.snapshot().optJSONObject("sleepTimer"));ui.setDuration(engine.getDuration());ui.setProgress(engine.getPosition(),engine.getBufferedPercent());
        ui.setRepeatMode(musicClient.snapshot().optString("repeatMode","off"));ui.setShuffle(shuffle);ui.setSpeed(speed);updateNavigation();updatePlayback();
        playbackOriginForbidden=snapshot.originForbidden;
        if((engine.getState()==PlaybackEngine.State.ERROR||playbackOriginForbidden)&&snapshot.error!=null){
            playbackError=snapshot.error;
            showPlaybackError();
        }
        else{
            ui.clearError();if(snapshot.error!=null&&!snapshot.error.equals(playbackError))Toast.makeText(this,snapshot.error,Toast.LENGTH_LONG).show();playbackError=snapshot.error;
        }
        if(foreground){handler.removeCallbacks(tick);handler.post(tick);}
    }
    @Override protected void onStart(){super.onStart();bindMusic();}
    @Override protected void onStop(){if(musicMode)unbindMusic();else if(engine!=null){saveBookmark();if(wasPip)resumeWhenForeground=false;engine.pause();if(wasPip&&!isChangingConfigurations())finish();}super.onStop();}
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);String scope=intent.getStringExtra("accountScope");if(scope!=null&&!scope.equals(AccountStore.scope(this))){finish();return;}setIntent(intent);
        if(musicMode&&intent.getBooleanExtra(PlaybackService.EXTRA_ATTACH,false)){musicStartAccepted=PlaybackService.isRunning();bindMusic();return;}
        Intent replacement=new Intent(intent).setClass(this,PlayerActivity.class).setFlags(intent.getFlags()&~(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));finish();startActivity(replacement);
    }
    private boolean isDark(){return Appearance.get(this).dark;}
    private void readQueue(Uri selected,Bundle state){
        String raw=state==null?getIntent().getStringExtra("queue"):state.getString("queue");HashSet<String> seen=new HashSet<>();int selectedIndex=-1;
        if(raw!=null&&raw.length()<=200*1024)try{
            JSONArray rows=new JSONArray(raw);for(int i=0;i<Math.min(rows.length(),50);i++){
                JSONObject row=rows.optJSONObject(i);if(row==null)continue;String value=row.optString("uri");
                if(!validItemUri(value,row.optString("mime"))||!seen.add(value))continue;
                if(selected.toString().equals(value))selectedIndex=items.size();items.add(new Item(row));
            }
        }catch(Exception ignored){}
        if(state!=null){String active=state.getString("activeUri",selected.toString());for(int i=0;i<items.size();i++)if(active.equals(items.get(i).uri.toString()))selectedIndex=i;}
        if(selectedIndex<0){items.clear();items.add(new Item(selected.toString(),getIntent().getStringExtra("title"),getIntent().getStringExtra("mime")));selectedIndex=0;}
        if(state!=null){int[] saved=state.getIntArray("order");HashSet<Integer> indices=new HashSet<>();if(saved!=null&&saved.length==items.size())for(int value:saved){if(value<0||value>=items.size()||!indices.add(value)){order.clear();break;}order.add(value);}}
        if(order.size()!=items.size()){order.clear();for(int i=0;i<items.size();i++)order.add(i);}cursor=order.indexOf(selectedIndex);
    }
    private Item current(){return items.get(order.get(cursor));}
    private static boolean validItemUri(String raw,String mime){if(raw==null||raw.isEmpty()||raw.length()>4096||raw.chars().anyMatch(c->c<=32||c==127))return false;return "content".equals(Uri.parse(raw).getScheme())
            || (mime != null && mime.startsWith("video/") ? isOnlineVideo(Uri.parse(raw)) : OnlineTrack.isOnlineUri(raw));}
    private static boolean isOnlineVideo(Uri uri) {
        return ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()))
                && uri.getHost() != null && uri.getUserInfo() == null;
    }
    private boolean kindIsAudio(Item item){
        if(item.mime.startsWith("video/"))return false;
        if(OnlineTrack.isOnlineUri(item.uri.toString())||item.mime.startsWith("audio/"))return true;
        try{String mime=getContentResolver().getType(item.uri);if(mime!=null)return mime.startsWith("audio/");}catch(Exception ignored){}
        return item.title.toLowerCase(Locale.ROOT).matches(".*\\.(mp3|m4a|aac|wav|opus|ogg|flac)$");
    }
    private void buildUi(){
        if(ui!=null)ui.release();ui=new PlayerUi(this,audio,this);final SurfaceHolder holder=ui.surface.getHolder();
        holder.addCallback(new SurfaceHolder.Callback(){
            private boolean currentHolder(){return !destroyed&&ui!=null&&ui.surface.getHolder()==holder&&engine!=null;}
            @Override public void surfaceCreated(SurfaceHolder h){if(currentHolder())engine.attachSurface(h.getSurface());}
            @Override public void surfaceChanged(SurfaceHolder h,int format,int width,int height){if(currentHolder())engine.attachSurface(h.getSurface());}
            @Override public void surfaceDestroyed(SurfaceHolder h){if(currentHolder())engine.attachSurface(null);}
        });
        ui.setTitle(displayTitle,artist,detail);ui.setArtwork(artwork);ui.setDuration(engine==null?0:engine.getDuration());ui.setProgress(engine==null?0:engine.getPosition(),engine==null?0:engine.getBufferedPercent());if(engine!=null)ui.setVideoSize(engine.getWidth(),engine.getHeight());
        if(audio)ui.setOutputRoute(engine==null?"Reprodução local":engine.getOutputRouteLabel());
        if(musicMode&&musicClient!=null)ui.setRepeatMode(musicClient.snapshot().optString("repeatMode","off"));else ui.setRepeat(repeat);ui.setShuffle(shuffle);ui.setSpeed(speed);ui.setFit(fill);ui.setFullscreen(fullscreen);ui.setQueueCount(items.size());updateNavigation();ui.setControlsVisible(controlsVisible);if(videoSubtitles!=null)videoSubtitles.bind(ui);if(!musicMode)ui.setPictureInPicture(isInPictureInPictureMode());updatePlayback();applySystemBars();
        if(playbackError!=null&&(engine==null||engine.getState()==PlaybackEngine.State.ERROR||playbackOriginForbidden))showPlaybackError();
    }
    private void load(int position,boolean autoplay){
        metadataGeneration++;playbackError=null;playbackOriginForbidden=false;artwork=null;displayTitle=current().title.isEmpty()?"Mídia":current().title;artist="";detail=audio?"Áudio local":"Vídeo local";
        boolean music=kindIsAudio(current());if(music!=audio){audio=music;if(audio){fullscreen=false;setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);}buildUi();detail=audio?"Áudio local":"Vídeo local";}
        ui.clearError();ui.setTitle(displayTitle,artist,detail);ui.setArtwork(null);ui.setDuration(0);ui.setProgress(0,0);controlsVisible=true;ui.setControlsVisible(true);updateNavigation();
        if (videoResolution != null) videoResolution.cancel(true);
        if(videoSubtitles!=null)videoSubtitles.source(current().uri);
        if (isOnlineVideo(current().uri)) {
            detail = "Vídeo online";
            ui.setTitle(displayTitle, artist, detail);
            loadOnlineVideo(current().uri, metadataGeneration, position, autoplay);
            return;
        }
        Uri sourceUri = resolveLocalUri(current());
        if (sourceUri == null) {
            playbackError = "Este arquivo não está mais disponível. O download pode ter sido movido ou excluído.";
            ui.setError(playbackError, () -> load(0, foreground));
            updatePlayback();
            return;
        }
        engine.setSource(sourceUri, position, autoplay);
        fetchMetadata(current(), metadataGeneration);
        scheduleHide();
    }

    private void showPlaybackError() {
        Runnable retry = playbackOriginForbidden ? null : () -> {
            if (!musicMode) load(0, foreground);
            else if (musicClient != null) music("retry", new JSONObject());
            else startMusic(0, true, false);
        };
        Uri page = items.isEmpty() ? null : current().uri;
        // For a refusal, only offer a known public page. Video items may hold delivery URLs.
        boolean canOpenSource = page != null && (playbackOriginForbidden
                ? OnlineTrack.isOnlineUri(page.toString()) : !musicMode && isOnlineVideo(page));
        ui.setError(playbackError, retry, canOpenSource ? () -> openSourcePage(page) : null);
    }

    private void openSourcePage(Uri page) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, page).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (android.content.ActivityNotFoundException unavailable) {
            Toast.makeText(this, "Nenhum aplicativo disponível para abrir o link.", Toast.LENGTH_LONG).show();
        }
    }

    private void loadOnlineVideo(Uri page, int generation, int position, boolean autoplay) {
        engine.beginResolving(position, autoplay);
        videoResolution = videoResolver.submit(() -> {
            try {
                JSONObject info = MediaResolver.resolveForPlayback(page.toString());
                JSONObject format = MediaResolver.playbackVideo(info);
                handler.post(() -> {
                    if (destroyed || generation != metadataGeneration) return;
                    if (current().title.isEmpty()) displayTitle = clean(info.optString("title"), 300);
                    artist = clean(info.optString("artist"), 160);
                    ui.setTitle(displayTitle, artist, detail);
                    updateVideoSession();
                    engine.setResolvedVideoSource(format.optString("url"), format.optString("audioUrl"), format.optString("manifestMime"));
                });
            } catch (Exception failure) {
                if (Thread.currentThread().isInterrupted()) return;
                handler.post(() -> {
                    if (!destroyed && generation == metadataGeneration) {
                        engine.resolutionFailed(MediaResolver.explainFailure(failure).getMessage());
                    }
                });
            }
        });
    }

    /** Validate local URI and attempt to resolve an accessible alternative. */
    private Uri resolveLocalUri(Item item) {
        Uri uri = item.uri;
        // For online URIs, use as-is (handled by PlaybackService)
        if (OnlineTrack.isOnlineUri(uri.toString())) {
            return uri;
        }
        // Quick accessibility check
        if (isUriAccessible(uri)) {
            return uri;
        }
        // Try to find alternative via MediaFileStore using trackKey from metadata
        String trackKey = item.metadata.optString("trackKey");
        if (trackKey != null && !trackKey.isEmpty()) {
            MediaFileStore files = new MediaFileStore(this);
            JSONObject alternative = files.readable(trackKey);
            if (alternative != null) {
                String altUriString = alternative.optString("uri");
                if (!altUriString.isEmpty()) {
                    Uri altUri = Uri.parse(altUriString);
                    if (isUriAccessible(altUri)) {
                        return altUri;
                    }
                }
            }
            JSONObject preferred = files.preferred(trackKey);
            if (preferred != null) {
                String prefUriString = preferred.optString("uri");
                if (!prefUriString.isEmpty()) {
                    Uri prefUri = Uri.parse(prefUriString);
                    if (isUriAccessible(prefUri)) {
                        return prefUri;
                    }
                }
            }
        }
        // As last resort for originally-online tracks, try DownloadRepository
        if (OnlineTrack.isOnlineUri(item.metadata.optString("uri"))) {
            JSONObject downloaded = new DownloadRepository(this).downloadedAudio(item.metadata.optString("uri"));
            if (downloaded != null) {
                String dlUriString = downloaded.optString("uri");
                if (!dlUriString.isEmpty()) {
                    Uri dlUri = Uri.parse(dlUriString);
                    if (isUriAccessible(dlUri)) {
                        return dlUri;
                    }
                }
            }
        }
        return null;
    }

    private boolean isUriAccessible(Uri uri) {
        if (uri == null) return false;
        try (android.os.ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(uri, "r")) {
            return pfd != null;
        } catch (Exception e) {
            return false;
        }
    }
    private void updateMusicArtwork(PlaybackService.Snapshot snapshot){
        if(items.isEmpty())return;final Item item=current();final String scope=musicClient.scope;
        final String key=scope+"|"+item.uri+"|"+snapshot.playbackUri+"|"+item.metadata.optString("artworkUrl");
        if(key.equals(musicArtworkKey)){artwork=musicArtwork==null?snapshot.artwork:musicArtwork;return;}
        musicArtworkKey=key;musicArtwork=null;artwork=snapshot.artwork;final int generation=++metadataGeneration;
        if(metadataTask!=null)metadataTask.cancel(true);
        final String local=snapshot.playbackUri;
        metadataTask=metadataWorker.submit(()->{
            Bitmap image=null;
            if(local.startsWith("content://"))image=ArtworkStore.read(this,Uri.parse(local)).artwork;
            if(image==null&&OnlineTrack.isOnlineUri(item.uri.toString()))image=ArtworkStore.readOnline(this,item.metadata).artwork;
            if(image==null&&"content".equals(item.uri.getScheme()))image=ArtworkStore.read(this,item.uri).artwork;
            final Bitmap cover=image;handler.post(()->{if(destroyed||generation!=metadataGeneration||!key.equals(musicArtworkKey)||!scope.equals(AccountStore.scope(this)))return;if(cover!=null){musicArtwork=artwork=cover;if(ui!=null)ui.setArtwork(cover);}});
        });
    }
    private void fetchMetadata(Item item,int generation){
        final boolean music=audio;
        final boolean useVideoPoster=!music&&ui.showsVideoFrost();
        if(metadataTask!=null)metadataTask.cancel(true);
        metadataTask=metadataWorker.submit(()->{
            if(destroyed||generation!=metadataGeneration||Thread.currentThread().isInterrupted())return;
            String title=item.title,creator="",description=music?"Áudio local":"Vídeo local";Bitmap image=null;MediaMetadataRetriever reader=new MediaMetadataRetriever();
            try{
                reader.setDataSource(this,item.uri);String embedded=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);if(embedded!=null&&!embedded.trim().isEmpty())title=clean(embedded,300);
                creator=clean(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),160);String album=clean(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),160);
                String mime=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE),rate=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
                String format=mime!=null&&mime.contains("mpeg")?"MP3":mime!=null&&mime.contains("mp4")?"MP4":"";
                if(!album.isEmpty()&&music)description=album;else if(!format.isEmpty()){description=format;try{long bitrate=Long.parseLong(rate);if(music&&bitrate>0&&bitrate<100_000_000)description+=" · "+Math.round(bitrate/1000.0)+" kbps";}catch(Exception ignored){}}
                if(!music)try{int width=Integer.parseInt(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)),height=Integer.parseInt(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));if(width>0&&height>0)description+=" · "+width+" × "+height;}catch(Exception ignored){}
                if(music&&!destroyed&&generation==metadataGeneration&&!Thread.currentThread().isInterrupted()){byte[] bytes=reader.getEmbeddedPicture();if(bytes!=null&&bytes.length<=8*1024*1024){
                    BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
                    if(options.outWidth>0&&options.outHeight>0&&options.outWidth<=16384&&options.outHeight<=16384){options.inSampleSize=1;while(options.outWidth/options.inSampleSize>640||options.outHeight/options.inSampleSize>640)options.inSampleSize*=2;options.inJustDecodeBounds=false;image=BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);}
                }}
                if(useVideoPoster&&android.os.Build.VERSION.SDK_INT>=27&&!Thread.currentThread().isInterrupted()){
                    image=reader.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,64,64);
                }
            }catch(Exception ignored){}finally{try{reader.release();}catch(Exception ignored){}}
            if(destroyed||generation!=metadataGeneration||Thread.currentThread().isInterrupted())return;
            final String finalTitle=title,finalCreator=creator,finalDescription=description;final Bitmap finalImage=image;
            handler.post(()->{if(destroyed||generation!=metadataGeneration)return;displayTitle=clean(finalTitle,300);artist=finalCreator;detail=finalDescription;artwork=finalImage;ui.setTitle(displayTitle,artist,detail);ui.setArtwork(artwork);updateVideoSession();});
        });
    }
    private void updateNavigation(){if(ui==null)return;if(musicMode&&musicClient!=null){JSONObject state=musicClient.snapshot();int index=state.optInt("globalIndex"),total=state.optInt("queueTotal",order.size());ui.setNavigation(index>0,index<total-1||"all".equals(state.optString("repeatMode")));ui.setQueueCount(total);}else{ui.setNavigation(cursor>0,cursor<order.size()-1);ui.setQueueCount(order.size());}}
    private void updatePlayback(){
        if(ui==null)return;String preparing=!items.isEmpty()&&OnlineTrack.isOnlineUri(current().uri.toString())?"Conectando à música…":"Preparando arquivo…";if(engine==null){ui.setPlayback(preparing,false,false);return;}PlaybackEngine.State state=engine.getState();
        String text=state==PlaybackEngine.State.LOADING?preparing:state==PlaybackEngine.State.PLAYING?"Reproduzindo":state==PlaybackEngine.State.ENDED?"Reprodução concluída":state==PlaybackEngine.State.ERROR?"Não foi possível reproduzir":"Pausado";
        boolean online=!items.isEmpty()&&OnlineTrack.isOnlineUri(current().uri.toString());ui.setPlayback(text,engine.isPlaying()||online&&state==PlaybackEngine.State.LOADING&&engine.wantsPlayback(),state!=PlaybackEngine.State.ERROR&&(online||state!=PlaybackEngine.State.LOADING));
        if(!audio&&engine.isPlaying())getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(!engine.isPlaying()){controlsVisible=true;ui.setControlsVisible(true);handler.removeCallbacks(hideControls);}else scheduleHide();
        updateVideoSession();
    }
    private void ensureVideoSession(){
        if(musicMode||videoSession!=null)return;videoSession=new MediaSession(this,"Slasher video");
        videoSession.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS|MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        videoSession.setCallback(new MediaSession.Callback(){
            @Override public void onPlay(){if((foreground||isInPictureInPictureMode())&&!musicMode&&engine!=null)engine.play();}
            @Override public void onPause(){resumeWhenForeground=false;if(engine!=null&&!musicMode)engine.pause();}
            @Override public void onStop(){resumeWhenForeground=false;if(engine!=null&&!musicMode)engine.pause();finish();}
            @Override public void onSeekTo(long value){if(engine!=null&&!musicMode)seek((int)Math.max(0,Math.min(Integer.MAX_VALUE,value)));}
            @Override public void onSkipToNext(){if(foreground&&!musicMode)next();}
            @Override public void onSkipToPrevious(){if(foreground&&!musicMode)previous();}
        },handler);
    }
    private void updateVideoSession(){
        if(videoSession==null||engine==null||musicMode)return;
        int state;switch(engine.getState()){case PLAYING:state=PlaybackState.STATE_PLAYING;break;case LOADING:state=PlaybackState.STATE_BUFFERING;break;case ENDED:state=PlaybackState.STATE_STOPPED;break;case ERROR:state=PlaybackState.STATE_ERROR;break;case IDLE:state=PlaybackState.STATE_NONE;break;default:state=PlaybackState.STATE_PAUSED;}
        long actions=PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_SEEK_TO|PlaybackState.ACTION_STOP;
        if(cursor>0)actions|=PlaybackState.ACTION_SKIP_TO_PREVIOUS;if(cursor<order.size()-1)actions|=PlaybackState.ACTION_SKIP_TO_NEXT;
        videoSession.setPlaybackState(new PlaybackState.Builder().setActions(actions).setState(state,engine.getPosition(),engine.isPlaying()?engine.getSpeed():0f,android.os.SystemClock.elapsedRealtime()).build());
        videoSession.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,displayTitle).putLong(MediaMetadata.METADATA_KEY_DURATION,engine.getDuration()).build());
        videoSession.setActive((foreground||isInPictureInPictureMode()||pipRequested)&&state!=PlaybackState.STATE_ERROR&&state!=PlaybackState.STATE_NONE);updatePipParams();
    }
    @Override public void onPrepared(int duration,int width,int height){
        if(destroyed)return;if(!audio&&width==0&&height==0&&!current().mime.startsWith("video/")){
            int position=engine.getPosition();boolean autoplay=engine.wantsPlayback();engine.release();engine=null;if(videoSession!=null){videoSession.release();videoSession=null;}audio=musicMode=true;fullscreen=false;buildUi();startMusic(position,autoplay,false);bindMusic();return;
        }
        ui.setDuration(duration);ui.setVideoSize(width,height);
        if (!audio && ui != null) {
            ui.updateVideoQualities(engine.getAvailableVideoQualities());
        }
        updatePlayback();
    }
    @Override public void onVideoFrameRendered(){if(!destroyed&&ui!=null)ui.requestVideoFrost();}
    @Override public void onStateChanged(PlaybackEngine.State state){if(!destroyed)updatePlayback();}
    @Override public void onError(String message){
        if(destroyed||ui==null)return;
        if(engine.getState()==PlaybackEngine.State.ERROR){
            playbackError=message;playbackOriginForbidden=engine.isOriginForbidden();
            controlsVisible=true;ui.setControlsVisible(true);showPlaybackError();
        }else Toast.makeText(this,message,Toast.LENGTH_LONG).show();
        updatePlayback();
    }
    @Override public void onCompletion(){if(destroyed)return;clearBookmark();if((foreground||isInPictureInPictureMode())&&!repeat&&cursor<order.size()-1){cursor++;load(0,true);}else updatePlayback();}
    @Override public void onPlaybackIntentCanceled(){resumeWhenForeground=false;}
    private void scheduleHide(){handler.removeCallbacks(hideControls);if(!audio&&engine!=null&&engine.isPlaying()&&controlsVisible)handler.postDelayed(hideControls,3500);}
    private void reveal(){controlsVisible=true;if(ui!=null)ui.setControlsVisible(true);scheduleHide();}
    @Override public void close(){finish();}
    @Override public void togglePlay(){if(engine==null)return;reveal();if(musicMode){music("toggle",new JSONObject());return;}if(engine.isPlaying()||engine.getState()==PlaybackEngine.State.LOADING&&engine.wantsPlayback())engine.pause();else engine.play();}
    @Override public void seek(int position){if(engine==null)return;if(musicMode){music("seek",Jsons.of("positionMs",position));}else{engine.seekTo(position);updateVideoSession();}ui.setProgress(engine.getPosition(),engine.getBufferedPercent());reveal();}
    @Override public void skip(int seconds){if(engine!=null)seek((int)Math.max(0,Math.min(engine.getDuration(),(long)engine.getPosition()+seconds*1000L)));}
    @Override public void previous(){if(musicMode){music("previous",new JSONObject());}else if(cursor>0){saveBookmark();cursor--;load(0,true);}reveal();}
    @Override public void next(){if(musicMode){music("next",new JSONObject());}else if(cursor<order.size()-1){saveBookmark();cursor++;load(0,true);}reveal();}
    @Override public void repeat(){if(engine==null)return;if(musicMode){music("toggleRepeat",new JSONObject());}else{repeat=!repeat;engine.setLooping(repeat);ui.setRepeat(repeat);}reveal();}
    @Override public void shuffle(){
        if(musicMode){music("toggleShuffle",new JSONObject());reveal();return;}
        int current=order.get(cursor);shuffle=!shuffle;order.clear();
        if(shuffle){order.add(current);ArrayList<Integer> rest=new ArrayList<>();for(int i=0;i<items.size();i++)if(i!=current)rest.add(i);Collections.shuffle(rest);order.addAll(rest);cursor=0;}
        else{for(int i=0;i<items.size();i++)order.add(i);cursor=current;}ui.setShuffle(shuffle);updateNavigation();reveal();
    }
    @Override public void speed(){
        reveal();int selected=0;for(int i=0;i<SPEEDS.length;i++)if(SPEEDS[i]==speed)selected=i;
        dialog=new AlertDialog.Builder(this).setTitle("Velocidade de reprodução").setSingleChoiceItems(SPEED_LABELS,selected,(d,which)->{speed=SPEEDS[which];if(musicMode){music("speed",Jsons.of("speed",speed));}else engine.setSpeed(speed);ui.setSpeed(engine.getSpeed());speed=engine.getSpeed();updateVideoSession();d.dismiss();reveal();}).setNegativeButton("Fechar",(d,w)->{}).create();
        dialog.setOnDismissListener(d->{if(dialog==d)dialog=null;scheduleHide();});PlaybackDesign.show(this,dialog,Appearance.get(this));
    }
    @Override public void queue(){
        if(musicMode){reveal();String scope=getIntent().getStringExtra("accountScope");if(scope==null)scope=AccountStore.scope(this);if(queuePanel!=null)queuePanel.close();queuePanel=new QueuePanel(this,scope,snapshot->{music("queueChanged",new JSONObject());ui.setQueueCount(snapshot.total);});queuePanel.show();return;}
        reveal();String[] titles=new String[order.size()];for(int i=0;i<titles.length;i++)titles[i]=items.get(order.get(i)).title;
        dialog=new AlertDialog.Builder(this).setTitle("Fila de reprodução · "+order.size()).setSingleChoiceItems(titles,cursor,(d,which)->{d.dismiss();if(which!=cursor){if(musicMode){music("select",Jsons.of("entryId",items.get(which).metadata.optString("entryId")));}else{saveBookmark();cursor=which;load(0,true);}}reveal();}).setNegativeButton("Fechar",(d,w)->{}).create();
        dialog.setOnDismissListener(d->{if(dialog==d)dialog=null;scheduleHide();});PlaybackDesign.show(this,dialog,Appearance.get(this));
    }
    private boolean pipSupported(){return !musicMode&&getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE);}
    private android.app.PictureInPictureParams pipParams(){
        android.app.PictureInPictureParams.Builder params=new android.app.PictureInPictureParams.Builder();
        if(engine!=null&&engine.getWidth()>0&&engine.getHeight()>0){float ratio=Math.max(1/2.39f,Math.min(2.39f,engine.getWidth()/(float)engine.getHeight()));params.setAspectRatio(new android.util.Rational(Math.round(ratio*1000),1000));}
        if(ui!=null){android.graphics.Rect rect=new android.graphics.Rect();if(ui.surface.getGlobalVisibleRect(rect)&&!rect.isEmpty())params.setSourceRectHint(rect);}
        if(android.os.Build.VERSION.SDK_INT>=31)params.setAutoEnterEnabled(engine!=null&&engine.wantsPlayback()&&engine.getDuration()>0&&getSharedPreferences("slasher_video_v1",0).getBoolean("autoPip",false)).setSeamlessResizeEnabled(true);
        return params.build();
    }
    private void updatePipParams(){if(pipSupported()&&!destroyed)try{setPictureInPictureParams(pipParams());}catch(IllegalStateException|IllegalArgumentException unavailable){}}
    @Override public void pictureInPicture(){
        if(!pipSupported()||engine==null||!engine.wantsPlayback()||engine.getDuration()<=0){Toast.makeText(this,"Reproduza o vídeo para abrir a janela flutuante.",Toast.LENGTH_SHORT).show();return;}
        if(dialog!=null)dialog.dismiss();pipRequested=true;resumeWhenForeground=false;
        try{if(!enterPictureInPictureMode(pipParams()))pipRequested=false;}catch(IllegalStateException|IllegalArgumentException unavailable){pipRequested=false;Toast.makeText(this,"A janela flutuante não está disponível neste aparelho.",Toast.LENGTH_SHORT).show();}
    }
    @Override protected void onUserLeaveHint(){super.onUserLeaveHint();if(pipSupported()&&engine!=null&&engine.wantsPlayback()&&engine.getDuration()>0&&getSharedPreferences("slasher_video_v1",0).getBoolean("autoPip",false)){if(android.os.Build.VERSION.SDK_INT<31)pictureInPicture();else pipRequested=true;}}
    @Override public void onPictureInPictureModeChanged(boolean active,Configuration config){super.onPictureInPictureModeChanged(active,config);if(musicMode)return;if(active){wasPip=true;pipRequested=false;resumeWhenForeground=false;if(dialog!=null)dialog.dismiss();handler.removeCallbacks(hideControls);}if(ui!=null)ui.setPictureInPicture(active);if(videoSubtitles!=null)videoSubtitles.visible(active||foreground);updateVideoSession();}
    @Override public void subtitles(){
        if(videoSubtitles==null||isInPictureInPictureMode())return;reveal();java.util.List<VideoSubtitleController.SubtitleChoice> choices=videoSubtitles.choices();ArrayList<String> labels=new ArrayList<>();for(VideoSubtitleController.SubtitleChoice choice:choices)labels.add((choice.id.equals(videoSubtitles.selected())?"✓ ":"")+choice.label);
        int load=labels.size();labels.add("Abrir arquivo SRT / VTT");int previous=labels.size();if(videoSubtitles.savedExternal()!=null)labels.add("Reabrir legenda anterior");else previous=-1;int text=labels.size();labels.add("Tamanho do texto · "+Math.round(videoSubtitles.textScale()*100)+"%");int delay=labels.size();labels.add("Atraso da legenda · "+videoSubtitles.delayMs()+" ms");int auto=labels.size();boolean autoPip=getSharedPreferences("slasher_video_v1",0).getBoolean("autoPip",false);labels.add("Janela ao sair · "+(autoPip?"ativada":"desativada"));final int saved=previous;
        AlertDialog menu=new AlertDialog.Builder(this).setTitle("Legendas e janela flutuante").setItems(labels.toArray(new String[0]),(d,index)->{d.dismiss();if(index<choices.size())videoSubtitles.select(choices.get(index).id);else if(index==load)pickSubtitle();else if(index==saved)loadSubtitle(videoSubtitles.savedExternal());else if(index==text)subtitleSize();else if(index==delay)subtitleDelay();else if(index==auto){getSharedPreferences("slasher_video_v1",0).edit().putBoolean("autoPip",!autoPip).apply();updatePipParams();subtitles();}}).setNegativeButton("Fechar",null).create();dialog=menu;menu.setOnDismissListener(d->{if(dialog==menu)dialog=null;scheduleHide();});PlaybackDesign.show(this,menu,Appearance.get(this));
    }
    private void subtitleSize(){String[] labels={"80%","100%","125%","150%","175%","200%"};float[] sizes={.8f,1f,1.25f,1.5f,1.75f,2f};AlertDialog menu=new AlertDialog.Builder(this).setTitle("Tamanho da legenda").setItems(labels,(d,index)->videoSubtitles.setTextScale(sizes[index])).setNegativeButton("Fechar",null).create();dialog=menu;menu.setOnDismissListener(d->{if(dialog==menu)dialog=null;scheduleHide();});PlaybackDesign.show(this,menu,Appearance.get(this));}
    private void subtitleDelay(){EditText input=new EditText(this);input.setSingleLine(true);input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);input.setText(String.valueOf(videoSubtitles.delayMs()));input.setContentDescription("Atraso em milissegundos. Positivo mostra a legenda depois; negativo, antes.");input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(6)});int pad=Math.round(20*getResources().getDisplayMetrics().density);android.widget.LinearLayout fields=new android.widget.LinearLayout(this);fields.setOrientation(android.widget.LinearLayout.VERTICAL);fields.setPadding(pad,0,pad,0);android.widget.TextView hint=new android.widget.TextView(this);hint.setText("De −30000 a 30000 ms. Positivo mostra depois; negativo, antes.");fields.addView(hint);fields.addView(input);AlertDialog edit=new AlertDialog.Builder(this).setTitle("Ajustar sincronização").setView(fields).setPositiveButton("Aplicar",null).setNeutralButton("Restaurar",(d,w)->videoSubtitles.setDelayMs(0)).setNegativeButton("Cancelar",null).create();dialog=edit;edit.setOnDismissListener(d->{if(dialog==edit)dialog=null;scheduleHide();});edit.setOnShowListener(d->edit.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{videoSubtitles.setDelayMs(Integer.parseInt(input.getText().toString()));edit.dismiss();}catch(IllegalArgumentException invalid){input.setError("Use de −30000 a 30000 ms.");}}));PlaybackDesign.show(this,edit,Appearance.get(this));}
    private void pickSubtitle(){Intent request=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);try{startActivityForResult(request,PICK_SUBTITLE);}catch(RuntimeException absent){Toast.makeText(this,"Nenhum seletor de arquivos disponível.",Toast.LENGTH_LONG).show();}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request!=PICK_SUBTITLE||result!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();if((data.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0)try{getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(SecurityException ignored){}loadSubtitle(uri);}
    private void loadSubtitle(Uri uri){if(videoSubtitles==null||uri==null)return;final VideoSubtitleController captured=videoSubtitles;metadataWorker.execute(()->{try{java.util.List<VideoSubtitleController.SubtitleChoice> choices=captured.load(uri);handler.post(()->{if(destroyed||captured!=videoSubtitles)return;for(VideoSubtitleController.SubtitleChoice choice:choices)if(choice.id.startsWith("external:"))captured.select(choice.id);subtitles();});}catch(Exception invalid){handler.post(()->{if(!destroyed)Toast.makeText(this,invalid.getMessage()==null?"Legenda indisponível. Escolha outra cópia.":invalid.getMessage(),Toast.LENGTH_LONG).show();});}});}
    @Override public void fullscreen(){if(audio)return;fullscreen=!fullscreen;setRequestedOrientation(fullscreen?ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);ui.setFullscreen(fullscreen);applySystemBars();reveal();}
    @Override public void fit(){fill=!fill;ui.setFit(fill);reveal();}
    @Override public void toggleControls(){if(audio)return;controlsVisible=!controlsVisible;ui.setControlsVisible(controlsVisible);scheduleHide();}
    @Override public void share(){
        reveal();try{Uri uri=current().uri;Intent intent=new Intent(Intent.ACTION_SEND);if(isOnlineVideo(uri)||OnlineTrack.isOnlineUri(uri.toString())){intent.setType("text/plain");intent.putExtra(Intent.EXTRA_TEXT,uri.toString());}else{intent.setType(current().mime.isEmpty()?"application/octet-stream":current().mime);intent.putExtra(Intent.EXTRA_STREAM,uri);intent.setClipData(ClipData.newRawUri(displayTitle,uri));intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);}startActivity(Intent.createChooser(intent,!audio&&isOnlineVideo(uri)?"Compartilhar link":OnlineTrack.isOnlineUri(uri.toString())?"Compartilhar música":"Compartilhar arquivo"));}
        catch(Exception unavailable){Toast.makeText(this,"Não foi possível compartilhar esse arquivo.",Toast.LENGTH_LONG).show();}
    }
    @Override public void setVideoQuality(int rendererIndex, int groupIndex, int trackIndex) {
        if (engine != null) {
            engine.selectVideoQuality(rendererIndex, groupIndex, trackIndex);
        }
    }
    @Override public List<PlaybackEngine.VideoQuality> getAvailableVideoQualities() {
        if (engine != null) {
            return engine.getAvailableVideoQualities();
        }
        return Collections.emptyList();
    }
    @Override public void setVideoTrackEnabled(boolean enabled) {
        if (engine != null) {
            engine.setVideoTrackEnabled(enabled);
            // Update UI to reflect state
            if (ui != null) {
                ui.updateVideoQualities(engine.getAvailableVideoQualities());
            }
        }
    }
    @Override public boolean isVideoTrackEnabled() {
        return engine != null && engine.isVideoTrackEnabled();
    }
    @Override public void adjustVolume(float delta) {
        // Volume adjustment is handled by system, but we can show feedback
        // The actual volume change happens via system volume keys or gesture
        if (engine != null) {
            float currentVol = 1f; // Would need to track this
            float newVol = Math.max(0, Math.min(1, currentVol + delta));
            // Volume is handled by system, this is just for feedback
        }
    }
    @Override public void adjustBrightness(float delta) {
        // Adjust screen brightness
        try {
            float currentBrightness = getWindow().getAttributes().screenBrightness;
            if (currentBrightness < 0) {
                // Use system brightness
                android.provider.Settings.System.putInt(getContentResolver(),
                    android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE,
                    android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                currentBrightness = android.provider.Settings.System.getInt(getContentResolver(),
                    android.provider.Settings.System.SCREEN_BRIGHTNESS, 255) / 255f;
            }
            float newBrightness = Math.max(0.01f, Math.min(1f, currentBrightness + delta));
            android.view.WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = newBrightness;
            getWindow().setAttributes(lp);
        } catch (Exception ignored) {}
    }
    @Override public void more(){
        if(!musicMode||items.isEmpty())return;
        String rate=String.format(Locale.US,"%.2f",engine==null?1f:engine.getSpeed()).replaceAll("0+$","").replaceAll("\\.$","").replace('.',',')+"×";
        String[] actions={"Letras da música","Adicionar a álbum ou playlist","Velocidade · "+rate,"Voltar 10 segundos","Avançar 10 segundos","Compartilhar arquivo","Fila de reprodução","Áudio · transição e equalizador","Temporizador"};
        AlertDialog menu=new AlertDialog.Builder(this).setTitle("Opções de reprodução").setItems(actions,(d,index)->{
            d.dismiss();switch(index){case 0:lyrics();break;case 1:addToCollection();break;case 2:speed();break;case 3:skip(-10);break;case 4:skip(10);break;case 5:share();break;case 6:queue();break;case 7:audioSettings();break;case 8:sleepTimer();break;}
        }).setNegativeButton("Fechar",(d,w)->{}).create();dialog=menu;menu.setOnDismissListener(d->{if(dialog==menu)dialog=null;});PlaybackDesign.show(this,menu,Appearance.get(this));
    }
    @Override public void sleepTimer(){
        if(musicClient==null||!musicClient.canControl())return;JSONObject timer=musicClient.snapshot().optJSONObject("sleepTimer");java.util.ArrayList<String> options=new java.util.ArrayList<>(java.util.Arrays.asList("5 minutos","15 minutos","30 minutos","45 minutos","60 minutos","Ao final desta música","Duração personalizada"));if(timer!=null&&(timer.optBoolean("active")||timer.optBoolean("expired")))options.add("Cancelar temporizador");
        String heading="Temporizador";if(timer!=null&&timer.optBoolean("active"))heading+=" · "+("endOfSong".equals(timer.optString("kind"))?"fim da música":timerClock(timer.optLong("remainingMs")));
        AlertDialog menu=new AlertDialog.Builder(this).setTitle(heading).setItems(options.toArray(new String[0]),(d,index)->{d.dismiss();if(index<5){int[] minutes={5,15,30,45,60};music("sleepTimer",Jsons.of("durationMs",minutes[index]*60000L));}else if(index==5)music("sleepTimer",Jsons.of("kind","endOfSong"));else if(index==6)customSleepTimer();else music("sleepTimer",Jsons.of("kind","cancel"));}).setNegativeButton("Fechar",null).create();dialog=menu;menu.setOnDismissListener(d->{if(dialog==menu)dialog=null;});PlaybackDesign.show(this,menu,Appearance.get(this));
    }
    private void customSleepTimer(){
        android.widget.LinearLayout fields=new android.widget.LinearLayout(this);fields.setOrientation(android.widget.LinearLayout.VERTICAL);int pad=Math.round(20*getResources().getDisplayMetrics().density);fields.setPadding(pad,0,pad,0);android.widget.TextView label=new android.widget.TextView(this);label.setText("Duração em minutos (1–1440)");fields.addView(label);EditText input=new EditText(this);input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);input.setSingleLine(true);input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});input.setText("30");input.selectAll();fields.addView(input);AlertDialog custom=new AlertDialog.Builder(this).setTitle("Temporizador personalizado").setView(fields).setPositiveButton("Iniciar",null).setNegativeButton("Cancelar",null).create();dialog=custom;custom.setOnDismissListener(d->{if(dialog==custom)dialog=null;});custom.setOnShowListener(d->custom.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{int minutes=Integer.parseInt(input.getText().toString());if(minutes<1||minutes>1440)throw new NumberFormatException();music("sleepTimer",Jsons.of("durationMs",minutes*60000L));custom.dismiss();}catch(NumberFormatException invalid){input.setError("Use de 1 a 1440 minutos.");}}));PlaybackDesign.show(this,custom,Appearance.get(this));input.requestFocus();
    }
    private static String timerClock(long remaining){long seconds=Math.max(0,(remaining+999)/1000);return String.format(java.util.Locale.getDefault(),"%d:%02d",seconds/60,seconds%60);}
    @Override public void audioSettings(){AlertDialog audio=AudioControlsDialog.show(this,musicClient);if(audio!=null){dialog=audio;audio.setOnDismissListener(d->{if(dialog==audio)dialog=null;});}}
    @Override public void lyrics(){
        if(!musicMode||items.isEmpty())return;
        if(lyricsPanel==null)lyricsPanel=new LyricsPanel(this,dark,new LyricsPanel.Listener(){
            @Override public Uri uri(){return items.isEmpty()||order.isEmpty()?null:current().uri;}
            @Override public String title(){return displayTitle.isEmpty()&&!items.isEmpty()?current().title:displayTitle;}
            @Override public String artist(){return artist;}
            @Override public String album(){return !items.isEmpty()&&OnlineTrack.isOnlineUri(current().uri.toString())?current().metadata.optString("album"):detail;}
            @Override public int duration(){return engine==null?0:engine.getDuration();}
            @Override public int position(){return engine==null?0:engine.getPosition();}
            @Override public boolean playing(){return engine!=null&&engine.isPlaying();}
            @Override public void seek(int milliseconds){PlayerActivity.this.seek(milliseconds);}
            @Override public void toggle(){PlayerActivity.this.togglePlay();}
            @Override public void previous(){PlayerActivity.this.previous();}
            @Override public void next(){PlayerActivity.this.next();}
        });
        lyricsPanel.show();
    }
    @Override public void addToCollection(){
        if(!musicMode||items.isEmpty())return;final String uri=current().uri.toString();
        metadataWorker.execute(()->{
            JSONObject state=new MusicRepository(this).state();ArrayList<JSONObject> groups=new ArrayList<>();
            for(String kind:new String[]{"albums","playlists"}){JSONArray rows=state.optJSONArray(kind);if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row!=null)groups.add(row);}}
            handler.post(()->{
                if(destroyed)return;String[] options=new String[groups.size()+2];options[0]="Criar álbum";options[1]="Criar playlist";
                for(int i=0;i<groups.size();i++){JSONObject group=groups.get(i);options[i+2]=("album".equals(group.optString("type"))?"Álbum · ":"Playlist · ")+group.optString("name");}
                dialog=new AlertDialog.Builder(this).setTitle("Adicionar música a…").setItems(options,(d,which)->{
                    d.dismiss();if(which<2){createCollection(which==0?"album":"playlist",uri);return;}
                    JSONObject group=groups.get(which-2);metadataWorker.execute(()->{
                        JSONObject answer=new MusicRepository(this).addToCollection(group.optString("id"),uri);
                        handler.post(()->{if(!destroyed)Toast.makeText(this,answer.optBoolean("ok")?"Música adicionada a “"+group.optString("name")+"”.":answer.optString("error","Não foi possível adicionar a música."),Toast.LENGTH_LONG).show();});
                    });
                }).setNegativeButton("Cancelar",(d,w)->{}).create();dialog.setOnDismissListener(d->{if(dialog==d)dialog=null;});PlaybackDesign.show(this,dialog,Appearance.get(this));
            });
        });
    }
    private void createCollection(String type,String uri){
        EditText input=new EditText(this);input.setSingleLine(true);input.setHint("album".equals(type)?"Nome do álbum":"Nome da playlist");input.setSelectAllOnFocus(true);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(160)});
        int padding=Math.round(24*getResources().getDisplayMetrics().density);android.widget.FrameLayout container=new android.widget.FrameLayout(this);container.setPadding(padding,padding, padding,0);container.addView(input,new android.widget.FrameLayout.LayoutParams(-1,-2));
        AlertDialog create=new AlertDialog.Builder(this).setTitle("album".equals(type)?"Criar álbum":"Criar playlist").setView(container).setPositiveButton("Criar e adicionar",null).setNegativeButton("Cancelar",(d,w)->{}).create();dialog=create;
        create.setOnDismissListener(d->{if(dialog==create)dialog=null;});
        create.setOnShowListener(d->create.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String name=input.getText().toString();create.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            metadataWorker.execute(()->{
                MusicRepository repository=new MusicRepository(this);JSONObject answer=repository.createCollection(type,name);
                if(answer.optBoolean("ok")){String id=answer.optString("id");JSONObject added=repository.addToCollection(id,uri);if(!added.optBoolean("ok")){repository.deleteCollection(id);answer=added;}}
                final JSONObject result=answer;handler.post(()->{if(destroyed)return;if(result.optBoolean("ok")){create.dismiss();Toast.makeText(this,"Música adicionada.",Toast.LENGTH_SHORT).show();}else{input.setError(result.optString("error","Não foi possível salvar."));create.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);}});
            });
        }));PlaybackDesign.show(this,create,Appearance.get(this));input.requestFocus();
    }
    private void applySystemBars(){
        fullscreenBack.setEnabled(fullscreen && !audio);
        Appearance palette=Appearance.get(this,!audio);
        int background=audio?palette.background:0xff000000;
        getWindow().setStatusBarColor(background);getWindow().setNavigationBarColor(background);int flags=View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        if(fullscreen&&!audio)flags|=View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;getWindow().getDecorView().setSystemUiVisibility(flags);
        androidx.core.view.WindowInsetsControllerCompat bars=
                androidx.core.view.WindowCompat.getInsetsController(getWindow(),getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(!palette.dark);
        bars.setAppearanceLightNavigationBars(!palette.dark);
    }
    @Override public void onConfigurationChanged(Configuration config){super.onConfigurationChanged(config);if(ui==null)return;buildUi();if(!isInPictureInPictureMode())reveal();updatePipParams();}
    @Override public boolean onKeyDown(int code,KeyEvent event){
        if(engine==null)return super.onKeyDown(code,event);
        if(code==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE||code==KeyEvent.KEYCODE_SPACE){if(event.getRepeatCount()==0)togglePlay();return true;}
        if(code==KeyEvent.KEYCODE_MEDIA_PLAY){engine.play();return true;}if(code==KeyEvent.KEYCODE_MEDIA_PAUSE){engine.pause();return true;}if(code==KeyEvent.KEYCODE_MEDIA_NEXT){next();return true;}if(code==KeyEvent.KEYCODE_MEDIA_PREVIOUS){previous();return true;}return super.onKeyDown(code,event);
    }
    @Override protected void onResume(){super.onResume();foreground=true;wasPip=pipRequested=false;if(videoSubtitles!=null)videoSubtitles.visible(true);lastRouteRead=0;if(lyricsPanel!=null)lyricsPanel.onHostResume();if(!musicMode&&engine!=null&&resumeWhenForeground){resumeWhenForeground=false;engine.play();}updateVideoSession();handler.removeCallbacks(tick);handler.post(tick);scheduleHide();}
    @Override protected void onPause(){
        foreground=false;if(lyricsPanel!=null)lyricsPanel.onHostPause();handler.removeCallbacks(tick);handler.removeCallbacks(hideControls);if(!musicMode&&engine!=null){saveBookmark();boolean inPip=isInPictureInPictureMode()||pipRequested;resumeWhenForeground=!inPip&&engine.wantsPlayback();if(!inPip)engine.pause();if(videoSubtitles!=null)videoSubtitles.visible(inPip);}updateVideoSession();getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);super.onPause();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        if(engine!=null&&!items.isEmpty()){
            JSONArray queue=queueJson();
            state.putString("queue",queue.toString());state.putString("activeUri",current().uri.toString());state.putInt("position",engine.getPosition());state.putBoolean("playing",engine.wantsPlayback()||resumeWhenForeground);int[] indices=new int[order.size()];for(int i=0;i<indices.length;i++)indices[i]=order.get(i);state.putIntArray("order",indices);
            state.putBoolean("repeat",repeat);state.putBoolean("shuffle",shuffle);state.putFloat("speed",speed);state.putBoolean("fullscreen",fullscreen);state.putBoolean("fill",fill);
        }super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy(){destroyed=true;metadataGeneration++;if(videoSubtitles!=null)videoSubtitles.close();if(lyricsPanel!=null)lyricsPanel.close();if(queuePanel!=null)queuePanel.close();handler.removeCallbacksAndMessages(null);metadataWorker.shutdownNow();videoResolver.shutdownNow();if(dialog!=null)dialog.dismiss();if(musicMode)unbindMusic();else if(engine!=null)engine.release();if(videoSession!=null){videoSession.setActive(false);videoSession.release();}if(ui!=null)ui.release();super.onDestroy();}
    private String bookmarkKey(){
        String identity = current().uri.toString();
        if (isOnlineVideo(current().uri)) identity = videoScope + ":" + identity;
        return "video_" + android.util.Base64.encodeToString(
                identity.getBytes(java.nio.charset.StandardCharsets.UTF_8), android.util.Base64.NO_WRAP);
    }
    private SharedPreferences bookmarks(){return getSharedPreferences("slasher_player_v1",MODE_PRIVATE);}
    private int readBookmark(){return audio?0:Math.max(0,bookmarks().getInt(bookmarkKey(),getIntent().getIntExtra("recoveredPositionMs",0)));}
    private void saveBookmark(){
        if(audio||engine==null||items.isEmpty())return;int duration=engine.getDuration(),position=engine.getPosition();if(duration<=0)return;SharedPreferences prefs=bookmarks();SharedPreferences.Editor edit=prefs.edit();if(prefs.getAll().size()>40)edit.clear();if(position>1000&&position<duration-2000)edit.putInt(bookmarkKey(),position);else edit.remove(bookmarkKey());edit.apply();
        saveVideoRecovery(position>1000&&position<duration-2000?position:0);
    }
    private void clearBookmark(){
        if(audio||items.isEmpty())return;
        bookmarks().edit().remove(bookmarkKey()).apply();
        saveVideoRecovery(0);
    }
    private void saveVideoRecovery(int position){
        String scope=videoScope;
        if(scope==null||"guest".equals(scope)||!scope.equals(AccountStore.scope(this)))return;
        Item track=current();
        if (isOnlineVideo(track.uri)) return;
        android.content.Context context=getApplicationContext();
        VIDEO_RECOVERY.execute(()->{
            try{
                MediaFileStore files=new MediaFileStore(context);
                JSONObject row=files.indexed(track.uri);
                if(row==null)row=files.index(track.uri);
                Jsons.put(row,"mime",track.mime.startsWith("video/")?track.mime:"video/mp4");
                Jsons.put(row,"title",track.title);
                new RecoveryMedia(context,scope).remember(row,position);
            }catch(RuntimeException ignored){/* Local playback and its position are independent from account recovery. */}
        });
    }
    private static float validSpeed(float value){for(float allowed:SPEEDS)if(value==allowed)return value;return 1f;}
    private static String clean(String value,int limit){if(value==null)return "";String text=value.replaceAll("[\\p{Cntrl}]"," ").trim();return text.length()>limit?text.substring(0,limit):text;}
}
