package com.slasher.app;
import org.json.*;
import org.junit.*;
import static org.junit.Assert.*;
/** Actual service, two decoders and focus owner. All sources are test-owned local variants. */
public class CrossfadePlaybackTest {
 PlaybackTestRig rig;Object extraClient;
 @Before public void setup(){rig=new PlaybackTestRig();}
 @After public void close(){if(extraClient!=null)PlaybackTestRig.closeClient(extraClient);rig.context.getSharedPreferences("slasher_audio_device_v1",0).edit().clear().commit();rig.close();}
 @Test public void defaultFadeHonorsExplicitOff(){
  AudioSettings settings=new AudioSettings(rig.context);
  rig.context.getSharedPreferences(AudioSettings.PREFERENCES,0).edit().remove("crossfadeSeconds").commit();
  assertEquals(2,settings.crossfadeSeconds());
  settings.setCrossfadeSeconds(0);
  assertEquals(0,new AudioSettings(rig.context).crossfadeSeconds());
 }
 @Test public void manualNextStartsSecondTrackWithoutLosingPlayback()throws Exception{
  String scope=rig.profile("manual-next");
  JSONArray tracks=new JSONArray();
  MediaFileStore files=new MediaFileStore(rig.context);
  for(String id:new String[]{"FadeTrack01","FadeTrack02"}){
   JSONObject track=Jsons.of("uri","https://www.youtube.com/watch?v="+id,"title",id,"artist","Synthetic audio","durationMs",60000,"mime","audio/mpeg");
   files.publish(TrackKeys.canonical(track),rig.uri(rig.fixture()),track);
   tracks.put(track);
  }
  new QueueStore(rig.context,scope).replace(tracks,"youtube:FadeTrack01");
  Object client=extraClient=PlaybackTestRig.client(rig.context,scope);
  PlaybackTestRig.connect(client);
  PlaybackTestRig.command(client,"play",new JSONObject());
  PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optBoolean("playing"),"first track");
  PlaybackTestRig.command(client,"next",new JSONObject());
  PlaybackTestRig.until(()->{
   JSONObject now=PlaybackTestRig.snapshot(client);
   return now.optBoolean("playing") && "youtube:FadeTrack02".equals(now.optString("currentTrackKey"));
  },"manual next");
 }
 private void enable()throws Exception{try{Class<?> settings=Class.forName("com.slasher.app.AudioSettings");settings.getMethod("setCrossfadeSeconds",int.class).invoke(settings.getConstructor(android.content.Context.class).newInstance(rig.context),5);}catch(ClassNotFoundException missing){fail("Crossfade audio settings are not implemented");}}
 @Test public void actualOverlapHandsOffOnceAndPauseStopsBothDecoders()throws Exception{
  enable();String scope=rig.profile("crossfade");JSONArray tracks=new JSONArray();MediaFileStore files=new MediaFileStore(rig.context);
  for(String id:new String[]{"FadeTrack01","FadeTrack02"}){JSONObject track=Jsons.of("uri","https://www.youtube.com/watch?v="+id,"title",id,"artist","Synthetic audio","durationMs",60000,"mime","audio/mpeg");String key=TrackKeys.canonical(track);files.publish(key,rig.uri(rig.fixture()),track);tracks.put(track);}
  QueueSnapshot saved=new QueueStore(rig.context,scope).replace(tracks,TrackKeys.canonical(tracks.optJSONObject(0)));Object client=PlaybackTestRig.client(rig.context,scope);
  try{PlaybackTestRig.connect(client);PlaybackTestRig.command(client,"play",new JSONObject());try{PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optBoolean("playing"),"crossfade outgoing audio");}catch(AssertionError failed){throw new AssertionError(failed.getMessage()+" "+PlaybackTestRig.snapshot(client));}PlaybackTestRig.command(client,"seek",Jsons.of("positionMs",53000));PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optBoolean("crossfadeActive"),"real decoder overlap");PlaybackTestRig.until(()->!saved.currentEntryId.equals(PlaybackTestRig.snapshot(client).optString("currentEntryId")),"midpoint ownership");
   JSONObject incoming=PlaybackTestRig.snapshot(client);assertEquals("youtube:FadeTrack02",incoming.optString("currentTrackKey"));assertTrue("Midpoint must retain incoming position: "+incoming,incoming.optLong("positionMs")>=2000);assertTrue("Midpoint must precede normal next: "+incoming,incoming.optLong("positionMs")<7000);
   PlaybackTestRig.command(client,"pause",new JSONObject());PlaybackTestRig.until(()->!PlaybackTestRig.snapshot(client).optBoolean("playing"),"pause overlap");Thread.sleep(300);JSONObject paused=PlaybackTestRig.snapshot(client);assertFalse(paused.optBoolean("crossfadeActive"));assertFalse(paused.optBoolean("secondaryPlaying"));assertFalse(paused.optBoolean("wantsPlayback"));assertEquals(incoming.optString("currentEntryId"),paused.optString("currentEntryId"));
  }finally{PlaybackTestRig.closeClient(client);}
 }
 private Object startOverlap(String name)throws Exception{return startOverlap(name,1);}
 private Object startOverlap(String name,float speed)throws Exception{
  enable();String scope=rig.profile(name);JSONArray tracks=new JSONArray();MediaFileStore files=new MediaFileStore(rig.context);
  for(String id:new String[]{"FadeTrack01","FadeTrack02"}){JSONObject track=Jsons.of("uri","https://www.youtube.com/watch?v="+id,"title",id,"artist","Synthetic audio","durationMs",60000,"mime","audio/mpeg");files.publish(TrackKeys.canonical(track),rig.uri(rig.fixture()),track);tracks.put(track);}
  new QueueStore(rig.context,scope).replace(tracks,TrackKeys.canonical(tracks.optJSONObject(0)));Object client=extraClient=PlaybackTestRig.client(rig.context,scope);PlaybackTestRig.connect(client);PlaybackTestRig.command(client,"play",new JSONObject());PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optBoolean("playing"),"outgoing fixture audio");if(speed!=1){PlaybackTestRig.command(client,"speed",Jsons.of("speed",speed));PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optDouble("speed",1)==speed,"playback speed");}PlaybackTestRig.command(client,"seek",Jsons.of("positionMs",speed==1?53000:48000));PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optBoolean("crossfadeActive")&&PlaybackTestRig.snapshot(client).optBoolean("secondaryPlaying"),"two playing decoders");return client;
 }
 @Test public void focusLossStopsBothAndExplicitPausePreventsResume()throws Exception{
  Object client=startOverlap("fade-focus");android.media.AudioManager audio=rig.context.getSystemService(android.media.AudioManager.class);android.media.AudioFocusRequest focus=new android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build()).setOnAudioFocusChangeListener(change->{}).build();
  try{assertEquals(android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED,(int)PlaybackTestRig.value(()->audio.requestAudioFocus(focus)));PlaybackTestRig.until(()->!PlaybackTestRig.snapshot(client).optBoolean("playing")&&!PlaybackTestRig.snapshot(client).optBoolean("secondaryPlaying"),"both focus-paused outputs");PlaybackTestRig.command(client,"pause",new JSONObject());}
  finally{PlaybackTestRig.main(()->audio.abandonAudioFocusRequest(focus));}
  Thread.sleep(400);assertFalse(PlaybackTestRig.snapshot(client).optBoolean("playing"));assertFalse(PlaybackTestRig.snapshot(client).optBoolean("wantsPlayback"));assertFalse(PlaybackTestRig.snapshot(client).optBoolean("crossfadeActive"));
 }
 @Test public void seekingDuringOverlapKeepsRecordingAndCancelsSecondary()throws Exception{
  Object client=startOverlap("fade-seek");String entry=PlaybackTestRig.snapshot(client).optString("currentEntryId");PlaybackTestRig.command(client,"seek",Jsons.of("positionMs",5000));PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optLong("positionMs")>=5000&&!PlaybackTestRig.snapshot(client).optBoolean("crossfadeActive"),"seek cancellation");JSONObject state=PlaybackTestRig.snapshot(client);assertEquals(entry,state.optString("currentEntryId"));assertFalse(state.optBoolean("secondaryPlaying"));assertTrue(state.optBoolean("wantsPlayback"));assertTrue(state.optLong("positionMs")<15000);
 }
 @Test public void completedOverlapCountsElapsedTimeOnce()throws Exception{
  long started=android.os.SystemClock.elapsedRealtime();Object client=startOverlap("fade-count");String scope=PlaybackTestRig.snapshot(client).optString("scope");PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optInt("globalIndex")==1&&!PlaybackTestRig.snapshot(client).optBoolean("crossfadeActive"),"completed overlap");PlaybackTestRig.command(client,"pause",new JSONObject());
  PlaybackTestRig.until(()->new ListeningStore(rig.context,scope).months().length()>0&&new ListeningStore(rig.context,scope).months().optJSONObject(0).optLong("listenedMs")>=5000,"durable overlap credit");JSONObject month=new ListeningStore(rig.context,scope).months().optJSONObject(0);long elapsed=android.os.SystemClock.elapsedRealtime()-started;assertTrue("overlap counted twice: "+month,month.optLong("listenedMs")<=elapsed+300);JSONObject songs=month.optJSONObject("songsByKey");assertTrue(songs.optJSONObject("youtube:FadeTrack01").optLong("listenedMs")>=2300);assertTrue(songs.optJSONObject("youtube:FadeTrack02").optLong("listenedMs")>=2300);
 }

 @Test public void doubleSpeedUsesTheFullFiveSecondRamp()throws Exception{Object client=startOverlap("fade-speed",2);long start=android.os.SystemClock.elapsedRealtime();PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optInt("globalIndex")==1&&!PlaybackTestRig.snapshot(client).optBoolean("crossfadeActive"),"double-speed ramp completion");long duration=android.os.SystemClock.elapsedRealtime()-start;assertTrue("Five wall-clock seconds required; actual="+duration,duration>=4500);assertTrue("Incoming decoder must retain overlapped position",PlaybackTestRig.snapshot(client).optLong("positionMs")>=9000);}

}
