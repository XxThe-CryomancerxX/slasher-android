package com.slasher.app;
import android.content.*;
import android.net.Uri;
import androidx.test.core.app.ApplicationProvider;
import java.io.*;
import java.nio.file.Files;
import java.util.UUID;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class LibraryActionsTest {
 private final Context context=ApplicationProvider.getApplicationContext();
 private String scope(){String s=UUID.randomUUID().toString().replace("-","");return "google_"+s+s;}
 private Object actions(String scope)throws Exception{try{return Class.forName("com.slasher.app.LibraryActions").getConstructor(Context.class,String.class).newInstance(context,scope);}catch(ClassNotFoundException missing){fail("Indexed library actions are not implemented");return null;}}
 private JSONObject invoke(Object a,String name,Class[] sig,Object...args)throws Exception{return (JSONObject)a.getClass().getMethod(name,sig).invoke(a,args);}
 @Test public void favoritePersistsAndRemainsAccountScoped()throws Exception{
  String scope=scope(),other=scope();LibraryStore store=new LibraryStore(context,scope);store.mutate("track.upsert",new JSONObject().put("uri","https://youtu.be/jNQXAC9IVRw").put("title","Known track"));
  assertTrue(invoke(actions(scope),"favorite",new Class[]{String.class,boolean.class},"youtube:jNQXAC9IVRw",true).optBoolean("ok"));
  assertEquals(1,new LibraryStore(context,scope).page("favorites","","title",0,50).getLong("total"));assertEquals(0,new LibraryStore(context,other).page("favorites","","title",0,50).getLong("total"));
 }
 @Test public void artistGroupsUseKnownChannelIdentityRatherThanTheDisplayName()throws Exception{
  String scope=scope(),artist="youtube:channel:UCaaaaaaaaaaaaaaaaaaaaaa";LibraryStore store=new LibraryStore(context,scope);
  store.mutate("track.upsert",new JSONObject().put("uri","https://youtu.be/jNQXAC9IVRw").put("title","One").put("artist","Same name").put("artistId",artist));
  store.mutate("track.upsert",new JSONObject().put("uri","https://youtu.be/dQw4w9WgXcQ").put("title","Two").put("artist","Different display name").put("artistId",artist));
  store.mutate("track.upsert",new JSONObject().put("uri","https://youtu.be/aqz-KE-bpKQ").put("title","Other").put("artist","Same name").put("artistId","youtube:channel:UCbbbbbbbbbbbbbbbbbbbbbb"));
  assertEquals(2,invoke(actions(scope),"artistPage",new Class[]{String.class,int.class,int.class},artist,0,50).getLong("total"));
 }
 @Test public void duplicateReviewAndConsolidationPreserveFilesAndMemberships()throws Exception{
  String scope=scope();Object actions=actions(scope);File a=File.createTempFile("review-a", ".mp3",context.getCacheDir()),b=File.createTempFile("review-b", ".mp3",context.getCacheDir());byte[] bytes=("duplicates-"+UUID.randomUUID()).getBytes("UTF-8");
  try{Files.write(a.toPath(),bytes);Files.write(b.toPath(),bytes);MediaFileStore media=new MediaFileStore(context);JSONObject first=media.index(Uri.fromFile(a));media.index(Uri.fromFile(b));
   LibraryStore store=new LibraryStore(context,scope);store.mutate("track.upsert",first);store.mutate("collection.create",new JSONObject().put("id","copies").put("type","playlist").put("name","Copies"));store.mutate("member.add",new JSONObject().put("collectionId","copies").put("trackKey",first.getString("trackKey")));
   JSONObject review=invoke(actions,"groupDuplicates",new Class[]{int.class,int.class},0,50);assertTrue(review.toString(),review.getLong("total")>=1);
   assertTrue(invoke(actions,"consolidateDuplicate",new Class[]{String.class,String.class},first.getString("sha256"),first.getString("trackKey")).optBoolean("ok"));
   assertEquals(1,store.page("collection:copies","","rank",0,50).getLong("total"));assertArrayEquals(bytes,Files.readAllBytes(a.toPath()));assertArrayEquals(bytes,Files.readAllBytes(b.toPath()));
  }finally{a.delete();b.delete();}
 }
}
