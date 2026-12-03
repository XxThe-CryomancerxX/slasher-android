#!/usr/bin/env python3
"""Production online catalog, stream selection and monthly aggregation on original fixtures.

--live resolves metadata/stream addresses only, never downloads the media payload.
Signed addresses and provider response bodies are not written to QA reports.
"""
import argparse
import hashlib
import importlib.util
import json
from pathlib import Path
import subprocess
import tempfile
import urllib.request

ROOT=Path(__file__).resolve().parents[1]
def module(name,path):
    spec=importlib.util.spec_from_file_location(name,path); value=importlib.util.module_from_spec(spec);spec.loader.exec_module(value);return value
MUSIC=module('music_regression',ROOT/'scripts/music-regression.py')
RESOLVER=module('resolver_regression',ROOT/'scripts/resolver-regression.py')
JAVA=r'''
package com.slasher.app;
import android.content.*;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.stream.*;
public final class OnlineMusicRegression {
 static int checks; static JSONObject groups=new JSONObject();
 static final String A="https://www.youtube.com/watch?v=jNQXAC9IVRw",B="https://www.youtube.com/watch?v=abcdefghijk";
 static final String SCOPE="google_"+"a".repeat(64), OTHER="google_"+"b".repeat(64);
 static void check(boolean yes,String why){if(!yes)throw new AssertionError(why);checks++;}
 static void pass(String name,int previous){groups.put(name,checks-previous);}
 static Context fresh(Path root,String name){return new Context(root.resolve(name));}
 static JSONObject remote(String uri,String title,String artist){return new JSONObject().put("uri",uri).put("title",title).put("artist",artist).put("durationMs",120000).put("artworkUrl","https://i.ytimg.com/vi/"+uri.substring(uri.length()-11)+"/hqdefault.jpg").put("thumbnailPath","https://slasher.local/thumbnail/"+uri.substring(uri.length()-11));}
 static JSONObject local(String id,String title,String artist){return new JSONObject().put("uri","content://music.test/"+id).put("title",title).put("artist",artist).put("mime","audio/mpeg");}
 static void rejected(String input){try{OnlineTrack.canonicalUri(input);throw new AssertionError("Accepted bad online URI");}catch(IllegalArgumentException expected){checks++;}}
 static JSONObject month(JSONObject state,String key){JSONArray rows=state.getJSONArray("months");for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);if(row.getString("key").equals(key))return row;}throw new AssertionError("Missing month "+key);}
 static long time(String iso){return Instant.parse(iso).toEpochMilli();}
 static AudioStream audio(String id,String url,int kbps,MediaFormat format,DeliveryMethod delivery){return new AudioStream.Builder().setId(id).setContent(url,true).setMediaFormat(format).setAverageBitrate(kbps).setDeliveryMethod(delivery).build();}
 static void deterministic(Path root)throws Exception{
  int previous=checks;
  for(String uri:new String[]{A,"https://youtube.com/watch?v=jNQXAC9IVRw&t=3","https://youtu.be/jNQXAC9IVRw?si=ref","https://m.youtube.com/shorts/jNQXAC9IVRw/","https://www.youtube.com/embed/jNQXAC9IVRw"})check(A.equals(OnlineTrack.canonicalUri(uri)),"Known HTTPS aliases have one identity");
  for(String bad:new String[]{null,"","http://youtube.com/watch?v=jNQXAC9IVRw","https://youtube.com.example.org/watch?v=jNQXAC9IVRw","https://name:secret@youtube.com/watch?v=jNQXAC9IVRw","https://www.youtube.com:8443/watch?v=jNQXAC9IVRw","https://www.youtube.com/watch?v=jNQXAC9IVRw&v=abcdefghijk","https://www.youtube.com/playlist?list=123","https://www.youtube.com/watch?v=short","file:///tmp/test.mp3","https://rr1.googlevideo.com/videoplayback?sig=secret",A+"\n"})rejected(bad);
  JSONObject clean=OnlineTrack.clean(remote(A,"🎵".repeat(400)+"\n","Artist").put("url","https://rr1.googlevideo.com/play?sig=private").put("signedUrl","secret").put("unbounded","x".repeat(10000)).put("thumbnailPath","https://slasher.local/thumbnail/abcdefghijk"));
  check(clean.getString("title").codePointCount(0,clean.getString("title").length())==300,"Metadata is Unicode bounded");
  check(!clean.has("signedUrl")&&!clean.has("unbounded")&&!clean.has("url"),"Only stable source identity and known metadata survive");
  check(!clean.has("thumbnailPath"),"Thumbnail must match source identity");
  check(OnlineTrack.artworkUrl("https://i.ytimg.com.evil.invalid/image.jpg").isEmpty(),"Thumbnail lookalike rejected");
  check(OnlineTrack.artworkUrl("https://user:secret@i.ytimg.com/image.jpg").isEmpty(),"Thumbnail credentials rejected");
  check(OnlineTrack.isOnlineUri(A)&&!OnlineTrack.isOnlineUri("https://youtu.be/jNQXAC9IVRw"),"Stored references must be canonical");pass("canonical_source_and_metadata",previous);
  previous=checks;Context context=fresh(root,"catalog");MusicRepository repository=new MusicRepository(context,"guest");DownloadRepository.library=new JSONArray().put(local("one","Local","Local Artist"));
  check(repository.registerOnlineTrack(remote(A,"Original online","Source Artist")).getBoolean("ok"),"Online metadata registers without downloading");
  check(repository.state().getJSONArray("tracks").length()==1&&repository.state().getJSONArray("onlineTracks").length()==1,"Downloaded and online tracks stay distinct");
  String list=repository.createCollection("playlist","Mixed").getString("id");check(repository.addToCollection(list,A).getBoolean("ok"),"Undownloaded online song enters playlist");check(repository.addToCollection(list,"content://music.test/one").getBoolean("ok"),"Local song joins same playlist");
  JSONObject queue=repository.playbackContext(list,A);check(queue.getJSONArray("queue").length()==2&&queue.getString("artist").equals("Source Artist"),"Mixed queue preserves online metadata/order");
  check(repository.playbackContext(list,"content://music.test/one").getString("uri").equals("content://music.test/one"),"Local selection still works");
  JSONObject stored=new MusicRepository(fresh(root,"catalog"),"guest").onlineTrack(A);check(stored!=null&&stored.getString("title").equals("Original online"),"Online source persists across repository recreation");
  repository.registerOnlineTrack(new JSONObject().put("uri",A));check(repository.onlineTrack(A).getString("title").equals("Original online")&&!repository.onlineTrack(A).optString("artworkUrl").isEmpty(),"Partial refresh retains known metadata");
  repository.recordPlay(A);check(repository.state().getJSONArray("suggestions").getJSONObject(0).getString("uri").equals(A),"Actual online play ranks in suggestions");
  check(!repository.addToCollection(list,"https://example.org/audio.mp3").getBoolean("ok"),"Arbitrary network media rejected");
  Context.failWrites=true;check(!repository.registerOnlineTrack(remote(B,"Unsaved","No one")).getBoolean("ok"),"Online storage failure reported");check(repository.onlineTrack(B)==null,"Failed online save rolled back in memory");Context.failWrites=false;
  AccountStore.currentScope=SCOPE;MusicRepository signed=new MusicRepository(context);check(signed.state().getJSONArray("onlineTracks").length()==0&&signed.state().getJSONArray("playlists").length()==0,"Google account starts separate from guest");
  signed.registerOnlineTrack(remote(B,"Account A","A"));AccountStore.currentScope=OTHER;check(new MusicRepository(context).onlineTrack(B)==null,"Other account cannot see prior catalog");
  signed.registerOnlineTrack(remote(A,"Late A callback","A"));check(new MusicRepository(context,SCOPE).onlineTrack(A)!=null&&new MusicRepository(context,OTHER).onlineTrack(A)==null,"Captured repository scope protects late callback");
  check(new MusicRepository(context,"guest").onlineTrack(A).getString("title").equals("Original online"),"Guest catalog stays unchanged after login and late callback");
  Context capContext=fresh(root,"catalog-cap");JSONArray catalog=new JSONArray();JSONArray protectedMembers=new JSONArray();
  for(int i=0;i<1000;i++){String id=String.format(Locale.ROOT,"%011d",i);String uri="https://www.youtube.com/watch?v="+id;catalog.put(remote(uri,"Track "+i,"Artist"));if(i<200)protectedMembers.put(uri);}
  SharedPreferences pref=capContext.getSharedPreferences("slasher_music_v1",0);pref.edit().putString("onlineTracks",catalog.toString()).putString("collections",new JSONArray().put(new JSONObject().put("id","keep").put("type","playlist").put("name","Keep").put("trackUris",protectedMembers)).toString()).commit();
  MusicRepository capped=new MusicRepository(capContext,"guest");check(capped.registerOnlineTrack(remote(B,"New","Artist")).getBoolean("ok"),"Full catalog evicts only unreferenced metadata");
  check(capped.onlineTrack("https://www.youtube.com/watch?v=00000000000")!=null&&capped.onlineTrack("https://www.youtube.com/watch?v=00000000200")==null,"Playlist member protected from eviction");
  check(capped.state().getJSONArray("onlineTracks").length()==1000,"Online catalog remains bounded");pass("catalog_playlist_scope_and_persistence",previous);
  previous=checks;
  String cdn="https://rr1.example.googlevideo.com/videoplayback?fixture=";
  AudioStream low=audio("low",cdn+"low",128,MediaFormat.M4A,DeliveryMethod.PROGRESSIVE_HTTP),high=audio("high",cdn+"high",160,MediaFormat.M4A,DeliveryMethod.PROGRESSIVE_HTTP),opus=audio("opus",cdn+"opus",256,MediaFormat.WEBMA_OPUS,DeliveryMethod.PROGRESSIVE_HTTP);
  check(OnlineAudioResolver.select(Arrays.asList(low,opus,high))==high,"Highest compatible audio rate selected, unsupported transport excluded");
  check(OnlineAudioResolver.select(Arrays.asList(audio("hls",cdn+"hls",320,MediaFormat.M4A,DeliveryMethod.HLS),audio("host","https://evil.example/stream",320,MediaFormat.M4A,DeliveryMethod.PROGRESSIVE_HTTP),audio("http","http://rr1.googlevideo.com/play",320,MediaFormat.M4A,DeliveryMethod.PROGRESSIVE_HTTP)))==null,"Manifest, foreign host and insecure source rejected");
  StreamInfo info=new StreamInfo(0,"fixture",A,StreamType.VIDEO_STREAM,"Original metadata","",0);info.setDuration(120);info.setUploaderName("Original Artist");info.setAudioStreams(Arrays.asList(low,high));OnlineAudioResolver.Result result=OnlineAudioResolver.fromInfo(A,info);
  check(result.uri.equals(A)&&result.mime.equals("audio/mp4")&&result.bitrate==160000&&result.durationMs==120000,"Resolved source keeps true format/rate/duration");
  check(result.headers.get("User-Agent").equals(MediaResolver.userAgent()),"Resolver uses existing public-client headers");
  info.setAgeLimit(18);try{OnlineAudioResolver.fromInfo(A,info);throw new AssertionError("Age restriction bypassed");}catch(IOException expected){checks++;}info.setAgeLimit(0);info.setStreamType(StreamType.LIVE_STREAM);try{OnlineAudioResolver.fromInfo(A,info);throw new AssertionError("Live accepted");}catch(IOException expected){checks++;}
  Thread.currentThread().interrupt();try{OnlineAudioResolver.select(Arrays.asList(low));throw new AssertionError("Canceled selection accepted");}catch(InterruptedIOException expected){checks++;}finally{Thread.interrupted();}pass("production_stream_selection",previous);
  previous=checks;Context historyContext=fresh(root,"monthly");ListeningHistory history=new ListeningHistory(historyContext,"guest");ZoneId utc=ZoneId.of("UTC");long now=time("2026-11-05T12:00:00Z");
  JSONObject empty=history.stateAt(now,utc);check(empty.getString("currentMonth").equals("2026-11")&&empty.getJSONArray("months").length()==1,"Only current empty month exists before tracking");check(month(empty,"2026-11").isNull("topArtist")&&month(empty,"2026-11").getJSONArray("topSongs").length()==0,"No invented top artist or songs");
  JSONObject song=local("one","First","Artist");check(history.recordInZone(song,now,60000,true,utc),"Audible wall-time persists");check(history.recordInZone(song,now+60000,30000,false,utc),"Checkpoint doesn't create another start");
  JSONObject summary=month(history.stateAt(now+90000,utc),"2026-11");check(summary.getLong("listenedMs")==90000&&summary.getDouble("minutes")==1.5&&summary.getLong("plays")==1,"True wall-time and one play reconcile");
  check(summary.getJSONObject("topArtist").getString("name").equals("Artist")&&summary.getJSONArray("topSongs").getJSONObject(0).getLong("listenedMs")==90000,"Rankings use actual listened duration");
  check(new ListeningHistory(fresh(root,"monthly"),"guest").stateAt(now+90000,utc).getJSONArray("months").getJSONObject(0).getLong("listenedMs")==90000,"Monthly statistics survive new process-like context");
  check(!history.recordInZone(song,now,-1,true,utc)&&!history.recordInZone(song,now,8L*86400000,true,utc),"Invalid/huge deltas rejected");
  Context.failWrites=true;check(!history.recordInZone(song,now,1000,true,utc),"Unaccepted journal reports storage failure");check(month(history.stateAt(now,utc),"2026-11").getLong("listenedMs")==90000,"Failed journal changes no totals");Context.failWrites=false;
  ListeningHistory accountHistory=new ListeningHistory(historyContext,SCOPE);accountHistory.recordInZone(remote(A,"Online","Account Artist"),now,120000,true,utc);check(month(new ListeningHistory(historyContext,OTHER).stateAt(now,utc),"2026-11").getLong("listenedMs")==0,"Other account has no monthly data");
  AccountStore.currentScope=OTHER;accountHistory.recordInZone(song,now+120000,1000,false,utc);check(month(new ListeningHistory(historyContext,SCOPE).stateAt(now,utc),"2026-11").getLong("listenedMs")==121000,"Late history write stays in captured scope");check(month(new ListeningHistory(historyContext,OTHER).stateAt(now,utc),"2026-11").getLong("listenedMs")==0,"Account switch cannot receive late history");pass("monthly_actual_time_scope_and_persistence",previous);
  previous=checks;Context boundaryContext=fresh(root,"boundaries");ListeningHistory boundaries=new ListeningHistory(boundaryContext,"guest");long leap=time("2024-02-29T23:59:00Z");Context.failName="_2024-03";
  check(boundaries.recordInZone(song,leap,120000,true,utc),"Cross-month checkpoint durably accepts journal before materialization");JSONObject months=boundaries.stateAt(time("2024-03-02T12:00:00Z"),utc);check(month(months,"2024-02").getLong("listenedMs")==60000&&month(months,"2024-03").getLong("listenedMs")==60000,"Pending journal exposes exact split across leap day");check(month(months,"2024-02").getLong("plays")==1&&month(months,"2024-03").getLong("plays")==0,"Month split doesn't invent another play");
  JSONObject recovered=new ListeningHistory(fresh(root,"boundaries"),"guest").stateAt(time("2024-03-02T12:00:00Z"),utc);check(month(recovered,"2024-03").getLong("listenedMs")==60000,"Durable pending data survives process-like reload");
  check(!boundaries.recordInZone(song,time("2024-03-02T12:00:00Z"),1000,false,utc),"New delta is not partially accepted while an old journal cannot materialize");Context.failName=null;
  months=boundaries.stateAt(time("2024-03-02T12:00:00Z"),utc);check(month(months,"2024-02").getLong("listenedMs")==60000&&month(months,"2024-03").getLong("listenedMs")==60000,"Recovery replays exact snapshots without doubling successful prior month");check(month(months,"2024-02").getBoolean("closed")&&month(months,"2024-02").getInt("daysInMonth")==29,"Leap February closes correctly");
  check(boundaries.recordInZone(song,time("2024-12-31T23:59:00Z"),120000,true,utc),"Year-boundary delta accepted");months=boundaries.stateAt(time("2025-01-02T00:00:00Z"),utc);check(month(months,"2024-12").getLong("listenedMs")==60000&&month(months,"2025-01").getLong("listenedMs")==60000,"Year rollover splits into correct month keys");
  ZoneId ny=ZoneId.of("America/New_York");ListeningHistory daylight=new ListeningHistory(fresh(root,"dst"),"guest");long fall=ZonedDateTime.of(2024,11,3,0,30,0,0,ny).toInstant().toEpochMilli();check(daylight.recordInZone(song,fall,3*3600000,true,ny),"DST fall-back accepts actual elapsed duration");JSONObject dst=month(daylight.stateAt(fall+3*3600000,ny),"2024-11");check(dst.getLong("listenedMs")==3*3600000,"Repeated clock hour doesn't inflate audible time");check(dst.getLong("endsAt")-dst.getLong("startedAt")==30L*86400000+3600000,"Calendar progress includes DST extra hour");
  ListeningHistory spring=new ListeningHistory(fresh(root,"spring"),"guest");long skip=ZonedDateTime.of(2024,3,10,1,30,0,0,ny).toInstant().toEpochMilli();spring.recordInZone(song,skip,2*3600000,true,ny);JSONObject sprung=month(spring.stateAt(skip+2*3600000,ny),"2024-03");check(sprung.getLong("listenedMs")==2*3600000&&sprung.getLong("endsAt")-sprung.getLong("startedAt")==31L*86400000-3600000,"Skipped clock hour preserves actual duration and correct month span");
  ListeningHistory unknown=new ListeningHistory(fresh(root,"unknown"),"guest");unknown.recordInZone(local("unknown","Unknown",""),now,1000,true,utc);check(month(unknown.stateAt(now,utc),"2026-11").isNull("topArtist"),"Unavailable artists remain unknown");pass("month_boundaries_leap_dst_and_journal_recovery",previous);
  previous=checks;Context protectedContext=fresh(root,"protected-cap");JSONArray protectedCatalog=new JSONArray(),collections=new JSONArray();
  for(int collection=0;collection<5;collection++){JSONArray items=new JSONArray();for(int i=0;i<200;i++){String uri="https://www.youtube.com/watch?v="+String.format(Locale.ROOT,"%011d",collection*200+i);items.put(uri);protectedCatalog.put(remote(uri,"Protected","Artist"));}collections.put(new JSONObject().put("id","list"+collection).put("name","List "+collection).put("type","playlist").put("trackUris",items));}
  protectedContext.getSharedPreferences("slasher_music_v1",0).edit().putString("onlineTracks",protectedCatalog.toString()).putString("collections",collections.toString()).commit();MusicRepository protectedRepository=new MusicRepository(protectedContext,"guest");
  check(!protectedRepository.registerOnlineTrack(remote(B,"No space","Artist")).getBoolean("ok"),"Full protected catalog refuses to evict playlist sources");check(protectedRepository.state().getJSONArray("onlineTracks").length()==1000&&protectedRepository.onlineTrack(B)==null,"Refused catalog mutation preserves saved members");
  Context rankingContext=fresh(root,"rankings");ListeningHistory ranking=new ListeningHistory(rankingContext,"guest");JSONObject longest=local("long","Long listening","Artist");ranking.recordInZone(longest,now,60000,true,utc);for(int i=0;i<5;i++)ranking.recordInZone(local("frequent","Short starts","OTHER"),now+60000+i*5000,5000,true,utc);ranking.recordInZone(local("case","Same artist","ARTIST"),now+90000,1000,false,utc);
  JSONObject ranked=month(ranking.stateAt(now+100000,utc),"2026-11");check(ranked.getJSONArray("topSongs").getJSONObject(0).getString("uri").equals(longest.getString("uri")),"Top songs rank audible time ahead of number of starts");check(ranked.getJSONObject("topArtist").getLong("listenedMs")==61000,"Artist case variants share one actual listening total");
  Context detailContext=fresh(root,"details");JSONArray details=new JSONArray();for(int i=0;i<2000;i++)details.put(local("detail"+i,"Detail "+i,"Artist").put("listenedMs",1000).put("plays",1));
  detailContext.getSharedPreferences("slasher_listening_v1",0).edit().putString("months","[\"2026-11\"]").commit();detailContext.getSharedPreferences("slasher_listening_v1_2026-11",0).edit().putString("data",new JSONObject().put("listenedMs",2000000).put("plays",2000).put("songs",details).put("artists",new JSONArray().put(new JSONObject().put("name","Artist").put("listenedMs",2000000))).toString()).commit();
  ListeningHistory limited=new ListeningHistory(detailContext,"guest");check(limited.recordInZone(local("overflow","Overflow","Artist"),now,10000,true,utc),"Bounded details still accept real overall listening");JSONObject limitedMonth=month(limited.stateAt(now,utc),"2026-11");check(limitedMonth.getLong("listenedMs")==2010000&&limitedMonth.getLong("plays")==2001,"Detail cap never drops overall minutes or starts");check(limitedMonth.getBoolean("detailTruncated")&&limitedMonth.isNull("topArtist")&&limitedMonth.getJSONArray("topSongs").length()==0,"Truncated rankings are explicitly unavailable rather than invented winners");
  pass("protected_catalog_and_monthly_detail_bounds",previous);
 }
 static JSONObject live(String uri){
  JSONObject result=new JSONObject().put("operation","metadata-and-address-resolution-only").put("source",uri);
  try{OnlineAudioResolver.Result resolved=OnlineAudioResolver.resolve(uri);result.put("result","PASS").put("mime",resolved.mime).put("bitrate",resolved.bitrate).put("durationMs",resolved.durationMs).put("streamHost",java.net.URI.create(resolved.url).getHost()).put("signedAddressRedacted",true);}
  catch(Exception failure){result.put("result","FAIL").put("type",failure.getClass().getName()).put("message",failure.getMessage());if(failure instanceof MediaResolver.ResolutionException)result.put("code",((MediaResolver.ResolutionException)failure).getCode());}
  return result;
 }
 public static void main(String[]args)throws Exception{if(args.length>1&&args[1].equals("live")){System.out.println(live(args[2]).toString(2));return;}deterministic(Paths.get(args[0]));System.out.println(new JSONObject().put("result","PASS").put("assertions",checks).put("groups",groups).toString(2));}
}
'''

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--output',type=Path,default=ROOT/'qa/online-music-0.10.0.json');parser.add_argument('--live',action='store_true');parser.add_argument('--live-output',type=Path,default=ROOT/'qa/online-music-live-0.10.0.json');parser.add_argument('--url',default='https://www.youtube.com/watch?v=jNQXAC9IVRw');args=parser.parse_args()
    with tempfile.TemporaryDirectory(prefix='slasher-online-') as directory:
        temp=Path(directory);jars=[]
        for folder,pattern in RESOLVER.DEPENDENCIES:
            found=[p for p in (RESOLVER.CACHE/folder).rglob(pattern) if not p.name.endswith('-sources.jar')]
            if not found:raise SystemExit('Missing cached dependency: '+folder)
            jars.append(str(found[0]))
        desktop=Path('/tmp/slasher-extractor/json.jar')
        if not desktop.exists():
            desktop=temp/'json.jar';desktop.write_bytes(urllib.request.urlopen('https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar',timeout=30).read())
        jars.append(str(desktop));classpath=':'.join(jars);sources=[]
        for name,body in MUSIC.STUBS.items():
            path=temp/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(body);sources.append(str(path))
        paths=[ROOT/'app/src/main/java/com/slasher/app'/name for name in ('OnlineTrack.java','OnlineAudioResolver.java','MusicRepository.java','ListeningHistory.java','MediaResolver.java')]
        harness=temp/'com/slasher/app/OnlineMusicRegression.java';harness.write_text(JAVA)
        subprocess.run(['rtk','proxy','javac','-encoding','UTF-8','-cp',classpath,'-d',str(temp),*sources,*map(str,paths),str(harness)],check=True)
        command=['rtk','proxy','java','-cp',str(temp)+':'+classpath,'com.slasher.app.OnlineMusicRegression',str(temp/'prefs')]
        if args.live:
            run=subprocess.run([*command,'live',args.url],check=True,capture_output=True,text=True,timeout=120);report=json.loads(run.stdout);output=args.live_output
        else:
            run=subprocess.run(command,check=True,capture_output=True,text=True,timeout=120);report=json.loads(run.stdout);output=args.output
        report['sourceSha256']={str(p.relative_to(ROOT)):hashlib.sha256(p.read_bytes()).hexdigest() for p in paths}
        report['scope']='Actual production sources against Android preferences/library stubs; NewPipe pinned production classes. No Android UI or full public media payload is downloaded.'
        output.parent.mkdir(parents=True,exist_ok=True);output.write_text(json.dumps(report,indent=2,ensure_ascii=False)+'\n');print(json.dumps(report,indent=2,ensure_ascii=False))

if __name__=='__main__':main()
