// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.Context;
import com.slasher.app.data.*;
import java.util.*;
import org.json.*;
/** Full queue on disk; only bounded windows cross the UI, Binder or session boundary. Worker access. */
public final class QueueStore {
 private final Context context;private final OperationStore store;private final AccountDao dao;public final String scope;
 public QueueStore(Context context,String scope){this.context=context.getApplicationContext();this.scope=scope;store=new OperationStore(context,scope);dao=store.dao;}
 public QueueSnapshot current(){return new QueueSnapshot(Jsons.object(store.setting("queueState","{}")));}
 public QueueSnapshot replace(JSONArray tracks,String selectedKey){
  return replace(tracks,selectedKey,false);
 }
 QueueSnapshot replace(JSONArray tracks,String selectedKey,boolean playOnce){
  return replace(tracks,selectedKey,playOnce,null);
 }
 QueueSnapshot replace(JSONArray tracks,String selectedKey,boolean playOnce,JSONArray candidates){
  if(tracks==null||tracks.length()>100000)throw new IllegalArgumentException("Fila muito grande.");
  return store.db.runInTransaction(()->{
   QueueSnapshot before=current();if(!before.queueId.isEmpty())dao.clearQueue(before.queueId);String queueId=UUID.randomUUID().toString(),chosen="";int chosenIndex=0;JSONArray baseOrder=new JSONArray();Set<String> entryIds=new HashSet<>();
   for(int i=0;i<tracks.length();i++){
    JSONObject input=tracks.optJSONObject(i);if(input==null)throw new IllegalArgumentException("Música inválida na fila.");String key=TrackKeys.canonical(input);JSONObject metadata=TrackKeys.portable(input);String entryId=input.optString("entryId",UUID.randomUUID().toString());if(!entryIds.add(entryId))throw new IllegalArgumentException("Item repetido da fila.");
    QueueEntry entry=new QueueEntry(entryId,key,i*1024L,input.optString("sourceCollectionMemberId"),metadata);put(queueId,entry);baseOrder.put(entryId);
    if(dao.track(key)==null)store.commit("track",key,"upsert",metadata);
    if(chosen.isEmpty()&&(key.equals(selectedKey)||i==0&&(selectedKey==null||selectedKey.isEmpty()))){chosen=entryId;chosenIndex=i;}
   }
   if(chosen.isEmpty()&&tracks.length()>0){List<QueueRow> first=dao.queuePage(queueId,0,1);chosen=first.get(0).id;chosenIndex=0;}
   JSONObject state=Jsons.of("queueId",queueId,"currentEntryId",chosen,"globalIndex",chosenIndex,"total",tracks.length(),"positionMs",0L,"repeatMode",playOnce?"off":before.repeatMode,"speed",before.speed,"shuffle",false,"revision",before.revision+1);
   store.setSetting("pendingRadio",candidates==null?"":Jsons.of("queueId",queueId,"items",candidates).toString());
   store.setSetting("queueBaseOrder",baseOrder.toString());save(state);return current();
  });
 }
 JSONArray pendingRadio(String queueId){
  JSONObject request=Jsons.object(store.setting("pendingRadio",""));
  return !queueId.isEmpty() && queueId.equals(request.optString("queueId")) ? request.optJSONArray("items") : null;
 }

 // Late recommendations must never replace a new selection or a hand-edited queue.
 QueueSnapshot finishRadio(String queueId,String entryId,List<JSONObject> picks){
  return store.db.runInTransaction(()->{
   QueueSnapshot before=current();
   if(!queueId.equals(before.queueId)||!entryId.equals(before.currentEntryId)
       ||before.total!=1||before.shuffle||pendingRadio(queueId)==null)return null;
   store.setSetting("pendingRadio","");
   if(picks.isEmpty())return null;
   JSONArray order=new JSONArray().put(entryId);
   for(JSONObject track:picks){
    String key=TrackKeys.canonical(track);
    JSONObject metadata=TrackKeys.portable(track);
    String id=UUID.randomUUID().toString();
    put(queueId,new QueueEntry(id,key,order.length()*1024L,"",metadata));
    order.put(id);
    if(dao.track(key)==null)store.commit("track",key,"upsert",metadata);
   }
   JSONObject state=before.json();
   Jsons.put(state,"total",order.length());
   Jsons.put(state,"revision",before.revision+1);
   store.setSetting("queueBaseOrder",order.toString());
   save(state);
   return current();
  });
 }
 public JSONArray window(String queueId,int offset,int limit){
  if(!current().queueId.equals(queueId))return new JSONArray();JSONArray out=new JSONArray();LibraryStore library=new LibraryStore(context,scope);
  for(QueueRow row:dao.queuePage(queueId,Math.max(0,offset),Math.max(1,Math.min(200,limit)))){JSONObject value=Jsons.object(row.payload),track=library.track(row.trackKey);if(track!=null)for(String field:new String[]{"uri","localUri","downloaded","missing","requiresNetwork","title","artist","artworkPath","artworkUrl","thumbnailPath","durationMs","mime"})if(track.has(field))Jsons.put(value,field,track.opt(field));out.put(value);}return out;
 }
 static String nextRepeatMode(String mode){
  if("off".equals(mode))return "one";
  return "one".equals(mode)?"all":"off";
 }
 public QueueSnapshot edit(JSONObject command){return store.db.runInTransaction(()->{
  QueueSnapshot before=current();JSONObject state=before.json();String action=command.optString("action");if(before.queueId.isEmpty()&&!"clear".equals(action))throw new IllegalArgumentException("A fila está vazia.");
  if(Arrays.asList("add","playNext","move","moveBy","remove","shuffle","clear").contains(action))
   store.setSetting("pendingRadio","");
  switch(action){
   case "position":Jsons.put(state,"positionMs",Math.max(0,command.optLong("positionMs")));break;
   case "speed":{double speed=command.optDouble("speed",1);if(!Double.isFinite(speed)||speed<0.25||speed>3)throw new IllegalArgumentException("Velocidade inválida.");Jsons.put(state,"speed",speed);break;}
   case "cycleRepeat":Jsons.put(state,"repeatMode",nextRepeatMode(before.repeatMode));break;
   case "repeat":{String repeat=command.optString("repeatMode","off");if(!Arrays.asList("off","one","all").contains(repeat))throw new IllegalArgumentException("Repetição inválida.");Jsons.put(state,"repeatMode",repeat);break;}
   case "next":case "previous":case "advance":{
    if(before.total==0)return before;int at=before.globalIndex;
    if("advance".equals(action)&&"one".equals(before.repeatMode)){Jsons.put(state,"positionMs",0L);break;}
    at+="previous".equals(action)?-1:1;
    if(at>=before.total||at<0){if("all".equals(before.repeatMode))at=(at+before.total)%before.total;else return before;}
    choose(state,at);break;
   }
   case "select":{String id=command.optString("entryId");List<QueueEntry> entries=entries(before.queueId);int at=QueueReducer.index(entries,id);if(at<0)throw new IllegalArgumentException("Esta música não está mais na fila.");choose(state,at);break;}
   case "shuffle":{
    boolean enabled=command.optBoolean("enabled",!before.shuffle);if(enabled==before.shuffle)return before;List<QueueEntry> list=entries(before.queueId);
    if(enabled){JSONArray original=new JSONArray();for(QueueEntry e:list)original.put(e.entryId);store.setSetting("queueBaseOrder",original.toString());Collections.shuffle(list,new Random());int at=QueueReducer.index(list,before.currentEntryId);if(at>=0)Collections.swap(list,0,at);}
    else{JSONArray original=Jsons.array(store.setting("queueBaseOrder","[]"));HashMap<String,Integer> order=new HashMap<>();for(int i=0;i<original.length();i++)order.put(original.optString(i),i);list.sort(Comparator.comparingInt(e->order.getOrDefault(e.entryId,Integer.MAX_VALUE)));}
    replaceEntries(before.queueId,list);Jsons.put(state,"shuffle",enabled);keepCurrent(state,list,before);break;
   }
   case "add":case "playNext":case "move":case "moveBy":case "remove":{
    JSONObject edit=Jsons.copy(command);Jsons.put(edit,"currentEntryId",before.currentEntryId);
    if("add".equals(action)||"playNext".equals(action)){JSONObject input=edit.optJSONObject("entry");if(input==null)throw new IllegalArgumentException("Escolha uma música.");String key=TrackKeys.canonical(input);JSONObject portable=TrackKeys.portable(input);if(input.has("entryId"))Jsons.put(portable,"entryId",input.optString("entryId"));Jsons.put(portable,"sourceCollectionMemberId",input.optString("sourceCollectionMemberId"));Jsons.put(edit,"entry",portable);if(dao.track(key)==null)store.commit("track",key,"upsert",portable);}
    List<QueueEntry> existing=entries(before.queueId);
    if("moveBy".equals(action)){int from=QueueReducer.index(existing,command.optString("entryId"));if(from<0)throw new IllegalArgumentException("Este item não está mais na fila.");int to=Math.max(0,Math.min(existing.size()-1,from+Integer.signum(command.optInt("delta"))));if(to==from)return before;String anchor=to>from?existing.get(to).entryId:to==0?"":existing.get(to-1).entryId;Jsons.put(edit,"action","move");Jsons.put(edit,"anchorId",anchor);}
    List<QueueEntry> changed=QueueReducer.apply(existing,edit);replaceEntries(before.queueId,changed);keepCurrent(state,changed,before);if(!before.shuffle){JSONArray order=new JSONArray();for(QueueEntry e:changed)order.put(e.entryId);store.setSetting("queueBaseOrder",order.toString());}break;
   }
   case "clear":dao.clearQueue(before.queueId);state=new JSONObject();break;
   default:throw new IllegalArgumentException("Ação de fila inválida.");
  }
  Jsons.put(state,"revision",before.revision+1);save(state);return current();
 });}
 private void choose(JSONObject state,int index){String queueId=state.optString("queueId");List<QueueRow> rows=dao.queuePage(queueId,index,1);if(rows.isEmpty())return;Jsons.put(state,"currentEntryId",rows.get(0).id);Jsons.put(state,"currentTrackKey",rows.get(0).trackKey);Jsons.put(state,"globalIndex",index);Jsons.put(state,"positionMs",0L);}
 private void keepCurrent(JSONObject state,List<QueueEntry> entries,QueueSnapshot before){Jsons.put(state,"total",entries.size());int at=QueueReducer.index(entries,before.currentEntryId);if(at<0){if(entries.isEmpty()){Jsons.put(state,"currentEntryId","");Jsons.put(state,"currentTrackKey","");Jsons.put(state,"globalIndex",0);Jsons.put(state,"positionMs",0L);return;}at=Math.min(before.globalIndex,entries.size()-1);Jsons.put(state,"positionMs",0L);}Jsons.put(state,"currentEntryId",entries.get(at).entryId);Jsons.put(state,"currentTrackKey",entries.get(at).trackKey);Jsons.put(state,"globalIndex",at);}
 private List<QueueEntry> entries(String queueId){ArrayList<QueueEntry> out=new ArrayList<>();for(int offset=0;;offset+=200){List<QueueRow> page=dao.queuePage(queueId,offset,200);for(QueueRow row:page)out.add(QueueEntry.from(Jsons.object(row.payload)));if(page.size()<200)return out;}}
 private void replaceEntries(String queueId,List<QueueEntry> entries){dao.clearQueue(queueId);for(int i=0;i<entries.size();i++)put(queueId,entries.get(i).ranked(i*1024L));}
 private void put(String queueId,QueueEntry entry){QueueRow row=new QueueRow();row.id=entry.entryId;row.trackKey=entry.trackKey;row.queueId=queueId;row.rank=entry.rank;row.payload=entry.json().toString();dao.putQueueEntry(row);}
 private void save(JSONObject state){if(!state.optString("currentEntryId").isEmpty()){List<QueueRow> rows=dao.queuePage(state.optString("queueId"),state.optInt("globalIndex"),1);if(!rows.isEmpty())Jsons.put(state,"currentTrackKey",rows.get(0).trackKey);}Jsons.put(state,"wantsPlayback",false);store.setSetting("queueState",state.toString());}
}
