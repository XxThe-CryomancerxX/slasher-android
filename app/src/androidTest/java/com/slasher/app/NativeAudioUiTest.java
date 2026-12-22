package com.slasher.app;
import android.app.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.atomic.AtomicReference;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
/** Native player/controller integration: menu controls remain reachable without interrupting audio. */
public class NativeAudioUiTest {
 private AlertDialog dialog(PlayerActivity activity){try{java.lang.reflect.Field field=PlayerActivity.class.getDeclaredField("dialog");field.setAccessible(true);return (AlertDialog)field.get(activity);}catch(Exception e){throw new RuntimeException(e);}}
 private int sliders(View view){int result=view instanceof SeekBar?1:0;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)result+=sliders(((ViewGroup)view).getChildAt(i));return result;}
 @Test public void audioMenuKeepsPlayingAndDialogClosesWithPlayer()throws Exception{
  try(PlaybackTestRig rig=new PlaybackTestRig()){
   String scope=rig.profile("native-audio-ui");JSONObject file=new MediaFileStore(rig.context).index(rig.uri(rig.fixture()));QueueSnapshot saved=new QueueStore(rig.context,scope).replace(new JSONArray().put(file),file.optString("trackKey"));Object client=PlaybackTestRig.client(rig.context,scope);AtomicReference<AlertDialog> shown=new AtomicReference<>();
   try{PlaybackTestRig.connect(client);PlaybackTestRig.command(client,"play",new JSONObject());PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optBoolean("playing"),"native player audio");
    Intent intent=new Intent(rig.context,PlayerActivity.class).setData(android.net.Uri.parse(file.optString("uri"))).putExtra("accountScope",scope).putExtra("mime","audio/mpeg").putExtra("title","Synthetic player").putExtra("queueId",saved.queueId).putExtra(PlaybackService.EXTRA_ATTACH,true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    try(ActivityScenario<PlayerActivity> player=ActivityScenario.launch(intent)){
     AtomicReference<Boolean> ready=new AtomicReference<>(false);PlaybackTestRig.until(()->{player.onActivity(activity->{View play=activity.findViewById(R.id.player_play_pause);ready.set(play!=null&&"Pausar".contentEquals(play.getContentDescription()));});return ready.get();},"native player controller surface");
     player.onActivity(activity -> {
         int min = (int) Math.ceil(48 * activity.getResources().getDisplayMetrics().density);
         java.util.List<android.graphics.Rect> actions = new java.util.ArrayList<>();
         for (int id : new int[]{R.id.player_lyrics, R.id.player_share, R.id.player_queue}) {
             View control = activity.findViewById(id);
             assertNotNull(control);
             assertTrue(control.isFocusable());
             assertTrue(control.getContentDescription().length() > 0);
             assertTrue(control.getWidth() + 1 >= min && control.getHeight() + 1 >= min);
             android.graphics.Rect box = new android.graphics.Rect();
             assertTrue(control.getGlobalVisibleRect(box));
             for (android.graphics.Rect other : actions) assertFalse(android.graphics.Rect.intersects(box, other));
             actions.add(box);
         }
     });
     player.onActivity(activity->{View more=activity.findViewById(R.id.player_more);assertNotNull(more);more.performClick();AlertDialog menu=dialog(activity);assertNotNull(menu);ListView list=menu.getListView();int selected=-1;for(int i=0;i<list.getAdapter().getCount();i++)if(list.getAdapter().getItem(i).toString().startsWith("Áudio"))selected=i;assertTrue(selected>=0);list.performItemClick(list.getAdapter().getView(selected,null,list),selected,list.getAdapter().getItemId(selected));AlertDialog audio=dialog(activity);assertNotNull(audio);assertTrue(audio.isShowing());assertTrue(sliders(audio.getWindow().getDecorView())>=1);shown.set(audio);});
     Thread.sleep(400);assertTrue(PlaybackTestRig.snapshot(client).optBoolean("playing"));
     try(android.os.ParcelFileDescriptor fd=InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand("screencap -p /sdcard/Download/slasher-audio-v1.png");java.io.InputStream in=new android.os.ParcelFileDescriptor.AutoCloseInputStream(fd)){byte[] bytes=new byte[4096];while(in.read(bytes)!=-1){}}
    }
    assertNotNull(shown.get());assertFalse(shown.get().isShowing());
   }finally{PlaybackTestRig.closeClient(client);}
  }
 }
 private void choose(AlertDialog dialog,String prefix){ListView list=dialog.getListView();assertNotNull(list);int index=-1;for(int i=0;i<list.getAdapter().getCount();i++)if(list.getAdapter().getItem(i).toString().startsWith(prefix))index=i;assertTrue("Missing menu option: "+prefix,index>=0);list.performItemClick(list.getAdapter().getView(index,null,list),index,list.getAdapter().getItemId(index));}
 @Test public void sleepTimerMenuStartsAndCancelsVisibleCountdown()throws Exception{
  try(PlaybackTestRig rig=new PlaybackTestRig()){
   String scope=rig.profile("native-timer-ui");JSONObject file=new MediaFileStore(rig.context).index(rig.uri(rig.fixture()));QueueSnapshot saved=new QueueStore(rig.context,scope).replace(new JSONArray().put(file),file.optString("trackKey"));Object client=PlaybackTestRig.client(rig.context,scope);
   try{PlaybackTestRig.connect(client);PlaybackTestRig.command(client,"play",new JSONObject());PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optBoolean("playing"),"timer player audio");Intent intent=new Intent(rig.context,PlayerActivity.class).setData(android.net.Uri.parse(file.optString("uri"))).putExtra("accountScope",scope).putExtra("mime","audio/mpeg").putExtra("queueId",saved.queueId).putExtra(PlaybackService.EXTRA_ATTACH,true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    try(ActivityScenario<PlayerActivity> player=ActivityScenario.launch(intent)){
     AtomicReference<Boolean> ready=new AtomicReference<>(false);PlaybackTestRig.until(()->{player.onActivity(activity->{View play=activity.findViewById(R.id.player_play_pause);ready.set(play!=null&&"Pausar".contentEquals(play.getContentDescription()));});return ready.get();},"timer player surface");
     player.onActivity(activity->{activity.findViewById(R.id.player_more).performClick();choose(dialog(activity),"Temporizador");choose(dialog(activity),"5 minutos");});
     PlaybackTestRig.until(()->{JSONObject state=PlaybackTestRig.snapshot(client).optJSONObject("sleepTimer");return state!=null&&state.optBoolean("active")&&state.optLong("remainingMs")>295000;},"timer menu start");
     PlaybackTestRig.until(()->{player.onActivity(activity->{int id=activity.getResources().getIdentifier("player_sleep_timer","id",activity.getPackageName());View badge=activity.findViewById(id);ready.set(badge!=null&&badge.isClickable()&&badge.getContentDescription()!=null&&badge.getContentDescription().toString().contains("cancelar"));});return ready.get();},"visible timer countdown");
     player.onActivity(activity->{int id=activity.getResources().getIdentifier("player_sleep_timer","id",activity.getPackageName());activity.findViewById(id).performClick();choose(dialog(activity),"Cancelar temporizador");});
     PlaybackTestRig.until(()->!PlaybackTestRig.snapshot(client).optJSONObject("sleepTimer").optBoolean("active"),"timer menu cancellation");assertTrue(PlaybackTestRig.snapshot(client).optBoolean("playing"));
    }
   }finally{PlaybackTestRig.closeClient(client);}
  }
 }

}
