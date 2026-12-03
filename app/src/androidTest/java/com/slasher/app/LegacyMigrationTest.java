package com.slasher.app;
import android.content.*;
import android.net.Uri;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.platform.app.InstrumentationRegistry;
import com.slasher.app.data.AccountDatabase;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class LegacyMigrationTest {
 private Context context(){return ApplicationProvider.getApplicationContext();}
 private String scope(){String s=UUID.randomUUID().toString().replace("-","");return "google_"+s+s;}
 private JSONObject fixture()throws Exception{try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("upgrade-0.11.1.json")){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[4096];for(int n;(n=in.read(b))!=-1;)out.write(b,0,n);return new JSONObject(out.toString("UTF-8"));}}
 private void prepare(String scope)throws Exception{
  JSONObject f=fixture();context().getSharedPreferences("slasher_music_v1_"+scope,0).edit().putString("collections",f.getJSONArray("collections").toString()).putString("onlineTracks",f.getJSONArray("onlineTracks").toString()).commit();
  String name="slasher_listening_v1_"+scope;context().getSharedPreferences(name,0).edit().putString("months",f.getJSONArray("months").toString()).putString("pending",f.getJSONArray("pending").toString()).commit();
  context().getSharedPreferences(name+"_2026-09",0).edit().putString("data","{\"listenedMs\":1000,\"plays\":1}").commit();
 }
 private Object migrate(String scope)throws Exception{
  try{return Class.forName("com.slasher.app.LegacyMigration").getMethod("ensureImported",Context.class,String.class).invoke(null,context(),scope);}
  catch(ClassNotFoundException missing){fail("Repeatable legacy migration is not implemented");return null;}
 }
 private boolean complete(Object result)throws Exception{return result.getClass().getField("complete").getBoolean(result);}
 @Test public void interruptedImportAndRepeatedImportPreserveRecoveredTotalsAndMissingMember()throws Exception{
  String s=scope();prepare(s);AccountDatabase db=AccountDatabase.open(context(),s);
  db.getOpenHelper().getWritableDatabase().execSQL("CREATE TRIGGER fail_import BEFORE INSERT ON members BEGIN SELECT RAISE(ABORT,'interrupted upgrade'); END");
  assertFalse(complete(migrate(s)));assertEquals(0,db.accountDao().collections().size());
  db.getOpenHelper().getWritableDatabase().execSQL("DROP TRIGGER fail_import");
  Object first=migrate(s);assertTrue(complete(first));assertEquals(1,db.accountDao().collections().size());
  JSONArray months=new ListeningStore(context(),s).months();long total=0;for(int i=0;i<months.length();i++)total+=months.getJSONObject(i).getLong("listenedMs");assertEquals(240000L,total);
  JSONArray missing=(JSONArray)first.getClass().getField("missingReferences").get(first);assertEquals(1,missing.length());
  assertTrue(complete(migrate(s)));months=new ListeningStore(context(),s).months();total=0;for(int i=0;i<months.length();i++)total+=months.getJSONObject(i).getLong("listenedMs");assertEquals(240000L,total);assertEquals(2,db.accountDao().members("playlist-old").size());
  assertEquals("[]",context().getSharedPreferences("slasher_listening_v1_"+s,0).getString("pending",""));
 }
 @Test public void legacySharedLyricsAreNeverSilentlyAdoptedByEitherAccount()throws Exception{
  Uri uri=Uri.parse("content://missing.provider/audio/"+UUID.randomUUID());File lyrics=new File(context().getFilesDir(),"lyrics");lyrics.mkdirs();Files.write(new File(lyrics,Jsons.digest(uri.toString())+".json").toPath(),"{\"text\":\"[00:01.00]Legacy line\",\"status\":\"synced\",\"manual\":true,\"userEdited\":true}".getBytes(StandardCharsets.UTF_8));
  String a=scope(),b=scope();assertTrue(complete(migrate(a)));assertTrue(complete(migrate(b)));
  assertEquals(0,AccountDatabase.open(context(),a).accountDao().lyrics().size());assertEquals(0,AccountDatabase.open(context(),b).accountDao().lyrics().size());
  assertTrue(LyricsRepository.get(context(),uri).text.contains("Legacy line"));
 }
 @Test public void compatibilityFacadeWritesToTheMigratedDatabase()throws Exception{
  String scope=scope();prepare(scope);assertTrue(complete(migrate(scope)));
  MusicRepository facade=new MusicRepository(context(),scope);assertTrue(facade.createCollection("playlist","New list").optBoolean("ok"));
  assertEquals(2,AccountDatabase.open(context(),scope).accountDao().collections().size());
 }
 @Test public void personalLyricsDoNotChangeAnotherAccountOrTheLegacySidecar()throws Exception{
  String a=scope(),b=scope();Uri uri=Uri.parse("https://www.youtube.com/watch?v=jNQXAC9IVRw");
  try{
   java.lang.reflect.Method save=LyricsRepository.class.getMethod("saveManual",Context.class,String.class,Uri.class,String.class);
   java.lang.reflect.Method read=LyricsRepository.class.getMethod("get",Context.class,String.class,Uri.class);
   assertTrue(((JSONObject)save.invoke(null,context(),a,uri,"[00:01.00]My own line")).optBoolean("ok"));
   assertTrue(((LyricsDocument)read.invoke(null,context(),a,uri)).text.contains("My own line"));
   assertFalse(((LyricsDocument)read.invoke(null,context(),b,uri)).text.contains("My own line"));
  }catch(NoSuchMethodException absent){fail("Account-owned lyric overlays are not implemented");}
 }
 @Test public void upgradingNeverRecodesOrDeletesOriginalMedia()throws Exception{
  File file=new File(context().getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS),"upgrade-"+UUID.randomUUID()+".mp3");file.getParentFile().mkdirs();byte[] bytes="Original media fixture, preserve exact bytes".getBytes(StandardCharsets.UTF_8);
  try{Files.write(file.toPath(),bytes);assertTrue(complete(migrate(scope())));assertArrayEquals(bytes,Files.readAllBytes(file.toPath()));}finally{file.delete();}
 }
}
