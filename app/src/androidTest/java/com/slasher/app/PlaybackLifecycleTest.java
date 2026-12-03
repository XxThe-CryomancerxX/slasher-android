package com.slasher.app;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.*;
import android.media.*;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import androidx.media3.session.MediaLibraryService;
import java.io.File;
import java.util.*;
import org.json.*;
import org.junit.*;
import static org.junit.Assert.*;
public class PlaybackLifecycleTest {
 private PlaybackTestRig rig;
 @Before public void setup(){rig=new PlaybackTestRig();}
 @After public void cleanup(){if(rig!=null)rig.close();}
 @Test public void pauseDuringResolutionStaysPausedAfterTheSourceArrives()throws Exception{
  PlaybackEngine engine=rig.engine(new PlaybackTestRig.Events());try(PlaybackTestRig.AudioServer source=new PlaybackTestRig.AudioServer(rig.fixture())){
   PlaybackTestRig.main(()->{engine.beginResolving(12000,true);engine.pause();engine.setResolvedAudioSource(source.url(),Collections.emptyMap());});
   PlaybackTestRig.until(()->engine.getDuration()>0,"paused source prepared");assertEquals(PlaybackEngine.State.PAUSED,engine.getState());assertFalse(engine.wantsPlayback());assertFalse(engine.isPlaying());assertTrue(engine.getPosition()>=12000);
  }
 }
 @Test public void transientCallFocusResumesOnlyWhileTheUsersPlayIntentRemains()throws Exception{
  PlaybackEngine engine=rig.engine(new PlaybackTestRig.Events());File file=rig.fixture();PlaybackTestRig.main(()->engine.setSource(rig.uri(file),0,true));PlaybackTestRig.until(engine::isPlaying,"initial playback");AudioManager audio=rig.context.getSystemService(AudioManager.class);
  AudioFocusRequest request=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setOnAudioFocusChangeListener(change->{}).build();
  assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED,(int)PlaybackTestRig.value(()->audio.requestAudioFocus(request)));PlaybackTestRig.until(()->!engine.isPlaying(),"transient focus pause");assertTrue(engine.wantsPlayback());PlaybackTestRig.main(()->audio.abandonAudioFocusRequest(request));PlaybackTestRig.until(engine::isPlaying,"focus return resumes playback");
  assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED,(int)PlaybackTestRig.value(()->audio.requestAudioFocus(request)));PlaybackTestRig.until(()->!engine.isPlaying(),"second transient pause");PlaybackTestRig.main(()->{engine.pause();audio.abandonAudioFocusRequest(request);});Thread.sleep(500);assertFalse(engine.isPlaying());assertFalse(engine.wantsPlayback());
 }
 @Test public void unplugCancelsIntentAndLaterFocusGainCannotRestartAudio()throws Exception{
  PlaybackEngine engine=rig.engine(new PlaybackTestRig.Events());File file=rig.fixture();PlaybackTestRig.main(()->engine.setSource(rig.uri(file),0,true));PlaybackTestRig.until(engine::isPlaying,"initial playback");java.lang.reflect.Field field=PlaybackEngine.class.getDeclaredField("noisyReceiver");field.setAccessible(true);BroadcastReceiver noisy=(BroadcastReceiver)field.get(engine);
  PlaybackTestRig.main(()->noisy.onReceive(rig.context,new Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY)));PlaybackTestRig.until(()->!engine.isPlaying(),"unplug pause");assertFalse(engine.wantsPlayback());
  java.lang.reflect.Method focus=PlaybackEngine.class.getDeclaredMethod("onAudioFocusChanged",int.class);focus.setAccessible(true);PlaybackTestRig.main(()->{try{focus.invoke(engine,AudioManager.AUDIOFOCUS_GAIN);}catch(Exception e){throw new RuntimeException(e);}});Thread.sleep(300);assertFalse(engine.wantsPlayback());assertFalse(engine.isPlaying());
 }
 @Test public void restartingTheSessionRestoresPausedAtTwelveSecondsAndNotificationHasNext()throws Exception{
  assertTrue("Playback service must migrate to MediaLibraryService",MediaLibraryService.class.isAssignableFrom(PlaybackService.class));String scope=rig.profile("resume");JSONObject file=new MediaFileStore(rig.context).index(rig.uri(rig.fixture()));QueueStore queues=new QueueStore(rig.context,scope);QueueSnapshot saved=queues.replace(new JSONArray().put(file),file.optString("trackKey"));queues.edit(new JSONObject().put("action","position").put("positionMs",12000));Object client=PlaybackTestRig.client(rig.context,scope);
  try{PlaybackTestRig.connect(client);PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optBoolean("connected")&&PlaybackTestRig.snapshot(client).optLong("positionMs")>=12000,"paused session restoration");JSONObject restored=PlaybackTestRig.snapshot(client);assertFalse(restored.optBoolean("wantsPlayback"));assertEquals(saved.currentEntryId,restored.optString("currentEntryId"));assertTrue(restored.optBoolean("canSkipNext"));
   PlaybackTestRig.command(client,"play",new JSONObject());PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optBoolean("playing"),"explicit resume");
   PlaybackTestRig.until(()->{for(android.service.notification.StatusBarNotification row:rig.context.getSystemService(NotificationManager.class).getActiveNotifications())if(row.getNotification().extras.getParcelable(Notification.EXTRA_MEDIA_SESSION)!=null)return true;return false;},"media notification");
   Notification found=null;for(android.service.notification.StatusBarNotification row:rig.context.getSystemService(NotificationManager.class).getActiveNotifications())if(row.getNotification().extras.getParcelable(Notification.EXTRA_MEDIA_SESSION)!=null)found=row.getNotification();assertNotNull(found);android.media.session.MediaSession.Token token=found.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION);PlaybackState state=new MediaController(rig.context,token).getPlaybackState();assertNotNull(state);assertTrue((state.getActions()&PlaybackState.ACTION_SKIP_TO_NEXT)!=0);assertTrue(found.actions.length>=3);
   PlaybackTestRig.command(client,"seek",new JSONObject().put("positionMs",42000));PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optLong("positionMs")>=42000,"seek");PlaybackTestRig.command(client,"next",new JSONObject());Thread.sleep(300);assertEquals(saved.currentEntryId,PlaybackTestRig.snapshot(client).optString("currentEntryId"));assertTrue(PlaybackTestRig.snapshot(client).optLong("positionMs")>=42000);
  }finally{PlaybackTestRig.closeClient(client);}
 }
 @Test public void connectionRetainsImmediatePlayAndNextCrossesTheSessionWindow()throws Exception{
  String scope=rig.profile("window");JSONObject file=new MediaFileStore(rig.context).index(rig.uri(rig.fixture()));JSONArray tracks=new JSONArray();for(int i=0;i<80;i++)tracks.put(file);QueueStore queues=new QueueStore(rig.context,scope);QueueSnapshot saved=queues.replace(tracks,file.optString("trackKey"));Object client=PlaybackTestRig.client(rig.context,scope);
  try{PlaybackTestRig.connect(client);PlaybackTestRig.command(client,"play",new JSONObject());PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optBoolean("playing"),"immediate controller play");
   for(int i=1;i<=55;i++){final int index=i;PlaybackTestRig.command(client,"next",new JSONObject());PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optInt("globalIndex",-1)==index,"full queue next "+index);}
   JSONObject state=PlaybackTestRig.snapshot(client);assertEquals(80,state.optInt("queueTotal"));assertTrue(state.optJSONArray("queue").length()<=50);assertNotEquals(saved.currentEntryId,state.optString("currentEntryId"));
  }finally{PlaybackTestRig.closeClient(client);}
 }
 @Test public void staleAccountControllerCannotControlTheNewSession()throws Exception{
  String a=rig.profile("account-a");Object old=PlaybackTestRig.client(rig.context,a),fresh=null;try{
   PlaybackTestRig.connect(old);PlaybackTestRig.until(()->PlaybackTestRig.snapshot(old).optBoolean("connected"),"account A controller");PlaybackTestRig.main(()->PlaybackService.stopExisting(rig.context));PlaybackTestRig.until(()->!PlaybackTestRig.snapshot(old).optBoolean("connected"),"old session disconnect");String b=rig.profile("account-b");JSONObject file=new MediaFileStore(rig.context).index(rig.uri(rig.fixture()));QueueStore queues=new QueueStore(rig.context,b);QueueSnapshot before=queues.replace(new JSONArray().put(file),file.optString("trackKey"));queues.edit(new JSONObject().put("action","position").put("positionMs",12000));fresh=PlaybackTestRig.client(rig.context,b);Object active=fresh;PlaybackTestRig.connect(active);PlaybackTestRig.until(()->PlaybackTestRig.snapshot(active).optBoolean("connected"),"account B controller");PlaybackTestRig.command(old,"next",new JSONObject());PlaybackTestRig.command(old,"play",new JSONObject());Thread.sleep(300);assertEquals(before.currentEntryId,queues.current().currentEntryId);assertFalse(PlaybackTestRig.snapshot(active).optBoolean("wantsPlayback"));assertEquals(b,PlaybackTestRig.snapshot(active).optString("scope"));
  }finally{PlaybackTestRig.closeClient(old);PlaybackTestRig.closeClient(fresh);}
 }
}
