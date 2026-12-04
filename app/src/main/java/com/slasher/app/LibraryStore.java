// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.Context;
import android.database.Cursor;
import com.slasher.app.data.*;
import java.util.*;
import org.json.*;
/** Indexed logical library. Instances retain their captured account across asynchronous work. */
public final class LibraryStore {
 private final Context context;final OperationStore operations;final AccountDatabase db;final AccountDao dao;public final String scope;
 public LibraryStore(Context context,String scope){this.context=context.getApplicationContext();this.scope=scope;operations=new OperationStore(context,scope);db=operations.db;dao=db.accountDao();}
 public JSONObject page(String kind,String query,String sort,int offset,int limit){
  if("artists".equals(kind))return artistGroups(offset,limit);
  refreshLocalIndex();
  offset=Math.max(0,offset);limit=Math.max(1,Math.min(200,limit));String table,where="",order="",selection="*";ArrayList<Object> args=new ArrayList<>();
  boolean collections="collections".equals(kind)||"playlists".equals(kind)||"albums".equals(kind);
  if(collections){table="collections";where="deleted=0";order="name,id";if(!"collections".equals(kind)){where+=" AND type=?";args.add("albums".equals(kind)?"album":"playlist");}}
  else{table="tracks t";where="1=1";order="t.titleFolded,t.id";
   if("recent".equals(sort))order="t.addedAt DESC,t.id";else if("artist".equals(sort))order="t.artistFolded,t.titleFolded,t.id";
   if("downloaded".equals(kind))where+=" AND EXISTS(SELECT 1 FROM settings s WHERE s.`key`='localAvailability:'||t.id AND s.value='1')";
   if(kind.startsWith("collection:")){table+=" JOIN members m ON t.id=m.trackKey";where="m.collectionId=? AND m.deleted=0";args.add(kind.substring(11));order="m.rank,m.id";selection="t.*,m.id AS sourceCollectionMemberId,m.rank AS memberRank";}
   else if(kind.startsWith("artist:")){where+=" AND t.artistFolded=?";args.add(kind.substring(7).startsWith("youtube:channel:")||kind.substring(7).startsWith("name:")?kind.substring(7):"name:"+Jsons.folded(kind.substring(7)));}
   else if("favorites".equals(kind)){where+=" AND EXISTS(SELECT 1 FROM settings s WHERE s.`key`='favorite:'||t.id AND s.value!='' AND s.value!='{}')";}
  }
  if(query!=null&&!query.trim().isEmpty()){
   if(collections){where+=" AND name LIKE ? ESCAPE '\\'";args.add("%"+escape(query.trim())+"%");}
   else{StringBuilder fts=new StringBuilder();for(String word:query.trim().split("\\s+")){if(fts.length()>0)fts.append(" AND ");fts.append('"').append(word.replace("\"","\"\"")).append("\"*");}where+=" AND t.id IN(SELECT trackId FROM track_search WHERE track_search MATCH ?)";args.add(fts.toString());}
  }
  long total;try(Cursor c=db.getOpenHelper().getReadableDatabase().query("SELECT COUNT(*) FROM "+table+" WHERE "+where,args.toArray())){c.moveToFirst();total=c.getLong(0);}
  ArrayList<Object> paged=new ArrayList<>(args);paged.add(limit);paged.add(offset);JSONArray items=new JSONArray();
  try(Cursor c=db.getOpenHelper().getReadableDatabase().query("SELECT "+selection+" FROM "+table+" WHERE "+where+" ORDER BY "+order+" LIMIT ? OFFSET ?",paged.toArray())){
   while(c.moveToNext()){String id=c.getString(c.getColumnIndexOrThrow("id"));JSONObject item=Jsons.object(c.getString(c.getColumnIndexOrThrow("payload")));Jsons.put(item,"id",id);
    if(collections){decorateCollection(item,id,c.getString(c.getColumnIndexOrThrow("name")),c.getString(c.getColumnIndexOrThrow("type")));}
    else{decorate(item,id);if(kind.startsWith("collection:")){Jsons.put(item,"sourceCollectionMemberId",c.getString(c.getColumnIndexOrThrow("sourceCollectionMemberId")));Jsons.put(item,"memberIndex",offset+items.length());JSONObject status=new OfflinePlaylistController(context).memberState(scope,kind.substring(11),id);for(java.util.Iterator<String> fields=status.keys();fields.hasNext();){String field=fields.next();Jsons.put(item,field,status.opt(field));}}}items.put(item);
   }
  }
  JSONObject result=Jsons.of("items",items,"total",total,"nextOffset",offset+items.length()<total?offset+items.length():-1,"revision",Long.parseLong(operations.setting("revision","0")));
  if(kind.startsWith("collection:")){
   CollectionRow row=dao.collection(kind.substring(11));
   if(row!=null&&!row.deleted){
    JSONObject collection=Jsons.object(row.payload);
    decorateCollection(collection,row.id,row.name,row.type);
    Jsons.put(result,"collection",collection);
   }
  }
  return result;
 }
 private void decorateCollection(JSONObject item,String id,String name,String type){
  Jsons.put(item,"id",id);
  Jsons.put(item,"name",name);
  Jsons.put(item,"type",type);
  item.remove("coverPath");
  item.remove("firstTrack");
  try(Cursor count=db.getOpenHelper().getReadableDatabase().query("SELECT COUNT(*) FROM members WHERE collectionId=? AND deleted=0",new Object[]{id})){
   count.moveToFirst();
   Jsons.put(item,"trackCount",count.getLong(0));
  }
  if(!"playlist".equals(type))return;
  Jsons.put(item,"coverPath",PlaylistArtwork.url(context,scope,id));
  List<MemberRow> members=dao.memberPage(id,0,1);
  if(members.isEmpty())return;
  TrackRow row=dao.track(members.get(0).trackKey);
  if(row!=null){
   JSONObject first=Jsons.object(row.payload);
   decorate(first,row.id);
   ArtworkStore.enrich(context,first);
   ArtworkStore.preparePlaylistCover(context,first);
   Jsons.put(item,"firstTrack",first);
  }
 }
 public JSONObject artistGroups(int offset,int limit){
  offset=Math.max(0,offset);limit=Math.max(1,Math.min(200,limit));JSONArray items=new JSONArray();long total;
  try(Cursor c=db.getOpenHelper().getReadableDatabase().query("SELECT COUNT(DISTINCT artistFolded) FROM tracks WHERE artist!=''")){c.moveToFirst();total=c.getLong(0);}
  try(Cursor c=db.getOpenHelper().getReadableDatabase().query("SELECT artistFolded,MIN(artist),COUNT(*) FROM tracks WHERE artist!='' GROUP BY artistFolded ORDER BY MIN(artist),artistFolded LIMIT ? OFFSET ?",new Object[]{limit,offset})){while(c.moveToNext())items.put(Jsons.of("id",c.getString(0),"name",c.getString(1),"trackCount",c.getLong(2)));}
  return Jsons.of("items",items,"total",total,"nextOffset",offset+items.length()<total?offset+items.length():-1,"revision",Long.parseLong(operations.setting("revision","0")));
 }
 private void refreshLocalIndex(){
  ArchivePublicationJournal.recoverAll(context);
  String revision=Long.toString(context.getSharedPreferences("slasher_media_index_v1",0).getLong("revision",0));if(revision.equals(operations.setting("localIndexRevision","")))return;
  db.runInTransaction(()->{int offset=0;List<MediaFileRow> batch;do{batch=com.slasher.app.data.DeviceDatabase.open(context).deviceDao().mediaPage(offset,200);for(MediaFileRow row:batch){operations.setSetting("localAvailability:"+row.trackKey,com.slasher.app.data.DeviceDatabase.open(context).deviceDao().localVariantCount(row.trackKey)>0?"1":"0");if(dao.track(row.trackKey)==null){JSONObject meta=Jsons.object(row.payload);Jsons.put(meta,"trackKey",row.trackKey);operations.commit("track",row.trackKey,"upsert",TrackKeys.portable(meta));}}offset+=batch.size();}while(batch.size()==200);operations.setSetting("localIndexRevision",revision);});
 }
 private static String escape(String v){return v.replace("\\","\\\\").replace("%","\\%").replace("_","\\_");}
 private void decorate(JSONObject item,String id){Jsons.put(item,"trackKey",id);JSONObject local=new MediaFileStore(context).readable(id);if(local!=null){boolean offline=local.optBoolean("availableOffline");if(!id.startsWith("youtube:"))Jsons.put(item,"uri",local.optString("uri"));if(offline)Jsons.put(item,"localUri",local.optString("uri"));Jsons.put(item,"downloaded",offline);Jsons.put(item,"missing",false);Jsons.put(item,"requiresNetwork",!offline);}else{Jsons.put(item,"requiresNetwork",id.startsWith("youtube:"));Jsons.put(item,"missing",!id.startsWith("youtube:"));}Jsons.put(item,"favorite",!operations.setting("favorite:"+id,"").isEmpty());}
 public JSONObject track(String key){ArchivePublicationJournal.recoverAll(context);TrackRow row=dao.track(key);if(row==null)return null;JSONObject item=Jsons.object(row.payload);decorate(item,key);return item;}
 public JSONObject snapshot(){JSONObject p=page("tracks","","recent",0,100);JSONArray local=new JSONArray(),online=new JSONArray(),all=p.optJSONArray("items");for(int i=0;i<all.length();i++){JSONObject t=all.optJSONObject(i);(t.optString("id").startsWith("youtube:")?online:local).put(t);}return Jsons.of("tracks",local,"onlineTracks",online,"albums",page("albums","","name",0,100).optJSONArray("items"),"playlists",page("playlists","","name",0,100).optJSONArray("items"),"suggestions",new JSONArray(),"total",p.optLong("total"),"revision",p.optLong("revision"));}
 public JSONObject mutate(String operation,JSONObject args){
  try{return db.runInTransaction(()->mutateInTransaction(operation,Jsons.copy(args)));}
  catch(IllegalArgumentException e){return Jsons.of("ok",false,"error",e.getMessage());}
 }
 private JSONObject mutateInTransaction(String operation,JSONObject a){
  String id=a.optString("id");SyncOperation op;
  switch(operation){
   case "track.upsert":{JSONObject clean=TrackKeys.portable(a);id=clean.optString("id");op=operations.commit("track",id,"upsert",Jsons.put(clean,"profileSaved",true));break;}
   case "collection.create":{if(id.isEmpty())id="playlist-"+UUID.randomUUID();String type=a.optString("type","playlist");if(!Arrays.asList("playlist","album").contains(type))throw new IllegalArgumentException("Escolha álbum ou playlist.");String name=OnlineTrack.text(a.optString("name"),160);if(name.isEmpty())throw new IllegalArgumentException("Dê um nome à coleção.");if(dao.collection(id)!=null)throw new IllegalArgumentException("Esta coleção já existe.");op=operations.commit("collection",id,"upsert",Jsons.of("id",id,"type",type,"name",name));break;}
   case "collection.rename":case "collection.customize":case "collection.delete":{
    CollectionRow existing=dao.collection(id);
    if(existing==null||existing.deleted)throw new IllegalArgumentException("Coleção não encontrada.");
    JSONObject p=Jsons.object(existing.payload);
    if(!operation.endsWith("delete")){
     String name=OnlineTrack.text(a.optString("name"),160);
     if(name.isEmpty())throw new IllegalArgumentException("Dê um nome à coleção.");
     Jsons.put(p,"name",name);
    }
    if(operation.endsWith("customize")){
     if(!"playlist".equals(existing.type))throw new IllegalArgumentException("Playlist não encontrada.");
     String description=a.optString("description").trim();
     if(description.length()>500)throw new IllegalArgumentException("Use até 500 caracteres na descrição.");
     Jsons.put(p,"description",description);
    }
    op=operations.commit("collection",id,operation.endsWith("delete")?"delete":"upsert",p);break;
   }
   case "member.add":case "member.delete":case "member.move":{
    String collection=a.optString("collectionId"),key=a.optString("trackKey");CollectionRow c=dao.collection(collection);if(c==null||c.deleted)throw new IllegalArgumentException("Coleção não encontrada.");
    if(operation.equals("member.add")){TrackKeys.canonical(Jsons.of("trackKey",key));for(MemberRow member:dao.members(collection))if(member.trackKey.equals(key))return Jsons.of("ok",true,"id",member.id);if(id.isEmpty())id=UUID.randomUUID().toString();long rank=0;String anchor="";for(MemberRow m:dao.members(collection)){rank=Math.max(rank,m.rank+1024);anchor=m.id;}Jsons.put(a,"rank",rank);Jsons.put(a,"anchorId",a.optString("anchorId",anchor));}
    else if(id.isEmpty())throw new IllegalArgumentException("Membro inválido.");
    op=operations.commit("member",id,operation.endsWith("delete")?"delete":"upsert",a);break;
   }
   case "favorite":{id=TrackKeys.canonical(a);op=operations.commit("favorite",id,a.optBoolean("enabled",true)?"upsert":"delete",Jsons.of("trackKey",id,"enabled",true));break;}
   case "setting":{id=a.optString("key");if(id.isEmpty()||id.startsWith("writer")||id.startsWith("head:"))throw new IllegalArgumentException("Ajuste inválido.");op=operations.commit("setting",id,"upsert",a);break;}
   case "lyric":{id=TrackKeys.canonical(a);op=operations.commit("lyric",id,"upsert",a);break;}
   default:throw new IllegalArgumentException("Ação não reconhecida.");
  }
  return Jsons.of("ok",true,"id",id,"operationId",op.id(),"revision",Long.parseLong(operations.setting("revision","0")));
 }
}
