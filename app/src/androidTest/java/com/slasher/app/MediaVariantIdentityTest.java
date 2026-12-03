package com.slasher.app;
import android.net.Uri;
import java.io.*;
import org.json.*;
import org.junit.*;
import static org.junit.Assert.*;
/** Scanning a published download must preserve its source identity, but not after known bytes change. */
public class MediaVariantIdentityTest {
 PlaybackTestRig rig;
 @Before public void setup(){rig=new PlaybackTestRig();}
 @After public void close(){rig.close();}
 @Test public void reindexingPublishedVariantWithoutHashKeepsItsRecording()throws Exception{
  MediaFileStore files=new MediaFileStore(rig.context);Uri uri=rig.uri(rig.fixture());String key="youtube:FadeTrack01";
  files.publish(key,uri,Jsons.of("sourcePage","https://www.youtube.com/watch?v=FadeTrack01","title","Test recording"));
  assertNotNull(files.preferred(key));JSONObject indexed=files.index(uri);assertEquals(key,indexed.optString("trackKey"));assertNotNull(files.preferred(key));
 }
 @Test public void changedKnownBytesDoNotKeepTheOldRecordingAssociation()throws Exception{
  MediaFileStore files=new MediaFileStore(rig.context);File file=rig.fixture();Uri uri=rig.uri(file);JSONObject known=files.index(uri);String key="youtube:FadeTrack02";files.publish(key,uri,known);
  try(OutputStream out=new FileOutputStream(file,true)){out.write(new byte[]{1,2,3,4,5});}
  JSONObject changed=files.index(uri);assertNotEquals(key,changed.optString("trackKey"));assertNull(files.preferred(key));assertTrue(file.isFile());
 }
}
