// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;

/** Verifies Google identity for this device's local profiles; never authorizes a remote API. */
public final class GoogleTokenVerifier {
    private static JSONObject cachedKeys;
    private static long keysExpireAt;
    private GoogleTokenVerifier() { }
    public static final class Identity {
        public final String subject,name,email,picture;
        private Identity(JSONObject claims) {
            subject=claims.optString("sub");email=claims.optBoolean("email_verified")?OnlineTrack.text(claims.optString("email"),254):"";
            String display=OnlineTrack.text(claims.optString("name"),160);name=display.isEmpty()?(email.isEmpty()?"Conta Google":email):display;
            String image=claims.optString("picture"),safe="";
            try{URI uri=new URI(image);String host=uri.getHost();if(image.length()<=2048&&"https".equals(uri.getScheme())&&uri.getRawUserInfo()==null&&(uri.getPort()==-1||uri.getPort()==443)&&host!=null&&(host.equals("googleusercontent.com")||host.endsWith(".googleusercontent.com")))safe=uri.toASCIIString();}catch(Exception ignored){}
            picture=safe;
        }
    }
    public static Identity verify(String token,String audience,String nonce) throws Exception {
        String[] parts=parts(token);JSONObject header=json(parts[0]);String kid=header.optString("kid");
        if(!"RS256".equals(header.optString("alg"))||!kid.matches("[A-Za-z0-9_-]{1,128}"))throw rejected();
        JSONObject keys=keys(false);if(key(keys,kid)==null)keys=keys(true);
        return verifyWithKeys(token,audience,nonce,System.currentTimeMillis()/1000,keys);
    }
    /** Production validation with supplied public keys; deterministic tests use locally generated RSA. */
    static Identity verifyWithKeys(String token,String audience,String nonce,long nowSeconds,JSONObject keys) throws Exception {
        if(audience==null||audience.isEmpty()||nonce==null||nonce.isEmpty())throw rejected();
        String[] segments=parts(token);JSONObject header=json(segments[0]);
        if(!"RS256".equals(header.optString("alg")))throw rejected();JSONObject jwk=key(keys,header.optString("kid"));
        if(jwk==null||!"RSA".equals(jwk.optString("kty"))||!"RS256".equals(jwk.optString("alg"))||!"sig".equals(jwk.optString("use")))throw rejected();
        byte[] modulus=decode(jwk.optString("n")),exponent=decode(jwk.optString("e"));if(modulus.length<256||modulus.length>1024||exponent.length==0||exponent.length>8)throw rejected();
        RSAPublicKeySpec spec=new RSAPublicKeySpec(new BigInteger(1,modulus),new BigInteger(1,exponent));
        Signature signature=Signature.getInstance("SHA256withRSA");signature.initVerify(KeyFactory.getInstance("RSA").generatePublic(spec));signature.update((segments[0]+"."+segments[1]).getBytes(StandardCharsets.US_ASCII));if(!signature.verify(decode(segments[2])))throw rejected();
        JSONObject claims=json(segments[1]);String issuer=claims.optString("iss");
        if(!("accounts.google.com".equals(issuer)||"https://accounts.google.com".equals(issuer))||!audience.equals(claims.opt("aud")))throw rejected();
        long expiry=claims.optLong("exp",0),issued=claims.optLong("iat",0);
        if(expiry<=nowSeconds||issued<=0||issued>nowSeconds+120||expiry<=issued||expiry-issued>86400)throw rejected();
        if(!MessageDigest.isEqual(nonce.getBytes(StandardCharsets.UTF_8),claims.optString("nonce").getBytes(StandardCharsets.UTF_8))||!claims.optString("sub").matches("[A-Za-z0-9_-]{1,255}"))throw rejected();
        return new Identity(claims);
    }
    private static String[] parts(String token) {
        if(token==null||token.length()>32768)throw rejected();String[] parts=token.split("\\.",-1);if(parts.length!=3)throw rejected();for(String part:parts)if(part.isEmpty()||!part.matches("[A-Za-z0-9_-]+"))throw rejected();return parts;
    }
    private static byte[] decode(String text){return Base64.getUrlDecoder().decode(text);}
    private static JSONObject json(String encoded)throws Exception{return new JSONObject(new String(decode(encoded),StandardCharsets.UTF_8));}
    private static JSONObject key(JSONObject keys,String id){if(keys==null||id==null||id.isEmpty())return null;JSONArray array=keys.optJSONArray("keys");if(array!=null)for(int i=0;i<Math.min(32,array.length());i++){JSONObject row=array.optJSONObject(i);if(row!=null&&id.equals(row.optString("kid")))return row;}return null;}
    private static synchronized JSONObject keys(boolean force)throws Exception {
        long now=System.currentTimeMillis();if(!force&&cachedKeys!=null&&now<keysExpireAt)return cachedKeys;
        HttpURLConnection connection=(HttpURLConnection)new URL("https://www.googleapis.com/oauth2/v3/certs").openConnection();connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(7000);connection.setReadTimeout(7000);connection.setRequestProperty("Accept","application/json");
        try{if(connection.getResponseCode()!=200)throw rejected();ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream input=connection.getInputStream()){byte[] block=new byte[4096];int count;while((count=input.read(block))!=-1){if(Thread.currentThread().isInterrupted()||out.size()+count>65536)throw rejected();out.write(block,0,count);}}
            JSONObject fresh=new JSONObject(out.toString("UTF-8"));if(fresh.optJSONArray("keys")==null)throw rejected();long ttl=300;
            String cache=connection.getHeaderField("Cache-Control");if(cache!=null){java.util.regex.Matcher match=java.util.regex.Pattern.compile("(?:^|[,\\s])max-age=(\\d+)").matcher(cache);if(match.find())try{ttl=Math.max(60,Math.min(3600,Long.parseLong(match.group(1))));}catch(NumberFormatException ignored){}}
            cachedKeys=fresh;keysExpireAt=now+ttl*1000;return fresh;
        }finally{connection.disconnect();}
    }
    private static SecurityException rejected(){return new SecurityException("Não foi possível confirmar sua conta Google. Tente entrar novamente.");}
}
