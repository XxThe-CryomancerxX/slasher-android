package com.slasher.app;
import android.content.Context;
import android.net.Uri;
import androidx.test.core.app.ApplicationProvider;
import java.io.*;
import java.util.UUID;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class LibraryStoreTest {
 private Context context(){return ApplicationProvider.getApplicationContext();}
 private String scope(){String s=UUID.randomUUID().toString().replace("-","");return "google_"+s+s;}
 private Object store(String type,Class<?>[] types,Object...args)throws Exception{
  try{return Class.forName("com.slasher.app."+type).getConstructor(types).newInstance(args);}
  catch(ClassNotFoundException missing){fail(type+" is not implemented");return null;}
 }
 private Object call(Object s,String method,Class<?>[] types,Object...args)throws Exception{return s.getClass().getMethod(method,types).invoke(s,args);}
 @Test public void capturedScopeCannotMutateAnotherAccountsLibrary()throws Exception{
  Object a=store("LibraryStore",new Class[]{Context.class,String.class},context(),scope());
  Object b=store("LibraryStore",new Class[]{Context.class,String.class},context(),scope());
  JSONObject saved=(JSONObject)call(a,"mutate",new Class[]{String.class,JSONObject.class},"collection.create",new JSONObject().put("id","private").put("name","Mine").put("type","playlist"));
  assertTrue(saved.toString(),saved.optBoolean("ok"));
  JSONObject page=(JSONObject)call(b,"page",new Class[]{String.class,String.class,String.class,int.class,int.class},"collections","","name",0,50);
  assertEquals(0,page.getLong("total"));
  assertEquals(1,((JSONObject)call(a,"page",new Class[]{String.class,String.class,String.class,int.class,int.class},"collections","","name",0,50)).getLong("total"));
 }
 @Test public void identicalFileCopiesAreGroupedWithoutDeletingEither()throws Exception{
  Object media=store("MediaFileStore",new Class[]{Context.class},context());
  File a=File.createTempFile("copy-a-",".mp3",context().getCacheDir()),b=File.createTempFile("copy-b-",".mp3",context().getCacheDir());
  byte[] bytes=("fixture-"+UUID.randomUUID()).getBytes("UTF-8");
  try{
   try(FileOutputStream o=new FileOutputStream(a)){o.write(bytes);}try(FileOutputStream o=new FileOutputStream(b)){o.write(bytes);}
   JSONObject first=(JSONObject)call(media,"index",new Class[]{Uri.class},Uri.fromFile(a));
   JSONObject second=(JSONObject)call(media,"index",new Class[]{Uri.class},Uri.fromFile(b));
   assertEquals(first.getString("trackKey"),second.getString("trackKey"));
   assertEquals(2,((JSONArray)call(media,"variants",new Class[]{String.class},first.getString("trackKey"))).length());
   assertArrayEquals(bytes,java.nio.file.Files.readAllBytes(a.toPath()));assertArrayEquals(bytes,java.nio.file.Files.readAllBytes(b.toPath()));
  }finally{a.delete();b.delete();}
 }
 @Test public void retriedListeningCheckpointDoesNotAddMinutesTwice()throws Exception{
  Object listens=store("ListeningStore",new Class[]{Context.class,String.class},context(),scope());
  Class[] sig={String.class,String.class,long.class,long.class,boolean.class};
  call(listens,"append",sig,"listen-1","youtube:jNQXAC9IVRw",1793502000000L,60000L,true);
  call(listens,"append",sig,"listen-1","youtube:jNQXAC9IVRw",1793502000000L,60000L,true);
  JSONArray months=(JSONArray)call(listens,"months",new Class[]{});
  assertEquals(1,months.length());assertEquals(60000,months.getJSONObject(0).getLong("listenedMs"));assertEquals(1,months.getJSONObject(0).getLong("plays"));
 }
}
