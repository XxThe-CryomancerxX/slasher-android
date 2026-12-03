// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.*;
import android.graphics.*;
import android.os.*;
import androidx.media3.common.Player;
import androidx.media3.session.*;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.Arrays;
import org.json.JSONObject;
/** Scoped MediaController connection shared by native and hub controls. No player engine lives in UI. */
public final class PlaybackClient implements AutoCloseable {
 public interface Listener {void onChanged(JSONObject snapshot);}
 private final Context context;public final String scope;private final Handler main=new Handler(Looper.getMainLooper());
 private ListenableFuture<MediaController> pending;private MediaController controller;private PlaybackEngine facade;private Listener listener;private boolean closed,connected;
 private final java.util.ArrayDeque<Runnable> waiting=new java.util.ArrayDeque<>();
 private volatile String cached="{}";private Bitmap artwork;private int artworkHash;
 public PlaybackClient(Context context,String scope){this.context=context.getApplicationContext();com.slasher.app.data.AccountDatabase.fileName(scope);this.scope=scope;}
 private final Runnable pulse=new Runnable(){@Override public void run(){if(closed)return;refresh();main.postDelayed(this,250);}};
 public void connect(Listener listener){this.listener=listener;run(()->{
  if(pending!=null||controller!=null)return;Bundle hints=new Bundle();hints.putString("scope",scope);
  pending=new MediaController.Builder(context,new SessionToken(context,new ComponentName(context,PlaybackService.class))).setConnectionHints(hints).setListener(new MediaController.Listener(){
   @Override public void onDisconnected(MediaController source){connected=false;refresh();}
   @Override public void onExtrasChanged(MediaController source,Bundle extras){refresh();}
  }).buildAsync();
  pending.addListener(()->{try{MediaController ready=pending.get();if(closed||!scope.equals(AccountStore.scope(context))){ready.release();return;}controller=ready;connected=true;controller.addListener(new Player.Listener(){@Override public void onEvents(Player player,Player.Events events){refresh();}});
   facade=new PlaybackEngine(context,controller,new PlaybackEngine.Listener(){public void onPrepared(int duration,int width,int height){}public void onStateChanged(PlaybackEngine.State state){}public void onError(String message){}public void onCompletion(){}},this::canControl);refresh();while(!waiting.isEmpty()&&canControl())waiting.removeFirst().run();main.post(pulse);
  }catch(Exception failed){connected=false;cached=Jsons.of("scope",scope,"connected",false,"error","Não foi possível conectar ao reprodutor.").toString();emit();}},command->main.post(command));
 });}
 private void run(Runnable command){if(closed)return;if(Looper.myLooper()==main.getLooper())command.run();else main.post(()->{if(!closed)command.run();});}
 public boolean canControl(){return !closed&&connected&&controller!=null&&controller.isConnected()&&scope.equals(AccountStore.scope(context));}
 public void command(String name,JSONObject args){String copy=Jsons.copy(args).toString();run(()->{if(!scope.equals(AccountStore.scope(context)))return;Runnable send=()->{if(!canControl())return;Bundle request=new Bundle();request.putString("name",name);request.putString("args",copy);controller.sendCustomCommand(new SessionCommand(PlaybackLibrarySession.APP_COMMAND,Bundle.EMPTY),request);};if(canControl())send.run();else if(pending!=null&&!pending.isDone()&&waiting.size()<16)waiting.addLast(send);});}
 public JSONObject snapshot(){if(Looper.myLooper()==main.getLooper())refreshCache();return Jsons.object(cached);}
 PlaybackEngine engine(){return facade;}
 Bitmap artwork(){return artwork;}
 private void refresh(){if(closed)return;String old=cached;refreshCache();if(!old.equals(cached))emit();}
 private void refreshCache(){
  if(!canControl()){cached=Jsons.of("scope",scope,"connected",false,"stopped",connected&&!scope.equals(AccountStore.scope(context))).toString();return;}
  Bundle extras=controller.getSessionExtras();JSONObject state=scope.equals(extras.getString("scope"))?Jsons.object(extras.getString("snapshot","{}")):new JSONObject();
  Jsons.put(state,"scope",scope);Jsons.put(state,"connected",true);Jsons.put(state,"positionMs",controller.getCurrentPosition());Jsons.put(state,"position",controller.getCurrentPosition());Jsons.put(state,"wantsPlayback",controller.getPlayWhenReady());Jsons.put(state,"playing",controller.isPlaying());Jsons.put(state,"canSkipNext",controller.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT));
  byte[] cover=controller.getMediaMetadata().artworkData;int hash=cover==null?0:Arrays.hashCode(cover);if(hash!=artworkHash){artworkHash=hash;artwork=cover==null?null:BitmapFactory.decodeByteArray(cover,0,cover.length);}
  cached=state.toString();
 }
 private void emit(){if(listener!=null)listener.onChanged(Jsons.object(cached));}
 @Override public void close(){if(closed)return;closed=true;main.removeCallbacksAndMessages(null);waiting.clear();Runnable release=()->{if(facade!=null)facade.release();facade=null;if(controller!=null)controller.release();else if(pending!=null)MediaController.releaseFuture(pending);controller=null;connected=false;listener=null;};if(Looper.myLooper()==main.getLooper())release.run();else main.post(release);}
}
