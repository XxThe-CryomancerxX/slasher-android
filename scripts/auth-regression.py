#!/usr/bin/env python3
# Actual token verification and account namespaces; generated RSA, no Google token.
import argparse
import datetime
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile
import urllib.request
ROOT=Path(__file__).resolve().parents[1]
JAVA=r'''
package com.slasher.app;
import java.security.*;
import java.security.interfaces.*;
import java.math.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import org.json.*;
import android.content.Context;
public final class AuthRegression {
 static int checks;
 static final JSONObject groups=new JSONObject();
 static final long NOW=1700000000L;
 static final String AUD="123-fixture.apps.googleusercontent.com",NONCE="original-fixture-nonce";
 static KeyPair pair;static JSONObject keys;
 static void check(boolean yes,String name){if(!yes)throw new AssertionError(name);checks++;}
 static void pass(String name,int previous){groups.put(name,checks-previous);}
 static String b64(byte[] bytes){return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);}
 static byte[] unsigned(BigInteger value){byte[] bytes=value.toByteArray();return bytes.length>1&&bytes[0]==0?Arrays.copyOfRange(bytes,1,bytes.length):bytes;}
 static JSONObject claims(String subject){return new JSONObject().put("iss","https://accounts.google.com").put("aud",AUD).put("nonce",NONCE).put("iat",NOW-10).put("exp",NOW+3600).put("sub",subject).put("name","Original QA").put("email","original@example.test").put("email_verified",true).put("picture","https://lh3.googleusercontent.com/original");}
 static JSONObject without(JSONObject body,String name){body.remove(name);return body;}
 static JSONObject jwk(KeyPair pair,String id){RSAPublicKey key=(RSAPublicKey)pair.getPublic();return new JSONObject().put("kid",id).put("kty","RSA").put("alg","RS256").put("use","sig").put("n",b64(unsigned(key.getModulus()))).put("e",b64(unsigned(key.getPublicExponent())));}
 static String token(JSONObject body,String algorithm)throws Exception{return token(body,algorithm,"fixture-key",pair);}
 static String token(JSONObject body,String algorithm,String keyId,KeyPair signing)throws Exception{
  String text=b64(new JSONObject().put("alg",algorithm).put("kid",keyId).toString().getBytes(StandardCharsets.UTF_8))+"."+b64(body.toString().getBytes(StandardCharsets.UTF_8));
  Signature signature=Signature.getInstance("SHA256withRSA");signature.initSign(signing.getPrivate());signature.update(text.getBytes(StandardCharsets.US_ASCII));return text+"."+b64(signature.sign());
 }
 static GoogleTokenVerifier.Identity verify(String token)throws Exception{return GoogleTokenVerifier.verifyWithKeys(token,AUD,NONCE,NOW,keys);}
 static void reject(String token,String name)throws Exception{try{verify(token);throw new AssertionError("Accepted: "+name);}catch(Exception expected){checks++;}}
 static void reject(JSONObject body,String name)throws Exception{reject(token(body,"RS256"),name);}
 static void verifyRejects(String value,String audience,String nonce,JSONObject suppliedKeys,String name)throws Exception{
  try{GoogleTokenVerifier.verifyWithKeys(value,audience,nonce,NOW,suppliedKeys);throw new AssertionError("Accepted: "+name);}catch(Exception expected){checks++;}
 }
 static JSONObject month(ListeningHistory history){return history.stateAt(NOW*1000,ZoneId.of("UTC")).getJSONArray("months").getJSONObject(0);}
 public static void main(String[] args)throws Exception{
  KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA");generator.initialize(2048);pair=generator.generateKeyPair();keys=new JSONObject().put("keys",new JSONArray().put(jwk(pair,"fixture-key")));
  int previous=checks;
  String valid=token(claims("google-A"),"RS256");GoogleTokenVerifier.Identity first=verify(valid);
  check(first.subject.equals("google-A"),"Valid signed claims produce verified identity");check(first.email.equals("original@example.test"),"Verified email retained");check(first.picture.startsWith("https://lh3.googleusercontent.com/"),"Google profile image retained");
  check(verify(token(claims("google-A").put("iss","accounts.google.com"),"RS256")).subject.equals("google-A"),"Both documented Google issuer forms accepted");
  reject(claims("google-A").put("aud","another.apps.googleusercontent.com"),"Wrong audience");reject(claims("google-A").put("aud",new JSONArray().put(AUD)),"Unexpected audience type");reject(without(claims("google-A"),"aud"),"Missing audience");
  reject(claims("google-A").put("iss","https://accounts.google.com.attacker.test"),"Lookalike issuer");reject(without(claims("google-A"),"iss"),"Missing issuer");
  reject(claims("google-A").put("nonce","another-request"),"Wrong nonce");reject(without(claims("google-A"),"nonce"),"Missing nonce");reject(claims("google-A").put("nonce",""),"Empty nonce");
  reject(claims("google-A").put("exp",NOW),"Expired token");reject(claims("google-A").put("exp",NOW-1),"Past expiry");reject(without(claims("google-A"),"exp"),"Missing expiry");reject(claims("google-A").put("iat",NOW+121),"Future-issued token");reject(without(claims("google-A"),"iat"),"Missing issuance");reject(claims("google-A").put("exp",NOW+90000),"Excessive lifetime");reject(claims("google-A").put("iat",NOW+100).put("exp",NOW+99),"Expiry before issuance");reject(claims("bad subject"),"Malformed subject");reject(without(claims("google-A"),"sub"),"Missing subject");
  verifyRejects(valid,"",NONCE,keys,"Empty expected audience");verifyRejects(valid,AUD,"",keys,"Empty expected nonce");
  pass("signed_claims_and_replay_binding",previous);
  previous=checks;
  reject(token(claims("google-A"),"none"),"alg none");reject(token(claims("google-A"),"HS256"),"Algorithm confusion");reject(token(claims("google-A"),"RS256","unknown-key",pair),"Unknown signing key");
  KeyPair other=generator.generateKeyPair();reject(token(claims("google-A"),"RS256","fixture-key",other),"Different private key");
  String[] parts=valid.split("[.]");reject(parts[0]+"."+b64(claims("attacker").toString().getBytes(StandardCharsets.UTF_8))+"."+parts[2],"Tampered payload");
  char different=parts[2].charAt(0)=='A'?'B':'A';reject(parts[0]+"."+parts[1]+"."+different+parts[2].substring(1),"Tampered signature");
  for(String malformed:new String[]{"", "one.two", valid+".extra", parts[0]+"."+parts[1]+".","not+base64."+parts[1]+"."+parts[2],"x".repeat(32769)})reject(malformed,"Malformed compact token");
  JSONObject badKey=new JSONObject(keys.toString());badKey.getJSONArray("keys").getJSONObject(0).put("use","enc");verifyRejects(valid,AUD,NONCE,badKey,"Non-signing JWK");
  badKey=new JSONObject(keys.toString());badKey.getJSONArray("keys").getJSONObject(0).put("kty","EC");verifyRejects(valid,AUD,NONCE,badKey,"Wrong JWK key type");
  generator.initialize(1024);KeyPair weak=generator.generateKeyPair();verifyRejects(token(claims("google-A"),"RS256","fixture-key",weak),AUD,NONCE,new JSONObject().put("keys",new JSONArray().put(jwk(weak,"fixture-key"))),"Weak RSA modulus");
  pass("signature_algorithm_key_and_token_integrity",previous);
  previous=checks;
  JSONObject noEmail=claims("google-B").put("email_verified",false).put("picture","https://attacker.test/avatar");GoogleTokenVerifier.Identity second=verify(token(noEmail,"RS256"));
  check(second.email.isEmpty(),"Unverified email cannot become account identity");check(second.picture.isEmpty(),"Untrusted picture host rejected");
  check(verify(token(claims("google-C").put("picture","https://lh3.googleusercontent.com.attacker.test/avatar"),"RS256")).picture.isEmpty(),"Picture lookalike rejected");
  check(verify(token(claims("google-C").put("picture","https://user:secret@lh3.googleusercontent.com/avatar"),"RS256")).picture.isEmpty(),"Picture credentials rejected");
  check(verify(token(claims("google-C").put("picture","http://lh3.googleusercontent.com/avatar"),"RS256")).picture.isEmpty(),"Insecure picture rejected");
  check(verify(token(claims("google-C").put("name","🎵".repeat(200)),"RS256")).name.codePointCount(0,320)==160,"Display name bounded by Unicode codepoints");
  pass("verified_profile_minimization",previous);
  previous=checks;Context context=new Context();
  check(AccountStore.scope(context).equals("guest"),"Fresh app is guest");check(!AccountStore.state(context).optBoolean("authenticated"),"No fabricated Google identity");check(AccountStore.configured(),"Public fixture client ID enables configuration state");
  MusicRepository guest=new MusicRepository(context);String guestList=guest.createCollection("playlist","Guest collection").getString("id");
  check(AccountStore.acceptVerified(context,first),"Verified first account saved");String scopeA=AccountStore.scope(context);check(scopeA.matches("google_[a-f0-9]{64}"),"Namespace hashes stable Google subject");
  MusicRepository accountA=new MusicRepository(context);check(accountA.state().getJSONArray("playlists").length()==0,"Login does not copy guest collections");accountA.createCollection("playlist","Account A collection");accountA.registerOnlineTrack(new JSONObject().put("uri","https://www.youtube.com/watch?v=jNQXAC9IVRw").put("title","Original QA track"));
  ListeningHistory historyA=new ListeningHistory(context);check(historyA.record(new JSONObject().put("uri","https://www.youtube.com/watch?v=jNQXAC9IVRw").put("title","Original QA track").put("artist","QA"),NOW*1000,10000,true),"Account A listening saved");
  check(AccountStore.acceptVerified(context,second),"Verified second identity saved");String scopeB=AccountStore.scope(context);check(!scopeA.equals(scopeB),"Different subjects have different scopes");
  MusicRepository accountB=new MusicRepository(context);check(accountB.state().getJSONArray("playlists").length()==0&&accountB.state().getJSONArray("onlineTracks").length()==0,"New Google identity sees no earlier account library");check(month(new ListeningHistory(context)).getLong("listenedMs")==0,"New Google identity sees no earlier account monthly data");
  accountA.createCollection("album","Late A callback");historyA.record(new JSONObject().put("uri","https://www.youtube.com/watch?v=jNQXAC9IVRw").put("title","Original QA track"),NOW*1000+10000,1000,false);
  check(accountB.state().getJSONArray("albums").length()==0&&month(new ListeningHistory(context)).getLong("listenedMs")==0,"Late captured repositories cannot write the current other account");
  check(AccountStore.acceptVerified(context,first)&&scopeA.equals(AccountStore.scope(context)),"Returning verified subject restores stable namespace");check(new MusicRepository(context).state().getJSONArray("playlists").length()==1,"Returning account restores its own collections");check(month(new ListeningHistory(context)).getLong("listenedMs")==11000,"Returning account restores its own actual listening");
  check(AccountStore.state(context).getJSONObject("user").getString("name").equals("Original QA"),"UI profile comes from verified name");check(!context.data.toString().contains(valid)&&!context.data.toString().contains(parts[2]),"Token and token signature are never persisted");
  check(AccountStore.signOut(context)&&AccountStore.scope(context).equals("guest"),"Signout restores original guest scope");check(new MusicRepository(context).state().getJSONArray("playlists").getJSONObject(0).getString("id").equals(guestList),"Guest data remains available after signout");check(AccountStore.state(context).getString("storage").equals("device"),"Account state reports local-device storage");
  pass("actual_account_catalog_and_monthly_isolation",previous);
  previous=checks;
  check(AccountStore.acceptVerified(context,first),"Failure test starts in known account");context.failWrites=true;
  check(!AccountStore.acceptVerified(context,second),"Failed account save reports failure");check(AccountStore.scope(context).equals(scopeA),"Failed account save preserves old in-memory scope");
  check(!AccountStore.signOut(context),"Failed signout reports failure");check(AccountStore.scope(context).equals(scopeA),"Failed signout preserves old in-memory scope");
  context.failWrites=false;check(AccountStore.signOut(context),"Signout succeeds after storage recovers");
  BuildConfig.GOOGLE_WEB_CLIENT_ID="";Context unconfigured=new Context();check(!AccountStore.configured()&&!AccountStore.state(unconfigured).getBoolean("configured"),"Missing public client ID is honestly unconfigured");check(AccountStore.scope(unconfigured).equals("guest")&&!AccountStore.state(unconfigured).getBoolean("authenticated"),"Unconfigured build still works as guest");BuildConfig.GOOGLE_WEB_CLIENT_ID=AUD;
  pass("storage_failure_rollback_and_unconfigured_guest",previous);
  System.out.println(new JSONObject().put("result","PASS").put("assertions",checks).put("groups",groups).toString());
 }
}
'''
STUBS={
'android/content/SharedPreferences.java':'''package android.content;public interface SharedPreferences{String getString(String k,String d);Editor edit();interface Editor{Editor putString(String k,String v);Editor remove(String k);boolean commit();void apply();}}''',
'android/content/Context.java':'''package android.content;import java.util.*;public class Context{public static final int MODE_PRIVATE=0;public boolean failWrites;public final Map<String,Map<String,String>> data=new HashMap<>();public Context getApplicationContext(){return this;}public SharedPreferences getSharedPreferences(String n,int mode){Map<String,String> m=data.computeIfAbsent(n,k->new HashMap<>());return new SharedPreferences(){public String getString(String k,String d){return m.getOrDefault(k,d);}public Editor edit(){return new Editor(){final Map<String,String> pending=new HashMap<>();final Set<String> removed=new HashSet<>();public Editor putString(String k,String v){pending.put(k,v);removed.remove(k);return this;}public Editor remove(String k){removed.add(k);pending.remove(k);return this;}public boolean commit(){for(String k:removed)m.remove(k);m.putAll(pending);return !failWrites;}public void apply(){commit();}};}};}}''',
'android/net/Uri.java':'''package android.net;import java.net.URI;public final class Uri{private final URI value;private Uri(String text){value=URI.create(text);}public static Uri parse(String text){return new Uri(text);}public String getScheme(){return value.getScheme();}public String getAuthority(){return value.getRawAuthority();}public String getUserInfo(){return value.getUserInfo();}}''',
'com/slasher/app/DownloadRepository.java':'''package com.slasher.app;import android.content.Context;import org.json.JSONArray;public final class DownloadRepository{public DownloadRepository(Context c){}public JSONArray librarySnapshot(){return new JSONArray();}}''',
'com/slasher/app/BuildConfig.java':'''package com.slasher.app;public final class BuildConfig{public static String GOOGLE_WEB_CLIENT_ID="123-fixture.apps.googleusercontent.com";}'''}
def main():
    parser=argparse.ArgumentParser();parser.add_argument('--output',type=Path,default=ROOT/'qa/auth-regression-0.10.0.json');parser.add_argument('--account-store',type=Path);args=parser.parse_args()
    with tempfile.TemporaryDirectory(prefix='slasher-auth-') as directory:
        temp=Path(directory);jar=Path('/tmp/slasher-extractor/json.jar')
        if not jar.exists():
            jar=temp/'json.jar';jar.write_bytes(urllib.request.urlopen('https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar',timeout=30).read())
        sources=[]
        for name,text in STUBS.items():
            path=temp/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(text);sources.append(path)
        harness=temp/'com/slasher/app/AuthRegression.java';harness.write_text(JAVA);sources.append(harness)
        production=[ROOT/'app/src/main/java/com/slasher/app'/name for name in ('OnlineTrack.java','GoogleTokenVerifier.java','AccountStore.java','MusicRepository.java','ListeningHistory.java')]
        compiled=list(production)
        if args.account_store:
            override=temp/'com/slasher/app/AccountStore.java';override.write_bytes(args.account_store.read_bytes());compiled[2]=override
        subprocess.run(['rtk','proxy','javac','-encoding','UTF-8','-cp',str(jar),'-d',str(temp),*map(str,sources+compiled)],check=True)
        run=subprocess.run(['rtk','proxy','java','-cp',str(temp)+':'+str(jar),'com.slasher.app.AuthRegression'],text=True,capture_output=True)
        report=json.loads(run.stdout) if run.returncode==0 else {'result':'FAIL','error':run.stderr[-5000:]}
        report['sourceSha256']={str(p.relative_to(ROOT)):hashlib.sha256((args.account_store if args.account_store and p.name=='AccountStore.java' else p).read_bytes()).hexdigest() for p in production}
        report['testedAtUtc']=datetime.datetime.now(datetime.timezone.utc).isoformat()
        report['scope']='Actual token verifier, account store, catalog and monthly aggregator with generated RSA/JWKS and Android preferences/library stubs. No Google account, Google network call, native picker or cloud-sync claim.'
        if args.account_store:report['accountStoreOverride']=str(args.account_store)
        args.output.parent.mkdir(parents=True,exist_ok=True);args.output.write_text(json.dumps(report,indent=2)+'\n');print(json.dumps(report,indent=2))
        if run.returncode:raise SystemExit(run.returncode)
if __name__=='__main__':main()
