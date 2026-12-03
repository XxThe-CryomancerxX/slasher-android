package com.slasher.app;
import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import java.util.UUID;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class QueueStoreTest {
 private final Context context=ApplicationProvider.getApplicationContext();
 private String scope(){String s=UUID.randomUUID().toString().replace("-","");return "google_"+s+s;}
 private Object queue(String scope)throws Exception{try{return Class.forName("com.slasher.app.QueueStore").getConstructor(Context.class,String.class).newInstance(context,scope);}catch(ClassNotFoundException absent){fail("Full persistent queue is not implemented");return null;}}
 private Object call(Object q,String name,Class[] sig,Object...args)throws Exception{return q.getClass().getMethod(name,sig).invoke(q,args);}
 private String key(int n){return "file:"+String.format(java.util.Locale.ROOT,"%064x",n);}
 private JSONArray tracks(int count)throws Exception{JSONArray out=new JSONArray();for(int i=0;i<count;i++)out.put(new JSONObject().put("trackKey",key(i)).put("title","Track "+i).put("durationMs",180000));return out;}
 private long number(Object state,String field)throws Exception{return ((Number)state.getClass().getField(field).get(state)).longValue();}
 @Test public void nextCrossesTheFiftyItemWindow()throws Exception{
  Object q=queue(scope());Object snapshot=call(q,"replace",new Class[]{JSONArray.class,String.class},tracks(120),key(49));assertEquals(49,number(snapshot,"globalIndex"));
  snapshot=call(q,"edit",new Class[]{JSONObject.class},new JSONObject().put("action","next"));assertEquals(50,number(snapshot,"globalIndex"));assertEquals(key(50),snapshot.getClass().getField("currentTrackKey").get(snapshot));
  String id=(String)snapshot.getClass().getField("queueId").get(snapshot);assertEquals(50,((JSONArray)call(q,"window",new Class[]{String.class,int.class,int.class},id,50,50)).length());
 }
 @Test public void tenThousandEntriesAndPositionRestorePaused()throws Exception{
  String scope=scope();Object q=queue(scope);call(q,"replace",new Class[]{JSONArray.class,String.class},tracks(10000),key(4567));call(q,"edit",new Class[]{JSONObject.class},new JSONObject().put("action","position").put("positionMs",12000));
  Object restored=call(queue(scope),"current",new Class[]{});assertEquals(10000,number(restored,"total"));assertEquals(4567,number(restored,"globalIndex"));assertEquals(12000,number(restored,"positionMs"));assertFalse(restored.getClass().getField("wantsPlayback").getBoolean(restored));
 }
 @Test public void nextAtTheEndPreservesPosition()throws Exception{
  Object q=queue(scope());call(q,"replace",new Class[]{JSONArray.class,String.class},tracks(2),key(1));call(q,"edit",new Class[]{JSONObject.class},new JSONObject().put("action","position").put("positionMs",42000));Object after=call(q,"edit",new Class[]{JSONObject.class},new JSONObject().put("action","next"));assertEquals(1,number(after,"globalIndex"));assertEquals(42000,number(after,"positionMs"));
 }
 @Test public void movingCurrentEntryKeepsItsPosition()throws Exception{
  Object q=queue(scope());Object state=call(q,"replace",new Class[]{JSONArray.class,String.class},tracks(3),key(0));String entry=(String)state.getClass().getField("currentEntryId").get(state);call(q,"edit",new Class[]{JSONObject.class},new JSONObject().put("action","position").put("positionMs",12000));
  String id=(String)state.getClass().getField("queueId").get(state);JSONArray window=(JSONArray)call(q,"window",new Class[]{String.class,int.class,int.class},id,0,50);
  Object moved=call(q,"edit",new Class[]{JSONObject.class},new JSONObject().put("action","move").put("entryId",entry).put("anchorId",window.getJSONObject(2).getString("entryId")));
  assertEquals(entry,moved.getClass().getField("currentEntryId").get(moved));assertEquals(12000,number(moved,"positionMs"));assertEquals(2,number(moved,"globalIndex"));
 }
 @Test public void defaultReplacementStartsAtTheFirstEntry()throws Exception{
  Object q=queue(scope());Object state=call(q,"replace",new Class[]{JSONArray.class,String.class},tracks(3),null);assertEquals(0,number(state,"globalIndex"));
 }
 @Test public void collectionContextKeepsEveryEntryWhilePassingABoundedWindow()throws Exception{
  String scope=scope();LibraryStore library=new LibraryStore(context,scope);library.mutate("collection.create",new JSONObject().put("id","all").put("type","playlist").put("name","All tracks"));
  for(int i=0;i<80;i++){String url="https://www.youtube.com/watch?v="+String.format(java.util.Locale.ROOT,"%011d",i);library.mutate("track.upsert",new JSONObject().put("uri",url).put("title","Song "+i));library.mutate("member.add",new JSONObject().put("collectionId","all").put("trackKey","youtube:"+String.format(java.util.Locale.ROOT,"%011d",i)));}
  JSONObject launch=new MusicRepository(context,scope).playbackContext("all","https://www.youtube.com/watch?v=00000000079");
  assertFalse("Full queue ID must be passed to the player",launch.optString("queueId").isEmpty());Object state=call(queue(scope),"current",new Class[]{});assertEquals(80,number(state,"total"));assertEquals(79,number(state,"globalIndex"));assertTrue(launch.getJSONArray("queue").length()<=50);
 }

}
