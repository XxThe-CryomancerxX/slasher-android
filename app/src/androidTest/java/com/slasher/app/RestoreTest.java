package com.slasher.app;
import android.content.Context;
import android.net.Uri;
import com.slasher.app.data.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.zip.*;
import org.json.*;
import org.junit.*;
import static org.junit.Assert.*;
/** Portable data is exercised against real account Room stores and streamed ZIP files. */
public class RestoreTest {
 PlaybackTestRig rig;Context context;String source,key,collection="archive-mix";File archive;List<File> owned=new ArrayList<>();List<Uri> published=new ArrayList<>();
 @Before public void setup()throws Exception{
  rig=new PlaybackTestRig(false);context=rig.context;source=rig.profile("portable-source");key="youtube:"+UUID.randomUUID().toString().replace("-","").substring(0,11);
  LibraryStore library=new LibraryStore(context,source);library.mutate("track.upsert",Jsons.of("trackKey",key,"title","Archive fixture","artist","Owned test artist","durationMs",180000));
  library.mutate("collection.create",Jsons.of("id",collection,"type","playlist","name","Archive mix"));library.mutate("member.add",Jsons.of("collectionId",collection,"trackKey",key));
  new ListeningStore(context,source).append("archive-listen",key,Instant.parse("2026-11-02T12:00:00Z").toEpochMilli(),120000,true);
  new QueueStore(context,source).replace(new JSONArray().put(Jsons.of("trackKey",key,"title","Archive fixture")),key);new QueueStore(context,source).edit(Jsons.of("action","position","positionMs",12000));
  archive=temp(".zip");
 }
 @After public void close(){for(Uri uri:published)try{context.getContentResolver().delete(uri,null,null);}catch(Exception ignored){}for(File file:owned)file.delete();rig.close();}
 File temp(String suffix)throws Exception{File file=File.createTempFile("owned-archive-",suffix,context.getCacheDir());owned.add(file);return file;}
 Object component(String name)throws Exception{try{return Class.forName("com.slasher.app."+name).getConstructor(Context.class).newInstance(context);}catch(ClassNotFoundException missing){throw new AssertionError("Portable backup/restore is not implemented: "+name,missing);}}
 Object progress(java.util.function.BiConsumer<Long,Long> callback)throws Exception{Class<?> type=Class.forName("com.slasher.app.BackupArchive$Progress");return Proxy.newProxyInstance(type.getClassLoader(),new Class[]{type},(p,m,args)->{callback.accept(((Number)args[0]).longValue(),((Number)args[1]).longValue());return null;});}
 JSONObject json(Object value)throws Exception{return (JSONObject)value.getClass().getMethod("json").invoke(value);}
 JSONObject export(boolean media,Object callback)throws Exception{Object backup=component("BackupArchive");Class<?> progress=Class.forName("com.slasher.app.BackupArchive$Progress");return json(backup.getClass().getMethod("export",String.class,Uri.class,boolean.class,progress).invoke(backup,source,Uri.fromFile(archive),media,callback));}
 JSONObject restore(String target,boolean other,Object callback)throws Exception{Object restore=component("RestoreCoordinator");Class<?> policy=Class.forName("com.slasher.app.RestoreCoordinator$Policy"),progress=Class.forName("com.slasher.app.BackupArchive$Progress");return json(restore.getClass().getMethod("restore",Uri.class,String.class,policy,progress).invoke(restore,Uri.fromFile(archive),target,policy.getConstructor(boolean.class,boolean.class).newInstance(true,other),callback));}
 JSONObject preview()throws Exception{Object restore=component("RestoreCoordinator");return json(restore.getClass().getMethod("inspect",Uri.class).invoke(restore,Uri.fromFile(archive)));}
 @Test public void restoreSameArchiveTwiceDoesNotDuplicateMinutesOrMembers()throws Exception{
  JSONObject exported=export(false,null);assertTrue(exported.toString(),exported.optBoolean("ok"));JSONObject preview=preview();assertEquals(source,preview.getString("owner"));assertEquals(1,preview.getJSONObject("counts").getInt("tracks"));
  String target=rig.profile("portable-target");JSONObject restored=restore(target,true,null);assertTrue(restored.toString(),restored.optBoolean("ok"));assertTrue(restore(target,true,null).optBoolean("ok"));
  JSONArray months=new ListeningStore(context,target).months();assertEquals(120000L,months.getJSONObject(0).getLong("listenedMs"));assertEquals(1,new LibraryStore(context,target).page("collection:"+collection,"","rank",0,200).getLong("total"));
  assertEquals(12000,new QueueStore(context,target).current().positionMs);assertFalse(new QueueStore(context,target).current().json().optBoolean("wantsPlayback"));
 }
 @Test public void interruptedImportRetainsOriginalLibrary()throws Exception{
  assertTrue(export(false,null).optBoolean("ok"));String target=rig.profile("portable-interrupted");LibraryStore library=new LibraryStore(context,target);library.mutate("collection.create",Jsons.of("id","keep","type","playlist","name","Keep original"));
  Object interrupted=progress((bytes,items)->{if(bytes>0||items>0)throw new IllegalStateException("Owned simulated interruption");});assertFalse(restore(target,true,interrupted).optBoolean("ok"));assertNotNull(AccountDatabase.open(context,target).accountDao().collection("keep"));assertNull(AccountDatabase.open(context,target).accountDao().collection(collection));assertEquals(0,AccountDatabase.open(context,target).accountDao().trackCount());
 }
 @Test public void corruptHashAndZipTraversalRejected()throws Exception{
  assertTrue(export(false,null).optBoolean("ok"));String target=rig.profile("portable-corrupt");File good=temp(".zip");Files.copy(archive.toPath(),good.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
  rewrite(good,archive,true,false);assertFalse(restore(target,true,null).optBoolean("ok"));assertEquals(0,AccountDatabase.open(context,target).accountDao().trackCount());
  rewrite(good,archive,false,true);assertFalse(restore(target,true,null).optBoolean("ok"));assertEquals(0,AccountDatabase.open(context,target).accountDao().collections().size());
 }
 static void rewrite(File original,File target,boolean corrupt,boolean traversal)throws Exception{
  try(ZipFile input=new ZipFile(original);ZipOutputStream out=new ZipOutputStream(new FileOutputStream(target))){Enumeration<? extends ZipEntry> entries=input.entries();boolean changed=false;while(entries.hasMoreElements()){ZipEntry entry=entries.nextElement();byte[] data;try(InputStream stream=input.getInputStream(entry)){data=stream.readAllBytes();}if(corrupt&&!changed&&!entry.getName().equals("manifest.json")){data[0]^=1;changed=true;}out.putNextEntry(new ZipEntry(entry.getName()));out.write(data);out.closeEntry();}if(traversal){out.putNextEntry(new ZipEntry("../owned-traversal.txt"));out.write(1);out.closeEntry();}}
 }
 @Test public void otherAccountRequiresExplicitImportChoice()throws Exception{
  assertTrue(export(false,null).optBoolean("ok"));String target=rig.profile("portable-other");JSONObject denied=restore(target,false,null);assertFalse(denied.toString(),denied.optBoolean("ok"));assertEquals(0,AccountDatabase.open(context,target).accountDao().trackCount());assertTrue(restore(target,true,null).optBoolean("ok"));assertEquals(1,AccountDatabase.open(context,target).accountDao().trackCount());
 }
 @Test public void restoredInstallationGetsNewWriterId()throws Exception{
  String old=new OperationStore(context,source).writerId();assertTrue(export(false,null).optBoolean("ok"));String target=rig.profile("portable-writer");assertTrue(restore(target,true,null).optBoolean("ok"));String first=new OperationStore(context,target).writerId();assertNotEquals(old,first);assertTrue(restore(target,true,null).optBoolean("ok"));assertNotEquals(first,new OperationStore(context,target).writerId());
  new ListeningStore(context,target).append("after-restore",key,Instant.parse("2026-11-02T12:05:00Z").toEpochMilli(),6000,true);assertEquals(126000,new ListeningStore(context,target).months().getJSONObject(0).getLong("listenedMs"));
 }
 @Test public void archiveContainsNoTokensUrisOrSignedUrls()throws Exception{
  String sentinel="PRIVATE_SENTINEL_"+UUID.randomUUID();OperationStore ops=new OperationStore(context,source);ops.setSetting("googleAccessToken",sentinel);ops.setSetting("outputTreeUri","content://private/"+sentinel);ops.setSetting("queueNonce",sentinel);
  TrackRow row=ops.dao.track(key);JSONObject payload=Jsons.object(row.payload);Jsons.put(payload,"artworkUrl","https://cdn.invalid/cover?sig="+sentinel);Jsons.put(payload,"thumbnailPath","file:///private/"+sentinel);Jsons.put(payload,"localUri","content://private/"+sentinel);row.payload=payload.toString();ops.dao.putTrack(row);
  assertTrue(export(false,null).optBoolean("ok"));try(ZipFile zip=new ZipFile(archive)){Enumeration<? extends ZipEntry> entries=zip.entries();while(entries.hasMoreElements()){ZipEntry entry=entries.nextElement();try(InputStream in=zip.getInputStream(entry)){String text=new String(in.readAllBytes(),StandardCharsets.UTF_8);assertFalse(entry.getName(),text.contains(sentinel));assertFalse(entry.getName(),text.contains("content://"));assertFalse(entry.getName(),text.contains("file:///"));}}}
 }
 @Test public void activePlaybackStopsAndRestoredQueueRemainsPaused()throws Exception{
  File file=rig.fixture();new MediaFileStore(context).publish(key,rig.uri(file),Jsons.of("mime","audio/mpeg","size",file.length()));assertTrue(export(false,null).optBoolean("ok"));Object client=PlaybackTestRig.client(context,source);
  try{PlaybackTestRig.connect(client);PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optBoolean("connected"),"archive controller");PlaybackTestRig.command(client,"play",new JSONObject());PlaybackTestRig.until(()->PlaybackTestRig.snapshot(client).optBoolean("playing"),"archive source playing");PlaybackTestRig.command(client,"seek",Jsons.of("positionMs",40000));JSONObject result=restore(source,false,null);assertTrue(result.toString(),result.optBoolean("ok"));Thread.sleep(600);assertFalse(PlaybackService.isRunning());assertEquals(12000,new QueueStore(context,source).current().positionMs);assertFalse(new QueueStore(context,source).current().wantsPlayback);
  }finally{PlaybackTestRig.closeClient(client);}
 }
 @Test public void emptyAccountBackupRemainsValid()throws Exception{
  source=rig.profile("portable-empty");assertTrue(export(false,null).optBoolean("ok"));JSONObject preview=preview();assertTrue(preview.toString(),preview.optBoolean("ok"));assertEquals(0,preview.getJSONObject("counts").optInt("tracks"));assertTrue(restore(source,false,null).optBoolean("ok"));assertEquals(0,new QueueStore(context,source).current().total);
 }
 @Test public void changedKnownMediaFailsInsteadOfArchivingTheWrongRecording()throws Exception{
  File media=rig.fixture();new MediaFileStore(context).publish(key,rig.uri(media),Jsons.of("mime","audio/mpeg","size",media.length(),"sha256","a".repeat(64)));JSONObject answer=export(true,null);assertFalse("Changed bytes must not inherit a trusted recording association",answer.optBoolean("ok"));assertTrue(media.isFile());
 }
 @Test public void attachmentsStayUnindexedUntilMetadataCommit()throws Exception{
  File media=rig.fixture();new MediaFileStore(context).publish(key,rig.uri(media),Jsons.of("mime","audio/mpeg","size",media.length(),"sha256",ResumeCheckpoint.hash(media,0,media.length())));assertTrue(export(true,null).optBoolean("ok"));long records=0;JSONObject counts=preview().getJSONObject("counts");for(Iterator<String> keys=counts.keys();keys.hasNext();){String name=keys.next();if(!name.equals("mediaFiles")&&!name.equals("covers"))records+=counts.getLong(name);}DeviceDatabase.open(context).deviceDao().removeMediaReference(rig.uri(media).toString());long rowCount=records;AtomicBoolean exposed=new AtomicBoolean();String target=rig.profile("portable-atomic-media");Object callback=progress((bytes,items)->{if(items>rowCount){exposed.set(new MediaFileStore(context).preferred(key)!=null);throw new IllegalStateException("Interrupt before metadata commit");}});assertFalse(restore(target,true,callback).optBoolean("ok"));assertFalse("Prepared attachments must not leak into the device library",exposed.get());assertEquals(0,AccountDatabase.open(context,target).accountDao().trackCount());assertNull(new MediaFileStore(context).preferred(key));
 }
 static final class OwnedProcessDeath extends Error {}
 Set<Uri> restoreCopies(){Set<Uri> out=new HashSet<>();try(android.database.Cursor rows=context.getContentResolver().query(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,new String[]{"_id"},"_display_name LIKE ?",new String[]{"Slasher restore %"},null)){while(rows!=null&&rows.moveToNext())out.add(android.content.ContentUris.withAppendedId(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,rows.getLong(0)));}return out;}
 @Test public void processDeathAfterPublicationRecoversWithoutHalfImport()throws Exception{
  File media=rig.fixture();new MediaFileStore(context).publish(key,rig.uri(media),Jsons.of("mime","audio/mpeg","size",media.length(),"sha256",ResumeCheckpoint.hash(media,0,media.length())));assertTrue(export(true,null).optBoolean("ok"));JSONObject counts=preview().getJSONObject("counts");long records=0;for(Iterator<String> keys=counts.keys();keys.hasNext();){String name=keys.next();if(!name.equals("mediaFiles")&&!name.equals("covers"))records+=counts.getLong(name);}long rowCount=records;DeviceDatabase.open(context).deviceDao().removeMediaReference(rig.uri(media).toString());Set<Uri> before=restoreCopies();String target=rig.profile("portable-crashed");Object callback=progress((bytes,items)->{if(items>rowCount)throw new OwnedProcessDeath();});try{restore(target,true,callback);fail("Owned crash was not reached");}catch(InvocationTargetException failure){assertTrue(failure.getCause() instanceof OwnedProcessDeath);}
  Set<Uri> created=restoreCopies();created.removeAll(before);published.addAll(created);assertFalse("Crash fixture must reach a published copy",created.isEmpty());Class<?> coordinator=Class.forName("com.slasher.app.RestoreCoordinator");try{coordinator.getMethod("recoverInterruptedImports",Context.class).invoke(null,context);}catch(NoSuchMethodException missing){throw new AssertionError("Interrupted publication needs durable recovery",missing);}assertEquals(0,AccountDatabase.open(context,target).accountDao().trackCount());assertNull(new MediaFileStore(context).preferred(key));for(Uri uri:created){try(android.os.ParcelFileDescriptor fd=context.getContentResolver().openFileDescriptor(uri,"r")){assertNull("Uncommitted owned copy should roll back",fd);}catch(FileNotFoundException gone){}}
 }
 @Test public void personalMetadataAndDeletionTombstonesSurviveRestore()throws Exception{
  LibraryStore library=new LibraryStore(context,source);library.mutate("favorite",Jsons.of("trackKey",key,"enabled",true));library.mutate("lyric",Jsons.of("trackKey",key,"text","[00:01.00]Owned synthetic words","offsetMs",650,"manual",true,"status","synced"));new LyricsSettings(context).setTextScale(source,1.4f);library.mutate("collection.create",Jsons.of("id","removed","name","Removed collection","type","album"));library.mutate("collection.delete",Jsons.of("id","removed"));assertTrue(export(false,null).optBoolean("ok"));String target=rig.profile("portable-personal");assertTrue(restore(target,true,null).optBoolean("ok"));AccountDao dao=AccountDatabase.open(context,target).accountDao();assertTrue(dao.collection("removed").deleted);assertEquals(650,new JSONObject(dao.lyric(key).payload).getInt("offsetMs"));assertEquals(1.4,new LyricsSettings(context).textScale(target),.001);assertEquals(1,new LibraryStore(context,target).page("favorites","","title",0,200).getLong("total"));
 }
 @Test public void largeMediaStreamsWithoutFullMemoryCopy()throws Exception{
  component("BackupArchive");File media=temp(".mp3");byte[] block=new byte[65536];new Random(42).nextBytes(block);try(FileOutputStream out=new FileOutputStream(media)){for(int i=0;i<1024;i++)out.write(block);}
  new MediaFileStore(context).publish(key,Uri.fromFile(media),Jsons.of("mime","audio/mpeg","title","Large owned fixture","size",media.length(),"sha256",ResumeCheckpoint.hash(media,0,media.length())));
  Runtime runtime=Runtime.getRuntime();System.gc();long before=runtime.totalMemory()-runtime.freeMemory();AtomicLong peak=new AtomicLong(before),updates=new AtomicLong(),last=new AtomicLong();
  Object callback=progress((bytes,items)->{peak.accumulateAndGet(runtime.totalMemory()-runtime.freeMemory(),Math::max);if(bytes>last.getAndSet(bytes))updates.incrementAndGet();});JSONObject result=export(true,callback);assertTrue(result.toString(),result.optBoolean("ok"));assertTrue("Stream progress must be incremental",updates.get()>20);assertTrue("A64MiB source must not be materialized on heap: "+(peak.get()-before),peak.get()-before<32L*1024*1024);
  DeviceDatabase.open(context).deviceDao().removeMediaReference(Uri.fromFile(media).toString());String target=rig.profile("portable-media-target");assertTrue(restore(target,true,null).optBoolean("ok"));JSONObject preferred=new MediaFileStore(context).preferred(key);assertNotNull(preferred);published.add(Uri.parse(preferred.getString("uri")));assertEquals("media",Uri.parse(preferred.getString("uri")).getAuthority());assertEquals(media.length(),preferred.optLong("size"));
 }
}
