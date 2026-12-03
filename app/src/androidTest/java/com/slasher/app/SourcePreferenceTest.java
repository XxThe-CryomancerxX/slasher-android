package com.slasher.app;
import android.os.SystemClock;
import androidx.media3.common.Player;
import java.io.File;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class SourcePreferenceTest {
 @Test public void localHandoffPreservesCanonicalIdentityPositionAndOneQualifiedListen()throws Exception{
  try(PlaybackTestRig rig=new PlaybackTestRig()){
   AtomicLong listened=new AtomicLong(),plays=new AtomicLong();AudibleListeningClock clock=new AudibleListeningClock(delta->{listened.addAndGet(delta.durationMs);if(delta.countPlay)plays.incrementAndGet();});PlaybackEngine engine=rig.engine(new PlaybackTestRig.Events());File file=rig.fixture();String key="youtube:jNQXAC9IVRw";
   try(PlaybackTestRig.AudioServer server=new PlaybackTestRig.AudioServer(file)){
    try{PlaybackTestRig.main(()->{try{engine.getClass().getMethod("setLogicalTrack",JSONObject.class).invoke(engine,new JSONObject().put("uri","https://www.youtube.com/watch?v=jNQXAC9IVRw").put("title","Fixture stream"));}catch(Exception e){throw new RuntimeException(e);}engine.beginResolving(0,true);engine.setResolvedAudioSource(server.url(),Collections.emptyMap());});}catch(RuntimeException missing){fail("Canonical Media3 display identity is not implemented");}
    PlaybackTestRig.until(engine::isPlaying,"stream plays");long start=SystemClock.elapsedRealtime();
    // Match the service's1-second sampler: this real AudioTrack reports position in~250ms steps.
    while(SystemClock.elapsedRealtime()-start<5500){clock.sample(SystemClock.elapsedRealtime(),System.currentTimeMillis(),PlaybackTestRig.value(engine::isAudiblePlayback),PlaybackTestRig.value(engine::getPosition));Thread.sleep(1000);}
    clock.sample(SystemClock.elapsedRealtime(),System.currentTimeMillis(),PlaybackTestRig.value(engine::isAudiblePlayback),PlaybackTestRig.value(engine::getPosition));clock.flush();assertEquals(1,plays.get());
    PlaybackTestRig.main(()->engine.seekTo(12000));PlaybackTestRig.until(()->engine.getPosition()>=12000,"stream position");clock.resetAnchor(SystemClock.elapsedRealtime(),System.currentTimeMillis(),false,engine.getPosition());
    MediaFileStore files=new MediaFileStore(rig.context);JSONObject indexed=files.index(rig.uri(file));files.publish(key,rig.uri(file),indexed);
    try{Class<?> type=Class.forName("com.slasher.app.SourcePreference");Object preference=type.getConstructor(android.content.Context.class,PlaybackEngine.class).newInstance(rig.context,engine);assertNotNull(type.getMethod("handoff",String.class).invoke(preference,key));}catch(ClassNotFoundException absent){fail("Stream-to-local preference is not implemented for Media3");}
    PlaybackTestRig.until(()->engine.isPlaying()&&engine.getPosition()>=12000,"local handoff");for(int i=0;i<5;i++){clock.sample(SystemClock.elapsedRealtime(),System.currentTimeMillis(),PlaybackTestRig.value(engine::isAudiblePlayback),PlaybackTestRig.value(engine::getPosition));Thread.sleep(100);}clock.flush();assertEquals(1,plays.get());assertTrue(listened.get()<7000);
    Player player=(Player)engine.getClass().getMethod("media3Player").invoke(engine);assertEquals(key,PlaybackTestRig.value(()->player.getCurrentMediaItem().mediaId));
   }
  }
 }
}
