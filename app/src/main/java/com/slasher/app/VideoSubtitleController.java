// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.util.Base64;
import androidx.media3.common.*;
import androidx.media3.common.text.*;
import androidx.media3.extractor.text.CuesWithTiming;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
/** Native caption presentation and device-only document selection; never a cloud lyric overlay. */
@OptIn(markerClass = UnstableApi.class)
public final class VideoSubtitleController implements AutoCloseable {
 public static final class SubtitleChoice {public final String id,label;SubtitleChoice(String id,String label){this.id=id;this.label=label;}}
 private final Context context;private final PlaybackEngine engine;private final Player player;private final EmbeddedSubtitleTimeline timeline;private final Handler main=new Handler(Looper.getMainLooper());private final String scope;
 private final SharedPreferences prefs;private volatile String sourceKey="";private String selected="off",externalId="";private SubtitleDocument external;private Uri externalUri;private PlayerUi ui;private int delayMs;private float scale;private boolean closed,visible=true,legacy;
 private final Player.Listener events=new Player.Listener(){@Override public void onTracksChanged(Tracks tracks){refresh();}@Override public void onCues(CueGroup cues){if(legacy)timeline.add(new CuesWithTiming(cues.cues,cues.presentationTimeUs,C.TIME_UNSET));}};
 private final Runnable tick=new Runnable(){@Override public void run(){if(closed)return;if(visible)refresh();main.postDelayed(this,100);}};
 VideoSubtitleController(Context context,PlaybackEngine engine,EmbeddedSubtitleTimeline timeline){this.context=context;this.engine=engine;player=engine.media3Player();this.timeline=timeline;scope=AccountStore.scope(context);prefs=context.getSharedPreferences("slasher_video_v1",0);delayMs=Math.max(-30000,Math.min(30000,prefs.getInt("subtitleDelay",0)));scale=Math.max(.8f,Math.min(2f,prefs.getFloat("subtitleScale",1f)));player.addListener(events);player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT,true).build());main.post(tick);}
 void bind(PlayerUi ui){this.ui=ui;refresh();}
 void visible(boolean value){visible=value;if(value)refresh();}
 void source(Uri uri){sourceKey=Base64.encodeToString(uri.toString().getBytes(StandardCharsets.UTF_8),Base64.NO_WRAP);external=null;externalUri=null;externalId="";selected="off";timeline.clear();}
 Uri savedExternal(){String raw=prefs.getString("subtitleFile_"+sourceKey,"");return raw.isEmpty()?null:Uri.parse(raw);}
 public List<SubtitleChoice> load(Uri uri)throws IOException{
  final String expectedSource=sourceKey;if(uri==null||!"content".equals(uri.getScheme()))throw new IOException("Selecione um arquivo SRT ou VTT.");byte[] bytes;
  try(InputStream in=context.getContentResolver().openInputStream(uri);ByteArrayOutputStream out=new ByteArrayOutputStream()){if(in==null)throw new IOException("Legenda indisponível.");byte[] buffer=new byte[8192];for(int n;(n=in.read(buffer))!=-1;){if(out.size()+n>SubtitleDocument.MAX_BYTES)throw new IOException("A legenda deve ter até 1 MB.");out.write(buffer,0,n);}bytes=out.toByteArray();}
  String beginning=new String(bytes,0,Math.min(bytes.length,64),StandardCharsets.UTF_8).replace("\uFEFF","").trim();final SubtitleDocument parsed;try{parsed=SubtitleDocument.parse(beginning.startsWith("WEBVTT")?"vtt":"srt",bytes);}catch(IllegalArgumentException bad){throw new IOException(bad.getMessage(),bad);}
  return onMain(()->{if(!allowed()||!expectedSource.equals(sourceKey))throw new IllegalStateException("A conta mudou. Abra o vídeo novamente.");external=parsed;externalUri=uri;externalId="external:"+Base64.encodeToString(uri.toString().getBytes(StandardCharsets.UTF_8),Base64.NO_WRAP);return choices();});
 }
 public List<SubtitleChoice> choices(){return onMain(()->{List<SubtitleChoice> out=new ArrayList<>();out.add(new SubtitleChoice("off","Desativadas"));int groupIndex=0;for(Tracks.Group group:player.getCurrentTracks().getGroups()){if(group.getType()==C.TRACK_TYPE_TEXT)for(int i=0;i<group.length;i++)if(group.isTrackSupported(i)){Format f=group.getTrackFormat(i);String name=f.label!=null?f.label:f.language!=null?new Locale(f.language).getDisplayLanguage():"Faixa "+(out.size());out.add(new SubtitleChoice("embedded:"+groupIndex+":"+i,"Integrada · "+name));}groupIndex++;}if(external!=null)out.add(new SubtitleChoice(externalId,"Arquivo SRT / VTT"));return out;});}
 public void select(String id){if(!allowed())return;boolean found=false;for(SubtitleChoice choice:choices())if(choice.id.equals(id))found=true;if(!found)throw new IllegalArgumentException("Legenda indisponível.");TrackSelectionParameters.Builder params=player.getTrackSelectionParameters().buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT,true);legacy=false;
  if(id.startsWith("embedded:")){String[] parts=id.split(":");Tracks.Group group=player.getCurrentTracks().getGroups().get(Integer.parseInt(parts[1]));int track=Integer.parseInt(parts[2]);params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT,false).setOverrideForType(new TrackSelectionOverride(group.getMediaTrackGroup(),track));legacy=!MimeTypes.APPLICATION_MEDIA3_CUES.equals(group.getTrackFormat(track).sampleMimeType);}
  selected=id;player.setTrackSelectionParameters(params.build());if(id.startsWith("external:")&&externalUri!=null)prefs.edit().putString("subtitleFile_"+sourceKey,externalUri.toString()).apply();refresh();
 }
 public String selected(){return selected;}
 public int delayMs(){return delayMs;}public float textScale(){return scale;}
 public void setDelayMs(int value){if(value < -30000||value>30000)throw new IllegalArgumentException("Use de −30000 a 30000 ms.");if(!allowed())return;delayMs=value;prefs.edit().putInt("subtitleDelay",value).apply();refresh();}
 public void setTextScale(float value){if(!Float.isFinite(value)||value<.8f||value>2)throw new IllegalArgumentException("Use de 80% a 200%.");if(!allowed())return;scale=value;prefs.edit().putFloat("subtitleScale",value).apply();refresh();}
 private boolean allowed(){return !closed&&scope.equals(AccountStore.scope(context));}
 private void refresh(){if(ui==null||closed)return;List<Cue> cues=Collections.emptyList();if(allowed()){if(selected.startsWith("external:")&&external!=null){String text=external.textAt(engine.getPosition(),delayMs);if(!text.isEmpty())cues=Collections.singletonList(new Cue.Builder().setText(text).build());}else if(selected.startsWith("embedded:"))cues=timeline.at((long)engine.getPosition()-delayMs);}ui.setSubtitles(cues,scale);}
 private <T>T onMain(Callable<T> action){try{if(Looper.myLooper()==main.getLooper())return action.call();FutureTask<T> task=new FutureTask<>(action);main.post(task);return task.get(5,TimeUnit.SECONDS);}catch(Exception error){throw new IllegalStateException(error);}}
 @Override public void close(){closed=true;main.removeCallbacksAndMessages(null);player.removeListener(events);ui=null;timeline.clear();}
}
