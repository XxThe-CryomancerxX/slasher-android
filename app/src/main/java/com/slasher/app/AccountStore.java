// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import com.slasher.app.data.AccountDatabase;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.json.JSONObject;

/** Local workspaces are isolated by provider and verified account identity. */
public final class AccountStore {
    private static final Object LOCK=new Object();
    private AccountStore() { }
    static SharedPreferences prefs(Context context){return context.getSharedPreferences("slasher_account_v1",Context.MODE_PRIVATE);}
    private static JSONObject slasher(Context context) {
        try {
            JSONObject row = new JSONObject(prefs(context).getString("slasherProfile", "{}"));
            return row.optString("scope").matches("slasher_[0-9a-f]{64}") ? row : new JSONObject();
        } catch (org.json.JSONException corrupted) {
            return new JSONObject();
        }
    }
    private static JSONObject profile(Context context){try{JSONObject row=new JSONObject(prefs(context).getString("profile","{}"));String subject=row.optString("subject");return subject.matches("[A-Za-z0-9_-]{1,255}")?row:new JSONObject();}catch(Exception corrupted){return new JSONObject();}}
    public static boolean configured(){return BuildConfig.GOOGLE_WEB_CLIENT_ID.matches("[A-Za-z0-9_-]+\\.apps\\.googleusercontent\\.com");}
    public static String scope(Context context){synchronized(LOCK){return slasher(context).optString("scope", legacyScope(context));}}
    static String scopeForSubject(String subject){return subject.isEmpty()?"guest":"google_"+digest(subject);}
    static String legacyScope(Context context){return scopeForSubject(profile(context).optString("subject"));}

    static void rememberLegacyGuestLibrary(Context context) {
        SharedPreferences account = prefs(context);
        if (account.contains("legacyGuestLibrary")) return;
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            boolean existingLibrary = info.firstInstallTime < info.lastUpdateTime
                    && context.getDatabasePath(AccountDatabase.fileName("guest")).isFile();
            account.edit().putBoolean("legacyGuestLibrary", existingLibrary).commit();
        } catch (PackageManager.NameNotFoundException unavailable) {
            // Retry on the next launch if Android could not resolve its own package.
        }
    }

    static boolean acceptSlasher(Context context, String origin, JSONObject serverProfile) {
        String id = serverProfile.optString("id");
        String email = serverProfile.optString("email");
        String username = serverProfile.optString("username");
        if (!id.matches("[A-Za-z0-9_-]{32}")
                || (username.isEmpty() ? email.isEmpty() || email.length() > 254
                : !username.matches("[a-z0-9][a-z0-9_.-]{2,31}"))) return false;
        JSONObject row = Jsons.of("scope", "slasher_" + digest(origin + "\n" + id),
                "email", email, "username", username, "name", username.isEmpty() ? "Conta Slasher" : username);
        synchronized (LOCK) {
            return saveProfile(context, "slasherProfile", row.toString());
        }
    }

    static boolean signOutSlasher(Context context) {
        synchronized (LOCK) {
            return saveProfile(context, "slasherProfile", null);
        }
    }

    /**
     * Returns the Google subject (sub claim) for the currently signed-in account.
     * Returns null if not signed in or not a Google account.
     */
    public static String getSubject(Context context){
        synchronized(LOCK){
            if (slasher(context).has("scope")) return null;
            JSONObject row=profile(context);
            String subject=row.optString("subject");
            return subject.isEmpty()?null:subject;
        }
    }
    public static JSONObject state(Context context) {
        synchronized (LOCK) {
            JSONObject current = slasher(context);
            boolean signed = current.has("scope");
            JSONObject user = signed ? Jsons.of("name", current.optString("name"), "email", current.optString("email"),
                    "username", current.optString("username")) : null;
            if (user != null && !user.optString("username").isEmpty()) {
                JSONObject profile = Jsons.object(prefs(context).getString("social_" + current.optString("scope"), "{}"));
                Jsons.put(user, "avatar", profile.optString("avatar"));
            }
            return Jsons.of("authenticated", signed, "scope", scope(context),
                    "storage", current.optString("username").isEmpty() ? "device" : "hosted",
                    "legacyLibrary", !legacyScope(context).equals("guest")
                            || prefs(context).getBoolean("legacyGuestLibrary", false),
                    "user", signed ? user : JSONObject.NULL);
        }
    }
    static void cacheAvatar(Context context, String scope, JSONObject profile) {
        synchronized (LOCK) {
            if (!scope.equals(scope(context)) || !hasUsername(context)) return;
            String avatar = profile.optString("avatar");
            if (avatar.length() <= 32800) {
                prefs(context).edit().putString("social_" + scope, Jsons.of("avatar", avatar).toString()).apply();
            }
        }
    }
    static boolean hasUsername(Context context) {
        synchronized (LOCK) { return !slasher(context).optString("username").isEmpty(); }
    }
    static boolean acceptVerified(Context context,GoogleTokenVerifier.Identity identity){synchronized(LOCK){JSONObject row=new JSONObject();put(row,"subject",identity.subject);put(row,"name",identity.name);put(row,"email",identity.email);put(row,"picture",identity.picture);put(row,"verifiedAt",System.currentTimeMillis());return saveProfile(context,"profile",row.toString());}}
    static boolean signOut(Context context){synchronized(LOCK){return saveProfile(context,"profile",null);}}
    private static boolean saveProfile(Context context,String key,String value){
        SharedPreferences store=prefs(context);String previous=store.getString(key,null);SharedPreferences.Editor edit=store.edit();if(value==null)edit.remove(key);else edit.putString(key,value);if(edit.commit())return true;
        // A failed commit has already changed SharedPreferences' memory map. Restore the
        // previous identity there as well, so failure never silently changes account scope.
        SharedPreferences.Editor restore=store.edit();if(previous==null)restore.remove(key);else restore.putString(key,previous);restore.commit();return false;
    }
    private static String digest(String value){try{byte[] bytes=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder(64);for(byte b:bytes)out.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return out.toString();}catch(Exception impossible){throw new IllegalStateException(impossible);}}
    private static void put(JSONObject row,String name,Object value){try{row.put(name,value);}catch(Exception impossible){throw new IllegalStateException(impossible);}}
}
