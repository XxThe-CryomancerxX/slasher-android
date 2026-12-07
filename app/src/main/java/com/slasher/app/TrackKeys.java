// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import org.json.JSONObject;
/** Logical recording identity. A title, signed URL or preferred local address is never an identity. */
public final class TrackKeys {
 private TrackKeys(){}
 public static String canonical(JSONObject input){
  if(input==null)throw new IllegalArgumentException("Música inválida.");
  for(String field:new String[]{"sourcePage","sourceUrl","uri","url"}){
   String link=input.optString(field);if(link.isEmpty())continue;
   try{String source=OnlineTrack.canonicalUri(link);return "youtube:"+source.substring(source.length()-11);}catch(IllegalArgumentException ignored){}
  }
  String id=input.optString("trackKey",input.optString("id"));
  if(id.matches("youtube:[A-Za-z0-9_-]{11}")||id.matches("(?:file|legacy):[a-f0-9]{64}"))return id;
  String hash=input.optString("sha256");if(hash.matches("[a-f0-9]{64}"))return "file:"+hash;
  String uri=input.optString("uri");
  if(uri.startsWith("content://")||uri.startsWith("file://"))return "legacy:"+Jsons.digest(uri);
  throw new IllegalArgumentException("Esta música não tem uma referência permanente válida.");
 }
 static String artistKey(JSONObject input){String known=input.optString("artistId");return known.matches("youtube:channel:UC[A-Za-z0-9_-]{22}")?known:"name:"+Jsons.folded(input.optString("artist"));}
 static JSONObject portable(JSONObject input){
  String key=canonical(input);JSONObject out=Jsons.of("id",key,"trackKey",key);
  for(String field:new String[]{"title","artist","artistId","album","mime","durationMs","addedAt","source","artworkUrl","thumbnailPath","missing","sha256"})
   if(input.has(field))Jsons.put(out,field,input.opt(field));
  GenreMetadata.copy(input,out);
  String artistId=input.optString("artistId");if(!artistId.matches("youtube:channel:UC[A-Za-z0-9_-]{22}"))out.remove("artistId");
  if(key.startsWith("youtube:")){Jsons.put(out,"uri","https://www.youtube.com/watch?v="+key.substring(8));Jsons.put(out,"source","youtube");Jsons.put(out,"remote",true);}
  return out;
 }
}
