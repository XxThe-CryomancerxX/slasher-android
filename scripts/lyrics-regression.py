#!/usr/bin/env python3
"""Exercise real lyric parsing, sidecar persistence and HTTP matching with original lyrics.

Small Android stubs only model private app files/settings, metadata and job scheduling.
A loopback HTTP server runs deterministic LRCLIB responses; no public lyric text is
saved in reports or supplied to the application sources.
"""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
SOURCES = [ROOT / 'app/src/main/java/com/slasher/app' / name for name in ('LyricsDocument.java', 'LyricsRepository.java', 'OnlineTrack.java')]
STUBS = {
'android/content/Context.java': r"""package android.content;
import java.io.File;public final class Context {private final File root;public Context(File root){this.root=root;root.mkdirs();}public File getFilesDir(){return root;}public Context getApplicationContext(){return this;}}
""",
'android/net/Uri.java': r"""package android.net;
import java.net.URI;public final class Uri {private final String text;private Uri(String v){text=v;}public static Uri parse(String value){return new Uri(value);}public String getScheme(){try{return URI.create(text).getScheme();}catch(Exception e){return null;}}public String getAuthority(){try{return URI.create(text).getAuthority();}catch(Exception e){return null;}}public String toString(){return text;}}
""",
'com/slasher/app/DownloadRepository.java': r"""package com.slasher.app;
import android.content.Context;import org.json.JSONObject;public final class DownloadRepository{public static volatile boolean automatic=true;public DownloadRepository(Context c){}public JSONObject settings(){return new JSONObject().put("automaticLyrics",automatic);}}
""",
'com/slasher/app/ArtworkStore.java': r"""package com.slasher.app;
import android.content.Context;import android.net.Uri;public final class ArtworkStore{public static volatile int reads;public static final class Metadata{public String title="Synced",artist="Slasher QA",album="Original",mime="audio/mpeg";public long durationMs=60000;}public static Metadata read(Context c,Uri uri){reads++;return new Metadata();}}
""",
'com/slasher/app/LyricsJobService.java': r"""package com.slasher.app;
import android.content.Context;public final class LyricsJobService{public static volatile int scheduled,rescheduled;public static void schedule(Context c){scheduled++;}public static void reschedule(Context c){rescheduled++;}}
""",
'com/slasher/app/BuildConfig.java': 'package com.slasher.app;public final class BuildConfig{public static final String VERSION_NAME="0.8.0-host";}\n',
}
JAVA = r"""
package com.slasher.app;
import android.content.Context;import android.net.Uri;import org.json.*;import java.io.*;import java.nio.file.*;import java.nio.charset.StandardCharsets;import java.net.*;import java.lang.reflect.*;import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.*;import com.sun.net.httpserver.*;
public final class LyricsRegression {
 static int assertions;static final JSONObject groups=new JSONObject();static final String ORIGINAL="[00:01.00]O sol desenha o nosso chão\n[00:03.500]A rua guarda uma canção\n[00:07.00]O vento leva a luz";
 static final String MANUAL="[00:00.00]Minha primeira linha\n[00:02.00]Minha segunda linha";
 static final AtomicInteger requests=new AtomicInteger();static CountDownLatch raceEntered,raceRelease;static volatile String lastQuery;
 static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);assertions++;}
 static void pass(String name,int before){groups.put(name,assertions-before);}
 static Uri uri(String name){return Uri.parse("content://lyrics.test/"+name.replace(" ","%20"));}
 static Context fresh(Path root,String name){return new Context(root.resolve(name).toFile());}
 static void ok(JSONObject result,String name){check(result.getBoolean("ok"),name+": "+result);}
 static void fail(JSONObject result,String name){check(!result.getBoolean("ok")&&!result.optString("error").isEmpty(),name);}
 static void invalid(String raw){try{LyricsDocument.parse(raw);throw new AssertionError("Invalid lyrics accepted");}catch(IllegalArgumentException expected){check(!expected.getMessage().isEmpty(),"Invalid LRC gives useful error");}}
 static JSONObject answer(String title){return new JSONObject().put("id",42).put("trackName",title).put("artistName","Slasher QA").put("duration",60.0).put("instrumental",false).put("syncedLyrics",ORIGINAL).put("plainLyrics","O sol desenha o nosso chão\nA rua guarda uma canção\nO vento leva a luz");}
 static Map<String,String> query(String raw){Map<String,String> out=new HashMap<>();if(raw!=null)for(String item:raw.split("&")){String[] pair=item.split("=",2);out.put(URLDecoder.decode(pair[0],StandardCharsets.UTF_8),pair.length>1?URLDecoder.decode(pair[1],StandardCharsets.UTF_8):"");}return out;}
 static void reply(HttpExchange x,int code,String data)throws IOException{byte[] bytes=data.getBytes(StandardCharsets.UTF_8);x.getResponseHeaders().set("Content-Type","application/json");x.sendResponseHeaders(code,bytes.length);try(OutputStream out=x.getResponseBody()){out.write(bytes);}}
 static void serve(HttpExchange x)throws IOException{requests.incrementAndGet();Map<String,String> q=query(x.getRequestURI().getRawQuery());String name=q.getOrDefault("track_name","");lastQuery=name+"|"+q.getOrDefault("artist_name","")+"|"+q.getOrDefault("duration","");boolean search=x.getRequestURI().getPath().endsWith("/search");
  if(name.equals("Rate")){x.getResponseHeaders().set("Retry-After","1");reply(x,429,"{}");return;}
  if(name.equals("Broken")){reply(x,200,"not json");return;}
  if(name.equals("Network")){reply(x,500,"{}");return;}
  if(name.equals("Too Big")){reply(x,200,"x".repeat(512*1024+1));return;}
  if(name.equals("Missing")){reply(x,search?200:404,search?"[]":"{}");return;}
  if(name.equals("Search")){if(!search){reply(x,404,"{}");return;}JSONArray list=new JSONArray().put(answer(name).put("artistName","Another Artist")).put(answer(name).put("duration",62.01)).put(answer(name).put("syncedLyrics",JSONObject.NULL)).put(answer(name).put("duration",61));reply(x,200,list.toString());return;}
  if(name.equals("Mismatch")){reply(x,200,search?new JSONArray().put(answer(name).put("duration",63)).toString():answer(name).put("trackName","Another Recording").toString());return;}
  if(name.equals("Plain")){reply(x,200,answer(name).put("syncedLyrics",JSONObject.NULL).toString());return;}
  if(name.equals("Instrumental")){reply(x,200,answer(name).put("instrumental",true).put("syncedLyrics",JSONObject.NULL).put("plainLyrics",JSONObject.NULL).toString());return;}
  if(name.equals("Malformed")){reply(x,200,search?"[]":answer(name).put("syncedLyrics","[00:99]bad").toString());return;}
  if(name.equals("Race")){raceEntered.countDown();try{raceRelease.await(10,TimeUnit.SECONDS);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}reply(x,200,answer(name).toString());return;}
  reply(x,200,answer(name).toString());
 }
 static void run(Context c){check(!LyricsRepository.processPending(c,new AtomicBoolean(false)),"Completed batch has no pending work");}
 static void enqueue(Context c,Uri uri,String title,boolean force){ok(LyricsRepository.request(c,uri,title,"Slasher QA","",60000,force),"Queue "+title);}
 static File path(Context c,Uri uri)throws Exception{Method m=LyricsRepository.class.getDeclaredMethod("file",Context.class,Uri.class);m.setAccessible(true);return (File)m.invoke(null,c,uri);}
 static JSONObject row(Context c,Uri uri)throws Exception{return new JSONObject(Files.readString(path(c,uri).toPath()));}
 static void edit(Context c,Uri uri,java.util.function.Consumer<JSONObject> change)throws Exception{JSONObject row=row(c,uri);change.accept(row);Files.writeString(path(c,uri).toPath(),row.toString());}
 static void clearMemory()throws Exception{Field m=LyricsRepository.class.getDeclaredField("MEMORY");m.setAccessible(true);((Map<?,?>)m.get(null)).clear();}
 public static void main(String[] args)throws Exception{Path root=Paths.get(args[0]);int before=assertions;
  LyricsDocument empty=LyricsDocument.parse(null);check(empty.status.equals("empty")&&!empty.isSynced()&&empty.activeIndex(0)==-1,"Null lyrics are honestly empty");
  LyricsDocument plain=LyricsDocument.parse("\uFEFFPrimeira linha\r\nSegunda linha\rTerceira linha");check(plain.status.equals("plain")&&plain.lines.isEmpty(),"Plain text has no invented timing");check(plain.plainLyrics.equals("Primeira linha\nSegunda linha\nTerceira linha"),"BOM and CRLF normalize");
  LyricsDocument timed=LyricsDocument.parse("[ar:Slasher QA]\n[ti:Original]\n[00:03.5]Depois\n[00:01.25][00:02.125]Refrão\n[00:03.500]Outro verso\n[00:04.000]\n[00:05.00]<00:05.12>Palavra");
  check(timed.lines.size()==5,"Multiple timestamps sorted and duplicate times merged");check(timed.lines.get(0).timeMs==1250&&timed.lines.get(1).timeMs==2125&&timed.lines.get(2).timeMs==3500,"Tenths/hundredths/milliseconds parsed exactly");check(timed.lines.get(2).text.equals("Depois\nOutro verso"),"Duplicate timestamp retains both distinct lines");check(timed.lines.get(3).text.isEmpty(),"Timed instrumental gap is retained");check(timed.lines.get(4).text.equals("Palavra"),"Enhanced word tags do not leak into line text");check(timed.activeIndex(1249)==-1&&timed.activeIndex(1250)==0&&timed.activeIndex(3500)==2,"Current line follows boundary timestamps");check(timed.activeIndex(6000)==4&&timed.activeIndex(2000)==0,"Backward seek uses actual position");
  LyricsDocument positive=LyricsDocument.parse("[offset:+500]\n[00:01.00]Primeira");check(positive.lines.get(0).timeMs==500,"LRC positive file offset brings text forward");LyricsDocument negative=LyricsDocument.parse("[offset:-500]\n[00:01.00]Primeira");check(negative.lines.get(0).timeMs==1500,"LRC negative file offset delays text");check(positive.withState("synced","Manual","",true,false,1000,2).activeIndex(1499)==-1&&positive.withState("synced","Manual","",true,false,1000,2).activeIndex(1500)==0,"Positive user offset independently delays display");check(negative.withState("synced","Manual","",true,false,-500,2).activeIndex(1000)==0,"Negative user offset brings display forward");
  check(LyricsDocument.parse("[00:00.00]A\n[00:00.00]A").lines.size()==1,"Repeated identical timestamps deduplicate text");
  for(String raw:new String[]{"[00:60]bad","[9999:00]bad","[1:2]bad","[offset:86400001]\n[00:01]bad","[offset:-86400000]\n[00:01]bad","bad\u0000text","x".repeat(128*1024+1),"🎵".repeat(40000),"x\n".repeat(2000)})invalid(raw);
  StringBuilder tooMany=new StringBuilder();for(int i=0;i<2001;i++)tooMany.append("[00:01]");tooMany.append('x');invalid(tooMany.toString());
  check(LyricsDocument.parse("[1440:00]fim").lines.get(0).timeMs==86400000,"Maximum timestamp accepted");check(LyricsDocument.parse("[offset:1000]\n[00:00.100]Zero").lines.get(0).timeMs==0,"File offset never creates negative time");pass("lrc_parsing_and_actual_clock",before);

  before=assertions;JSONObject a=answer("Canção de teste");check(LyricsRepository.matches(a,"CANÇÃO DE TESTE","slasher qa",60000),"Unicode title/artist normalize case");check(LyricsRepository.matches(a.put("duration",62),"Canção de teste","Slasher QA",60000),"Duration boundary plus2s accepted");check(LyricsRepository.matches(a.put("duration",58),"Canção de teste","Slasher QA",60000),"Duration boundary minus2s accepted");check(!LyricsRepository.matches(a.put("duration",62.001),"Canção de teste","Slasher QA",60000),"Different recording duration rejected");for(Object value:new Object[]{JSONObject.NULL,"NaN","Infinity",-1,0,3601})check(!LyricsRepository.matches(a.put("duration",value),"Canção de teste","Slasher QA",60000),"Nonfinite/out-of-range provider duration rejected");a=answer("Canção de teste");check(!LyricsRepository.matches(a,"Canção de teste (Live)","Slasher QA",60000),"Live variant cannot silently match studio");check(!LyricsRepository.matches(a,"Canção de teste","Other Artist",60000),"Wrong artist rejected");check(!LyricsRepository.matches(a,"","Slasher QA",60000),"Empty metadata cannot match");check(LyricsRepository.matches(a.put("name","Canção de teste").put("trackName",JSONObject.NULL),"Canção de teste","Slasher QA",60000),"Nullable title safely uses legacy name alias");
  for(String provider:new String[]{"https://example.org","http://example.org","http://user@localhost:1","http://localhost:1?q=x","http://localhost:1#x"}){try{LyricsRepository.setProviderForTests(provider);throw new AssertionError("Remote provider injection allowed");}catch(IllegalArgumentException expected){check(true,"Test seam rejects remote/credential/query/fragment");}}pass("conservative_matching_and_provider_boundary",before);

  HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.createContext("/",LyricsRegression::serve);ExecutorService httpWorkers=Executors.newCachedThreadPool();server.setExecutor(httpWorkers);server.start();LyricsRepository.setProviderForTests("http://127.0.0.1:"+server.getAddress().getPort());
  try{before=assertions;Context c=fresh(root,"cache");Uri u=uri("synced");enqueue(c,u,"Synced",false);check(LyricsRepository.get(c,u).status.equals("queued"),"Lookup is durable queued before processing");check(LyricsJobService.scheduled>0,"Enqueue schedules network job");int count=requests.get();enqueue(c,u,"Synced",false);check(LyricsRepository.get(c,u).revision==1,"Duplicate automatic request retains revision");run(c);LyricsDocument doc=LyricsRepository.get(c,u);check(doc.status.equals("synced")&&doc.source.equals("LRCLIB")&&!doc.manual&&doc.lines.size()==3,"Real HTTP response persists synced source");check(requests.get()==count+1,"Exact metadata match needs one request");check(lastQuery.equals("Synced|Slasher QA|60.0"),"Query carries bounded metadata and actual duration");clearMemory();check(LyricsRepository.get(new Context(c.getFilesDir()),u).text.equals(ORIGINAL),"Offline sidecar survives fresh instance/memory reset");count=requests.get();enqueue(c,u,"Synced",false);check(requests.get()==count&&!LyricsRepository.hasPending(c),"Saved lyrics are reused without repeat HTTP");ok(LyricsRepository.setOffset(c,u,1500),"Save timing adjustment");check(LyricsRepository.get(c,u).offsetMs==1500,"Timing adjustment persists in cache");check(row(c,u).optBoolean("userEdited"),"Personal timing adjustment is protected from automatic cache eviction");clearMemory();check(LyricsRepository.get(c,u).offsetMs==1500,"Timing adjustment survives fresh read");fail(LyricsRepository.setOffset(c,u,Integer.MIN_VALUE),"Extreme offset rejected safely");fail(LyricsRepository.setOffset(c,u,30001),"Offset cap enforced");for(Uri bad:new Uri[]{null,Uri.parse("https://example.org/a"),Uri.parse("content://"),Uri.parse("content://lyrics.test/"+"x".repeat(4096))})fail(LyricsRepository.saveManual(c,bad,MANUAL),"Invalid URI rejected");fail(LyricsRepository.saveManual(c,u,"[00:99]bad"),"Malformed manual LRC cannot replace saved lyrics");check(LyricsRepository.get(c,u).text.equals(ORIGINAL),"Invalid edit preserves previous file");pass("durable_cache_and_edit_validation",before);
  before=assertions;Context online=fresh(root,"online");Uri source=Uri.parse("https://www.youtube.com/watch?v=jNQXAC9IVRw");ok(LyricsRepository.saveManual(online,source,MANUAL),"Online source can save synced LRC without an audio file");check(LyricsRepository.get(online,source).isSynced(),"Online lyrics keep parsed timings");ok(LyricsRepository.setOffset(online,source,-500),"Online lyric offset is persisted");fail(LyricsRepository.saveManual(online,Uri.parse("https://r1.googlevideo.com/audio"),MANUAL),"Expiring media URLs cannot identify lyrics");pass("online_lyrics_without_download",before);

  before=assertions;for(String name:new String[]{"Plain","Instrumental","Search","Missing","Mismatch","Malformed"}){Context ctx=fresh(root,"provider-"+name);Uri item=uri(name);enqueue(ctx,item,name,false);run(ctx);LyricsDocument found=LyricsRepository.get(ctx,item);if(name.equals("Plain"))check(found.status.equals("plain")&&!found.isSynced()&&!found.text.equals("null")&&found.source.equals("LRCLIB"),"Nullable synced field chooses genuine plain lyrics");else if(name.equals("Instrumental"))check(found.instrumental&&found.status.equals("instrumental")&&found.text.isEmpty(),"Instrumental nulls never show literal null");else if(name.equals("Search"))check(found.isSynced()&&found.lines.size()==3,"Search rejects wrong artist/duration and prefers valid synced candidate");else check(found.status.equals("not_found")&&found.text.isEmpty(),"Missing/mismatched/malformed response cannot invent lyrics");}pass("http_plain_instrumental_search_and_no_match",before);

  before=assertions;Context cleaned=fresh(root,"metadata-cleaning");Uri cleanedUri=uri("cleaned");ok(LyricsRepository.request(cleaned,cleanedUri,"Slasher QA – Synced (Official Music Video).mp3","Slasher QA - Topic","",60000,false),"Public-video metadata can queue lookup");run(cleaned);check(lastQuery.equals("Synced|Slasher QA|60.0")&&LyricsRepository.get(cleaned,cleanedUri).isSynced(),"Artist/title split, Topic suffix and official-video annotation normalize conservatively");Uri liveUri=uri("live");enqueue(cleaned,liveUri,"Synced (Live)",false);run(cleaned);check(lastQuery.startsWith("Synced (Live)|"),"Live version label is retained in provider query");Context unknown=fresh(root,"unknown-metadata");Uri unknownUri=uri("unknown");ok(LyricsRepository.request(unknown,unknownUri,"Unknown","","",60000,false),"Missing metadata enters controlled lookup state");int beforeUnknown=requests.get();run(unknown);check(requests.get()==beforeUnknown&&LyricsRepository.get(unknown,unknownUri).status.equals("not_found"),"Missing artist yields honest no-match without broad accidental search");pass("metadata_cleanup_without_version_guessing",before);

  before=assertions;Context manual=fresh(root,"manual");Uri mu=uri("manual");ok(LyricsRepository.saveManual(manual,mu,MANUAL),"Save original manual LRC");ok(LyricsRepository.setOffset(manual,mu,500),"Save manual offset");long revision=LyricsRepository.get(manual,mu).revision;enqueue(manual,mu,"Synced",false);check(!LyricsRepository.hasPending(manual)&&LyricsRepository.get(manual,mu).revision==revision,"Automatic lookup cannot replace manual edits");enqueue(manual,mu,"Missing",true);check(LyricsRepository.get(manual,mu).text.equals(MANUAL),"Explicit replacement search retains previous text while queued");ok(LyricsRepository.setOffset(manual,mu,1000),"User can adjust timing while replacement lookup is queued");run(manual);doc=LyricsRepository.get(manual,mu);check(doc.manual&&doc.text.equals(MANUAL)&&doc.offsetMs==1000&&!doc.error.isEmpty()&&doc.status.equals("synced"),"Not-found replacement restores manual lyrics and keeps the latest timing edit with useful notice");enqueue(manual,mu,"Network",true);edit(manual,mu,r->r.put("attempts",2));check(!LyricsRepository.processPending(manual,new AtomicBoolean(false)),"Third network failure terminates retry batch");doc=LyricsRepository.get(manual,mu);check(doc.manual&&doc.text.equals(MANUAL)&&!doc.error.isEmpty(),"Terminal network failure preserves previous manual lyrics");ok(LyricsRepository.clear(manual,mu),"Clear lyrics is explicit manual choice");check(LyricsRepository.get(manual,mu).manual&&LyricsRepository.get(manual,mu).text.isEmpty(),"Clear remains a durable blocked-auto state");enqueue(manual,mu,"Synced",false);check(!LyricsRepository.hasPending(manual),"Automatic request cannot undo explicit clear");enqueue(manual,mu,"Synced",true);run(manual);check(LyricsRepository.get(manual,mu).source.equals("LRCLIB")&&LyricsRepository.get(manual,mu).isSynced(),"Explicit search can replace cleared manual choice");pass("manual_replacement_and_failure_preservation",before);

  before=assertions;Context racing=fresh(root,"race");Uri ru=uri("race");raceEntered=new CountDownLatch(1);raceRelease=new CountDownLatch(1);enqueue(racing,ru,"Race",true);ExecutorService worker=Executors.newSingleThreadExecutor();Future<Boolean> running=worker.submit(()->LyricsRepository.processPending(racing,new AtomicBoolean(false)));check(raceEntered.await(10,TimeUnit.SECONDS),"Network lookup entered in-flight phase");ok(LyricsRepository.saveManual(racing,ru,MANUAL),"Manual edit succeeds while network is waiting");raceRelease.countDown();check(!running.get(10,TimeUnit.SECONDS),"Stale response leaves no pending work");check(LyricsRepository.get(racing,ru).manual&&LyricsRepository.get(racing,ru).text.equals(MANUAL),"In-flight provider reply cannot overwrite newer manual edit");worker.shutdown();pass("inflight_manual_race",before);

  before=assertions;Context disabled=fresh(root,"disabled");Uri du=uri("disabled");DownloadRepository.automatic=false;fail(LyricsRepository.request(disabled,du,"Synced","Slasher QA","",60000,false),"Disabled automatic preference prevents request");enqueue(disabled,du,"Synced",true);run(disabled);check(LyricsRepository.get(disabled,du).isSynced(),"Explicit search works with automatic preference disabled");DownloadRepository.automatic=true;Uri canceled=uri("pending-disabled");enqueue(disabled,canceled,"Synced",false);DownloadRepository.automatic=false;count=requests.get();run(disabled);check(requests.get()==count&&LyricsRepository.get(disabled,canceled).status.equals("empty"),"Disabling automatic preference suppresses already queued automatic network");DownloadRepository.automatic=true;
  Context stopped=fresh(root,"stopped");Uri su=uri("stopped");enqueue(stopped,su,"Synced",false);count=requests.get();check(LyricsRepository.processPending(stopped,new AtomicBoolean(true)),"Stopped Android job asks for safe retry");check(requests.get()==count&&LyricsRepository.get(stopped,su).status.equals("queued"),"Stopped job never sends new HTTP or loses pending task");run(stopped);check(LyricsRepository.get(stopped,su).isSynced(),"Pending task can resume after job stop");pass("automatic_policy_and_stopped_jobs",before);

  before=assertions;Context badResponse=fresh(root,"response");for(String name:new String[]{"Broken","Too Big"}){Uri item=uri(name);enqueue(badResponse,item,name,true);check(LyricsRepository.processPending(badResponse,new AtomicBoolean(false)),"Invalid/oversized HTTP leaves a retryable task");LyricsDocument d=LyricsRepository.get(badResponse,item);check(d.status.equals("queued")&&!d.error.isEmpty()&&d.text.isEmpty(),"HTTP failure is honest and has no false lyrics");edit(badResponse,item,r->r.put("attempts",3).put("status","error"));clearMemory();}
  Context rate=fresh(root,"rate");Uri rateUri=uri("rate");enqueue(rate,rateUri,"Rate",true);count=requests.get();check(LyricsRepository.processPending(rate,new AtomicBoolean(false)),"429 schedules retry rather than failing download");check(requests.get()==count+1&&LyricsRepository.delayUntilNext(rate)>=1000,"Retry-After is honored with jitter");count=requests.get();check(LyricsRepository.processPending(rate,new AtomicBoolean(false)),"Throttled task remains pending");check(requests.get()==count,"Global throttle prevents another immediate HTTP");Method retry=LyricsRepository.class.getDeclaredMethod("retryAfter",String.class);retry.setAccessible(true);long now=System.currentTimeMillis();long far=(Long)retry.invoke(null,"Fri, 31 Dec 9999 23:59:59 GMT");check(far-now<=7L*24*60*60*1000+1000,"Date Retry-After is bounded to seven days");pass("network_bounds_and_backoff",before);

  before=assertions;Context metadata=fresh(root,"metadata");Uri metaUri=uri("download");int reads=ArtworkStore.reads;LyricsRepository.scheduleForDownload(metadata,new JSONObject().put("status","completed").put("mime","audio/mpeg").put("uri",metaUri.toString()).put("mediaTitle","Wrong fallback"));check(ArtworkStore.reads==reads&&LyricsRepository.get(metadata,metaUri).status.equals("queued"),"Download hook enqueues without reading media metadata on caller");run(metadata);check(ArtworkStore.reads==reads+1&&LyricsRepository.get(metadata,metaUri).isSynced(),"Worker reads actual downloaded-file metadata before matching");int previous=LyricsJobService.scheduled;LyricsRepository.scheduleForDownload(metadata,new JSONObject().put("status","completed").put("mime","video/mp4").put("uri",uri("video").toString()));check(previous==LyricsJobService.scheduled,"Video completion does not request song lyrics");
  Context corrupt=fresh(root,"corrupt");Uri corruptUri=uri("corrupt");File corruptFile=path(corrupt,corruptUri);corruptFile.getParentFile().mkdirs();Files.writeString(corruptFile.toPath(),"{bad");check(LyricsRepository.get(corrupt,corruptUri).status.equals("error"),"Malformed stored JSON gives safe readable error");ok(LyricsRepository.saveManual(corrupt,corruptUri,MANUAL),"Explicit manual edit can repair malformed stored JSON");check(LyricsRepository.get(corrupt,corruptUri).text.equals(MANUAL),"Repaired saved lyrics replace corrupt state atomically");Context badPending=fresh(root,"bad-pending");File badPendingFile=path(badPending,uri("original"));Files.writeString(badPendingFile.toPath(),new JSONObject().put("status","queued").put("uri",uri("mismatched-key").toString()).put("requestId","test").toString());check(!LyricsRepository.hasPending(badPending),"Corrupt URI/file-key mismatch cannot cause endless network jobs");
  Context failWrite=fresh(root,"write-failure");Uri failUri=uri("write-failure");File destination=path(failWrite,failUri);new File(destination.getPath()+".tmp").mkdir();fail(LyricsRepository.saveManual(failWrite,failUri,MANUAL),"Atomic save I/O failure is reported");check(!destination.isFile()&&LyricsRepository.get(failWrite,failUri).text.isEmpty(),"Failed write is not cached or published as success");pass("download_metadata_recovery_and_write_failure",before);

  before=assertions;Context deferred=fresh(root,"deferred");for(int i=0;i<10;i++){Uri item=uri("deferred-"+i);LyricsRepository.request(deferred,item,"Network","Slasher QA","",60000,false);edit(deferred,item,r->r.put("retryAt",System.currentTimeMillis()+60000));}Uri ready=uri("ready");enqueue(deferred,ready,"Synced",false);check(LyricsRepository.processPending(deferred,new AtomicBoolean(false)),"Deferred requests remain safely pending");check(LyricsRepository.get(deferred,ready).isSynced(),"Ten deferred tasks cannot starve a later ready request");check(LyricsRepository.delayUntilNext(deferred)>30000,"No immediate retry spin remains after ready work completes");pass("deferred_queue_fairness",before);

  before=assertions;Context capacity=fresh(root,"capacity");boolean allQueued=true;for(int i=0;i<100;i++)allQueued&=LyricsRepository.request(capacity,uri("pending-"+i),"Synced","Slasher QA","",60000,false).getBoolean("ok");check(allQueued,"One hundred actual pending requests fit the bounded queue");fail(LyricsRepository.request(capacity,uri("overflow"),"Synced","Slasher QA","",60000,false),"Pending request cap applies backpressure instead of growing unbounded");ok(LyricsRepository.request(capacity,uri("pending-0"),"Synced","Slasher QA","",60000,false),"Duplicate pending request is idempotent at capacity");ok(LyricsRepository.saveManual(capacity,uri("pending-0"),MANUAL),"Manual edit can free a pending slot");ok(LyricsRepository.request(capacity,uri("overflow"),"Synced","Slasher QA","",60000,false),"New request can enter after a pending slot is freed");pass("pending_capacity_and_idempotence",before);

  System.out.println(new JSONObject().put("result","PASS").put("assertions",assertions).put("groups",groups).put("testedAt",java.time.Instant.now().toString()).put("networkRequests",requests.get()).put("fixtureLyrics","Original text written for this regression; no public provider lyrics").toString(2));
 }finally{server.stop(0);httpWorkers.shutdownNow();}
 }
}
"""

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--output', type=Path, default=ROOT / 'qa/lyrics-regression-0.8.0.json')
    parser.add_argument('--json-jar', type=Path)
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix='slasher-lyrics-') as directory:
        temp = Path(directory)
        jar = args.json_jar or temp / 'json.jar'
        if args.json_jar is None:
            jar.write_bytes(urllib.request.urlopen('https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar', timeout=30).read())
        sources = []
        for name, text in STUBS.items():
            p = temp / name
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text(text)
            sources.append(str(p))
        harness = temp / 'com/slasher/app/LyricsRegression.java'
        harness.write_text(JAVA)
        subprocess.run(['rtk', 'proxy', 'javac', '-encoding', 'UTF-8', '-cp', str(jar), '-d', str(temp), *sources, *map(str, SOURCES), str(harness)], check=True)
        result = subprocess.run(['rtk', 'proxy', 'java', '-cp', str(temp)+':'+str(jar), 'com.slasher.app.LyricsRegression', str(temp/'data')], check=True, text=True, stdout=subprocess.PIPE)
        report = json.loads(result.stdout)
        report['sourceSha256'] = {str(p.relative_to(ROOT)): hashlib.sha256(p.read_bytes()).hexdigest() for p in (*SOURCES, Path(__file__).resolve())}
        output = json.dumps(report, ensure_ascii=False, indent=2)+'\n'
        print(output, end='')
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(output)

if __name__ == '__main__':
    main()
