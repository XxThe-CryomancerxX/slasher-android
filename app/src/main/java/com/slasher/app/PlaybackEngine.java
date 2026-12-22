// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import android.content.*;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
import android.os.*;
import android.view.Surface;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.VideoSize;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.datasource.*;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.exoplayer.trackselection.MappingTrackSelector;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Main-thread Media3 facade. One explicit focus owner; resolving addresses remain transient. */
@OptIn(markerClass = UnstableApi.class)
public final class PlaybackEngine {
 public enum State { IDLE,LOADING,PLAYING,PAUSED,ENDED,ERROR }
 public interface Listener {
  void onPrepared(int duration,int width,int height);void onStateChanged(State state);void onError(String message);void onCompletion();
  default void onVideoFrameRendered(){}
  default void onPlaybackIntentCanceled(){}default void onFocusSuspended(){}default void onAudibleStateChanged(){}
 }
 private final Context context;private final Listener listener;private final Handler main=new Handler(Looper.getMainLooper());
 private final AudioManager audioManager;private final boolean ownsPlayer,focusOwner;private final BooleanSupplier authorized;
 private final AudioAttributes attributes=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
 private Player player;private AudioFocusRequest focusRequest;private Surface surface;
 private PcmEqualizer equalizer;
 private boolean prepared,resolving,receiverRegistered,focusRequested,hasFocus,focusTransientLoss,ducked,looping,seeking;
 private long generation,focusGeneration,preparedGeneration=-1;private float volume=1f;
 private volatile State state=State.IDLE;private volatile boolean released,playWhenReady,audible;
 private boolean originForbidden;
 private volatile int duration,width,height,position,bufferedPercent;private volatile float speed=1f;
 private JSONObject logical=new JSONObject();private byte[] artwork;
 private final BroadcastReceiver noisyReceiver=new BroadcastReceiver(){@Override public void onReceive(Context ignored,Intent intent){dispatch(()->{pause();listener.onPlaybackIntentCanceled();});}};
 private final Runnable ticker=new Runnable(){@Override public void run(){if(released)return;sample();main.postDelayed(this,100);}};
 private final Player.Listener events=new Player.Listener(){
  @Override public void onPlaybackStateChanged(int value){
   if(released)return;
   if(value==Player.STATE_READY&&preparedGeneration!=generation){prepared=true;resolving=false;preparedGeneration=generation;sample();listener.onPrepared(duration,width,height);if(playWhenReady&&ownsPlayer)startPlayback();}
   if(value==Player.STATE_ENDED&&player.getPlaybackState()==Player.STATE_ENDED){playWhenReady=false;abandonFocus();sample();listener.onCompletion();return;}
   sample();
  }
  @Override public void onIsPlayingChanged(boolean playing){sample();listener.onAudibleStateChanged();}
  @Override public void onRenderedFirstFrame(){if(!released)listener.onVideoFrameRendered();}
  @Override public void onVideoSizeChanged(VideoSize size){width=size.width;height=size.height;sample();}
  @Override public void onPlayerError(PlaybackException error){
   originForbidden=PlaybackLoadPolicy.isOriginForbidden(error);
   if(originForbidden){fail("A origem recusou a reprodução direta (HTTP 403).");return;}
   fail(error.errorCode==PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
       ?"Este arquivo não está mais disponível. Vincule outra cópia ou ouça a versão online."
       :"Não foi possível reproduzir. Verifique a conexão ou escolha outra cópia do arquivo.");
  }
  @Override public void onPositionDiscontinuity(Player.PositionInfo oldPosition,Player.PositionInfo newPosition,int reason){position=clamp(newPosition.positionMs);seeking=false;listener.onAudibleStateChanged();sample();}
  @Override public void onEvents(Player source,Player.Events changes){sample();}
 };
 public PlaybackEngine(Context context,Listener listener){this(context,listener,true);}
 PlaybackEngine(Context context,Listener listener,boolean focusOwner){this(context,listener,focusOwner,null,false);}
 PlaybackEngine(Context context,Listener listener,boolean focusOwner,boolean musicEqualizer){this(context,listener,focusOwner,null,musicEqualizer);}
 PlaybackEngine(Context context,Listener listener,EmbeddedSubtitleTimeline subtitles){this(context,listener,true,subtitles,false);}
 private PlaybackEngine(Context context,Listener listener,boolean focusOwner,EmbeddedSubtitleTimeline subtitles,boolean musicEqualizer){
  if(Looper.myLooper()!=Looper.getMainLooper())throw new IllegalStateException("Crie o player na thread principal.");
  this.context=context.getApplicationContext();this.listener=Objects.requireNonNull(listener);ownsPlayer=true;this.focusOwner=focusOwner;authorized=()->true;audioManager=this.context.getSystemService(AudioManager.class);
  DefaultDataSource.Factory data=new DefaultDataSource.Factory(this.context,new DefaultHttpDataSource.Factory().setConnectTimeoutMs(15000).setReadTimeoutMs(15000).setAllowCrossProtocolRedirects(false));
  PcmEqualizer processor=musicEqualizer?new PcmEqualizer():null;
  equalizer=processor;
  androidx.media3.exoplayer.DefaultRenderersFactory renderers=new androidx.media3.exoplayer.DefaultRenderersFactory(this.context){
   @Override protected void buildTextRenderers(Context ctx,androidx.media3.exoplayer.text.TextOutput output,Looper looper,int mode,ArrayList<androidx.media3.exoplayer.Renderer> out){int before=out.size();super.buildTextRenderers(ctx,output,looper,mode,out);if(subtitles!=null)for(int i=before;i<out.size();i++)out.set(i,subtitles.wrap(out.get(i)));}
   @Override protected androidx.media3.exoplayer.audio.AudioSink buildAudioSink(Context ctx,boolean floatOutput,boolean hardwareSpeed) {
    if(processor==null)return super.buildAudioSink(ctx,floatOutput,hardwareSpeed);
    androidx.media3.exoplayer.audio.AudioSink pcm=new androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(ctx)
        .setEnableAudioOutputPlaybackParameters(hardwareSpeed)
        .setAudioProcessors(new androidx.media3.common.audio.AudioProcessor[]{processor}).build();
    return new androidx.media3.exoplayer.audio.ForwardingAudioSink(pcm) {
     @Override public boolean supportsFormat(androidx.media3.common.Format format) {
      return getFormatSupport(format)!=SINK_FORMAT_UNSUPPORTED;
     }
     @Override public int getFormatSupport(androidx.media3.common.Format format) {
      // Decode compressed passthrough formats so the equalizer can change during a track.
      return androidx.media3.common.MimeTypes.AUDIO_RAW.equals(format.sampleMimeType)
          ?super.getFormatSupport(format):SINK_FORMAT_UNSUPPORTED;
     }
    };
   }
  };
  ExoPlayer.Builder builder=new ExoPlayer.Builder(this.context,renderers);
  // Only music starts with a shorter buffer. Keep the recovery thresholds for slow networks.
  if(musicEqualizer)builder.setLoadControl(new androidx.media3.exoplayer.DefaultLoadControl.Builder()
      .setBufferDurationsMsForStreaming(50000,50000,400,2000)
      .setBufferDurationsMsForLocalPlayback(1000,50000,150,1000).build());
  player=builder.setMediaSourceFactory(new DefaultMediaSourceFactory(data)).setAudioAttributes(new androidx.media3.common.AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),false).setHandleAudioBecomingNoisy(false).setWakeMode(C.WAKE_MODE_NETWORK).build();
  player.addListener(events);main.post(ticker);
 }
 /** UI-owned facade over a scoped MediaController. It never requests a second audio focus. */
 PlaybackEngine(Context context,Player controller,Listener listener,BooleanSupplier authorized){
  this.context=context.getApplicationContext();this.listener=listener;player=controller;this.authorized=authorized;ownsPlayer=focusOwner=false;audioManager=this.context.getSystemService(AudioManager.class);player.addListener(events);main.post(ticker);
 }
 public Player media3Player(){return player;}
 public void setLogicalTrack(JSONObject metadata){dispatch(()->{JSONObject clean=TrackKeys.portable(metadata);if(logical.toString().equals(clean.toString()))return;logical=clean;updateDisplay();});}
 String logicalKey(){return logical.optString("trackKey");}
 MediaItem displayItem(){String key=logical.optString("trackKey",logical.optString("id","slasher:current"));return new MediaItem.Builder().setMediaId(key).setMediaMetadata(metadata()).build();}
 private MediaMetadata metadata(){MediaMetadata.Builder metadata=new MediaMetadata.Builder().setTitle(logical.optString("title","Música")).setArtist(logical.optString("artist")).setAlbumTitle(logical.optString("album")).setIsPlayable(true).setIsBrowsable(false).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC);if(artwork!=null)metadata.setArtworkData(artwork,MediaMetadata.PICTURE_TYPE_FRONT_COVER);return metadata.build();}
 private Bitmap lastArtwork;
 void setArtwork(Bitmap image){dispatch(()->{if(lastArtwork==image)return;lastArtwork=image;artwork=null;if(image!=null){ByteArrayOutputStream out=new ByteArrayOutputStream();image.compress(Bitmap.CompressFormat.PNG,100,out);artwork=out.toByteArray();}updateDisplay();});}
 private void updateDisplay(){if(ownsPlayer&&player.getCurrentMediaItem()!=null){MediaItem current=player.getCurrentMediaItem();player.replaceMediaItem(0,current.buildUpon().setMediaId(displayItem().mediaId).setMediaMetadata(metadata()).build());}}
 public void setSource(Uri uri,int startPosition,boolean autoplay){dispatch(()->open(uri,startPosition,autoplay,Collections.emptyMap(),true));}
 public void beginResolving(int startPosition,boolean autoplay){dispatch(()->{reset(startPosition,autoplay);resolving=true;registerNoisy();change(State.LOADING);});}
 public void restorePaused(int startPosition){dispatch(()->{reset(startPosition,false);resolving=false;change(State.PAUSED);});}
 void setResolvedLocalSource(Uri uri){
  dispatch(()->{if(resolving)open(uri,position,playWhenReady,Collections.emptyMap(),false);});
 }
 public void setResolvedAudioSource(String url,Map<String,String> headers){dispatch(()->{if(!resolving)return;Uri uri=Uri.parse(url);if(!Arrays.asList("http","https").contains(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null){fail("O link desta música é inválido.");return;}open(uri,position,playWhenReady,headers,false);});}
 public void resolutionFailed(String message){dispatch(()->fail(message));}
 private void reset(int at,boolean autoplay){originForbidden=false;generation++;prepared=false;preparedGeneration=-1;resolving=seeking=false;position=Math.max(0,at);duration=width=height=bufferedPercent=0;playWhenReady=autoplay;if(ownsPlayer){player.stop();player.clearMediaItems();}abandonFocus();}
 void setResolvedVideoSource(String videoUrl, String audioUrl, String manifestMime) {
  dispatch(() -> {
   if (resolving) open(Uri.parse(videoUrl), position, playWhenReady, Collections.emptyMap(), false, audioUrl, manifestMime);
  });
 }
 private void open(Uri uri,int at,boolean autoplay,Map<String,String> headers,boolean reset){
  open(uri,at,autoplay,headers,reset,"","");
 }
 private void open(Uri uri,int at,boolean autoplay,Map<String,String> headers,boolean reset,String audioUrl,String manifestMime){
  if(!ownsPlayer||uri==null)return;
  if(reset)reset(at,autoplay);else{prepared=false;resolving=false;position=Math.max(0,at);}
  if(logical.optString("trackKey").isEmpty())try{logical=TrackKeys.portable(Jsons.of("uri",uri.toString()));}catch(Exception noIdentity){}
  registerNoisy();change(State.LOADING);
  DefaultHttpDataSource.Factory http=new DefaultHttpDataSource.Factory().setConnectTimeoutMs(15000).setReadTimeoutMs(15000).setAllowCrossProtocolRedirects(false).setDefaultRequestProperties(new HashMap<>(headers));
  if ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) http.setUserAgent(MediaResolver.userAgent());
  // Remote playlists must never resolve nested URLs through local file/content providers.
  boolean remote = "http".equals(uri.getScheme()) || "https".equals(uri.getScheme());
  DefaultMediaSourceFactory factory = new DefaultMediaSourceFactory(remote ? http : new DefaultDataSource.Factory(context,http))
      .setLoadErrorHandlingPolicy(new PlaybackLoadPolicy());
  MediaItem.Builder item = displayItem().buildUpon().setUri(uri);
  if (!manifestMime.isEmpty()) item.setMimeType(manifestMime);
  androidx.media3.exoplayer.source.MediaSource source = factory.createMediaSource(item.build());
  if (!audioUrl.isEmpty()) {
   source = new androidx.media3.exoplayer.source.MergingMediaSource(true, true, source,
           factory.createMediaSource(MediaItem.fromUri(audioUrl)));
  }
  ((ExoPlayer)player).setMediaSource(source,position);if(surface!=null)player.setVideoSurface(surface);player.setPlaybackSpeed(speed);player.setRepeatMode(looping?Player.REPEAT_MODE_ONE:Player.REPEAT_MODE_OFF);player.setPlayWhenReady(false);player.prepare();
 }
 /** A new decoder for the same logical listen. Position and the latest play intent are captured on main. */
 void handoffLocal(String expectedKey,Uri uri){dispatch(()->{if(!expectedKey.equals(logicalKey()))return;int at=getPosition();boolean wanted=wantsPlayback();open(uri,at,wanted,Collections.emptyMap(),true);});}
 /** Adopt a prepared music decoder while this facade keeps the single audio-focus request. */
 void adoptPrepared(PlaybackEngine incoming){
  if(Looper.myLooper()!=main.getLooper()||!ownsPlayer||!incoming.ownsPlayer||incoming.focusOwner||!incoming.prepared)throw new IllegalStateException("Decoder de transição indisponível.");
  Player old=player;player.removeListener(events);incoming.player.removeListener(incoming.events);player=incoming.player;incoming.player=old;player.addListener(events);incoming.player.addListener(incoming.events);
  PcmEqualizer previousEq=equalizer;equalizer=incoming.equalizer;incoming.equalizer=previousEq;
  JSONObject before=logical;logical=incoming.logical;incoming.logical=before;byte[] cover=artwork;artwork=incoming.artwork;incoming.artwork=cover;Bitmap image=lastArtwork;lastArtwork=incoming.lastArtwork;incoming.lastArtwork=image;
  originForbidden=false;generation++;incoming.generation++;preparedGeneration=generation;incoming.preparedGeneration=incoming.generation;prepared=incoming.prepared=true;resolving=incoming.resolving=false;playWhenReady=player.getPlayWhenReady();incoming.playWhenReady=old.getPlayWhenReady();sample();incoming.sample();
 }
 void requirePcm(boolean required){dispatch(()->{if(!ownsPlayer)return;androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences preferences=new androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.Builder().setAudioOffloadMode(required?androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED:androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED).build();player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setAudioOffloadPreferences(preferences).build());});}
 void setEqualizer(boolean enabled,int[] bands){dispatch(()->{if(equalizer!=null)equalizer.setCurve(enabled,bands);});}
 public void attachSurface(Surface surface){dispatch(()->{this.surface=surface;if(surface==null)player.clearVideoSurface();else player.setVideoSurface(surface);});}
 public void play(){dispatch(()->{if(!ownsPlayer){player.play();return;}playWhenReady=true;if(prepared)startPlayback();else sample();});}
 private void startPlayback(){
  if(released||!playWhenReady||!prepared)return;if(focusTransientLoss)return;
  if(focusOwner&&!requestFocus()){playWhenReady=false;player.pause();change(State.PAUSED);listener.onError("O áudio está em uso. Toque em reproduzir para tentar novamente.");return;}
  applyVolume();player.play();sample();
 }
 public void pause(){dispatch(()->{if(!ownsPlayer){player.pause();return;}playWhenReady=false;player.pause();abandonFocus();sample();});}
 public void seekTo(int milliseconds){dispatch(()->{final int target=Math.max(0,milliseconds);position=target;if(!ownsPlayer){player.seekTo(target);return;}if(!prepared)return;seeking=true;listener.onAudibleStateChanged();player.seekTo(target);main.post(()->{if(!released){seeking=false;sample();listener.onAudibleStateChanged();}});});}
 public void setSpeed(float rate){if(!Float.isFinite(rate)||rate<.25f||rate>3f)return;dispatch(()->{speed=rate;player.setPlaybackSpeed(rate);sample();});}
 public void setLooping(boolean repeat){dispatch(()->{looping=repeat;player.setRepeatMode(repeat?Player.REPEAT_MODE_ONE:Player.REPEAT_MODE_OFF);});}
 void setVolume(float value){dispatch(()->{volume=Math.max(0,Math.min(1,value));applyVolume();sample();});}
 int suppressionReason(){return focusOwner&&playWhenReady&&!hasFocus?Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS:Player.PLAYBACK_SUPPRESSION_REASON_NONE;}
 int audioSessionId(){return player.getAudioSessionId();}
 boolean prepared(){return prepared;}
 private boolean requestFocus(){
  if(!focusOwner)return true;if(hasFocus)return true;if(audioManager==null)return false;if(focusRequested)abandonFocus();
  try{long token=++focusGeneration;focusRequest=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes).setAcceptsDelayedFocusGain(false).setWillPauseWhenDucked(false).setOnAudioFocusChangeListener(change->{if(token==focusGeneration)onAudioFocusChanged(change);},main).build();focusRequested=true;hasFocus=audioManager.requestAudioFocus(focusRequest)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;if(!hasFocus)focusRequested=false;return hasFocus;}catch(RuntimeException unavailable){abandonFocus();return false;}
 }
 private void onAudioFocusChanged(int change){
  if(released||!ownsPlayer)return;
  switch(change){
   case AudioManager.AUDIOFOCUS_GAIN:if(!focusRequested)return;hasFocus=true;focusTransientLoss=ducked=false;applyVolume();if(playWhenReady&&prepared)startPlayback();break;
   case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:if(!focusRequested)return;ducked=true;listener.onFocusSuspended();applyVolume();break;
   case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:if(!focusRequested)return;hasFocus=false;focusTransientLoss=true;player.pause();listener.onFocusSuspended();sample();break;
   case AudioManager.AUDIOFOCUS_LOSS:if(!focusRequested)return;playWhenReady=false;player.pause();abandonFocus();sample();listener.onPlaybackIntentCanceled();break;
   default:break;
  }
 }
 private void applyVolume(){player.setVolume(volume*(ducked?.2f:1f));}
 private void abandonFocus(){AudioFocusRequest previous=focusRequest;boolean requested=focusRequested;focusRequest=null;focusGeneration++;focusRequested=hasFocus=focusTransientLoss=ducked=false;if(requested&&previous!=null&&audioManager!=null)try{audioManager.abandonAudioFocusRequest(previous);}catch(RuntimeException ignored){}}
 private void registerNoisy(){if(receiverRegistered||!ownsPlayer||!focusOwner)return;IntentFilter filter=new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);if(Build.VERSION.SDK_INT>=33)context.registerReceiver(noisyReceiver,filter,Context.RECEIVER_NOT_EXPORTED);else context.registerReceiver(noisyReceiver,filter);receiverRegistered=true;}
 private void unregisterNoisy(){if(!receiverRegistered)return;receiverRegistered=false;try{context.unregisterReceiver(noisyReceiver);}catch(IllegalArgumentException ignored){}}
 private void fail(String message){if(released)return;playWhenReady=false;resolving=prepared=false;if(ownsPlayer)player.stop();abandonFocus();unregisterNoisy();audible=false;change(State.ERROR);listener.onError(message);}
 private void change(State next){if(state!=next){state=next;listener.onStateChanged(next);}}
 private void sample(){
  if(released)return;if(!ownsPlayer)playWhenReady=player.getPlayWhenReady();
  if(prepared||!ownsPlayer){position=clamp(player.getCurrentPosition());duration=player.getDuration()==C.TIME_UNSET?0:clamp(player.getDuration());VideoSize size=player.getVideoSize();width=size.width;height=size.height;bufferedPercent=player.getBufferedPercentage();speed=player.getPlaybackParameters().speed;}
  audible=player.isPlaying()&&!seeking&&(!focusOwner||hasFocus)&&volume>0;
  if(state==State.ERROR&&player.getPlayerError()!=null)return;
  if(resolving){change(State.LOADING);return;}
  if(player.getPlaybackState()==Player.STATE_ENDED)change(State.ENDED);
  else if(player.getPlaybackState()==Player.STATE_BUFFERING)change(State.LOADING);
  else if(player.getPlaybackState()==Player.STATE_READY)change(player.isPlaying()?State.PLAYING:State.PAUSED);
 }
 private void dispatch(Runnable action){if(released)return;if(Looper.myLooper()==main.getLooper()){if(authorized.getAsBoolean())action.run();}else main.post(()->{if(!released&&authorized.getAsBoolean())action.run();});}
 private static int clamp(long value){return (int)Math.max(0,Math.min(Integer.MAX_VALUE,value));}
 public int getPosition(){if(!released&&Looper.myLooper()==main.getLooper()&&(prepared||!ownsPlayer))position=clamp(player.getCurrentPosition());return position;}
 boolean isOriginForbidden(){return originForbidden;}
 public int getDuration(){return duration;}public int getWidth(){return width;}public int getHeight(){return height;}public float getSpeed(){return speed;}public int getBufferedPercent(){return bufferedPercent;}public State getState(){return state;}
 public boolean isPlaying(){return !released&&state==State.PLAYING;}public boolean wantsPlayback(){return !released&&playWhenReady;}public boolean isAudiblePlayback(){return !released&&audible;}
 public String getOutputRouteLabel(){
  if(released||Looper.myLooper()!=main.getLooper())return "Saída de áudio do Android";
  try{CharSequence name;if(Build.VERSION.SDK_INT>=30){java.util.List<android.media.MediaRoute2Info> routes=android.media.MediaRouter2.getInstance(context).getSystemController().getSelectedRoutes();name=routes.isEmpty()?null:routes.get(0).getName();}else{android.media.MediaRouter router=(android.media.MediaRouter)context.getSystemService(Context.MEDIA_ROUTER_SERVICE);android.media.MediaRouter.RouteInfo route=router==null?null:router.getSelectedRoute(android.media.MediaRouter.ROUTE_TYPE_LIVE_AUDIO);name=route==null?null:route.getName();}String text=name==null?"":OnlineTrack.text(name.toString(),80);return text.isEmpty()?"Saída de áudio do Android":text;}catch(RuntimeException unsupported){return "Saída de áudio do Android";}
 }

 /** Video quality selection - returns list of available video tracks with quality info */
 public List<VideoQuality> getAvailableVideoQualities() {
     if (released || !prepared || !ownsPlayer) return Collections.emptyList();
     if (Looper.myLooper() != main.getLooper()) return Collections.emptyList();

     List<VideoQuality> qualities = new ArrayList<>();
     try {
         DefaultTrackSelector trackSelector = (DefaultTrackSelector) ((ExoPlayer) player).getTrackSelector();
         MappingTrackSelector.MappedTrackInfo trackInfo = trackSelector.getCurrentMappedTrackInfo();
         if (trackInfo != null) {
             for (int i = 0; i < trackInfo.getRendererCount(); i++) {
                 Object groups = trackInfo.getTrackGroups(i);
                 if (groups != null) {
                     // Use reflection to handle different API versions
                     try {
                         java.lang.reflect.Method lengthMethod = groups.getClass().getMethod("length");
                         int length = (int) lengthMethod.invoke(groups);
                         java.lang.reflect.Method getMethod = groups.getClass().getMethod("get", int.class);
                         for (int g = 0; g < length; g++) {
                             TrackGroup group = (TrackGroup) getMethod.invoke(groups, g);
                             for (int t = 0; t < group.length; t++) {
                                 androidx.media3.common.Format format = group.getFormat(t);
                                 if (format.height > 0 || format.width > 0) {
                                     String label = format.height > 0 ? format.height + "p" : "Auto";
                                     if (format.frameRate > 0) label += " @" + Math.round(format.frameRate) + "fps";
                                     if (format.bitrate > 0) label += " · " + (format.bitrate / 1000) + "kbps";
                                     qualities.add(new VideoQuality(i, g, t, label, format.height, format.width, format.bitrate, format.frameRate));
                                 }
                             }
                         }
                     } catch (Exception ignored) {}
                 }
             }
         }
     } catch (Exception ignored) {}
     return qualities;
 }

 /** Select a specific video quality by renderer index, group index and track index */
 public void selectVideoQuality(int rendererIndex, int groupIndex, int trackIndex) {
     if (released || !prepared || !ownsPlayer) return;
     dispatch(() -> {
         try {
             DefaultTrackSelector trackSelector = (DefaultTrackSelector) ((ExoPlayer) player).getTrackSelector();
             MappingTrackSelector.MappedTrackInfo trackInfo = trackSelector.getCurrentMappedTrackInfo();
             if (trackInfo != null && rendererIndex < trackInfo.getRendererCount()) {
                 Object groups = trackInfo.getTrackGroups(rendererIndex);
                 if (groups != null) {
                     try {
                         java.lang.reflect.Method lengthMethod = groups.getClass().getMethod("length");
                         int length = (int) lengthMethod.invoke(groups);
                         if (groupIndex < length) {
                             java.lang.reflect.Method getMethod = groups.getClass().getMethod("get", int.class);
                             TrackGroup group = (TrackGroup) getMethod.invoke(groups, groupIndex);
                             if (trackIndex < group.length) {
                                 TrackSelectionOverride override = new TrackSelectionOverride(group, trackIndex);
                                 TrackSelectionParameters.Builder builder = trackSelector.getParameters().buildUpon()
                                         .setRendererDisabled(rendererIndex, false);
                                 // Try different API methods for adding override
                                 try {
                                     builder.getClass().getMethod("setOverrideForRenderer", int.class, TrackSelectionOverride.class)
                                             .invoke(builder, rendererIndex, override);
                                 } catch (Exception e) {
                                     try {
                                         builder.getClass().getMethod("addOverride", TrackSelectionOverride.class)
                                                 .invoke(builder, override);
                                     } catch (Exception ignored) {}
                                 }
                                 TrackSelectionParameters params = (TrackSelectionParameters) builder.getClass().getMethod("build").invoke(builder);
                                 trackSelector.setParameters(params);
                             }
                         }
                     } catch (Exception ignored) {}
                 }
             }
         } catch (Exception ignored) {}
     });
 }

 /** Enable/disable video track for background audio mode */
 public void setVideoTrackEnabled(boolean enabled) {
     if (released || !ownsPlayer) return;
     dispatch(() -> {
         try {
             DefaultTrackSelector trackSelector = (DefaultTrackSelector) ((ExoPlayer) player).getTrackSelector();
             TrackSelectionParameters params = trackSelector.getParameters().buildUpon()
                     .setRendererDisabled(C.TRACK_TYPE_VIDEO, !enabled)
                     .build();
             trackSelector.setParameters(params);
         } catch (Exception ignored) {}
     });
 }

 /** Check if video track is currently enabled */
 public boolean isVideoTrackEnabled() {
     if (released || !ownsPlayer) return true;
     try {
         DefaultTrackSelector trackSelector = (DefaultTrackSelector) ((ExoPlayer) player).getTrackSelector();
         return !trackSelector.getParameters().getRendererDisabled(C.TRACK_TYPE_VIDEO);
     } catch (Exception e) {
         return true;
     }
 }

 /** Get available chapters if any */
 public List<Chapter> getChapters() {
     if (released || !prepared || !ownsPlayer) return Collections.emptyList();
     if (Looper.myLooper() != main.getLooper()) return Collections.emptyList();

     List<Chapter> chapters = new ArrayList<>();
     try {
         MediaItem mediaItem = player.getCurrentMediaItem();
         if (mediaItem != null && mediaItem.mediaMetadata != null) {
             // ExoPlayer chapters are in MediaMetadata
             // For now return empty - chapters would need to be parsed from media source
         }
     } catch (Exception ignored) {}
     return chapters;
 }

 /** Video quality info class */
 public static class VideoQuality {
     public final int rendererIndex;
     public final int groupIndex;
     public final int trackIndex;
     public final String label;
     public final int height;
     public final int width;
     public final long bitrate;
     public final float frameRate;

     public VideoQuality(int rendererIndex, int groupIndex, int trackIndex, String label, int height, int width, long bitrate, float frameRate) {
         this.rendererIndex = rendererIndex;
         this.groupIndex = groupIndex;
         this.trackIndex = trackIndex;
         this.label = label;
         this.height = height;
         this.width = width;
         this.bitrate = bitrate;
         this.frameRate = frameRate;
     }
 }

 /** Chapter info class */
 public static class Chapter {
     public final long startTimeMs;
     public final long endTimeMs;
     public final String title;

     public Chapter(long startTimeMs, long endTimeMs, String title) {
         this.startTimeMs = startTimeMs;
         this.endTimeMs = endTimeMs;
         this.title = title;
     }
 }

 public void release(){if(released)return;released=true;Runnable cleanup=()->{playWhenReady=prepared=audible=false;generation++;main.removeCallbacksAndMessages(null);player.removeListener(events);if(ownsPlayer)player.release();abandonFocus();unregisterNoisy();state=State.IDLE;};if(Looper.myLooper()==main.getLooper())cleanup.run();else main.post(cleanup);}
}
