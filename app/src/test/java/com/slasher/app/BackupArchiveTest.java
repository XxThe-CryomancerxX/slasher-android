package com.slasher.app;
import java.lang.reflect.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class BackupArchiveTest {
 Object call(String method,Class<?>[] types,Object...args)throws Exception{try{return Class.forName("com.slasher.app.ArchiveFormat").getDeclaredMethod(method,types).invoke(null,args);}catch(ClassNotFoundException missing){throw new AssertionError("Portable archive validation is missing",missing);}catch(InvocationTargetException failed){if(failed.getCause() instanceof Exception)throw (Exception)failed.getCause();throw failed;}}
 @Test public void onlyDeclaredCanonicalArchivePathsAreAccepted()throws Exception{
  for(String path:new String[]{"manifest.json","data/records.jsonl","media/"+"a".repeat(64)+".mp3","covers/"+"b".repeat(64)+".jpg"})assertEquals(path,true,call("pathAllowed",new Class[]{String.class},path));
  for(String path:new String[]{"../song.mp3","/song.mp3","media/../../outside","media\\song.mp3","media/%2e%2e/file.mp3","data//records.jsonl","unknown.json","manifest.json\u0000"})assertEquals(path,false,call("pathAllowed",new Class[]{String.class},path));
 }
 @Test public void trackMetadataCannotCarryPrivateAddressesOrSignedArtwork()throws Exception{
  JSONObject input=new JSONObject().put("trackKey","youtube:abcdefghijk").put("title","Owned fixture").put("localUri","content://secret/file").put("thumbnailPath","/private/cover.jpg").put("artworkUrl","https://cdn.invalid/cover?token=secret").put("accessToken","secret");
  JSONObject clean=(JSONObject)call("track",new Class[]{JSONObject.class},input);assertEquals("Owned fixture",clean.getString("title"));assertEquals("https://www.youtube.com/watch?v=abcdefghijk",clean.getString("uri"));assertFalse(clean.has("localUri"));assertFalse(clean.has("thumbnailPath"));assertFalse(clean.has("artworkUrl"));assertFalse(clean.has("accessToken"));
 }
 @Test public void invalidCanonicalIdentityFailsInsteadOfInventingTitleIdentity()throws Exception{
  try{call("track",new Class[]{JSONObject.class},new JSONObject().put("title","Same title").put("uri","https://cdn.invalid/signed?token=secret"));fail("Archive requires a canonical identity");}catch(IllegalArgumentException expected){}
 }
}
