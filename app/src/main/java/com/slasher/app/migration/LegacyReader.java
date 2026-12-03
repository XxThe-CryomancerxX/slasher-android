// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app.migration;
import android.content.*;
import com.slasher.app.DownloadRepository;
import java.io.IOException;
import java.util.*;
import org.json.*;
/** Reads original preferences without their former collection/member display limits. */
public final class LegacyReader {
 private final Context context;private final String suffix;
 public LegacyReader(Context c,String scope){context=c.getApplicationContext();suffix="guest".equals(scope)?"":"_"+scope;}
 private SharedPreferences prefs(String name){return context.getSharedPreferences(name+suffix,0);}
 private static JSONObject object(String raw){try{return new JSONObject(raw);}catch(Exception e){return new JSONObject();}}
 private static JSONArray array(String raw){try{return new JSONArray(raw);}catch(Exception e){return new JSONArray();}}
 private static void put(JSONObject o,String k,Object v){try{o.put(k,v);}catch(Exception e){throw new IllegalStateException(e);}}
 public JSONObject read()throws IOException{
  SharedPreferences music=prefs("slasher_music_v1"),index=prefs("slasher_listening_v1");JSONObject snapshot=new JSONObject();
  put(snapshot,"collections",array(music.getString("collections","[]")));put(snapshot,"onlineTracks",array(music.getString("onlineTracks","[]")));put(snapshot,"history",array(music.getString("history","[]")));
  JSONArray pending=array(index.getString("pending","[]"));put(snapshot,"originalPending",pending);TreeSet<String> months=new TreeSet<>();JSONArray keys=array(index.getString("months","[]"));for(int i=0;i<keys.length();i++)if(keys.optString(i).matches("[0-9]{4}-(?:0[1-9]|1[0-2])"))months.add(keys.optString(i));
  for(int i=0;i<pending.length();i++){JSONObject item=pending.optJSONObject(i);if(item==null)continue;String month=item.optString("month");JSONObject data=item.optJSONObject("data");if(!month.matches("[0-9]{4}-(?:0[1-9]|1[0-2])")||data==null||!data.has("listenedMs"))throw new IOException("Diário da cápsula inválido; os dados foram preservados.");
   if(!context.getSharedPreferences("slasher_listening_v1"+suffix+"_"+month,0).edit().putString("data",data.toString()).commit())throw new IOException("Não foi possível recuperar a cápsula.");months.add(month);
  }
  if(pending.length()>0&&!index.edit().putString("months",new JSONArray(months).toString()).putString("pending","[]").commit())throw new IOException("Não foi possível confirmar o diário da cápsula.");
  JSONObject history=new JSONObject();for(String key:months)put(history,key,object(context.getSharedPreferences("slasher_listening_v1"+suffix+"_"+key,0).getString("data","{}")));put(snapshot,"months",history);
  put(snapshot,"last",object(prefs("slasher_music_service_v1").getString("last","{}")));
  put(snapshot,"files",new DownloadRepository(context).librarySnapshot());return snapshot;
 }
}
