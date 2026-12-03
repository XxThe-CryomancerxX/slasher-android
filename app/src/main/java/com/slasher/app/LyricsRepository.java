// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.net.Uri;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** Device lyric cache and a durable, read-only lookup queue. */
public final class LyricsRepository {
    private static final Object LOCK=new Object(),HTTP_LOCK=new Object();
    private static final int MAX_RESPONSE=512*1024,MAX_RECORD=1024*1024,MAX_PENDING=100,MAX_AUTO=256,MAX_MANUAL=512;
    private static final long MAX_CACHE_BYTES=32L*1024*1024,EMPTY_TTL=24L*60*60*1000;
    private static final LinkedHashMap<String,LyricsDocument> MEMORY=new LinkedHashMap<>(16,.75f,true);
    private static final ThreadPoolExecutor MAINTENANCE=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(1),r->{Thread thread=new Thread(r,"slasher-lyrics-schedule");thread.setDaemon(true);return thread;},new ThreadPoolExecutor.DiscardOldestPolicy());
    private static final String LRCLIB_BASE = "https://lrclib.net";
    private static final String LYRICS_OVH_BASE = "https://api.lyrics.ovh";
    private static volatile String providerBase = LRCLIB_BASE;
    private static final int LOOKUP_VERSION = 4;
    private static long lastRequestNs;
    private LyricsRepository() { }
    private static File folder(Context c){File dir=new File(c.getFilesDir(),"lyrics");if(!dir.isDirectory())dir.mkdirs();return dir;}
    private static String key(Uri uri){try{byte[] bytes=MessageDigest.getInstance("SHA-256").digest(uri.toString().getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder(64);for(byte b:bytes)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();}catch(Exception impossible){throw new IllegalStateException(impossible);}}
    private static File file(Context c,Uri uri){return new File(folder(c),key(uri)+".json");}
    private static String memoryKey(Context c,Uri uri){return file(c,uri).getAbsolutePath();}
    private static boolean validUri(Uri uri){return uri!=null&&(OnlineTrack.isOnlineUri(uri.toString())||"content".equals(uri.getScheme())&&uri.getAuthority()!=null&&!uri.getAuthority().isEmpty())&&uri.toString().length()<=4096&&uri.toString().chars().noneMatch(ch->ch<32||ch==127);}
    private static String value(JSONObject row,String name){return row.isNull(name)?"":row.optString(name);}
    private static JSONObject read(File path)throws IOException{
        if(!path.isFile())return new JSONObject();if(path.length()>MAX_RECORD)throw new IOException("Registro de letra inválido.");
        try(InputStream in=new FileInputStream(path)){return new JSONObject(new String(readLimited(in,MAX_RECORD),StandardCharsets.UTF_8));}catch(IOException e){throw e;}catch(Exception invalid){throw new IOException("Não foi possível ler a letra salva.",invalid);}
    }
    private static LyricsDocument document(JSONObject row){
        try{return LyricsDocument.parse(row.optString("text")).withState(row.optString("status","empty"),row.optString("source"),row.optString("error"),row.optBoolean("manual"),row.optBoolean("instrumental"),row.optInt("offsetMs"),row.optLong("revision"));}
        catch(IllegalArgumentException invalid){return LyricsDocument.parse("").withState("error","","A letra salva é inválida.",row.optBoolean("manual"),false,0,row.optLong("revision"));}
    }
    /** Cached immutable value. First read touches only a small private file; callers may use a worker. */
    private static LyricsDocument getLegacy(Context context,Uri uri){
        if(!validUri(uri))return LyricsDocument.parse("");synchronized(LOCK){String k=memoryKey(context,uri);LyricsDocument value=MEMORY.get(k);if(value!=null)return value;
            try{value=document(read(file(context,uri)));}catch(IOException invalid){value=LyricsDocument.parse("").withState("error","",invalid.getMessage(),false,false,0,0);}cache(k,value);return value;}
    }
    private static void cache(String key,LyricsDocument value){MEMORY.put(key,value);while(MEMORY.size()>128)MEMORY.remove(MEMORY.keySet().iterator().next());}
    private static void write(Context c,Uri uri,JSONObject row)throws IOException{
        File destination=file(c,uri),temp=new File(destination.getPath()+".tmp");byte[] bytes=row.toString().getBytes(StandardCharsets.UTF_8);if(bytes.length>MAX_RECORD)throw new IOException("Letra muito grande.");
        try{try(FileOutputStream out=new FileOutputStream(temp)){out.write(bytes);out.getFD().sync();}if(!temp.renameTo(destination))throw new IOException("Não foi possível salvar a letra.");}
        finally{temp.delete();}cache(memoryKey(c,uri),document(row));
    }
    private static JSONObject result(boolean ok,String error){JSONObject out=new JSONObject();put(out,"ok",ok);if(error!=null&&!error.isEmpty())put(out,"error",error);return out;}
    private static void put(JSONObject row,String name,Object value){try{row.put(name,value);}catch(Exception invalid){throw new IllegalArgumentException(invalid);}}
    private static long nextRevision(JSONObject row){long previous=row.optLong("revision");return previous<0||previous>=Long.MAX_VALUE-1?1:previous+1;}
    private static void changed(JSONObject row){put(row,"revision",nextRevision(row));put(row,"updatedAt",System.currentTimeMillis());}
    private static String clean(String s,int max){if(s==null)return "";s=s.replaceAll("[\\p{Cntrl}]"," ").trim();return s.codePointCount(0,s.length())>max?s.substring(0,s.offsetByCodePoints(0,max)):s;}
    private static boolean automatic(Context c){return new DownloadRepository(c).settings().optBoolean("automaticLyrics",true);}
    public static LyricsDocument get(Context context,Uri uri){return get(context,AccountStore.scope(context),uri);}
    public static LyricsDocument get(Context context,String scope,Uri uri){
        if(!validUri(uri))return LyricsDocument.parse("");
        if(!LegacyMigration.ensureImported(context,scope).complete)return getLegacy(context,uri);
        synchronized(LOCK){
            com.slasher.app.data.LyricRow personal=new OperationStore(context,scope).dao.lyric(personalKey(context,uri));
            if(personal==null)try{return document(baseline(context,uri));}catch(IOException invalid){return getLegacy(context,uri);}
            JSONObject merged;
            try{merged=baseline(context,uri);}catch(IOException missing){merged=new JSONObject();}
            JSONObject overlay=Jsons.object(personal.payload);
            for(java.util.Iterator<String> keys=overlay.keys();keys.hasNext();){String key=keys.next();put(merged,key,overlay.opt(key));}
            put(merged,"revision",personal.revision);return document(merged);
        }
    }
    /** A downloaded sidecar is a device baseline, never an account text edit or an upload. */
    private static JSONObject baseline(Context context,Uri uri)throws IOException{
        JSONObject own=read(file(context,uri));
        if(hasBaseline(own))return own;
        String key=personalKey(context,uri);MediaFileStore files=new MediaFileStore(context);
        if(key.startsWith("youtube:")){Uri canonical=Uri.parse("https://www.youtube.com/watch?v="+key.substring(8));if(!canonical.equals(uri)){JSONObject known=read(file(context,canonical));if(hasBaseline(known))return known;}}
        JSONArray variants=files.variants(key);for(int i=0;i<variants.length();i++){Uri candidate=Uri.parse(variants.optJSONObject(i).optString("uri"));if(validUri(candidate)&&!candidate.equals(uri)){JSONObject downloaded=read(file(context,candidate));if(hasBaseline(downloaded))return downloaded;}}
        return own;
    }
    private static boolean hasBaseline(JSONObject row){return !row.optString("text").isEmpty()||row.optBoolean("manual")||row.optBoolean("blockedAuto")||row.optBoolean("instrumental");}
    private static String personalKey(Context context,Uri uri){
        com.slasher.app.data.MediaFileRow file=com.slasher.app.data.DeviceDatabase.open(context).deviceDao().mediaByUri(uri.toString());
        return file==null?TrackKeys.canonical(Jsons.of("uri",uri.toString())):file.trackKey;
    }
    public static JSONObject saveManual(Context context,Uri uri,String raw){return saveManual(context,AccountStore.scope(context),uri,raw);}
    public static JSONObject saveManual(Context context,String scope,Uri uri,String raw){
        if(!validUri(uri))return result(false,"Arquivo de música inválido.");
        final LyricsDocument parsed;try{parsed=LyricsDocument.parse(raw);}catch(IllegalArgumentException invalid){return result(false,invalid.getMessage());}
        if(!LegacyMigration.ensureImported(context,scope).complete)return result(false,"A biblioteca está sendo recuperada.");
        synchronized(LOCK){try{
            OperationStore store=new OperationStore(context,scope);String key=personalKey(context,uri);com.slasher.app.data.LyricRow previous=store.dao.lyric(key);JSONObject row=previous==null?new JSONObject():Jsons.object(previous.payload);
            put(row,"trackKey",key);put(row,"text",parsed.text);put(row,"status",parsed.isSynced()?"synced":parsed.plainLyrics.isEmpty()?"empty":"plain");put(row,"manual",true);put(row,"source","Manual");put(row,"instrumental",false);put(row,"error","");
            store.commit("lyric",key,"upsert",row);return result(true,null);
        }catch(Exception failed){return result(false,"Não foi possível salvar a letra.");}}
    }
    public static JSONObject clear(Context context,Uri uri){return saveManual(context,uri,"");}
    public static JSONObject clear(Context context,String scope,Uri uri){return saveManual(context,scope,uri,"");}
    public static JSONObject setOffset(Context context,Uri uri,int offsetMs){return setOffset(context,AccountStore.scope(context),uri,offsetMs);}
    public static JSONObject setOffset(Context context,String scope,Uri uri,int offsetMs){
        if(!validUri(uri)||Math.abs((long)offsetMs)>LyricsDocument.MAX_OFFSET_MS)return result(false,"Use um ajuste de até 30 segundos.");
        if(!LegacyMigration.ensureImported(context,scope).complete)return result(false,"A biblioteca está sendo recuperada.");
        synchronized(LOCK){try{
            OperationStore store=new OperationStore(context,scope);String key=personalKey(context,uri);com.slasher.app.data.LyricRow old=store.dao.lyric(key);JSONObject overlay=old==null?new JSONObject():Jsons.object(old.payload);
            put(overlay,"trackKey",key);put(overlay,"offsetMs",offsetMs);store.commit("lyric",key,"upsert",overlay);return result(true,null);
        }catch(Exception failed){return result(false,"Não foi possível salvar o ajuste.");}}
    }
    /** Explicitly adopts a shared manual sidecar; account changes never call this. */
    public static JSONObject adoptLegacy(Context context,String scope,Uri uri){try{return saveManual(context,scope,uri,document(baseline(context,uri)).text);}catch(IOException invalid){return result(false,"Não foi possível ler a letra anterior.");}}

    public static JSONObject request(Context context,Uri uri,String title,String artist,String album,long durationMs,boolean force){
        if(!force&&automatic(context)&&cacheEmbedded(context,uri))return result(true,null);
        return enqueue(context,uri,title,artist,album,durationMs,force,false);
    }
    private static JSONObject enqueue(Context c,Uri uri,String title,String artist,String album,long duration,boolean force,boolean metadataPending){
        if(!validUri(uri))return result(false,"Arquivo de música inválido.");if(!force&&!automatic(c))return result(false,"A busca automática está desativada.");
        synchronized(LOCK){try{JSONObject row=read(file(c,uri));String state=row.optString("status");
            if(!force&&row.length()==0&&hasBaseline(baseline(c,uri)))return result(true,null);
            if(!force&&(row.optBoolean("manual")||row.optBoolean("blockedAuto")||"synced".equals(state)||"plain".equals(state)||"instrumental".equals(state)||"queued".equals(state)||"loading".equals(state)))return result(true,null);
            String fingerprint=LyricsLookup.track(clean(title,300),clean(artist,160),clean(album,160),duration).fingerprint();
            boolean recentFailure=System.currentTimeMillis()-row.optLong("updatedAt")<EMPTY_TTL
                    &&("not_found".equals(state)||"error".equals(state));
            if(!force&&recentFailure&&row.optInt("lookupVersion")==LOOKUP_VERSION
                    &&(row.optString("fingerprint").equals(fingerprint)||metadataPending))return result(true,null);
            if(!"queued".equals(state)&&!"loading".equals(state)&&pendingRows(c).size()>=MAX_PENDING)return result(false,"A fila de letras está cheia. Tente novamente depois.");
            JSONObject fallback=row.optJSONObject("fallback");if(force&&fallback==null&&(!row.optString("text").isEmpty()||row.optBoolean("instrumental"))){fallback=new JSONObject();for(String name:new String[]{"text","status","source","manual","instrumental","offsetMs"})if(row.has(name))put(fallback,name,row.opt(name));}
            if(force&&fallback!=null)put(row,"fallback",fallback);else row.remove("fallback");
            put(row,"uri",uri.toString());put(row,"title",clean(title,300));put(row,"artist",clean(artist,160));put(row,"album",clean(album,160));put(row,"durationMs",Math.max(0,Math.min(86_400_000,duration)));put(row,"metadataPending",metadataPending);put(row,"lookupVersion",LOOKUP_VERSION);put(row,"fingerprint",fingerprint);
            put(row,"status","queued");if(fallback==null){put(row,"text","");put(row,"source","");}put(row,"manual",false);put(row,"instrumental",false);put(row,"blockedAuto",false);put(row,"error","");put(row,"requestId",UUID.randomUUID().toString());put(row,"automatic",!force);put(row,"attempts",0);put(row,"retryAt",0);changed(row);write(c,uri,row);prune(c);
        }catch(IOException unavailable){return result(false,"Não foi possível iniciar a busca da letra.");}}
        LyricsJobService.schedule(c);return result(true,null);
    }
    static void scheduleForPlayback(Context context,String scope,JSONObject track){
        if(!scope.equals(AccountStore.scope(context))||!automatic(context))return;
        Uri uri=Uri.parse(track.optString("uri"));
        if(!validUri(uri))return;
        LyricsDocument saved=get(context,scope,uri);
        if(saved.manual||!saved.text.isEmpty()||saved.instrumental||!scope.equals(AccountStore.scope(context)))return;
        if(cacheEmbedded(context,uri)||!scope.equals(AccountStore.scope(context)))return;
        enqueue(context,uri,track.optString("title"),track.optString("artist"),track.optString("album"),
                track.optLong("durationMs"),false,"content".equals(uri.getScheme()));
    }

    /** Playback can find local tags even when the online job is waiting for a connection. */
    private static boolean cacheEmbedded(Context context,Uri uri){
        if(!validUri(uri)||!MediaFileStore.provenLocalUri(context,uri))return false;
        try{
            JSONObject before;
            synchronized(LOCK){before=read(file(context,uri));}
            String state=before.optString("status");
            if(hasBaseline(before)||before.optInt("lookupVersion")==LOOKUP_VERSION
                    &&!"queued".equals(state)&&!"loading".equals(state)&&!"empty".equals(state))return false;
            if(("queued".equals(state)||"loading".equals(state))&&!before.optBoolean("automatic"))return false;
            JSONObject found=embedded(context,uri);
            if(found==null)return false;
            synchronized(LOCK){
                JSONObject current=read(file(context,uri));
                if(current.optLong("revision")!=before.optLong("revision"))return false;
                // An in-flight network worker must leave this replacement alone.
                current.remove("requestId");
                storeAnswer(context,uri,current,found,"plain","");
            }
            return true;
        }catch(IOException unavailable){return false;}
    }

    private static JSONObject embedded(Context context,Uri uri){
        if(!MediaFileStore.provenLocalUri(context,uri))return null;
        try(InputStream in=context.getContentResolver().openInputStream(uri)){
            String plain=in==null?"":EmbeddedLyrics.read(in);
            return plain.isEmpty()?null:Jsons.of("plainLyrics",plain,"source","Arquivo de áudio");
        }catch(IOException|RuntimeException inaccessible){return null;}
    }
    /** Quick durable enqueue only; actual file metadata is obtained by the network job. */
    public static JSONObject scheduleForDownload(Context c,JSONObject task){
        if(task==null||!task.optString("mime").startsWith("audio/")||!"completed".equals(task.optString("status"))||!automatic(c))return result(true,null);
        Uri uri=Uri.parse(task.optString("uri"));return enqueue(c,uri,task.optString("mediaTitle",task.optString("title")),task.optString("artist"),"",0,false,true);
    }
    static void schedule(Context c){Context app=c.getApplicationContext();MAINTENANCE.execute(()->LyricsJobService.schedule(app));}
    public static void reschedule(Context c){Context app=c.getApplicationContext();MAINTENANCE.execute(()->LyricsJobService.reschedule(app));}
    private static File[] files(Context c){File[] files=folder(c).listFiles((dir,name)->name.matches("[a-f0-9]{64}\\.json"));return files==null?new File[0]:files;}
    private static int countUserRecords(Context c){int count=0;for(File f:files(c))try{if(read(f).optBoolean("userEdited"))count++;}catch(IOException ignored){}return count;}
    private static List<JSONObject> pendingRows(Context c){ArrayList<JSONObject> out=new ArrayList<>();for(File f:files(c))try{JSONObject row=read(f);String status=row.optString("status");Uri uri=Uri.parse(row.optString("uri"));if(("queued".equals(status)||"loading".equals(status))&&validUri(uri)&&f.getName().equals(key(uri)+".json")&&!row.optString("requestId").isEmpty())out.add(row);}catch(IOException ignored){}out.sort(Comparator.comparingLong(r->r.optLong("updatedAt")));return out;}
    static boolean hasPending(Context c){synchronized(LOCK){return !pendingRows(c).isEmpty();}}
    static long delayUntilNext(Context c){synchronized(LOCK){long next=Long.MAX_VALUE,now=System.currentTimeMillis();for(JSONObject row:pendingRows(c))next=Math.min(next,row.optLong("retryAt"));return next==Long.MAX_VALUE?0:Math.max(0,next-now);}}
    private static void prune(Context c){
        ArrayList<File> automatic=new ArrayList<>();long bytes=0;for(File f:files(c))try{JSONObject row=read(f);if(!row.optBoolean("userEdited")&&!"queued".equals(row.optString("status"))&&!"loading".equals(row.optString("status"))){automatic.add(f);bytes+=f.length();}}catch(IOException ignored){}
        automatic.sort(Comparator.comparingLong(File::lastModified));for(int i=0;i<automatic.size()&&(automatic.size()-i>MAX_AUTO||bytes>MAX_CACHE_BYTES);i++){File f=automatic.get(i);long length=f.length();if(f.delete()){bytes-=length;MEMORY.remove(f.getAbsolutePath());}}
    }
    /** One batch outside the UI thread. Returns whether Android should retry pending work. */
    static boolean processPending(Context c,AtomicBoolean stopped){
        List<JSONObject> rows;synchronized(LOCK){rows=pendingRows(c);}int count=0;
        for(JSONObject task:rows){if(stopped.get()||Thread.currentThread().isInterrupted())return true;
            Uri uri=Uri.parse(task.optString("uri"));if(!validUri(uri))continue;String requestId=task.optString("requestId");
            synchronized(LOCK){try{JSONObject current=read(file(c,uri));if(!requestId.equals(current.optString("requestId")))continue;
                if(current.optBoolean("automatic")&&!automatic(c)){put(current,"status","empty");put(current,"error","");changed(current);write(c,uri,current);continue;}
                if(System.currentTimeMillis()<current.optLong("retryAt"))continue;
                if(count++>=10)return true;
                put(current,"status","loading");put(current,"attempts",current.optInt("attempts")+1);changed(current);write(c,uri,current);task=current;
            }catch(IOException invalid){continue;}}
            try{
                JSONObject local=task.optBoolean("automatic")?embedded(c,uri):null;
                if(local!=null){finish(c,uri,requestId,local,"plain","");continue;}
                if(task.optBoolean("metadataPending")){
                    ArtworkStore.Metadata metadata=ArtworkStore.read(c,uri);if(!metadata.mime.isEmpty()&&!metadata.mime.startsWith("audio/")){finish(c,uri,requestId,null,"not_found","");continue;}
                    if(!metadata.title.isEmpty())put(task,"title",metadata.title);if(!metadata.artist.isEmpty())put(task,"artist",metadata.artist);if(!metadata.album.isEmpty())put(task,"album",metadata.album);if(metadata.durationMs>0)put(task,"durationMs",metadata.durationMs);
                }
                check(stopped);JSONObject answer=lookup(c,task,stopped);check(stopped);
                finish(c,uri,requestId,answer,answer==null?"not_found":answer.optBoolean("instrumental")?"instrumental":!value(answer,"syncedLyrics").isEmpty()?"synced":"plain","");
            }catch(InterruptedException interrupted){Thread.currentThread().interrupt();return true;}
            catch(RetryException unavailable){retry(c,uri,requestId,Math.max(unavailable.until,System.currentTimeMillis()+10_000),"O serviço de letras está ocupado. Nova tentativa agendada.");}
            catch(Exception unavailable){retry(c,uri,requestId,System.currentTimeMillis()+30_000,"Não foi possível buscar a letra. Verifique a conexão e tente novamente.");}
        }
        synchronized(LOCK){return !pendingRows(c).isEmpty();}
    }
    private static void finish(Context c,Uri uri,String requestId,JSONObject answer,String status,String error)throws IOException{
        synchronized(LOCK){JSONObject current=read(file(c,uri));if(!requestId.equals(current.optString("requestId"))||current.optBoolean("manual"))return;
            if(answer==null&&restoreFallback(current,"Não encontramos outra letra. A letra anterior foi mantida.")){changed(current);write(c,uri,current);return;}
            storeAnswer(c,uri,current,answer,status,error);
        }
    }
    private static void storeAnswer(Context c,Uri uri,JSONObject current,JSONObject answer,String status,String error)throws IOException{
        String text=answer==null?"":value(answer,"syncedLyrics");
        if(text.isEmpty()&&answer!=null)text=value(answer,"plainLyrics");
        LyricsDocument parsed=LyricsDocument.parse(text);
        if("synced".equals(status)&&!parsed.isSynced())throw new IOException("Resposta LRC inválida.");
        if("plain".equals(status)&&parsed.plainLyrics.isEmpty())status="not_found";
        put(current,"text",parsed.text);put(current,"status",status);
        put(current,"source",answer==null?"":answer.optString("source","LRCLIB"));
        put(current,"instrumental","instrumental".equals(status));put(current,"error",error);
        put(current,"metadataPending",false);current.remove("fallback");
        if(answer!=null&&answer.optLong("id")>0)put(current,"providerId",answer.optLong("id"));else current.remove("providerId");
        changed(current);write(c,uri,current);prune(c);
    }
    private static boolean restoreFallback(JSONObject row,String error){JSONObject saved=row.optJSONObject("fallback");if(saved==null)return false;for(String name:new String[]{"text","status","source","manual","instrumental"})if(saved.has(name))put(row,name,saved.opt(name));row.remove("fallback");put(row,"error",error);put(row,"metadataPending",false);return true;}
    private static void retry(Context c,Uri uri,String id,long after,String error){synchronized(LOCK){try{JSONObject current=read(file(c,uri));if(!id.equals(current.optString("requestId"))||current.optBoolean("manual"))return;boolean exhausted=current.optInt("attempts")>=3;if(!exhausted||!restoreFallback(current,"Não foi possível buscar outra letra. A letra anterior foi mantida.")){put(current,"status",exhausted?"error":"queued");put(current,"error",error);}put(current,"retryAt",after);changed(current);write(c,uri,current);}catch(IOException ignored){}}}
    private static JSONObject lookup(Context c,JSONObject task,AtomicBoolean stopped)throws Exception{
        LyricsLookup.Track track=LyricsLookup.track(task.optString("title"),task.optString("artist"),
                task.optString("album"),task.optLong("durationMs"));
        boolean automatic=task.optBoolean("automatic");
        boolean inferVideoArtist=automatic&&track.hasDuration()
                &&OnlineTrack.isOnlineUri(task.optString("uri"));
        String primary=providerBase;
        return LyricsLookup.find(track,inferVideoArtist,
                path->http(c,primary,path,"throttle",automatic,stopped),
                path->LRCLIB_BASE.equals(primary)?http(c,LYRICS_OVH_BASE,path,"throttle-ovh",automatic,stopped):null);
    }
    private static final class RetryException extends IOException {final long until;RetryException(long until){this.until=until;}}
    private static Object http(Context c,String base,String path,String throttle,boolean automatic,AtomicBoolean stopped)throws Exception{
        synchronized(HTTP_LOCK){check(stopped);long gap=350_000_000L-(System.nanoTime()-lastRequestNs);if(gap>0)Thread.sleep((gap+999_999)/1_000_000);check(stopped);
            if(automatic&&!automatic(c))throw new InterruptedException("Busca automática desativada.");
            long blocked=throttleUntil(c,throttle);if(blocked>System.currentTimeMillis())throw new RetryException(blocked);lastRequestNs=System.nanoTime();
            URL url=new URL(base+path);HttpURLConnection connection=(HttpURLConnection)url.openConnection();connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(6000);connection.setReadTimeout(6000);connection.setRequestProperty("User-Agent","Slasher/"+BuildConfig.VERSION_NAME+" (Android; lyrics lookup)");connection.setRequestProperty("Accept","application/json");connection.setRequestProperty("Accept-Encoding","identity");long deadline=System.nanoTime()+15_000_000_000L;
            try{int status=connection.getResponseCode();check(stopped);if(status==404)return null;if(status==429||status==503){long until=retryAfter(connection.getHeaderField("Retry-After"));setThrottle(c,throttle,until);throw new RetryException(until);}if(status!=200)throw new IOException("Serviço de letras indisponível.");if(connection.getContentLengthLong()>MAX_RESPONSE)throw new IOException("Resposta de letras muito grande.");
                byte[] bytes;try(InputStream in=connection.getInputStream()){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1){check(stopped);if(System.nanoTime()>deadline||out.size()+n>MAX_RESPONSE)throw new IOException("A busca da letra excedeu o limite.");out.write(buffer,0,n);}bytes=out.toByteArray();}
                String json=new String(bytes,StandardCharsets.UTF_8).trim();
                try{if(json.startsWith("{"))return new JSONObject(json);if(json.startsWith("["))return new JSONArray(json);}
                catch(org.json.JSONException invalid){throw new IOException("Resposta de letras inválida.",invalid);}
                throw new IOException("Resposta de letras inválida.");
            }finally{connection.disconnect();}
        }
    }
    private static long retryAfter(String value){long wait=30_000,now=System.currentTimeMillis();if(value!=null)try{long seconds=Long.parseLong(value.trim());wait=Math.multiplyExact(seconds,1000);}catch(Exception numeric){try{wait=ZonedDateTime.parse(value,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()-now;}catch(Exception ignored){}}wait=Math.max(1000,Math.min(7L*24*60*60*1000,wait));return now+wait+100+(long)(Math.random()*900);}
    private static long throttleUntil(Context c,String name){File f=new File(folder(c),name);try{if(f.isFile()&&f.length()<30)try(InputStream in=new FileInputStream(f)){return Long.parseLong(new String(readLimited(in,30),StandardCharsets.UTF_8));}}catch(Exception ignored){}return 0;}
    private static void setThrottle(Context c,String name,long until){synchronized(LOCK){File f=new File(folder(c),name),tmp=new File(folder(c),name+".tmp");try{try(FileOutputStream out=new FileOutputStream(tmp)){out.write(Long.toString(Math.max(until,throttleUntil(c,name))).getBytes(StandardCharsets.UTF_8));out.getFD().sync();}tmp.renameTo(f);}catch(IOException ignored){}finally{tmp.delete();}}}
    private static byte[] readLimited(InputStream in,int maximum)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1){if(out.size()+n>maximum)throw new IOException("Registro de letra muito grande.");out.write(buffer,0,n);}return out.toByteArray();}
    private static void check(AtomicBoolean stopped)throws InterruptedException{if(stopped.get()||Thread.currentThread().isInterrupted())throw new InterruptedException("Busca de letra interrompida.");}
    /** Host regression seam only; neither preferences nor the app bridge can change the provider. */
    static void setProviderForTests(String base){try{URL url=new URL(base);if(!"http".equals(url.getProtocol())||!("127.0.0.1".equals(url.getHost())||"localhost".equals(url.getHost()))||url.getUserInfo()!=null||url.getQuery()!=null||url.getRef()!=null)throw new IllegalArgumentException();providerBase=base.replaceAll("/+$","");}catch(Exception invalid){throw new IllegalArgumentException("Only a loopback test provider is allowed.");}}
}
