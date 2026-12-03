package com.slasher.app;
import org.json.JSONObject;
import org.junit.Test;
import java.lang.reflect.*;
import static org.junit.Assert.*;
public class TrackKeysTest {
 private String key(JSONObject input)throws Exception{
  try{return (String)Class.forName("com.slasher.app.TrackKeys").getMethod("canonical",JSONObject.class).invoke(null,input);}
  catch(ClassNotFoundException e){fail("Stable logical track identity is not implemented");return null;}
  catch(InvocationTargetException e){if(e.getCause() instanceof IllegalArgumentException)throw (IllegalArgumentException)e.getCause();throw e;}
 }
 @Test public void youtubeAliasesShareOneRecording()throws Exception{
  for(String link:new String[]{"https://youtu.be/jNQXAC9IVRw?t=3","https://music.youtube.com/watch?v=jNQXAC9IVRw&list=x","https://www.youtube.com/shorts/jNQXAC9IVRw"})
   assertEquals("youtube:jNQXAC9IVRw",key(new JSONObject().put("uri",link)));
 }
 @Test public void knownChannelIdentitySurvivesSearchRegistration()throws Exception{
  JSONObject track=OnlineTrack.clean(new JSONObject().put("uri","https://youtu.be/jNQXAC9IVRw").put("uploaderUrl","https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa"));
  assertEquals("youtube:channel:UCaaaaaaaaaaaaaaaaaaaaaa",track.optString("artistId"));
 }
 @Test public void signedStreamAddressCannotBecomeIdentity()throws Exception{
  try{key(new JSONObject().put("uri","https://r1.googlevideo.com/videoplayback?expire=7&sig=secret"));fail("Signed stream URL must be rejected");}catch(IllegalArgumentException expected){}
 }
 @Test public void titlesNeverMergeDifferentLocalRecordings()throws Exception{
  assertNotEquals(key(new JSONObject().put("uri","content://media/audio/1").put("title","Same")),key(new JSONObject().put("uri","content://media/audio/2").put("title","Same")));
 }
}
