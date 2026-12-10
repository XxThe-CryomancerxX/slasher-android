// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import android.os.Looper;
import androidx.media3.common.*;
import com.google.common.util.concurrent.*;
import java.util.*;
import org.json.*;
/** Logical Media3 timeline over a bounded window of the complete, persistent queue. */
@OptIn(markerClass = UnstableApi.class)
final class NativeSessionPlayer extends SimpleBasePlayer {
 private final PlaybackService service;private final PlaybackEngine engine;
 private QueueSnapshot queue=new QueueSnapshot(new JSONObject());private JSONArray window=new JSONArray();
 private final PositionSupplier position;
 private boolean repeatingCurrentItem;
 NativeSessionPlayer(PlaybackService service,PlaybackEngine engine){super(Looper.getMainLooper());this.service=service;this.engine=engine;position=()->engine.getPosition();}
 void queue(QueueSnapshot queue,JSONArray window){this.queue=queue;this.window=window;invalidateState();}
 void refresh(){invalidateState();}
 void notifyTrackRestart(){
  repeatingCurrentItem=true;
  try{invalidateState();}finally{repeatingCurrentItem=false;}
 }
 @Override protected State getState(){
  Player.Commands commands=new Player.Commands.Builder().addAll(Player.COMMAND_PLAY_PAUSE,Player.COMMAND_PREPARE,Player.COMMAND_STOP,Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,Player.COMMAND_SEEK_TO_DEFAULT_POSITION,Player.COMMAND_SEEK_TO_MEDIA_ITEM,Player.COMMAND_SEEK_TO_NEXT,Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,Player.COMMAND_SEEK_TO_PREVIOUS,Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,Player.COMMAND_SEEK_BACK,Player.COMMAND_SEEK_FORWARD,Player.COMMAND_SET_REPEAT_MODE,Player.COMMAND_SET_SHUFFLE_MODE,Player.COMMAND_SET_SPEED_AND_PITCH,Player.COMMAND_GET_CURRENT_MEDIA_ITEM,Player.COMMAND_GET_TIMELINE,Player.COMMAND_GET_METADATA,Player.COMMAND_GET_TRACKS,Player.COMMAND_GET_AUDIO_ATTRIBUTES,Player.COMMAND_GET_VOLUME,Player.COMMAND_SET_VOLUME,Player.COMMAND_SET_MEDIA_ITEM,Player.COMMAND_CHANGE_MEDIA_ITEMS).build();
  ArrayList<MediaItemData> items=new ArrayList<>();int selected=0;
  for(int i=0;i<window.length();i++){JSONObject row=window.optJSONObject(i);if(row==null)continue;boolean current=queue.currentEntryId.equals(row.optString("entryId"));if(current)selected=items.size();MediaItem item=current?engine.displayItem():PlaybackLibrarySession.item(row,false,"");long duration=current&&engine.getDuration()>0?engine.getDuration():row.optLong("durationMs");items.add(new MediaItemData.Builder(row.optString("entryId",row.optString("trackKey"))).setMediaItem(item).setDurationUs(duration>0?duration*1000:C.TIME_UNSET).setIsSeekable(true).build());}
  int playback=Player.STATE_IDLE;switch(engine.getState()){case LOADING:playback=Player.STATE_BUFFERING;break;case PLAYING:case PAUSED:playback=Player.STATE_READY;break;case ENDED:playback=Player.STATE_ENDED;break;default:break;}if(items.isEmpty())playback=Player.STATE_IDLE;
  State.Builder state=new State.Builder().setAvailableCommands(service.sessionActive()?commands:Player.Commands.EMPTY).setPlaylist(items).setPlayWhenReady(engine.wantsPlayback(),Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST).setPlaybackState(playback).setContentPositionMs(position).setContentBufferedPositionMs(()->Math.max(engine.getPosition(),(long)engine.getDuration()*engine.getBufferedPercent()/100)).setPlaybackParameters(new PlaybackParameters(engine.getSpeed())).setRepeatMode("one".equals(queue.repeatMode)?Player.REPEAT_MODE_ONE:"all".equals(queue.repeatMode)?Player.REPEAT_MODE_ALL:Player.REPEAT_MODE_OFF).setShuffleModeEnabled(queue.shuffle).setAudioSessionId(engine.audioSessionId()).setAudioAttributes(engine.media3Player().getAudioAttributes()).setSeekBackIncrementMs(10000).setSeekForwardIncrementMs(10000).setMaxSeekToPreviousPositionMs(3000).setPlaybackSuppressionReason(engine.suppressionReason());
  if(!items.isEmpty())state.setCurrentMediaItemIndex(selected);
  if(repeatingCurrentItem)state.setPositionDiscontinuity(Player.DISCONTINUITY_REASON_AUTO_TRANSITION,0);
  return state.build();
 }
 @Override protected ListenableFuture<?> handleSetPlayWhenReady(boolean play){if(service.sessionActive()){if(play)service.requestPlay();else service.pausePlayback();}return Futures.immediateVoidFuture();}
 @Override protected ListenableFuture<?> handlePrepare(){return Futures.immediateVoidFuture();}
 @Override protected ListenableFuture<?> handleStop(){service.stopMusic();return Futures.immediateVoidFuture();}
 @Override protected ListenableFuture<?> handleSetRepeatMode(int mode){service.setRepeatMode(mode);return Futures.immediateVoidFuture();}
 @Override protected ListenableFuture<?> handleSetShuffleModeEnabled(boolean enabled){service.setShuffleEnabled(enabled);return Futures.immediateVoidFuture();}
 @Override protected ListenableFuture<?> handleSetPlaybackParameters(PlaybackParameters parameters){service.setSpeed(parameters.speed);return Futures.immediateVoidFuture();}
 @Override protected ListenableFuture<?> handleSetVolume(float volume){engine.setVolume(volume);return Futures.immediateVoidFuture();}
 @Override protected ListenableFuture<?> handleSetMediaItems(List<MediaItem> items,int index,long positionMs){service.controllerItems(items,index,positionMs);return Futures.immediateVoidFuture();}
 @Override protected ListenableFuture<?> handleSeek(int index,long positionMs,int command){
  switch(command){case Player.COMMAND_SEEK_TO_NEXT:case Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM:service.next();break;case Player.COMMAND_SEEK_TO_PREVIOUS:case Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM:service.previous();break;case Player.COMMAND_SEEK_BACK:service.seek(Math.max(0,engine.getPosition()-10000));break;case Player.COMMAND_SEEK_FORWARD:service.seek(engine.getPosition()+10000);break;case Player.COMMAND_SEEK_TO_MEDIA_ITEM:if(index>=0&&index<window.length()){JSONObject row=window.optJSONObject(index);service.selectEntry(row.optString("entryId"),positionMs==C.TIME_UNSET?0:positionMs);}break;default:service.seek((int)Math.max(0,Math.min(Integer.MAX_VALUE,positionMs==C.TIME_UNSET?0:positionMs)));break;}return Futures.immediateVoidFuture();
 }
}
