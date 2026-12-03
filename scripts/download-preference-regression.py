#!/usr/bin/env python3
"""Exercise actual download identity/file validation and catalog projection on private fixtures."""
import hashlib, importlib.util, json, subprocess, tempfile, urllib.request
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location('music',ROOT/'scripts/music-regression.py');music=importlib.util.module_from_spec(spec);spec.loader.exec_module(music)
JAVA=r'''package com.slasher.app;
import android.content.*;import org.json.*;import java.nio.file.*;import java.io.*;
public final class DownloadPreferenceProbe {
 static int checks; static final String A="https://www.youtube.com/watch?v=jNQXAC9IVRw",B="https://www.youtube.com/watch?v=abcdefghijk";
 static void check(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 static JSONObject row(String file){return new JSONObject().put("sourcePage","https://youtu.be/jNQXAC9IVRw?t=5").put("status","completed").put("mime","audio/mpeg").put("fileName",file);}
 public static void main(String[]args)throws Exception{
  Path root=Path.of(args[0]);Files.createDirectories(root);Path folder=root.resolve("downloads");Files.createDirectories(folder);Files.write(folder.resolve("song.mp3"),new byte[]{1,2,3});File dir=folder.toFile();JSONObject good=row("song.mp3");JSONArray records=new JSONArray().put(good);
  check(DownloadedAudio.source(good).equals(A),"Download URL aliases share canonical video identity");check(DownloadedAudio.find(records,dir,A)==good,"Finished audio selected");check(DownloadedAudio.find(records,dir,B)==null,"Different song never selected by title");check(DownloadedAudio.find(records,dir,"https://youtu.be/jNQXAC9IVRw")==null,"Lookup requires canonical identity");
  for(String status:new String[]{"queued","running","converting","merging","failed","canceled","paused"}){JSONObject r=row("song.mp3").put("status",status);check(DownloadedAudio.find(new JSONArray().put(r),dir,A)==null,"Unfinished state rejected: "+status);}
  for(String name:new String[]{"missing.mp3",".song.mp3","song.mp3.part","../song.mp3","sub/song.mp3","sub\\song.mp3",""})check(DownloadedAudio.file(row(name),dir)==null,"Unsafe/absent file rejected: "+name);
  Files.write(folder.resolve("empty.mp3"),new byte[0]);check(DownloadedAudio.file(row("empty.mp3"),dir)==null,"Zero-byte output rejected");check(DownloadedAudio.file(good,null)==null,"Unavailable external storage rejected");check(DownloadedAudio.file(row("song.mp3").put("mime","video/mp4"),dir)==null,"Video never replaces audio");check(DownloadedAudio.find(new JSONArray().put(row("song.mp3").put("sourcePage","https://www.youtube.com.evil.invalid/watch?v=jNQXAC9IVRw")),dir,A)==null,"Lookalike source host rejected");
  Files.write(root.resolve("outside.mp3"),new byte[]{4});Files.createSymbolicLink(folder.resolve("link.mp3"),root.resolve("outside.mp3"));check(DownloadedAudio.file(row("link.mp3"),dir)==null,"Symlink outside download directory rejected");
  Files.write(folder.resolve("new.mp3"),new byte[]{5});JSONObject latest=row("new.mp3");check(DownloadedAudio.find(new JSONArray().put(good).put(latest),dir,A)==latest,"Newest finished download selected");check(DownloadedAudio.find(new JSONArray().put(good).put(row("new.mp3").put("status","converting")),dir,A)==good,"Unfinished retry preserves earlier finished download");
  Context context=new Context(root.resolve("prefs"));MusicRepository repo=new MusicRepository(context,"guest");repo.registerOnlineTrack(new JSONObject().put("uri",A).put("title","Same song").put("artist","Artist"));String list=repo.createCollection("playlist","Saved before downloading").getString("id");repo.addToCollection(list,A);
  String local="content://music.test/song.mp3";DownloadRepository.library=new JSONArray().put(new JSONObject().put("uri",local).put("mime","audio/mpeg").put("title","Same song").put("sourcePage",A));
  JSONObject state=repo.state(),online=state.getJSONArray("onlineTracks").getJSONObject(0);check(online.getBoolean("downloaded")&&!online.getBoolean("requiresNetwork")&&online.getString("localUri").equals(local),"Catalog advertises local availability");check(online.getString("uri").equals(A),"Playlist identity stays canonical");check(state.getJSONArray("suggestions").length()==1,"Suggestions show one song after download");check(repo.playbackContext(list,A).getString("uri").equals(A),"Existing playlist still plays its stable reference");check(repo.addToCollection(list,local).getBoolean("ok")&&repo.state().getJSONArray("playlists").getJSONObject(0).getInt("trackCount")==1,"Adding local copy cannot duplicate saved online member");
  check(!context.getSharedPreferences("slasher_music_v1",0).getString("onlineTracks","").contains("localUri"),"Availability is projected, never persisted as a stale file pointer");
  DownloadRepository.library=new JSONArray();online=repo.onlineTrack(A);check(!online.optBoolean("downloaded")&&online.getBoolean("requiresNetwork"),"Removed download restores streaming availability");check(repo.playbackContext(list,A).getJSONArray("queue").length()==1,"Deleting bytes preserves playlist membership");
  DownloadRepository.library=new JSONArray().put(new JSONObject().put("uri",local).put("mime","audio/mpeg").put("sourcePage",B));check(!repo.onlineTrack(A).optBoolean("downloaded"),"Unrelated local song never marks source downloaded");
  MusicRepository other=new MusicRepository(context,"google_"+"a".repeat(64));check(other.state().getJSONArray("onlineTracks").length()==0&&other.state().getJSONArray("playlists").length()==0,"Device downloads do not copy another account catalog or playlists");
  Files.delete(folder.resolve("song.mp3"));check(DownloadedAudio.find(records,dir,A)==null,"Missing physical file restores network choice");
  System.out.println(new JSONObject().put("result","PASS").put("assertions",checks));
 }
}'''
def main():
 with tempfile.TemporaryDirectory(prefix='slasher-download-preference-') as tmp:
  tmp=Path(tmp);jar=tmp/'json.jar';jar.write_bytes(urllib.request.urlopen('https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar',timeout=30).read());sources=[]
  for name,body in music.STUBS.items():
   path=tmp/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(body);sources.append(str(path))
  probe=tmp/'com/slasher/app/DownloadPreferenceProbe.java';probe.write_text(JAVA)
  production=[ROOT/'app/src/main/java/com/slasher/app'/name for name in ['MusicRepository.java','OnlineTrack.java','DownloadedAudio.java']]
  subprocess.run(['rtk','proxy','javac','-encoding','UTF-8','-cp',str(jar),'-d',str(tmp),*sources,*map(str,production),str(probe)],check=True)
  result=subprocess.run(['rtk','proxy','java','-cp',str(tmp)+':'+str(jar),'com.slasher.app.DownloadPreferenceProbe',str(tmp/'fixtures')],check=True,capture_output=True,text=True);report=json.loads(result.stdout)
 report.update(scope='Actual production file matching and music repository; Android preference/library doubles. No native decoder or Samsung rendering claim.',sourceSha256={str(p.relative_to(ROOT)):hashlib.sha256(p.read_bytes()).hexdigest() for p in production})
 output=ROOT/'qa/download-preference-0.11.0.json';output.write_text(json.dumps(report,indent=2)+'\n');print(json.dumps(report,indent=2))
if __name__=='__main__':main()
