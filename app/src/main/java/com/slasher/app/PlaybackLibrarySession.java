// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import android.os.*;
import android.os.Process;
import androidx.media3.common.*;
import androidx.media3.session.*;
import androidx.media3.session.MediaLibraryService.*;
import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.*;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.Callable;
import org.json.*;
/** Trusted, account-scoped browsing and playback resumption. Every provider query runs on a worker. */
@OptIn(markerClass = UnstableApi.class)
final class PlaybackLibrarySession implements MediaLibrarySession.Callback {
 static final String APP_COMMAND="slasher.command";
 private final PlaybackService service;private final Executor worker;private final String scope;
 PlaybackLibrarySession(PlaybackService service,Executor worker,String scope){this.service=service;this.worker=worker;this.scope=scope;}
 private boolean active(){return scope.equals(AccountStore.scope(service))&&service.sessionActive();}
 private boolean own(MediaSession.ControllerInfo controller){return controller.getUid()==Process.myUid()&&scope.equals(controller.getConnectionHints().getString("scope"));}
 @Override public ListenableFuture<MediaSession.ConnectionResult> onConnectAsync(MediaSession session,MediaSession.ControllerInfo controller){
  boolean allowed=active()&&(own(controller)||controller.isTrusted()&&(controller.getUid()!=Process.myUid()||controller.getControllerVersion()==MediaSession.ControllerInfo.LEGACY_CONTROLLER_VERSION)||session.isMediaNotificationController(controller));
  if(!allowed)return Futures.immediateFuture(MediaSession.ConnectionResult.reject());
  SessionCommands.Builder commands=MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon();if(own(controller))commands.add(new SessionCommand(APP_COMMAND,Bundle.EMPTY));
  return Futures.immediateFuture(new MediaSession.ConnectionResult.AcceptedResultBuilder(session,controller).setAvailableSessionCommands(commands.build()).setAvailablePlayerCommands(session.getPlayer().getAvailableCommands()).build());
 }
 @Override public ListenableFuture<SessionResult> onCustomCommand(MediaSession session,MediaSession.ControllerInfo controller,SessionCommand command,Bundle arguments){
  if(!active()||!own(controller)||!APP_COMMAND.equals(command.customAction))return Futures.immediateFuture(new SessionResult(SessionError.ERROR_PERMISSION_DENIED));
  String raw=arguments.getString("args","{}");if(raw.length()>128*1024)return Futures.immediateFuture(new SessionResult(SessionError.ERROR_BAD_VALUE));
  service.clientCommand(arguments.getString("name",""),Jsons.object(raw));return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
 }
 @Override public ListenableFuture<LibraryResult<MediaItem>> onGetLibraryRoot(MediaLibrarySession session,MediaSession.ControllerInfo browser,LibraryParams params){return Futures.immediateFuture(LibraryResult.ofItem(item(Jsons.of("id","slasher:root","title","Slasher"),true,""),params));}
 @Override public ListenableFuture<LibraryResult<MediaItem>> onGetItem(MediaLibrarySession session,MediaSession.ControllerInfo browser,String mediaId){return async(()->{if(!active())return LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED);JSONObject row=new LibraryStore(service,scope).track(mediaId);return row==null?LibraryResult.ofError(SessionError.ERROR_BAD_VALUE):LibraryResult.ofItem(item(row,false,""),null);});}
 @Override public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetChildren(MediaLibrarySession session,MediaSession.ControllerInfo browser,String parent,int page,int pageSize,LibraryParams params){
  return async(()->{if(!active())return LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED);int size=Math.max(1,Math.min(100,pageSize));long start=(long)Math.max(0,page)*size;if(start>Integer.MAX_VALUE)return LibraryResult.ofError(SessionError.ERROR_BAD_VALUE);ArrayList<MediaItem> items=new ArrayList<>();
   if("slasher:root".equals(parent)){for(String[] folder:new String[][]{{"slasher:queue","Continuar ouvindo"},{"slasher:favorites","Favoritas"},{"slasher:playlists","Playlists"}})items.add(item(Jsons.of("id",folder[0],"title",folder[1]),true,""));}
   else if("slasher:queue".equals(parent)){QueueStore queues=new QueueStore(service,scope);QueueSnapshot saved=queues.current();JSONArray rows=queues.window(saved.queueId,(int)start,size);for(int i=0;i<rows.length();i++)items.add(item(rows.optJSONObject(i),false,"queue"));}
   else{String kind="slasher:favorites".equals(parent)?"favorites":"slasher:playlists".equals(parent)?"playlists":parent.startsWith("collection:")?parent:"";if(kind.isEmpty())return LibraryResult.ofError(SessionError.ERROR_BAD_VALUE);JSONArray rows=new LibraryStore(service,scope).page(kind,"","title",(int)start,size).optJSONArray("items");for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);items.add(item(row,"playlists".equals(kind),kind));}}
   if(!active())return LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED);return LibraryResult.ofItemList(ImmutableList.copyOf(items),params);
  });
 }
 @Override public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onPlaybackResumption(MediaSession session,MediaSession.ControllerInfo controller,boolean isForPlayback){
  return async(()->{if(!active())throw new SecurityException("A conta mudou.");service.ensureQueueImported(scope);QueueStore queues=new QueueStore(service,scope);QueueSnapshot saved=queues.current();if(saved.total==0)throw new IllegalStateException("Nenhuma fila salva.");JSONArray rows=queues.window(saved.queueId,Math.max(0,saved.globalIndex-20),50);ArrayList<MediaItem> items=new ArrayList<>();int index=0;for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(saved.currentEntryId.equals(row.optString("entryId")))index=items.size();items.add(item(row,false,"queue"));}return new MediaSession.MediaItemsWithStartPosition(items,index,saved.positionMs);});
 }
 private <T>ListenableFuture<T> async(Callable<T> work){SettableFuture<T> future=SettableFuture.create();try{worker.execute(()->{try{future.set(work.call());}catch(Throwable error){future.setException(error);}});}catch(RuntimeException closed){future.setException(closed);}return future;}
 static MediaItem item(JSONObject row,boolean browsable,String kind){
  String id=row.optString("trackKey",row.optString("id"));Bundle extras=new Bundle();extras.putString("kind",kind);extras.putString("entryId",row.optString("entryId"));if(kind.startsWith("collection:"))extras.putString("collectionId",kind.substring(11));
  if(browsable&&!id.startsWith("slasher:"))id="collection:"+id;
  return new MediaItem.Builder().setMediaId(id).setMediaMetadata(new MediaMetadata.Builder().setTitle(row.optString("title",row.optString("name","Música"))).setArtist(row.optString("artist")).setAlbumTitle(row.optString("album")).setIsBrowsable(browsable).setIsPlayable(!browsable).setMediaType(browsable?MediaMetadata.MEDIA_TYPE_PLAYLIST:MediaMetadata.MEDIA_TYPE_MUSIC).setExtras(extras).build()).build();
 }
}
