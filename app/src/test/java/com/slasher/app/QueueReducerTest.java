package com.slasher.app;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class QueueReducerTest {
 private Class<?> type()throws Exception{try{return Class.forName("com.slasher.app.QueueEntry");}catch(ClassNotFoundException absent){fail("Persistent queue entries are not implemented");return null;}}
 private Object entry(String id,String key)throws Exception{return type().getConstructor(String.class,String.class,long.class,String.class,JSONObject.class).newInstance(id,key,0L,"",new JSONObject().put("title",key));}
 private List<?> apply(List<?> list,JSONObject command)throws Exception{
  try{return (List<?>)Class.forName("com.slasher.app.QueueReducer").getMethod("apply",List.class,JSONObject.class).invoke(null,list,command);}catch(ClassNotFoundException absent){fail("Queue editing reducer is not implemented");return null;}
 }
 private List<String> keys(List<?> list)throws Exception{List<String> out=new ArrayList<>();for(Object entry:list)out.add((String)type().getField("trackKey").get(entry));return out;}
 @Test public void playNextInsertsCBetweenCurrentAAndQueuedB()throws Exception{
  List<Object> entries=new ArrayList<>(Arrays.asList(entry("entry-A","A"),entry("entry-B","B"),entry("entry-D","D")));
  List<?> edited=apply(entries,new JSONObject().put("action","playNext").put("currentEntryId","entry-A").put("entry",new JSONObject().put("entryId","entry-C").put("trackKey","C").put("title","C")));
  assertEquals(Arrays.asList("A","C","B","D"),keys(edited));assertEquals(Arrays.asList("A","B","D"),keys(entries));
 }
 @Test public void movingBToTheStartKeepsStableEntryIds()throws Exception{
  List<?> edited=apply(Arrays.asList(entry("entry-A","A"),entry("entry-B","B"),entry("entry-C","C")),new JSONObject().put("action","move").put("entryId","entry-B").put("anchorId",""));
  assertEquals(Arrays.asList("B","A","C"),keys(edited));assertEquals("entry-A",type().getField("entryId").get(edited.get(1)));
 }
 @Test public void intentionallyRepeatedTrackHasDifferentQueueEntryIds()throws Exception{
  List<?> edited=apply(Arrays.asList(entry("entry-A","A")),new JSONObject().put("action","add").put("entry",new JSONObject().put("trackKey","A").put("title","A")));
  assertEquals(Arrays.asList("A","A"),keys(edited));assertNotEquals(type().getField("entryId").get(edited.get(0)),type().getField("entryId").get(edited.get(1)));
 }
}
