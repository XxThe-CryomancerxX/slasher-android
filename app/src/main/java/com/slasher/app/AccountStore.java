// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.json.JSONObject;

/** Local identities partition playlists and listening history. No Google token is persisted. */
public final class AccountStore {
    private static final Object LOCK=new Object();
    private AccountStore() { }
    private static SharedPreferences prefs(Context context){return context.getSharedPreferences("slasher_account_v1",Context.MODE_PRIVATE);}
    private static JSONObject profile(Context context){try{JSONObject row=new JSONObject(prefs(context).getString("profile","{}"));String subject=row.optString("subject");return subject.matches("[A-Za-z0-9_-]{1,255}")?row:new JSONObject();}catch(Exception corrupted){return new JSONObject();}}
    public static boolean configured(){return BuildConfig.GOOGLE_WEB_CLIENT_ID.matches("[A-Za-z0-9_-]+\\.apps\\.googleusercontent\\.com");}
    public static String scope(Context context){synchronized(LOCK){return scopeForSubject(profile(context).optString("subject"));}}
    static String scopeForSubject(String subject){return subject.isEmpty()?"guest":"google_"+digest(subject);}

    /**
     * Returns the Google subject (sub claim) for the currently signed-in account.
     * Returns null if not signed in or not a Google account.
     */
    public static String getSubject(Context context){
        synchronized(LOCK){
            JSONObject row=profile(context);
            String subject=row.optString("subject");
            return subject.isEmpty()?null:subject;
        }
    }
    public static JSONObject state(Context context){synchronized(LOCK){JSONObject stored=profile(context),out=new JSONObject();boolean signed=!stored.optString("subject").isEmpty();put(out,"authenticated",signed);put(out,"configured",configured());put(out,"scope",signed?"google_"+digest(stored.optString("subject")):"guest");
        if(signed){JSONObject user=new JSONObject();for(String field:new String[]{"name","email","picture"})put(user,field,stored.optString(field));put(out,"user",user);}else put(out,"user",JSONObject.NULL);
        put(out,"storage","device");return out;}}
    static boolean acceptVerified(Context context,GoogleTokenVerifier.Identity identity){synchronized(LOCK){JSONObject row=new JSONObject();put(row,"subject",identity.subject);put(row,"name",identity.name);put(row,"email",identity.email);put(row,"picture",identity.picture);put(row,"verifiedAt",System.currentTimeMillis());return saveProfile(context,row.toString());}}
    static boolean signOut(Context context){synchronized(LOCK){return saveProfile(context,null);}}
    private static boolean saveProfile(Context context,String value){
        SharedPreferences store=prefs(context);String previous=store.getString("profile",null);SharedPreferences.Editor edit=store.edit();if(value==null)edit.remove("profile");else edit.putString("profile",value);if(edit.commit())return true;
        // A failed commit has already changed SharedPreferences' memory map. Restore the
        // previous identity there as well, so failure never silently changes account scope.
        SharedPreferences.Editor restore=store.edit();if(previous==null)restore.remove("profile");else restore.putString("profile",previous);restore.commit();return false;
    }
    private static String digest(String value){try{byte[] bytes=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder(64);for(byte b:bytes)out.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return out.toString();}catch(Exception impossible){throw new IllegalStateException(impossible);}}
    private static void put(JSONObject row,String name,Object value){try{row.put(name,value);}catch(Exception impossible){throw new IllegalStateException(impossible);}}
}
