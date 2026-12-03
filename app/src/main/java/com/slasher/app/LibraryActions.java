// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.Context;
import android.database.Cursor;
import com.slasher.app.data.*;
import java.util.*;
import org.json.*;
/** Library actions never delete source bytes. A duplicate decision only changes references. */
public final class LibraryActions {
 private final Context context;private final LibraryStore library;
 public LibraryActions(Context context,String scope){this.context=context.getApplicationContext();library=new LibraryStore(context,scope);}
 public JSONObject favorite(String key,boolean enabled){return library.mutate("favorite",Jsons.of("trackKey",key,"enabled",enabled));}
 public JSONObject artistPage(String id,int offset,int limit){return library.page("artist:"+id,"","title",offset,limit);}
 public JSONObject groupDuplicates(int offset,int limit){
  DeviceDatabase db=DeviceDatabase.open(context);JSONArray items=new JSONArray();long total;offset=Math.max(0,offset);limit=Math.max(1,Math.min(100,limit));
  try(Cursor c=db.getOpenHelper().getReadableDatabase().query("SELECT COUNT(*) FROM(SELECT sha256 FROM media_files WHERE sha256!='' GROUP BY sha256 HAVING COUNT(*)>1)")){c.moveToFirst();total=c.getLong(0);}
  try(Cursor c=db.getOpenHelper().getReadableDatabase().query("SELECT sha256,COUNT(*),SUM(bytes) FROM media_files WHERE sha256!='' GROUP BY sha256 HAVING COUNT(*)>1 ORDER BY sha256 LIMIT ? OFFSET ?",new Object[]{limit,offset})){while(c.moveToNext()){JSONArray copies=new JSONArray();for(MediaFileRow file:db.deviceDao().matchingHash(c.getString(0)))copies.put(Jsons.of("uri",file.uri,"trackKey",file.trackKey,"bytes",file.bytes));items.put(Jsons.of("sha256",c.getString(0),"count",c.getLong(1),"bytes",c.getLong(2),"copies",copies));}}
  return Jsons.of("items",items,"total",total,"nextOffset",offset+items.length()<total?offset+items.length():-1);
 }
 public JSONObject consolidateDuplicate(String sha,String targetKey){
  if(!sha.matches("[a-f0-9]{64}"))return Jsons.of("ok",false,"error","Grupo de cópias inválido.");TrackKeys.canonical(Jsons.of("trackKey",targetKey));
  DeviceDao device=DeviceDatabase.open(context).deviceDao();List<MediaFileRow> copies=device.matchingHash(sha);boolean belongs=false;Set<String> oldKeys=new HashSet<>();for(MediaFileRow file:copies){oldKeys.add(file.trackKey);belongs|=file.trackKey.equals(targetKey);}if(!belongs)return Jsons.of("ok",false,"error","Escolha uma música deste grupo.");
  library.db.runInTransaction(()->{for(CollectionRow collection:library.dao.collections())for(MemberRow member:library.dao.members(collection.id))if(oldKeys.contains(member.trackKey)&&!targetKey.equals(member.trackKey)){JSONObject p=Jsons.object(member.payload);Jsons.put(p,"trackKey",targetKey);library.operations.commit("member",member.id,"upsert",p);}});
  for(MediaFileRow file:copies){file.trackKey=targetKey;device.putMedia(file);}return Jsons.of("ok",true,"copies",copies.size());
 }
}
