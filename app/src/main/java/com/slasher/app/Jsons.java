// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import org.json.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.Locale;
final class Jsons {
 private Jsons(){}
 static JSONObject object(String raw){try{return new JSONObject(raw);}catch(Exception e){return new JSONObject();}}
 static JSONArray array(String raw){try{return new JSONArray(raw);}catch(Exception e){return new JSONArray();}}
 static JSONObject copy(JSONObject value){return value==null?new JSONObject():object(value.toString());}
 static JSONObject put(JSONObject value,String key,Object data){try{value.put(key,data);return value;}catch(JSONException e){throw new IllegalArgumentException(e);}}
 static JSONObject of(Object...pairs){JSONObject o=new JSONObject();for(int i=0;i<pairs.length;i+=2)put(o,(String)pairs[i],pairs[i+1]);return o;}
 static String digest(String raw){try{return hex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
 static String hex(byte[] raw){StringBuilder b=new StringBuilder();for(byte x:raw)b.append(String.format(Locale.ROOT,"%02x",x&255));return b.toString();}
 static String folded(String value){return Normalizer.normalize(value,Normalizer.Form.NFD).replaceAll("\\p{M}+","").toLowerCase(Locale.ROOT);}
 static long add(long a,long b){return Math.addExact(Math.max(0,a),Math.max(0,b));}
}
