// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.Context;
import android.net.Uri;
import com.slasher.app.data.*;
import com.slasher.app.migration.LegacyReader;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.json.*;
/** Repeatable, transactional metadata upgrade. Original media and lyric sidecars remain untouched. */
public final class LegacyMigration {
 private static final ConcurrentHashMap<String,Object> LOCKS=new ConcurrentHashMap<>();
 public static final class MigrationResult {
  public final boolean complete;public final JSONObject counts,totals;public final JSONArray missingReferences;
  MigrationResult(boolean complete,JSONObject counts,JSONObject totals,JSONArray missing){this.complete=complete;this.counts=counts;this.totals=totals;missingReferences=missing;}
 }
 private LegacyMigration(){}
 public static MigrationResult ensureImported(Context context,String scope){
  OperationStore ops=new OperationStore(context,scope);String lock=context.getDatabasePath(AccountDatabase.fileName(scope)).getAbsolutePath();
  synchronized(LOCKS.computeIfAbsent(lock,k->new Object())){
   String marker=ops.setting("legacyMigrationV1","");if(!marker.isEmpty())return result(Jsons.object(marker));
   try{
    JSONObject source=new LegacyReader(context,scope).read();File directory=new File(context.getFilesDir(),"migration/"+scope);if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("Sem espaço para preservar a biblioteca anterior.");File snapshot=new File(directory,"legacy-v1.json");
    if(!snapshot.exists()){File temp=new File(directory,"legacy-v1.tmp");try(FileOutputStream out=new FileOutputStream(temp)){out.write(source.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}if(!temp.renameTo(snapshot))throw new IOException("Não foi possível preservar a biblioteca anterior.");}
    return ops.db.runInTransaction(()->importSnapshot(context,ops,source));
   }catch(Exception failed){return new MigrationResult(false,Jsons.of("error","A migração foi interrompida. Sua biblioteca anterior foi preservada."),new JSONObject(),new JSONArray());}
  }
 }
 private static MigrationResult result(JSONObject stored){return new MigrationResult(true,stored.optJSONObject("counts"),stored.optJSONObject("totals"),stored.optJSONArray("missingReferences"));}
 private static MigrationResult importSnapshot(Context context,OperationStore ops,JSONObject source){
  LinkedHashMap<String,String> aliases=new LinkedHashMap<>();LinkedHashSet<String> missing=new LinkedHashSet<>();MediaFileStore media=new MediaFileStore(context);
  JSONArray files=source.optJSONArray("files");if(files!=null)for(int i=0;i<files.length();i++){JSONObject file=files.optJSONObject(i);if(file==null)continue;String uri=file.optString("uri");try{JSONObject indexed=media.index(Uri.parse(uri));JSONObject metadata=Jsons.copy(file);for(Iterator<String> it=indexed.keys();it.hasNext();){String k=it.next();if(!"trackKey".equals(k))Jsons.put(metadata,k,indexed.opt(k));}String key;
    if(!file.optString("sourcePage").isEmpty()){key=TrackKeys.canonical(file);media.publish(key,Uri.parse(uri),metadata);}else key=indexed.optString("trackKey");Jsons.put(metadata,"trackKey",key);ops.commit("track",key,"upsert",TrackKeys.portable(metadata));aliases.put(uri,key);
   }catch(Exception unreadable){/* Unreadable referenced files are retained below as missing IDs. */}}
  JSONArray online=source.optJSONArray("onlineTracks");if(online!=null)for(int i=0;i<online.length();i++){JSONObject row=online.optJSONObject(i);if(row==null)continue;try{JSONObject clean=OnlineTrack.clean(row);String key=TrackKeys.canonical(clean);ops.commit("track",key,"upsert",Jsons.put(TrackKeys.portable(clean),"profileSaved",true));aliases.put(row.optString("uri"),key);}catch(IllegalArgumentException invalid){/* Never make a signed or invalid URL a source. */}}
  int collectionCount=0,memberCount=0;JSONArray collections=source.optJSONArray("collections");
  if(collections!=null)for(int i=0;i<collections.length();i++){JSONObject c=collections.optJSONObject(i);if(c==null)continue;String id=c.optString("id"),type=c.optString("type");if(id.isEmpty()||!("playlist".equals(type)||"album".equals(type)))continue;
   ops.commit("collection",id,"upsert",Jsons.of("id",id,"type",type,"name",c.optString("name","Playlist")));collectionCount++;String anchor="";JSONArray members=c.optJSONArray("trackUris");if(members==null)continue;
   for(int n=0;n<members.length();n++){String uri=members.optString(n),key=aliases.get(uri);if(key==null){try{key=TrackKeys.canonical(Jsons.of("uri",uri));JSONObject track=Jsons.of("uri",uri,"trackKey",key,"title","Música indisponível","missing",!key.startsWith("youtube:"));ops.commit("track",key,"upsert",TrackKeys.portable(track));aliases.put(uri,key);if(!key.startsWith("youtube:"))missing.add(key);}catch(IllegalArgumentException invalid){key="legacy:"+Jsons.digest(uri);ops.commit("track",key,"upsert",Jsons.of("trackKey",key,"title","Música indisponível","missing",true));missing.add(key);}}
    String memberId="legacy-"+Jsons.digest(id+"\n"+n+"\n"+uri);ops.commit("member",memberId,"upsert",Jsons.of("collectionId",id,"trackKey",key,"anchorId",anchor,"rank",n*1024L));anchor=memberId;memberCount++;
   }
  }
  JSONObject months=source.optJSONObject("months");long total=0,plays=0;int monthCount=0;
  // Sealed lineage has a deterministic identity that survives repeated restore/import.
  String lineage="legacy-"+Jsons.digest(ops.scope+"|"+(months==null?"{}":months.toString()));
  if(months!=null)for(Iterator<String> it=months.keys();it.hasNext();){String month=it.next();JSONObject old=months.optJSONObject(month);if(old==null)continue;JSONObject songs=new JSONObject();JSONArray list=old.optJSONArray("songs");if(list!=null)for(int i=0;i<list.length();i++){JSONObject song=list.optJSONObject(i);if(song==null)continue;try{String key=TrackKeys.canonical(song);JSONObject clean=TrackKeys.portable(song);Jsons.put(clean,"listenedMs",song.optLong("listenedMs"));Jsons.put(clean,"plays",song.optLong("plays"));Jsons.put(songs,key,clean);if(ops.dao.track(key)==null)ops.commit("track",key,"upsert",TrackKeys.portable(song));}catch(IllegalArgumentException invalid){/* Aggregate totals stay exact even when historic detail is unusable. */}}
   JSONObject bucket=Jsons.of("writerId",lineage,"month",month,"revision",1L,"sealedLegacy",true,"listenedMs",Math.max(0,old.optLong("listenedMs")),"plays",Math.max(0,old.optLong("plays")),"songsByKey",songs,"legacyArtists",old.optJSONArray("artists")==null?new JSONArray():old.optJSONArray("artists"),"detailTruncated",old.optBoolean("detailTruncated"));
   ops.commit("listen",lineage+":"+month,"replace",bucket);total=Jsons.add(total,bucket.optLong("listenedMs"));plays=Jsons.add(plays,bucket.optLong("plays"));monthCount++;
  }
  ops.setSetting("reportingTimezone",ZoneId.systemDefault().getId());ops.setSetting("legacyLast",source.optJSONObject("last")==null?"{}":source.optJSONObject("last").toString());
  JSONObject counts=Jsons.of("collections",collectionCount,"members",memberCount,"tracks",ops.dao.trackCount(),"months",monthCount),totals=Jsons.of("listenedMs",total,"plays",plays);JSONArray missingList=new JSONArray(missing);
  if(ops.dao.collections().size()<collectionCount)throw new IllegalStateException("Contagem de coleções divergente.");
  JSONObject marker=Jsons.of("counts",counts,"totals",totals,"missingReferences",missingList,"lineage",lineage);ops.setSetting("legacyMigrationV1",marker.toString());return result(marker);
 }
}
