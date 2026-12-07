// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.Context;
import android.net.Uri;
import com.slasher.app.data.*;
import java.util.*;
import org.json.*;
/** Compatibility facade for existing player/hub callers, backed by the indexed account library. */
public final class MusicRepository {
 private final Context context;private final String scope;
 public MusicRepository(Context context){this(context,AccountStore.scope(context));}
 public MusicRepository(Context context,String capturedScope){this.context=context.getApplicationContext();scopedPreferences("slasher_music_v1",capturedScope);scope=capturedScope;}
 static String scopedPreferences(String base,String scope){AccountDatabase.fileName(scope);return "guest".equals(scope)?base:base+"_"+scope;}
 private LibraryStore library(){if(!LegacyMigration.ensureImported(context,scope).complete)throw new IllegalStateException("Sua biblioteca está sendo recuperada. Tente novamente.");return new LibraryStore(context,scope);}
 public JSONObject page(String kind,String query,String sort,int offset,int limit){return library().page(kind,query,sort,offset,limit);}
 public JSONObject state(){LibraryStore store=library();JSONObject result=store.snapshot();for(String group:new String[]{"albums","playlists"}){JSONArray rows=result.optJSONArray(group);for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);JSONArray refs=new JSONArray();List<MemberRow> members=store.dao.members(row.optString("id"));for(int j=0;j<Math.min(200,members.size());j++){JSONObject track=store.track(members.get(j).trackKey);refs.put(track==null?members.get(j).trackKey:track.optString("uri",members.get(j).trackKey));}Jsons.put(row,"trackUris",refs);Jsons.put(row,"paged",true);}}return result;}
 public JSONObject registerOnlineTrack(JSONObject input) {
  try {
   JSONObject clean = OnlineTrack.clean(input);
   LibraryStore store = library();
   String key = TrackKeys.canonical(clean);
   JSONObject previous = store.track(key);
   if (previous != null) {
    for (String field : new String[]{"artist", "album", "artworkUrl", "thumbnailPath", "artistId"}) {
     if (clean.optString(field).isEmpty()) Jsons.put(clean, field, previous.optString(field));
    }
    if (!clean.has("genre") && previous.has("genre")) Jsons.put(clean, "genre", previous.optString("genre"));
    if (!clean.has("genreTags") && previous.has("genreTags")) Jsons.put(clean, "genreTags", previous.optJSONArray("genreTags"));
    if (input.optString("title").isEmpty()) Jsons.put(clean, "title", previous.optString("title"));
    if (clean.optLong("durationMs") == 0) Jsons.put(clean, "durationMs", previous.optLong("durationMs"));
   }
   Jsons.put(clean, "addedAt", previous == null ? System.currentTimeMillis() : previous.optLong("addedAt"));
   JSONObject result = store.mutate("track.upsert", clean);
   Jsons.put(result, "uri", clean.optString("uri"));
   Jsons.put(result, "track", store.track(key));
   return result;
  } catch (IllegalArgumentException invalid) {
   return error(invalid.getMessage());
  }
 }
 public JSONObject onlineTrack(String uri){try{return library().track(TrackKeys.canonical(Jsons.of("uri",uri)));}catch(IllegalArgumentException invalid){return null;}}
 public JSONObject createCollection(String type,String name){return library().mutate("collection.create",Jsons.of("type",type,"name",name));}
 public JSONObject renameCollection(String id,String name){return library().mutate("collection.rename",Jsons.of("id",id,"name",name));}
 public JSONObject customizePlaylist(String id,String name,String description){return library().mutate("collection.customize",Jsons.of("id",id,"name",name,"description",description));}
 public JSONObject deleteCollection(String id){
  JSONObject result=library().mutate("collection.delete",Jsons.of("id",id));
  if(result.optBoolean("ok"))PlaylistArtwork.remove(context,scope,id);
  return changedCollection(id,result);
 }
 private JSONObject changedCollection(String id,JSONObject result){if(result.optBoolean("ok"))OfflinePlaylistWorker.schedule(context,scope,id);return result;}
 private String key(String uri){MediaFileRow row=DeviceDatabase.open(context).deviceDao().mediaByUri(uri);return row==null?TrackKeys.canonical(Jsons.of("uri",uri,"trackKey",uri)):row.trackKey;}
 public JSONObject addToCollection(String id,String uri){try{LibraryStore store=library();String key=key(uri);if(store.track(key)==null&&!key.startsWith("youtube:")){JSONObject meta=new MediaFileStore(context).index(Uri.parse(uri));key=meta.optString("trackKey");store.mutate("track.upsert",meta);}if(store.track(key)==null)return error("Adicione esta música pela busca primeiro.");return changedCollection(id,store.mutate("member.add",Jsons.of("collectionId",id,"trackKey",key)));}catch(Exception invalid){return error("Não foi possível adicionar esta música.");}}
 public JSONObject removeFromCollection(String id,String uri){LibraryStore store=library();try{String key=key(uri);for(MemberRow m:store.dao.members(id))if(m.trackKey.equals(key))return changedCollection(id,store.mutate("member.delete",Jsons.of("id",m.id,"collectionId",id,"trackKey",key,"anchorId",m.anchorId,"rank",m.rank)));}catch(IllegalArgumentException invalid){}return error("Esta música não está nesta coleção.");}
 public JSONObject moveCollectionTrack(String id,String uri,int delta){LibraryStore store=library();try{String key=key(uri);List<MemberRow> rows=store.dao.members(id);for(int i=0;i<rows.size();i++)if(rows.get(i).trackKey.equals(key)){int to=Math.max(0,Math.min(rows.size()-1,i+Integer.signum(delta)));if(to==i)return Jsons.of("ok",true);MemberRow a=rows.get(i),b=rows.get(to);return changedCollection(id,store.db.runInTransaction(()->{JSONObject first=Jsons.object(a.payload),second=Jsons.object(b.payload);Jsons.put(first,"rank",b.rank);Jsons.put(first,"id",a.id);Jsons.put(second,"rank",a.rank);Jsons.put(second,"id",b.id);store.mutate("member.move",first);return store.mutate("member.move",second);}));}}catch(IllegalArgumentException invalid){}return error("Música não encontrada na coleção.");}
 public void recordPlay(String uri){try{LibraryStore store=library();String key=key(uri);JSONObject existing=Jsons.object(store.operations.setting("history:"+key,"{}"));Jsons.put(existing,"lastPlayedAt",System.currentTimeMillis());Jsons.put(existing,"playCount",existing.optLong("playCount")+1);store.operations.setSetting("history:"+key,existing.toString());}catch(IllegalArgumentException invalid){}}
 public JSONObject playbackContext(String id,String startUri){
  LibraryStore store=library();String selected="";if(startUri!=null&&!startUri.isEmpty())selected=key(startUri);
  CollectionRow collection=store.dao.collection(id);if(collection==null||collection.deleted)throw new IllegalArgumentException("Esta coleção não está mais disponível.");
  JSONArray complete=new JSONArray();for(MemberRow member:store.dao.members(id)){TrackRow row=store.dao.track(member.trackKey);if(row==null)continue;JSONObject track=Jsons.object(row.payload);Jsons.put(track,"sourceCollectionMemberId",member.id);complete.put(track);}
  if(complete.length()==0)throw new IllegalArgumentException("Esta coleção está vazia.");
  QueueStore queues=new QueueStore(context,scope);QueueSnapshot saved=queues.replace(complete,selected);JSONObject chosen=store.track(saved.currentTrackKey);
  if(chosen==null||chosen.optString("uri").isEmpty())throw new IllegalArgumentException("Esta música está indisponível. Escolha outra faixa ou vincule o arquivo.");
  JSONObject launch=Jsons.copy(chosen);Jsons.put(launch,"queueId",saved.queueId);Jsons.put(launch,"currentEntryId",saved.currentEntryId);Jsons.put(launch,"globalIndex",saved.globalIndex);Jsons.put(launch,"queueTotal",saved.total);Jsons.put(launch,"queue",queues.window(saved.queueId,Math.max(0,saved.globalIndex-20),50));return launch;
 }
 private static JSONObject error(String message){return Jsons.of("ok",false,"error",message);}
}
