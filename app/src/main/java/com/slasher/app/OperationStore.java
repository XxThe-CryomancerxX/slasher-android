// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.Context;
import com.slasher.app.data.*;
import java.util.*;
import org.json.*;
/** The captured account owns both materialized entities and its atomic outbox. */
public final class OperationStore {
 private final Context context;
 final AccountDatabase db;final AccountDao dao;public final String scope;
 public OperationStore(Context context,String scope){this.context=context.getApplicationContext();this.scope=scope;db=AccountDatabase.open(context,scope);dao=db.accountDao();}
 String setting(String key,String fallback){SettingRow row=dao.setting(key);return row==null?fallback:row.value;}
 void setSetting(String key,String value){SettingRow r=new SettingRow();r.key=key;r.value=value;dao.putSetting(r);}
 public String writerId(){return db.runInTransaction(()->{String id=setting("writerId","");if(id.isEmpty()){id=UUID.randomUUID().toString();setSetting("writerId",id);}return id;});}
 public SyncOperation commit(String type,String id,String kind,JSONObject payload){
  SyncOperation committed=db.runInTransaction(()->{
   String writer=writerId();long sequence=Long.parseLong(setting("sequence","0"))+1,counter=Long.parseLong(setting("logicalCounter","0"))+1;
   SyncOperation op=new SyncOperation(setting("epoch","initial"),writer,sequence,counter,type,id,kind,payload);
   validate(op);dao.insertOperation(op.row("pending"));materialize(op);setSetting("sequence",Long.toString(sequence));setSetting("logicalCounter",Long.toString(counter));return op;
  });
  if(AccountStore.configured()&&!"guest".equals(scope)&&"true".equals(setting("driveConnected","false")))SyncCoordinator.scheduleAfterEdit(context,scope,committed.epoch);
  return committed;
 }
 public List<SyncOperation> pending(int limit){ArrayList<SyncOperation> out=new ArrayList<>();for(SyncOpRow r:dao.pending(Math.max(1,Math.min(1000,limit))))out.add(SyncOperation.from(r));return out;}
 public void applyRemote(List<SyncOperation> operations){
  applyRemote(operations,"received");
 }
 void applyRemote(List<SyncOperation> operations,String status){
  ArrayList<SyncOperation> sorted=new ArrayList<>(operations);Collections.sort(sorted);
  db.runInTransaction(()->{for(SyncOperation op:sorted){validate(op);if(!op.epoch.equals(setting("epoch","initial")))continue;if(dao.operation(op.id())!=null)continue;dao.insertOperation(op.row(status));materialize(op);long counter=Math.max(Long.parseLong(setting("logicalCounter","0")),op.logicalCounter);setSetting("logicalCounter",Long.toString(counter));}});
 }
 static void validate(SyncOperation op){
  if(op.sequence<=0||op.logicalCounter<=0||!op.writerId.matches("[A-Za-z0-9_-]{1,100}")||op.entityId.isEmpty()||op.entityId.length()>512||op.payload.toString().length()>512*1024)throw new IllegalArgumentException("Operação inválida.");
  if(!Arrays.asList("track","collection","member","setting","favorite","lyric","listen","exclusion").contains(op.entityType))throw new IllegalArgumentException("Tipo de operação inválido.");
 }
 void materialize(SyncOperation op){
  String headKey="head:"+op.entityType+":"+op.entityId;String old=setting(headKey,"");
  if(!old.isEmpty()&&SyncOperation.from(Jsons.object(old)).compareTo(op)>=0)return;
  JSONObject p=Jsons.copy(op.payload);boolean deleted="delete".equals(op.kind);
  switch(op.entityType){
   case "track":{
    TrackRow r=new TrackRow();r.id=TrackKeys.canonical(Jsons.put(p,"trackKey",op.entityId));r.title=p.optString("title","Música");r.titleFolded=Jsons.folded(r.title);r.artist=p.optString("artist");r.artistFolded=TrackKeys.artistKey(p);r.album=p.optString("album");r.durationMs=p.optLong("durationMs");r.addedAt=p.optLong("addedAt");r.updatedAt=op.logicalCounter;r.payload=TrackKeys.portable(p).toString();dao.putTrack(r);dao.deleteSearch(r.id);TrackSearchRow search=new TrackSearchRow();search.trackId=r.id;search.title=r.title;search.artist=r.artist;search.album=r.album;dao.putSearch(search);break;
   }
   case "collection":{CollectionRow r=new CollectionRow();r.id=op.entityId;r.type=p.optString("type","playlist");r.name=p.optString("name","Playlist");r.deleted=deleted;r.logicalCounter=op.logicalCounter;r.payload=p.toString();dao.putCollection(r);break;}
   case "member":{MemberRow r=new MemberRow();r.id=op.entityId;r.collectionId=p.optString("collectionId");r.trackKey=p.optString("trackKey");r.anchorId=p.optString("anchorId");r.rank=p.optLong("rank");r.deleted=deleted;r.logicalCounter=op.logicalCounter;r.payload=p.toString();dao.putMember(r);break;}
   case "lyric":{LyricRow r=new LyricRow();r.id=op.entityId;r.trackKey=p.optString("trackKey",op.entityId);r.revision=op.logicalCounter;r.payload=p.toString();dao.putLyric(r);break;}
   case "listen":{ListenBucketRow prior=dao.listenBucket(op.entityId);long revision=p.optLong("revision");if(prior!=null&&prior.revision>=revision)break;ListenBucketRow r=new ListenBucketRow();r.id=op.entityId;r.writerId=p.optString("writerId");r.month=p.optString("month");r.revision=revision;r.updatedAt=op.logicalCounter;r.payload=p.toString();dao.putListenBucket(r);break;}
   default:setSetting(op.entityType+":"+op.entityId,deleted?"":p.toString());break;
  }
  setSetting(headKey,op.json().toString());setSetting("revision",Long.toString(Long.parseLong(setting("revision","0"))+1));
 }
}
