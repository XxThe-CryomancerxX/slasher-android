#!/usr/bin/env python3
"""Run the real MusicRepository against small Android preferences/library stubs.

No Android media scan, UI, service, or real user files are changed. The host org.json
dependency is temporary and is never bundled into the Android app.
"""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'app/src/main/java/com/slasher/app/MusicRepository.java'

STUBS = {
    'android/content/SharedPreferences.java': r'''
package android.content;
public interface SharedPreferences {
 String getString(String key,String fallback);
 Editor edit();
 interface Editor { Editor putString(String key,String value); boolean commit(); void apply(); }
}
''',
    'android/content/Context.java': r'''
package android.content;
import java.nio.file.*;
import java.io.*;
import java.util.*;
public class Context {
 public static final int MODE_PRIVATE=0;
 private final Path directory;
 private final Map<String,SharedPreferences> prefs=new HashMap<>();
 public static volatile boolean failWrites;
 public static volatile String failName;
 public Context(Path directory){this.directory=directory;}
 public Context getApplicationContext(){return this;}
 public synchronized SharedPreferences getSharedPreferences(String name,int mode){return prefs.computeIfAbsent(name,key->new Preferences(directory.resolve(name+".properties")));}
 private static final class Preferences implements SharedPreferences {
  private final Properties values=new Properties(); private final Path file;
  Preferences(Path file){this.file=file;try(InputStream in=Files.newInputStream(file)){values.load(in);}catch(IOException absent){}}
  public synchronized String getString(String key,String fallback){return values.getProperty(key,fallback);}
  public SharedPreferences.Editor edit(){return new SharedPreferences.Editor(){
   private final Map<String,String> changed=new HashMap<>();
   public SharedPreferences.Editor putString(String key,String value){changed.put(key,value);return this;}
   public boolean commit(){synchronized(Preferences.this){values.putAll(changed);if(failWrites||failName!=null&&file.getFileName().toString().contains(failName))return false;try{Files.createDirectories(file.getParent());try(OutputStream out=Files.newOutputStream(file)){values.store(out,"host preferences stub");}return true;}catch(IOException failure){return false;}}}
   public void apply(){commit();}
  };}
 }
}
''',
    'android/net/Uri.java': r'''
package android.net;
import java.net.URI;
public final class Uri {
 private final URI uri;
 private Uri(String value){uri=URI.create(value);}
 public static Uri parse(String value){return new Uri(value);}
 public String getScheme(){return uri.getScheme();}
 public String getAuthority(){return uri.getRawAuthority();}
 public String getUserInfo(){return uri.getUserInfo();}
}
''',
    'com/slasher/app/DownloadRepository.java': r'''
package com.slasher.app;
import android.content.Context;
import org.json.JSONArray;
public final class DownloadRepository {
 public static volatile JSONArray library=new JSONArray();
 public DownloadRepository(Context context){}
 public JSONArray librarySnapshot(){return new JSONArray(library.toString());}
}
''',
    'com/slasher/app/AccountStore.java': r'''
package com.slasher.app;
import android.content.Context;
public final class AccountStore {
 public static volatile String currentScope="guest";
 public static String scope(Context context){return currentScope;}
}
''',
}

JAVA = r'''
package com.slasher.app;
import android.content.*;
import org.json.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
public final class MusicRegression {
 static int assertions; static final JSONObject groups=new JSONObject();
 static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);assertions++;}
 static void pass(String name,int before){groups.put(name,assertions-before);}
 static String uri(int n){return "content://music.test/audio/"+n;}
 static JSONObject track(int n){return new JSONObject().put("id","audio-"+n).put("uri",uri(n)).put("mime","audio/mpeg").put("title","Faixa "+n).put("addedAt",n);}
 static void library(int count){JSONArray rows=new JSONArray();for(int i=0;i<count;i++)rows.put(track(i));DownloadRepository.library=rows;}
 static JSONObject group(MusicRepository repo,String id){JSONObject state=repo.state();for(String key:new String[]{"albums","playlists"}){JSONArray rows=state.getJSONArray(key);for(int i=0;i<rows.length();i++)if(rows.getJSONObject(i).getString("id").equals(id))return rows.getJSONObject(i);}throw new AssertionError("Missing collection "+id);}
 static String create(MusicRepository repo,String type,String name){JSONObject result=repo.createCollection(type,name);check(result.getBoolean("ok"),"Create: "+result);return result.getString("id");}
 static void failed(JSONObject result,String what){check(!result.getBoolean("ok")&&!result.optString("error").isEmpty(),what);}
 static void noPlayback(MusicRepository repo,String id,String uri){try{repo.playbackContext(id,uri);throw new AssertionError("Missing audio entered playback");}catch(IllegalArgumentException expected){check(!expected.getMessage().isEmpty(),"Playback error explains unavailable audio");}}
 static Context fresh(Path root,String name){return new Context(root.resolve(name));}
 public static void main(String[] args)throws Exception {
  Path root=Paths.get(args[0]); int before=assertions;
  Context emptyContext=fresh(root,"empty"); MusicRepository empty=new MusicRepository(emptyContext);library(0);
  JSONObject state=empty.state();for(String key:new String[]{"tracks","suggestions","albums","playlists"})check(state.getJSONArray(key).length()==0,"True empty "+key);
  library(3);DownloadRepository.library.put(track(0)).put(new JSONObject().put("uri","https://remote/audio.mp3").put("mime","audio/mpeg"));
  DownloadRepository.library.put(new JSONObject().put("uri","content://music.test/video/1").put("mime","video/mp4"));
  DownloadRepository.library.put(new JSONObject().put("uri","content://").put("mime","audio/mpeg"));
  state=empty.state();check(state.getJSONArray("tracks").length()==3,"Only unique available content audio tracks");
  check(state.getJSONArray("suggestions").getJSONObject(0).getString("uri").equals(uri(2)),"Cold suggestions use actual newest files");
  state.getJSONArray("tracks").getJSONObject(0).put("title","changed externally");check(!empty.state().getJSONArray("tracks").getJSONObject(0).getString("title").equals("changed externally"),"Returned rows are detached snapshots");
  DownloadRepository.library=new JSONArray().put(new JSONObject().put("uri",uri(0)).put("mime","audio/"+"m".repeat(5000)).put("id","i".repeat(5000)).put("title","\ud83c\udfb5".repeat(500)+"\n").put("size",-5).put("addedAt",-5).put("untrustedExtra","x".repeat(100000)));
  JSONObject bounded=empty.state().getJSONArray("tracks").getJSONObject(0);
  check(bounded.getString("title").codePointCount(0,bounded.getString("title").length())==300,"State title bounded without splitting Unicode");
  check(bounded.getString("id").length()==512&&bounded.getString("mime").length()==100,"Imported identifier and MIME metadata bounded");
  check(bounded.getLong("size")==-1&&bounded.getLong("addedAt")==0,"Unknown size and date retain honest bounded semantics");
  check(!bounded.has("untrustedExtra"),"Unexpected imported metadata cannot inflate the music bridge");
  library(501);check(empty.state().getJSONArray("tracks").length()==500,"Track snapshot bounded at500");
  check(empty.state().getJSONArray("suggestions").length()==12,"Suggestions bounded at12");pass("actual_audio_snapshot",before);

  before=assertions;MusicRepository names=new MusicRepository(fresh(root,"names"));
  for(String bad:new String[]{null,"","  ","\u00a0\u2003","x".repeat(81),"line\nname","tab\tname","name\u007f","name\u0085","\ud800"})failed(names.createCollection("album",bad),"Invalid name rejected");
  failed(names.createCollection("unknown","Nome"),"Unknown group type rejected");
  String album=create(names,"album","\u00a0 Café \u2003");check(group(names,album).getString("name").equals("Café"),"Unicode whitespace trimmed");
  failed(names.createCollection("album","CAFÉ"),"Duplicate case-insensitive name rejected");
  failed(names.createCollection("album","Cafe\u0301"),"Canonically equivalent name rejected");
  String playlist=create(names,"playlist","café");check(group(names,playlist).getString("type").equals("playlist"),"Same name accepted in different types");
  String emoji="\ud83c\udfb5";String emojiId=create(names,"album",emoji.repeat(80));check(group(names,emojiId).getString("name").codePointCount(0,160)==80,"Name limit uses Unicode codepoints");
  failed(names.createCollection("album",emoji.repeat(81)),"Unicode over-limit rejected");
  failed(names.renameCollection(emojiId,"café"),"Rename cannot create duplicate");
  check(names.renameCollection(album," CAFÉ ").getBoolean("ok"),"Same collection case rename allowed");
  check(names.renameCollection(album,"Minha música").getBoolean("ok"),"Valid rename succeeds");
  failed(names.renameCollection("missing","Nome"),"Missing rename rejected");
  MusicRepository namesReloaded=new MusicRepository(fresh(root,"names"));check(group(namesReloaded,album).getString("name").equals("Minha música"),"Names survive a fresh preferences instance");
  pass("names_and_persistence",before);

  before=assertions;Context membersContext=fresh(root,"members");MusicRepository members=new MusicRepository(membersContext);library(500);
  String list=create(members,"playlist","Ordem");
  failed(members.addToCollection(list,"https://example.org/audio.mp3"),"Network media cannot enter local group");
  failed(members.addToCollection(list,"content://music.test/missing"),"Absent audio rejected");
  failed(members.addToCollection(list,"content://music.test/"+"x".repeat(4096)),"Oversized URI rejected");
  failed(members.addToCollection("missing",uri(0)),"Missing group rejected");
  for(int i=0;i<200;i++)check(members.addToCollection(list,uri(i)).getBoolean("ok"),"Add actual audio");
  check(members.addToCollection(list,uri(0)).getBoolean("ok"),"Duplicate add is idempotent at capacity");
  check(group(members,list).getInt("trackCount")==200,"Unique member count");failed(members.addToCollection(list,uri(200)),"Member cap enforced");
  check(members.moveCollectionTrack(list,uri(0),2).getBoolean("ok"),"Move member succeeds");
  JSONArray order=group(members,list).getJSONArray("trackUris");check(order.getString(2).equals(uri(0))&&order.getString(0).equals(uri(1)),"Move retains relative order");
  check(members.moveCollectionTrack(list,uri(0),Integer.MAX_VALUE).getBoolean("ok"),"Huge positive delta safely clamps");
  check(group(members,list).getJSONArray("trackUris").getString(199).equals(uri(0)),"Move to end");
  check(members.moveCollectionTrack(list,uri(0),Integer.MIN_VALUE).getBoolean("ok"),"Huge negative delta safely clamps");
  check(group(members,list).getJSONArray("trackUris").getString(0).equals(uri(0)),"Move to start");
  failed(members.moveCollectionTrack(list,uri(499),1),"Non-member move rejected");
  MusicRepository reloaded=new MusicRepository(fresh(root,"members"));check(group(reloaded,list).getJSONArray("trackUris").toString().equals(group(members,list).getJSONArray("trackUris").toString()),"Member order persists across instances");
  library(2);JSONObject missing=group(members,list);check(missing.getInt("trackCount")==200&&missing.getInt("missingCount")==198,"Missing files preserved and counted honestly");
  check(members.removeFromCollection(list,uri(199)).getBoolean("ok"),"Missing member remains removable");check(group(members,list).getInt("missingCount")==197,"Missing count updates after removal");
  failed(members.removeFromCollection(list,uri(499)),"Removing non-member rejected");
  JSONObject playback=members.playbackContext(list,uri(1));check(playback.getString("uri").equals(uri(1))&&playback.getJSONArray("queue").length()==2,"Only available audio enters playback");
  noPlayback(members,list,uri(20));noPlayback(members,"missing",null);library(0);noPlayback(members,list,null);
  pass("members_reorder_and_missing",before);

  before=assertions;library(500);playback=members.playbackContext(list,uri(150));JSONArray queue=playback.getJSONArray("queue");
  check(queue.length()==50,"Playback max50");boolean chosen=false;int last=-1;
  for(int i=0;i<queue.length();i++){JSONObject row=queue.getJSONObject(i);int number=Integer.parseInt(row.getString("uri").substring(row.getString("uri").lastIndexOf('/')+1));check(number>last,"Playback preserves collection order");last=number;chosen|=number==150;check(row.keySet().equals(Set.of("uri","title","mime")),"Queue contains only playback fields");}
  check(chosen,"Selected late member included in bounded queue");
  check(members.playbackContext(list,"").getString("uri").equals(uri(0)),"Empty selection starts first available member");
  String longUri="content://music.test/"+"u".repeat(4000);JSONArray longLibrary=new JSONArray();
  Context largeContext=fresh(root,"large");MusicRepository large=new MusicRepository(largeContext);String largeId=create(large,"album","Large");JSONArray longMembers=new JSONArray();
  for(int i=0;i<50;i++){String value=longUri+i;longLibrary.put(new JSONObject().put("uri",value).put("mime","audio/flac").put("title","\ud83c\udfb5".repeat(500)));longMembers.put(value);}
  DownloadRepository.library=longLibrary;largeContext.getSharedPreferences("slasher_music_v1",0).edit().putString("collections",new JSONArray().put(new JSONObject().put("id",largeId).put("type","album").put("name","Large").put("trackUris",longMembers)).toString()).commit();
  playback=large.playbackContext(largeId,longUri+49);check(playback.getString("uri").equals(longUri+49),"Selected URI always reserved in byte-constrained queue");
  check(playback.getJSONArray("queue").toString().length()<100*1024,"Queue remains under Binder serialization budget");
  check(playback.getString("title").codePointCount(0,playback.getString("title").length())==300,"Queue title bounded without splitting Unicode");
  boolean retained=false;queue=playback.getJSONArray("queue");for(int i=0;i<queue.length();i++)retained|=queue.getJSONObject(i).getString("uri").equals(longUri+49);check(retained,"Chosen large member is present in queue");pass("bounded_playback_context",before);

  before=assertions;library(500);Context historyContext=fresh(root,"history");MusicRepository history=new MusicRepository(historyContext);
  history.recordPlay(uri(3));history.recordPlay(uri(3));history.recordPlay(uri(1));history.recordPlay("https://example.org/remote");history.recordPlay("content://music.test/missing");
  check(history.state().getJSONArray("suggestions").getJSONObject(0).getString("uri").equals(uri(3)),"Frequent plays rank first");
  JSONArray persisted=new JSONArray(historyContext.getSharedPreferences("slasher_music_v1",0).getString("history","[]"));check(persisted.length()==2,"Only actual audio enters history");
  check(new MusicRepository(fresh(root,"history")).state().getJSONArray("suggestions").getJSONObject(0).getString("uri").equals(uri(3)),"Listening history survives a fresh preferences instance");
  for(int i=0;i<205;i++)history.recordPlay(uri(i));
  persisted=new JSONArray(historyContext.getSharedPreferences("slasher_music_v1",0).getString("history","[]"));check(persisted.length()==200&&persisted.getJSONObject(0).getString("uri").equals(uri(204)),"History keeps latest200 distinct tracks");
  library(0);check(history.state().getJSONArray("suggestions").length()==0,"Unavailable history never invents suggestions");pass("local_history_ranking",before);

  before=assertions;library(20);Context concurrentContext=fresh(root,"concurrent");MusicRepository concurrent=new MusicRepository(concurrentContext);String shared=create(concurrent,"playlist","Juntos");
  ExecutorService workers=Executors.newFixedThreadPool(8);List<Future<?>> jobs=new ArrayList<>();
  for(int i=0;i<20;i++){final int n=i;jobs.add(workers.submit(()->{JSONObject result=new MusicRepository(concurrentContext).addToCollection(shared,uri(n));if(!result.getBoolean("ok"))throw new AssertionError(result.toString());}));}
  for(Future<?> job:jobs)job.get();workers.shutdown();check(group(concurrent,shared).getInt("trackCount")==20,"Concurrent repository instances retain every mutation");
  Context.failWrites=true;failed(concurrent.renameCollection(shared,"Unsaved"),"Storage failure is reported");check(group(concurrent,shared).getString("name").equals("Juntos"),"Failed disk write restores the prior in-memory collection state");failed(concurrent.createCollection("album","Unsaved new album"),"Failed create is reported");check(concurrent.state().getJSONArray("albums").length()==0,"Failed create is not shown as a saved album");failed(concurrent.removeFromCollection(shared,uri(0)),"Failed membership change is reported");check(group(concurrent,shared).getInt("trackCount")==20,"Failed membership change preserves visible members");Context.failWrites=false;
  int filesBefore=DownloadRepository.library.length();check(concurrent.deleteCollection(shared).getBoolean("ok"),"Delete collection succeeds");check(DownloadRepository.library.length()==filesBefore,"Delete collection never removes media");failed(concurrent.deleteCollection(shared),"Missing delete rejected");
  check(new MusicRepository(fresh(root,"concurrent")).state().getJSONArray("playlists").length()==0,"Deletion persists");
  MusicRepository cap=new MusicRepository(fresh(root,"cap"));for(int i=0;i<100;i++)create(cap,i%2==0?"album":"playlist","Grupo "+i);failed(cap.createCollection("album","Overflow"),"Total collection cap enforced");check(cap.state().getJSONArray("albums").length()==50&&cap.state().getJSONArray("playlists").length()==50,"Types share one100-collection limit");pass("concurrency_deletion_and_limits",before);

  before=assertions;Context corruptContext=fresh(root,"corrupt");SharedPreferences pref=corruptContext.getSharedPreferences("slasher_music_v1",0);
  pref.edit().putString("collections","{not json").putString("history","bad").commit();MusicRepository corrupt=new MusicRepository(corruptContext);check(corrupt.state().getJSONArray("albums").length()==0,"Malformed storage recovers to empty");
  JSONArray corruptRows=new JSONArray().put(5).put(new JSONObject().put("id","bad id").put("type","album").put("name","Invalid"));
  corruptRows.put(new JSONObject().put("id","valid").put("type","album").put("name","Stored").put("trackUris",new JSONArray().put(uri(0)).put(uri(0)).put("file:///tmp/music").put(4).put(uri(1))));
  corruptRows.put(new JSONObject().put("id","valid").put("type","playlist").put("name","Duplicate ID"));
  pref.edit().putString("collections",corruptRows.toString()).commit();check(corrupt.state().getJSONArray("albums").length()==1&&corrupt.state().getJSONArray("playlists").length()==0,"Corrupt rows and duplicate IDs are ignored");
  check(group(corrupt,"valid").getInt("trackCount")==2,"Stored membership sanitized without losing valid URIs");pass("corrupt_storage_recovery",before);
  System.out.println(new JSONObject().put("result","PASS").put("assertions",assertions).put("groups",groups).put("testedAt",java.time.Instant.now().toString()).toString(2));
 }
}
'''


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--output', type=Path)
    parser.add_argument('--json-jar', type=Path, help='Use an existing desktop org.json jar')
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix='slasher-music-') as directory:
        temp = Path(directory)
        jar = args.json_jar
        if jar is None:
            jar = temp / 'json.jar'
            jar.write_bytes(urllib.request.urlopen('https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar', timeout=30).read())
        sources = []
        for name, text in STUBS.items():
            path = temp / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text)
            sources.append(str(path))
        harness = temp / 'com/slasher/app/MusicRegression.java'
        harness.write_text(JAVA)
        subprocess.run(['javac', '-encoding', 'UTF-8', '-cp', str(jar), '-d', str(temp),
                        *sources, str(SOURCE), str(ROOT / 'app/src/main/java/com/slasher/app/OnlineTrack.java'), str(harness)], check=True)
        result = subprocess.run(['java', '-cp', str(temp) + ':' + str(jar),
                                 'com.slasher.app.MusicRegression', str(temp / 'prefs')],
                                check=True, text=True, stdout=subprocess.PIPE)
        report = json.loads(result.stdout)
        report['sourceSha256'] = {
            str(path.relative_to(ROOT)): hashlib.sha256(path.read_bytes()).hexdigest()
            for path in (SOURCE, ROOT / 'app/src/main/java/com/slasher/app/OnlineTrack.java', Path(__file__).resolve())
        }
        output = json.dumps(report, ensure_ascii=False, indent=2) + '\n'
        print(output, end='')
        if args.output:
            args.output.parent.mkdir(parents=True, exist_ok=True)
            args.output.write_text(output)


if __name__ == '__main__':
    main()
