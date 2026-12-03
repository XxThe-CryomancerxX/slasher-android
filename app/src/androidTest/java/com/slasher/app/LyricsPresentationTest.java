package com.slasher.app;
import android.app.*;
import android.graphics.Rect;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import com.slasher.app.data.AccountDatabase;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import org.junit.*;
import static org.junit.Assert.*;
/** Real lyric repository and native reader. Synthetic text only; no provider/network lookup. */
public class LyricsPresentationTest {
 PlaybackTestRig rig;LyricsPanel panel;String scope;
 @Before public void setup()throws Exception{rig=new PlaybackTestRig();scope=rig.profile("lyrics-presentation");}
 @After public void close(){if(panel!=null)PlaybackTestRig.main(panel::close);rig.close();}
 private Uri baseline()throws Exception{Uri uri=rig.uri(rig.fixture());new MediaFileStore(rig.context).publish("youtube:LyricTrack1",uri,Jsons.of("sourcePage","https://www.youtube.com/watch?v=LyricTrack1","title","Synthetic lyrics"));File folder=new File(rig.context.getFilesDir(),"lyrics");folder.mkdirs();File file=new File(folder,Jsons.digest(uri.toString())+".json");Files.write(file.toPath(),Jsons.of("text","[00:01.00]Private legacy test line","status","synced","manual",true,"userEdited",true).toString().getBytes(StandardCharsets.UTF_8));rig.files.add(file);return uri;}
 private Object settings()throws Exception{try{return Class.forName("com.slasher.app.LyricsSettings").getConstructor(android.content.Context.class).newInstance(rig.context);}catch(ClassNotFoundException missing){fail("Account lyric presentation settings are not implemented");return null;}}
 private Object field(Object object,String name){try{java.lang.reflect.Field field=object.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(object);}catch(Exception e){throw new RuntimeException(e);}}
 private String text(){StringBuilder out=new StringBuilder();for(int i=0;i<40;i++)out.append(String.format(Locale.ROOT,"[00:%02d.00]Synthetic lyric line %d with enough words to wrap clearly on a narrow phone display.\n",i,i));return out.toString();}
 private void show(Uri uri)throws Exception{assertTrue(LyricsRepository.saveManual(rig.context,scope,uri,text()).optBoolean("ok"));rig.activity.onActivity(activity->{panel=new LyricsPanel(activity,true,new LyricsPanel.Listener(){public Uri uri(){return uri;}public String title(){return "Synthetic lyrics";}public String artist(){return "Test artist";}public String album(){return "";}public int duration(){return 60000;}public int position(){return 8000;}public boolean playing(){return false;}public void seek(int at){}public void toggle(){}public void previous(){}public void next(){}});panel.show();});PlaybackTestRig.until(()->PlaybackTestRig.value(()->((ListView)field(panel,"list")).getChildCount()>0),"native lyric rows");}
 @Test public void offsetStaysWithRecordingAcrossLocalHandoff()throws Exception{Uri local=baseline(),online=Uri.parse("https://www.youtube.com/watch?v=LyricTrack1");assertTrue(LyricsRepository.setOffset(rig.context,scope,online,1250).optBoolean("ok"));LyricsDocument before=LyricsRepository.get(rig.context,scope,online),after=LyricsRepository.get(rig.context,scope,local);assertEquals(1250,before.offsetMs);assertEquals(1250,after.offsetMs);assertTrue("Canonical song must read its downloaded lyric baseline",before.text.contains("Private legacy test line"));assertEquals(before.text,after.text);}
 @Test public void legacyTextIsNotSilentlyUploaded()throws Exception{Uri local=baseline(),online=Uri.parse("https://www.youtube.com/watch?v=LyricTrack1");assertTrue(LyricsRepository.get(rig.context,scope,online).text.contains("Private legacy test line"));assertNull(AccountDatabase.open(rig.context,scope).accountDao().lyric("youtube:LyricTrack1"));assertTrue(LyricsRepository.setOffset(rig.context,scope,online,500).optBoolean("ok"));assertFalse(new JSONObject(AccountDatabase.open(rig.context,scope).accountDao().lyric("youtube:LyricTrack1").payload).has("text"));assertTrue(LyricsRepository.adoptLegacy(rig.context,scope,online).optBoolean("ok"));assertTrue(new JSONObject(AccountDatabase.open(rig.context,scope).accountDao().lyric("youtube:LyricTrack1").payload).optString("text").contains("Private legacy test line"));}

 @Test public void playbackReadsEmbeddedLyricsIntoTheDeviceCache()throws Exception{
  File audio=rig.fixture();
  byte[] music=Files.readAllBytes(audio.toPath());
  byte[] lyrics="Letras sintéticas do aparelho".getBytes(StandardCharsets.UTF_8);
  int frameSize=5+lyrics.length;
  try(OutputStream out=new FileOutputStream(audio)){
   out.write(new byte[]{'I','D','3',4,0,0,0,0,0,(byte)(10+frameSize),'U','S','L','T',0,0,0,(byte)frameSize,0,0,3,'p','o','r',0});
   out.write(lyrics);
   out.write(music);
  }
  Uri uri=rig.uri(audio);
  rig.files.add(new File(rig.context.getFilesDir(),"lyrics/"+Jsons.digest(uri.toString())+".json"));
  DownloadRepository downloads=new DownloadRepository(rig.context);
  boolean enabled=downloads.settings().optBoolean("automaticLyrics",true);
  try{
   if(!enabled)downloads.saveSettings(Jsons.of("automaticLyrics",true).toString());
   LyricsRepository.scheduleForPlayback(rig.context,scope,Jsons.of("uri",uri.toString(),"title","Synthetic audio"));
   LyricsDocument result=LyricsRepository.get(rig.context,scope,uri);
   assertEquals("Letras sintéticas do aparelho",result.plainLyrics);
   assertEquals("Arquivo de áudio",result.source);
   assertFalse(result.isSynced());
   assertTrue(AccountDatabase.open(rig.context,scope).accountDao().lyrics().isEmpty());
  }finally{if(!enabled)downloads.saveSettings(Jsons.of("automaticLyrics",false).toString());}
 }

 @Test public void publishedVariantKeepsPrivateLegacyLyrics()throws Exception{Uri original=baseline(),online=Uri.parse("https://www.youtube.com/watch?v=LyricTrack1");File stage=rig.fixture();OutputStorage storage=new OutputStorage(rig.context);Uri published=storage.publish(stage,"youtube:LyricTrack1",new OutputStorage.Destination("mediaStore",null,"","owned-lyrics-"+UUID.randomUUID()+".mp3","audio/mpeg")).uri;try{assertTrue("Canonical lyrics must survive preferred variant replacement",LyricsRepository.get(rig.context,scope,online).text.contains("Private legacy test line"));assertTrue("The new local URI must read the same private baseline",LyricsRepository.get(rig.context,scope,published).text.contains("Private legacy test line"));assertNull(AccountDatabase.open(rig.context,scope).accountDao().lyric("youtube:LyricTrack1"));}finally{rig.context.getContentResolver().delete(published,null,null);}}
 private String shell(String command)throws Exception{try(ParcelFileDescriptor fd=InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command);InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(fd)){return new String(in.readAllBytes(),StandardCharsets.UTF_8).trim();}}
 @Test public void fontScale200PercentRemainsReadable()throws Exception{Object settings=settings();settings.getClass().getMethod("setTextScale",String.class,float.class).invoke(settings,scope,2f);assertEquals(2f,(float)settings.getClass().getMethod("textScale",String.class).invoke(settings,scope),0);String original=shell("settings get system font_scale");try{shell("settings put system font_scale 2.0");PlaybackTestRig.until(()->rig.context.getResources().getConfiguration().fontScale>=1.99f,"system200percent font");show(rig.uri(rig.fixture()));PlaybackTestRig.until(()->PlaybackTestRig.value(()->{ListView list=(ListView)field(panel,"list");TextView line=(TextView)list.getChildAt(0);return line!=null&&line.getTextSize()>=44*rig.context.getResources().getDisplayMetrics().density;}),"personal and system-scaled lyric text");PlaybackTestRig.main(()->{ListView list=(ListView)field(panel,"list");TextView line=(TextView)list.getChildAt(0);assertTrue(line.getLineCount()>=2);assertTrue(line.getHeight()>=line.getLayout().getHeight()+line.getPaddingTop()+line.getPaddingBottom());assertTrue(list.getHeight()>80);});shell("screencap -p /sdcard/Download/slasher-lyrics-large-v1.png");}finally{if(panel!=null)PlaybackTestRig.main(panel::close);if(original.matches("[0-9]+(?:\\.[0-9]+)?"))shell("settings put system font_scale "+original);else shell("settings delete system font_scale");}}
 @Test public void manualScrollInterruptsFollow()throws Exception{show(rig.uri(rig.fixture()));Rect bounds=PlaybackTestRig.value(()->{Rect out=new Rect();((ListView)field(panel,"list")).getGlobalVisibleRect(out);return out;});android.app.Instrumentation inst=InstrumentationRegistry.getInstrumentation();long down=SystemClock.uptimeMillis();float x=bounds.centerX(),from=bounds.bottom-40,to=bounds.top+40;MotionEvent event=MotionEvent.obtain(down,down,MotionEvent.ACTION_DOWN,x,from,0);inst.sendPointerSync(event);event.recycle();for(int i=1;i<=8;i++){event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),MotionEvent.ACTION_MOVE,x,from+(to-from)*i/8,0);inst.sendPointerSync(event);event.recycle();Thread.sleep(30);}event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),MotionEvent.ACTION_UP,x,to,0);inst.sendPointerSync(event);event.recycle();Thread.sleep(600);assertFalse(PlaybackTestRig.value(()->((TextView)field(panel,"follow")).isSelected()));}
 @Test public void staleReaderCannotWriteAnOffsetIntoTheNextAccount()throws Exception{Uri uri=rig.uri(rig.fixture());show(uri);AtomicReference<String> next=new AtomicReference<>();PlaybackTestRig.main(()->{try{next.set(rig.profile("lyrics-next"));java.lang.reflect.Method offset=LyricsPanel.class.getDeclaredMethod("offset",int.class,boolean.class);offset.setAccessible(true);offset.invoke(panel,500,false);}catch(Exception e){throw new RuntimeException(e);}});PlaybackTestRig.until(()->PlaybackTestRig.value(()->!(boolean)field(panel,"offsetBusy")),"old offset action finished");Thread.sleep(200);assertEquals("Old reader must not create lyrics in the next account",0,AccountDatabase.open(rig.context,next.get()).accountDao().lyrics().size());}

 @Test public void webPreferencesRejectAnOutdatedAccount()throws Exception{AtomicReference<Object> bridge=new AtomicReference<>();rig.activity.onActivity(activity->bridge.set(activity.new Bridge()));java.lang.reflect.Method save;try{save=bridge.get().getClass().getMethod("setLyricsPreferences",String.class);}catch(NoSuchMethodException missing){fail("Scoped web lyric preferences are not implemented");return;}JSONObject first=new JSONObject((String)save.invoke(bridge.get(),Jsons.of("scope",scope,"textScale",1.5,"expanded",true).toString()));assertTrue(first.optBoolean("ok"));assertEquals(1.5f,new LyricsSettings(rig.context).textScale(scope),0);String next=rig.profile("web-reader-next");JSONObject stale=new JSONObject((String)save.invoke(bridge.get(),Jsons.of("scope",scope,"textScale",2,"expanded",false).toString()));assertFalse(stale.optBoolean("ok"));assertEquals(1,new LyricsSettings(rig.context).textScale(next),0);assertFalse(new LyricsSettings(rig.context).expanded(next));assertEquals(1.5f,new LyricsSettings(rig.context).textScale(scope),0);assertTrue(new LyricsSettings(rig.context).expanded(scope));}

 private Switch readingSwitch(View view){if(view instanceof Switch)return (Switch)view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){Switch found=readingSwitch(((ViewGroup)view).getChildAt(i));if(found!=null)return found;}return null;}
 @Test public void expandedReadingAppliesAndSurvivesReaderRecreation()throws Exception{Uri uri=rig.uri(rig.fixture());show(uri);int before=PlaybackTestRig.value(()->((ListView)field(panel,"list")).getHeight());PlaybackTestRig.main(()->{Dialog reader=(Dialog)field(panel,"dialog");reader.findViewById(R.id.lyrics_text_size).performClick();AlertDialog options=(AlertDialog)field(panel,"confirmation");assertNotNull(options);Switch expanded=readingSwitch(options.getWindow().getDecorView());assertNotNull(expanded);expanded.performClick();options.getButton(AlertDialog.BUTTON_POSITIVE).performClick();});PlaybackTestRig.until(()->new LyricsSettings(rig.context).expanded(scope),"saved expanded reading");PlaybackTestRig.until(()->PlaybackTestRig.value(()->((ListView)field(panel,"list")).getHeight()>before),"more lyric reading space");PlaybackTestRig.main(()->{Dialog reader=(Dialog)field(panel,"dialog");assertEquals(View.GONE,((View)field(panel,"offsetRow")).getVisibility());assertEquals(View.VISIBLE,reader.findViewById(R.id.lyrics_text_size).getVisibility());});PlaybackTestRig.main(panel::close);show(uri);PlaybackTestRig.until(()->PlaybackTestRig.value(()->((View)field(panel,"offsetRow")).getVisibility()==View.GONE),"expanded preference after reopening");shell("screencap -p /sdcard/Download/slasher-lyrics-expanded-v1.png");}

}
