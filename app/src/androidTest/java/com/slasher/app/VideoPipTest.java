package com.slasher.app;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.view.accessibility.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import org.junit.*;
import static org.junit.Assert.*;
/** Real video decoder/PiP and synthetic embedded/external cues. No public videos or subtitle provider. */
public class VideoPipTest {
 PlaybackTestRig rig;ActivityScenario<PlayerActivity> video;PlayerActivity activity;PlaybackEngine engine;Uri videoUri;Object music;String scope;
 @Before public void setup()throws Exception{rig=new PlaybackTestRig();scope=rig.profile("video-pip");}
 @After public void close(){if(video!=null)video.close();if(music!=null)PlaybackTestRig.closeClient(music);rig.context.getSharedPreferences("slasher_video_v1",0).edit().clear().commit();rig.close();}
 private Object field(Object object,String name){try{Field field=object.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(object);}catch(Exception e){throw new AssertionError("Missing video feature: "+name,e);}}
 private void open(boolean autoplay)throws Exception{videoUri=rig.uri(rig.video());Intent intent=new Intent(rig.context,PlayerActivity.class).setData(videoUri).putExtra("mime","video/mp4").putExtra("title","Synthetic video").putExtra("accountScope",scope).putExtra("autoplay",autoplay).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);video=ActivityScenario.launch(intent);video.onActivity(owner->{activity=owner;engine=(PlaybackEngine)field(owner,"engine");});PlaybackTestRig.until(()->engine.getDuration()>0&&(autoplay?engine.isPlaying():engine.getState()==PlaybackEngine.State.PAUSED),"synthetic video decoder");}
 private void requirePip()throws Exception{try{PlayerActivity.class.getMethod("pictureInPicture");}catch(NoSuchMethodException absent){fail("Explicit video PiP is not implemented");}}
 private void enter()throws Exception{requirePip();PlaybackTestRig.main(()->{try{PlayerActivity.class.getMethod("pictureInPicture").invoke(activity);}catch(Exception e){throw new AssertionError("Explicit picture-in-picture is not implemented",e);}});PlaybackTestRig.until(()->PlaybackTestRig.value(activity::isInPictureInPictureMode),"real picture-in-picture");}
 private AccessibilityNodeInfo action(AccessibilityNodeInfo root,String text){if(root==null)return null;String label=String.valueOf(root.getContentDescription()).toLowerCase(Locale.ROOT);if(label.equals(text.toLowerCase(Locale.ROOT))&&root.isClickable())return root;for(int i=0;i<root.getChildCount();i++){AccessibilityNodeInfo found=action(root.getChild(i),text);if(found!=null)return found;}return null;}
 private String tree(AccessibilityNodeInfo root){if(root==null)return "";StringBuilder out=new StringBuilder();if(root.getContentDescription()!=null||root.getText()!=null)out.append(root.getPackageName()).append(" ").append(root.getViewIdResourceName()).append(" ").append(root.getText()).append(" / ").append(root.getContentDescription()).append("; ");for(int i=0;i<root.getChildCount();i++)out.append(tree(root.getChild(i)));return out.toString();}
 private void screenshot(String name)throws Exception{InstrumentationRegistry.getInstrumentation().waitForIdleSync();Thread.sleep(600);android.graphics.Bitmap bitmap=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();if(bitmap==null)return;try(java.io.OutputStream out=new java.io.FileOutputStream(new java.io.File(rig.context.getExternalFilesDir(null),name))){bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}bitmap.recycle();}
 private void pipAction(String name)throws Exception{
  UiAutomation ui=InstrumentationRegistry.getInstrumentation().getUiAutomation();
  AccessibilityServiceInfo info=ui.getServiceInfo();
  info.flags|=AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS|AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
  ui.setServiceInfo(info);
  Thread.sleep(500);
  screenshot("video-pip-native.png");
  boolean closing="Close".equals(name);
  final long[] nextTap={0};
  try{
   PlaybackTestRig.until(()->{
    if(!closing&&!PlaybackTestRig.value(activity::isInPictureInPictureMode))return true;
    Rect pipBounds=new Rect();
    for(AccessibilityWindowInfo window:ui.getWindows()){
     AccessibilityNodeInfo root=window.getRoot();
     AccessibilityNodeInfo found=action(root,name);
     if(found!=null&&found.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
     if(window.isInPictureInPictureMode())window.getBoundsInScreen(pipBounds);
    }
    long now=SystemClock.uptimeMillis();
    if(now>=nextTap[0]){
     Rect bounds=closing?pipBounds:PlaybackTestRig.value(()->{
      if(Build.VERSION.SDK_INT>=30)return activity.getWindowManager().getCurrentWindowMetrics().getBounds();
      Rect visible=new Rect();
      activity.getWindow().getDecorView().getGlobalVisibleRect(visible);
      return visible;
     });
     if(bounds.isEmpty())return false;
     MotionEvent down=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,bounds.centerX(),bounds.centerY(),0);
     MotionEvent up=MotionEvent.obtain(now,now+80,MotionEvent.ACTION_UP,bounds.centerX(),bounds.centerY(),0);
     boolean pressed=ui.injectInputEvent(down,true);
     boolean released=ui.injectInputEvent(up,true);
     down.recycle();
     up.recycle();
     // A second tap can select a different control on the open close menu.
     nextTap[0]=closing&&pressed&&released?Long.MAX_VALUE:now+1000;
    }
    return false;
   },"system PiP action "+name);
  }catch(AssertionError missing){
   if(closing)System.out.println("PiP menu tap dispatched: "+(nextTap[0]==Long.MAX_VALUE));
   for(AccessibilityWindowInfo window:ui.getWindows())System.out.println("PiP UI: "+tree(window.getRoot()));
   throw missing;
  }
 }
 private Object captions()throws Exception{try{Class.forName("com.slasher.app.VideoSubtitleController");}catch(ClassNotFoundException missing){fail("Video subtitles are not implemented");}return field(activity,"videoSubtitles");}
 private Object captionCall(String name,Class<?>[] types,Object... args)throws Exception{return captions().getClass().getMethod(name,types).invoke(captions(),args);}
 private String captionText(){return PlaybackTestRig.value(()->{int id=activity.getResources().getIdentifier("player_subtitles","id",activity.getPackageName());View view=activity.findViewById(id);return view==null||view.getContentDescription()==null?"":view.getContentDescription().toString();});}
 private void external()throws Exception{Object controller=captions();Uri file=rig.uri(rig.asset("subtitles/hello.srt",".srt"));List<?> choices=(List<?>)controller.getClass().getMethod("load",Uri.class).invoke(controller,file);String selected="";for(Object choice:choices){String id=(String)choice.getClass().getField("id").get(choice);if(id.startsWith("external:"))selected=id;}assertFalse(selected.isEmpty());final String target=selected;PlaybackTestRig.main(()->{try{controller.getClass().getMethod("select",String.class).invoke(controller,target);}catch(Exception e){throw new RuntimeException(e);}});}
 @Test public void pausedVideoDoesNotAutoPip()throws Exception{requirePip();rig.context.getSharedPreferences("slasher_video_v1",0).edit().putBoolean("autoPip",true).commit();open(false);InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_HOME);Thread.sleep(600);assertFalse(PlaybackTestRig.value(activity::isInPictureInPictureMode));assertFalse(engine.wantsPlayback());}
 @Test public void closingPipStopsAndSavesPosition()throws Exception{
  requirePip();
  open(true);
  PlaybackTestRig.main(()->{
   // Keep the short fixture playing while the system PiP menu becomes accessible.
   engine.setSpeed(0.5f);
   engine.seekTo(4000);
  });
  PlaybackTestRig.until(()->engine.getPosition()>=4000,"video seek");
  enter();
  pipAction("Close");
  PlaybackTestRig.until(()->!engine.wantsPlayback(),"PiP close stops audio/video");
  String key="video_"+android.util.Base64.encodeToString(videoUri.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),android.util.Base64.NO_WRAP);
  assertTrue(rig.context.getSharedPreferences("slasher_player_v1",0).getInt(key,0)>=3000);
 }
 @Test public void startingVideoPausesMusicWithoutLosingQueue()throws Exception{JSONObject file=new MediaFileStore(rig.context).index(rig.uri(rig.fixture()));QueueStore queues=new QueueStore(rig.context,scope);QueueSnapshot saved=queues.replace(new JSONArray().put(file).put(file),file.optString("trackKey"));music=PlaybackTestRig.client(rig.context,scope);PlaybackTestRig.connect(music);PlaybackTestRig.command(music,"play",new JSONObject());PlaybackTestRig.until(()->PlaybackTestRig.snapshot(music).optBoolean("playing"),"music before video");PlaybackTestRig.command(music,"seek",Jsons.of("positionMs",12000));PlaybackTestRig.until(()->PlaybackTestRig.snapshot(music).optLong("positionMs")>=12000,"music queue position");open(true);PlaybackTestRig.until(()->!PlaybackTestRig.snapshot(music).optBoolean("wantsPlayback"),"video pauses music");assertEquals(saved.queueId,queues.current().queueId);assertEquals(saved.currentEntryId,queues.current().currentEntryId);assertEquals(2,queues.current().total);assertTrue(engine.isPlaying());}
 @Test public void delayChangesCueWithoutSeekingVideo()throws Exception{open(false);external();PlaybackTestRig.main(()->engine.seekTo(1200));PlaybackTestRig.until(()->captionText().contains("Hello"),"external cue");long before=PlaybackTestRig.value(engine::getPosition);PlaybackTestRig.main(()->{try{captionCall("setDelayMs",new Class[]{int.class},500);}catch(Exception e){throw new RuntimeException(e);}});PlaybackTestRig.until(()->captionText().isEmpty(),"delayed cue");assertEquals(before,(long)PlaybackTestRig.value(engine::getPosition));PlaybackTestRig.main(()->{try{captionCall("setDelayMs",new Class[]{int.class},0);}catch(Exception e){throw new RuntimeException(e);}});PlaybackTestRig.until(()->captionText().contains("Hello"),"restored cue without video seek");}
 @Test public void rotationAndReturnKeepSubtitles()throws Exception{open(false);external();PlaybackTestRig.main(()->engine.seekTo(1500));PlaybackTestRig.until(()->captionText().contains("Hello"),"caption before rotation");PlaybackTestRig.main(()->activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));PlaybackTestRig.until(()->PlaybackTestRig.value(()->activity.getResources().getConfiguration().orientation)==Configuration.ORIENTATION_LANDSCAPE,"video rotation");PlaybackTestRig.until(()->captionText().contains("Hello"),"caption after rotation");PlaybackTestRig.main(()->activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));PlaybackTestRig.until(()->PlaybackTestRig.value(()->activity.getResources().getConfiguration().orientation)==Configuration.ORIENTATION_PORTRAIT,"return orientation");PlaybackTestRig.until(()->captionText().contains("Hello"),"caption after return");PlaybackTestRig.until(()->PlaybackTestRig.value(()->activity.findViewById(R.id.player_root).getHeight()>activity.findViewById(R.id.player_root).getWidth()),"portrait layout settles");screenshot("video-subtitles-native.png");}
 @Test public void embeddedTrackCanBeSelected()throws Exception{open(false);Object controller=captions();List<?> choices=(List<?>)controller.getClass().getMethod("choices").invoke(controller);String id="";for(Object choice:choices){String key=(String)choice.getClass().getField("id").get(choice);if(key.startsWith("embedded:")){id=key;break;}}assertFalse("Synthetic MP4 has a real embedded mov_text track",id.isEmpty());final String selected=id;PlaybackTestRig.main(()->{try{controller.getClass().getMethod("select",String.class).invoke(controller,selected);engine.seekTo(1500);}catch(Exception e){throw new RuntimeException(e);}});PlaybackTestRig.until(()->captionText().contains("Hello"),"embedded MP4 cue");}
 @Test public void homePipKeepsVideoAndReturnsWithCaptions()throws Exception{requirePip();rig.context.getSharedPreferences("slasher_video_v1",0).edit().putBoolean("autoPip",true).commit();open(true);external();PlaybackTestRig.main(()->{engine.setLooping(true);engine.seekTo(5200);});PlaybackTestRig.until(()->captionText().contains("Rotation")&&engine.isPlaying(),"caption before Home PiP");InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_HOME);PlaybackTestRig.until(()->PlaybackTestRig.value(activity::isInPictureInPictureMode),"Home enters PiP");assertTrue(engine.wantsPlayback());PlaybackTestRig.until(()->PlaybackTestRig.value(()->activity.findViewById(R.id.player_controls).getVisibility())==View.GONE,"PiP callback hides chrome");PlaybackTestRig.main(()->{engine.pause();engine.seekTo(1500);});PlaybackTestRig.until(()->captionText().contains("Hello"),"caption remains inside PiP");screenshot("video-pip-captions-native.png");pipAction("Full screen");PlaybackTestRig.until(()->!PlaybackTestRig.value(activity::isInPictureInPictureMode),"PiP expands");PlaybackTestRig.main(()->{engine.pause();engine.seekTo(1500);});PlaybackTestRig.until(()->captionText().contains("Hello"),"caption survives PiP return");}
 @Test public void embeddedDelayMovesCuesInBothDirectionsWithoutSeek()throws Exception{open(false);Object controller=captions();List<?> choices=(List<?>)controller.getClass().getMethod("choices").invoke(controller);String selected="";for(Object choice:choices){String key=(String)choice.getClass().getField("id").get(choice);if(key.startsWith("embedded:")){selected=key;break;}}final String id=selected;assertFalse(id.isEmpty());PlaybackTestRig.main(()->{try{controller.getClass().getMethod("select",String.class).invoke(controller,id);engine.seekTo(1200);}catch(Exception e){throw new RuntimeException(e);}});PlaybackTestRig.until(()->captionText().contains("Hello"),"embedded before delay");PlaybackTestRig.main(()->{try{captionCall("setDelayMs",new Class[]{int.class},500);}catch(Exception e){throw new RuntimeException(e);}});PlaybackTestRig.until(()->captionText().isEmpty(),"embedded positive delay");assertEquals(1200,(int)PlaybackTestRig.value(engine::getPosition));PlaybackTestRig.main(()->{try{captionCall("setDelayMs",new Class[]{int.class},-4000);}catch(Exception e){throw new RuntimeException(e);}});PlaybackTestRig.until(()->captionText().contains("Rotation"),"embedded negative delay reads ahead");assertEquals(1200,(int)PlaybackTestRig.value(engine::getPosition));}
 @Test public void invalidExternalKeepsPreviousCaptionAndOffHidesIt()throws Exception{open(false);external();PlaybackTestRig.main(()->engine.seekTo(1500));PlaybackTestRig.until(()->captionText().contains("Hello"),"valid external");Object controller=captions();Uri bad=rig.uri(rig.asset("synthetic-player.mp3",".srt"));try{controller.getClass().getMethod("load",Uri.class).invoke(controller,bad);fail("Audio bytes cannot replace a valid subtitle document");}catch(InvocationTargetException expected){assertTrue(expected.getCause() instanceof java.io.IOException);}assertTrue(captionText().contains("Hello"));PlaybackTestRig.main(()->{try{captionCall("select",new Class[]{String.class},"off");}catch(Exception e){throw new RuntimeException(e);}});PlaybackTestRig.until(()->captionText().isEmpty(),"Off clears captions");}

}
