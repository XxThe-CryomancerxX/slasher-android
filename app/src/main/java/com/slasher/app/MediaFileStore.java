// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.Context;
import android.net.Uri;
import android.media.MediaMetadataRetriever;
import com.slasher.app.data.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;
/** Device-owned variants only; indexing never modifies or deletes source bytes. Run on a worker. */
public final class MediaFileStore {
 private final Context context;private final DeviceDao dao;
 public MediaFileStore(Context context){this.context=context.getApplicationContext();dao=DeviceDatabase.open(context).deviceDao();}
 private InputStream read(Uri uri)throws IOException{InputStream in=context.getContentResolver().openInputStream(uri);if(in==null)throw new FileNotFoundException();return in;}
 JSONObject indexed(Uri uri){
  MediaFileRow row=dao.mediaByUri(uri.toString());
  return row==null||row.sha256.isEmpty()?null:json(row);
 }
 public JSONObject index(Uri uri){
  if(uri==null||!("content".equals(uri.getScheme())||"file".equals(uri.getScheme())))throw new IllegalArgumentException("Arquivo inválido.");
  try{
   MessageDigest digest=MessageDigest.getInstance("SHA-256");long bytes=0;byte[] block=new byte[64*1024];try(InputStream in=read(uri)){for(int n;(n=in.read(block))!=-1;){digest.update(block,0,n);bytes=Math.addExact(bytes,n);}}
   String hash=Jsons.hex(digest.digest());MediaFileRow existing=dao.mediaByUri(uri.toString());List<MediaFileRow> matching=dao.matchingHash(hash);
   // An initially published source association can precede hashing. A scan enriches it;
   // only a mismatch against a previously known hash proves the bytes were replaced.
   boolean sameRecording=existing!=null&&(existing.sha256.equals(hash)||(existing.sha256.isEmpty()&&existing.trackKey.startsWith("youtube:")));
   String key=sameRecording?existing.trackKey:matching.isEmpty()?"file:"+hash:matching.get(0).trackKey;
   JSONObject meta=existing==null?new JSONObject():Jsons.object(existing.payload);Jsons.put(meta,"sha256",hash);Jsons.put(meta,"size",bytes);Jsons.put(meta,"trackKey",key);if(!meta.has("title"))Jsons.put(meta,"title",uri.getLastPathSegment());boolean offline=provenLocalUri(context,uri);Jsons.put(meta,"availableOffline",offline);Jsons.put(meta,"availability",offline?"offline":"requiresNetwork");if(existing!=null)Jsons.put(meta,"owned",existing.owned);
   try(MediaMetadataRetriever r=new MediaMetadataRetriever()){r.setDataSource(context,uri);String title=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),artist=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),album=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),duration=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);if(title!=null)Jsons.put(meta,"title",title);if(artist!=null)Jsons.put(meta,"artist",artist);if(album!=null)Jsons.put(meta,"album",album);if(duration!=null)Jsons.put(meta,"durationMs",Long.parseLong(duration));String genre=OnlineTrack.text(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE),120);if(!genre.isEmpty())Jsons.put(meta,"genre",genre);else meta.remove("genre");Jsons.put(meta,"genreScanned",true);}catch(Exception invalidMedia){/* An unreadable metadata header never prevents byte-safe indexing. */}
   publish(key,uri,meta);return Jsons.put(meta,"uri",uri.toString());
  }catch(Exception e){throw new IllegalStateException("Não foi possível ler este arquivo.",e);}
 }
 /** Reuse the indexed tag, or read an older local file once without rescanning its bytes. */
 String indexedGenre(JSONObject track, boolean scan) {
  String key=track.optString("trackKey"), source=track.optString("localUri",track.optString("uri"));
  if(!source.startsWith("content://")&&!source.startsWith("file://"))return "";
  MediaFileRow row=dao.mediaByUri(source);
  JSONObject indexed=row==null?new JSONObject():Jsons.object(row.payload);
  String genre=OnlineTrack.text(indexed.optString("genre"),120);
  if(indexed.optBoolean("genreScanned")||!genre.isEmpty())return genre;
  if(!track.optBoolean("downloaded"))return "";
  android.content.SharedPreferences cached=context.getSharedPreferences("slasher_file_genres_v1",Context.MODE_PRIVATE);
  String cacheKey=key+":"+Jsons.digest(source)+":"+(row==null?0:row.verifiedAt);
  if(cached.contains(cacheKey))return cached.getString(cacheKey,"");
  if(!scan)return null;
  try(MediaMetadataRetriever reader=new MediaMetadataRetriever()){
   reader.setDataSource(context,Uri.parse(source));
   genre=OnlineTrack.text(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE),120);
   cached.edit().putString(cacheKey,genre).apply();
   return genre;
  }catch(Exception unavailable){return "";}
 }
 public void publish(String trackKey,Uri uri,JSONObject metadata){
  TrackKeys.canonical(Jsons.of("trackKey",trackKey));MediaFileRow r=new MediaFileRow();r.id=Jsons.digest(uri.toString());r.trackKey=trackKey;r.uri=uri.toString();r.sha256=metadata.optString("sha256");r.bytes=Math.max(0,metadata.optLong("size"));r.verifiedAt=System.currentTimeMillis();r.availableOffline=metadata.optBoolean("availableOffline",true);r.owned=metadata.optBoolean("owned");r.payload=Jsons.copy(metadata).toString();dao.putMedia(r);
  changed();
 }
 private void changed(){synchronized(MediaFileStore.class){android.content.SharedPreferences p=context.getSharedPreferences("slasher_media_index_v1",0);p.edit().putLong("revision",p.getLong("revision",0)+1).commit();}}
 public void unavailable(Uri uri){MediaFileRow row=dao.mediaByUri(uri.toString());if(row==null||!row.availableOffline&&"missing".equals(Jsons.object(row.payload).optString("availability")))return;JSONObject meta=Jsons.object(row.payload);Jsons.put(meta,"availableOffline",false);Jsons.put(meta,"availability","missing");row.availableOffline=false;row.payload=meta.toString();dao.putMedia(row);changed();}
 public JSONArray variants(String key){JSONArray out=new JSONArray();for(MediaFileRow r:dao.variants(key))out.put(json(r));return out;}
 public JSONObject preferred(String key){for(MediaFileRow r:dao.variants(key)){if(!r.availableOffline)continue;try(android.os.ParcelFileDescriptor descriptor=context.getContentResolver().openFileDescriptor(Uri.parse(r.uri),"r")){if(descriptor!=null)return json(r);}catch(Exception denied){/* Retain the reference; absence is an availability change, never deletion. */}unavailable(Uri.parse(r.uri));}return null;}
 public JSONObject readable(String key){JSONObject local=preferred(key);if(local!=null)return local;for(MediaFileRow row:dao.variants(key)){if(row.availableOffline||"missing".equals(Jsons.object(row.payload).optString("availability")))continue;try(android.os.ParcelFileDescriptor descriptor=context.getContentResolver().openFileDescriptor(Uri.parse(row.uri),"r")){if(descriptor!=null)return json(row);}catch(Exception unavailable){/* A cloud copy remains a reference if the provider is unavailable. */}}return null;}
 static boolean provenLocalUri(Context context,Uri uri){if(uri==null)return false;if("file".equals(uri.getScheme()))return true;String authority=uri.getAuthority();return "media".equals(authority)||(context.getPackageName()+".files").equals(authority)||"com.android.externalstorage.documents".equals(authority)||"com.android.providers.downloads.documents".equals(authority)||"com.android.providers.media.documents".equals(authority);}
 private JSONObject json(MediaFileRow row){return Jsons.put(Jsons.put(Jsons.put(Jsons.object(row.payload),"uri",row.uri),"trackKey",row.trackKey),"availableOffline",row.availableOffline);}
}
