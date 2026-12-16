package com.slasher.app;
import android.app.*;
import android.content.*;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.test.core.app.*;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class QueuePanelTest {
 private final Context context=ApplicationProvider.getApplicationContext();
 private String scope(){String s=UUID.randomUUID().toString().replace("-","");return "google_"+s+s;}
 private JSONArray tracks()throws Exception{return new JSONArray().put(new JSONObject().put("trackKey","youtube:aaaaaaaaaaa").put("title","A")).put(new JSONObject().put("trackKey","youtube:bbbbbbbbbbb").put("title","B")).put(new JSONObject().put("trackKey","youtube:ccccccccccc").put("title","C"));}
 @Test public void radioKeepsCurrentAndAdvancesToSimilarSong()throws Exception{
  String profile=scope();
  QueueStore store=new QueueStore(context,profile);
  JSONObject seed=OnlineTrack.clean(Jsons.of("url","https://www.youtube.com/watch?v=aaaaaaaaaaa","artist","Sol","title","Dia","durationSeconds",180));
  JSONArray rows=new JSONArray().put(Jsons.of("url","https://www.youtube.com/watch?v=bbbbbbbbbbb","uploader","Outro","title","Entrevista","durationSeconds",190))
      .put(Jsons.of("url","https://www.youtube.com/watch?v=ccccccccccc","uploader","Lua","title","Noite","durationSeconds",190));
  QueueSnapshot first=store.replace(new JSONArray().put(seed),TrackKeys.canonical(seed),false,rows);
  store.edit(Jsons.of("action","position","positionMs",12000));
  List<JSONObject> picks=new DiscoveryRepository(context,profile).searchRadio(seed,store.pendingRadio(first.queueId),rows,"test");
  QueueSnapshot expanded=store.finishRadio(first.queueId,first.currentEntryId,picks);
  assertEquals(2,expanded.total);
  assertEquals(first.currentEntryId,expanded.currentEntryId);
  assertEquals(12000,expanded.positionMs);
  assertNull(store.finishRadio(first.queueId,first.currentEntryId,picks));
  assertEquals("youtube:ccccccccccc",store.edit(Jsons.of("action","advance")).currentTrackKey);
 }
 @Test public void radioRespectsManualChangesAndQueueReplacement()throws Exception{
  QueueStore store=new QueueStore(context,scope());
  JSONArray rows=tracks();
  QueueSnapshot old=store.replace(new JSONArray().put(rows.get(0)),"youtube:aaaaaaaaaaa",false,rows);
  List<JSONObject> picks=Collections.singletonList(rows.getJSONObject(2));
  store.edit(Jsons.of("action","playNext","entry",rows.getJSONObject(1)));
  assertNull(store.finishRadio(old.queueId,old.currentEntryId,picks));
  assertEquals(2,store.current().total);
  store.replace(rows,"youtube:bbbbbbbbbbb");
  assertNull(store.finishRadio(old.queueId,old.currentEntryId,picks));
  assertEquals("youtube:bbbbbbbbbbb",store.current().currentTrackKey);
 }
 private Class<?> controllerType()throws Exception{try{return Class.forName("com.slasher.app.QueuePanel$Controller");}catch(ClassNotFoundException missing){fail("Scoped queue panel controls are not implemented");return null;}}
 @Test public void talkBackMoveActionPreservesCurrentEntryAndPosition()throws Exception{
  String scope=scope();QueueStore store=new QueueStore(context,scope);QueueSnapshot before=store.replace(tracks(),"youtube:aaaaaaaaaaa");store.edit(new JSONObject().put("action","position").put("positionMs",12000));JSONArray rows=store.window(before.queueId,0,50);Object controller=controllerType().getConstructor(Context.class,String.class,Supplier.class).newInstance(context,scope,(Supplier<String>)()->scope);
  controller.getClass().getMethod("moveBy",String.class,int.class).invoke(controller,rows.getJSONObject(1).getString("entryId"),-1);
  QueueSnapshot after=store.current();assertEquals(before.currentEntryId,after.currentEntryId);assertEquals(12000,after.positionMs);assertEquals("youtube:bbbbbbbbbbb",store.window(before.queueId,0,50).getJSONObject(0).getString("trackKey"));
 }
 @Test public void lateAccountControllerCannotEditOrDeliverAnOldPage()throws Exception{
  String scope=scope();QueueStore store=new QueueStore(context,scope);QueueSnapshot before=store.replace(tracks(),"youtube:aaaaaaaaaaa");AtomicReference<String> active=new AtomicReference<>(scope);
  Object controller=controllerType().getConstructor(Context.class,String.class,Supplier.class).newInstance(context,scope,(Supplier<String>)active::get);active.set(scope());
  try{controller.getClass().getMethod("page",int.class,int.class).invoke(controller,0,50);fail("Old account page must be rejected");}catch(java.lang.reflect.InvocationTargetException expected){assertTrue(expected.getCause() instanceof java.util.concurrent.CancellationException);}
  try{controller.getClass().getMethod("moveBy",String.class,int.class).invoke(controller,before.currentEntryId,1);fail("Old account control must be rejected");}catch(java.lang.reflect.InvocationTargetException expected){assertTrue(expected.getCause() instanceof java.util.concurrent.CancellationException);}
  assertEquals(before.currentEntryId,store.current().currentEntryId);assertEquals(0,store.current().globalIndex);
 }
 private AccessibilityNodeInfo desc(AccessibilityNodeInfo root,String text){if(root==null)return null;if(text.contentEquals(root.getContentDescription()==null?"":root.getContentDescription()))return root;for(int i=0;i<root.getChildCount();i++){AccessibilityNodeInfo found=desc(root.getChild(i),text);if(found!=null)return found;}return null;}
 private AccessibilityNodeInfo await(String text)throws Exception{long end=SystemClock.elapsedRealtime()+10000;for(;SystemClock.elapsedRealtime()<end;){AccessibilityNodeInfo node=desc(InstrumentationRegistry.getInstrumentation().getUiAutomation().getRootInActiveWindow(),text);if(node!=null)return node;Thread.sleep(80);}fail("Queue UI control unavailable: "+text);return null;}
 @Test public void actualDragMovesBAboveAWithoutChangingTheSavedPosition()throws Exception{
  controllerType();SharedPreferences prefs=context.getSharedPreferences("slasher_account_v1",0);String previous=prefs.getString("profile",null);prefs.edit().putString("profile",new JSONObject().put("subject","queue-test-"+UUID.randomUUID()).toString()).commit();String scope=AccountStore.scope(context);QueueStore queue=new QueueStore(context,scope);QueueSnapshot before=queue.replace(tracks(),"youtube:aaaaaaaaaaa");queue.edit(new JSONObject().put("action","position").put("positionMs",12000));
  try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
   scenario.onActivity(activity->{try{Object panel=Class.forName("com.slasher.app.QueuePanel").getConstructor(Activity.class,String.class,Consumer.class).newInstance(activity,scope,(Consumer<QueueSnapshot>)s->{});panel.getClass().getMethod("show").invoke(panel);}catch(Exception e){throw new RuntimeException(e);}});
   Rect from=new Rect(),to=new Rect();await("Reordenar: B").getBoundsInScreen(from);await("Reordenar: A").getBoundsInScreen(to);Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();long down=SystemClock.uptimeMillis();float x=from.centerX(),y=from.centerY();
   MotionEvent event=MotionEvent.obtain(down,down,MotionEvent.ACTION_DOWN,x,y,0);instrumentation.sendPointerSync(event);event.recycle();Thread.sleep(180);
   for(int step=1;step<=12;step++){event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),MotionEvent.ACTION_MOVE,x,y+(to.centerY()-y)*step/12f,0);instrumentation.sendPointerSync(event);event.recycle();Thread.sleep(25);}
   event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),MotionEvent.ACTION_UP,x,to.centerY(),0);instrumentation.sendPointerSync(event);event.recycle();
   long end=SystemClock.elapsedRealtime()+10000;while(SystemClock.elapsedRealtime()<end&&!queue.window(before.queueId,0,50).getJSONObject(0).getString("trackKey").equals("youtube:bbbbbbbbbbb"))Thread.sleep(80);
   assertEquals("youtube:bbbbbbbbbbb",queue.window(before.queueId,0,50).getJSONObject(0).getString("trackKey"));assertEquals(before.currentEntryId,queue.current().currentEntryId);assertEquals(12000,queue.current().positionMs);
   try(android.os.ParcelFileDescriptor screenshot=instrumentation.getUiAutomation().executeShellCommand("screencap -p /sdcard/Download/slasher-queue-v1.png");java.io.InputStream output=new android.os.ParcelFileDescriptor.AutoCloseInputStream(screenshot)){byte[] block=new byte[4096];while(output.read(block)!=-1){}}
   instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
  }finally{if(previous==null)prefs.edit().remove("profile").commit();else prefs.edit().putString("profile",previous).commit();}
 }
}
