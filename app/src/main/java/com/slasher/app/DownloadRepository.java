package com.slasher.app;

import android.Manifest;
import android.app.DownloadManager;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import android.webkit.URLUtil;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.util.HashSet;
import java.util.Locale;
import java.util.UUID;

/** Persisted queue with validated parallel ranges and Android DownloadManager fallback. */
public final class DownloadRepository {
    private static final Object LOCK=DownloadJobs.LOCK;
    private static final java.util.concurrent.locks.ReentrantLock CONVERSIONS=new java.util.concurrent.locks.ReentrantLock();
    private static final java.util.concurrent.locks.ReentrantLock EXPORTS=new java.util.concurrent.locks.ReentrantLock();
    private static final java.util.concurrent.ExecutorService LYRICS_QUEUE=java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final java.util.Set<String> LYRICS_ENQUEUED=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Context context;
    private final SharedPreferences prefs;
    private final DownloadManager manager;
    interface SourceResolver {JSONObject resolve(String canonicalUri)throws Exception;}
    private final SourceResolver sourceResolver;
    public DownloadRepository(Context c){this(c,MediaResolver::resolve);}
    DownloadRepository(Context c,SourceResolver resolver) {sourceResolver=resolver;context=c.getApplicationContext();prefs=context.getSharedPreferences("slasher_v1",Context.MODE_PRIVATE);manager=(DownloadManager)context.getSystemService(Context.DOWNLOAD_SERVICE);}
    static JSONObject object(String json){try{return new JSONObject(json);}catch(Exception ex){return new JSONObject();}}
    static JSONArray array(String json){try{return new JSONArray(json);}catch(Exception ex){return new JSONArray();}}
    static void put(JSONObject o,String key,Object value){try{o.put(key,value);}catch(JSONException ignored){}}
    private static String extension(String name){int dot=name==null?-1:name.lastIndexOf('.');String ext=dot<0?"":name.substring(dot+1).toLowerCase(Locale.ROOT);return ext.matches("[a-z0-9]{1,8}")?ext:"";}
    public static String checkedUrl(String input) {
        if(input==null || input.length()>16384)throw new IllegalArgumentException("Cole um link HTTP ou HTTPS válido.");
        String value=input.trim();
        Uri uri=Uri.parse(value);String scheme=uri.getScheme();
        if(!("https".equalsIgnoreCase(scheme)||"http".equalsIgnoreCase(scheme))||uri.getHost()==null||uri.getHost().isEmpty()||uri.getUserInfo()!=null||value.chars().anyMatch(c->c<=32||c==127)||value.matches("(?s).*\\s.*"))throw new IllegalArgumentException("Cole um link HTTP ou HTTPS válido, sem espaços ou credenciais.");
        return value;
    }
    public JSONObject settings(){
        JSONObject s=object(prefs.getString("settings","{}"));
        if(!s.has("theme"))put(s,"theme","dark");
        if(!s.has("background"))put(s,"background","");
        if(!s.has("accent"))put(s,"accent","");
        if(!s.has("reducedTransparency"))put(s,"reducedTransparency",false);
        if(!s.has("wifiOnly"))put(s,"wifiOnly",false);
        if(!s.has("notifications"))put(s,"notifications",true);
        if(!s.has("automaticLyrics"))put(s,"automaticLyrics",true);
        if(!s.has("maxDownloads"))put(s,"maxDownloads",3);
        return s;
    }
    public void saveSettings(String raw) {
        boolean lyricsPolicyChanged;
        synchronized(LOCK){
            JSONObject incoming=object(raw),s=settings();boolean previousWifi=s.optBoolean("wifiOnly"),previousLyrics=s.optBoolean("automaticLyrics",true);String theme=incoming.optString("theme",s.optString("theme"));
            if(!theme.equals("dark")&&!theme.equals("light")&&!theme.equals("system"))theme="dark";
            put(s,"theme",theme);put(s,"wifiOnly",incoming.optBoolean("wifiOnly",s.optBoolean("wifiOnly")));
            put(s,"background",Appearance.validAccent(incoming.optString("background",s.optString("background"))));
            put(s,"accent",Appearance.validAccent(incoming.optString("accent",s.optString("accent"))));
            put(s,"reducedTransparency",incoming.optBoolean("reducedTransparency",s.optBoolean("reducedTransparency")));
            put(s,"notifications",incoming.optBoolean("notifications",s.optBoolean("notifications")));
            put(s,"automaticLyrics",incoming.optBoolean("automaticLyrics",s.optBoolean("automaticLyrics",true)));
            put(s,"maxDownloads",Math.min(5,Math.max(1,incoming.optInt("maxDownloads",s.optInt("maxDownloads")))));
            prefs.edit().putString("settings",s.toString()).apply();
            if(previousWifi!=s.optBoolean("wifiOnly"))NetworkJobService.reschedule(context);
            lyricsPolicyChanged=previousWifi!=s.optBoolean("wifiOnly")||previousLyrics!=s.optBoolean("automaticLyrics",true);
        }
        if(lyricsPolicyChanged)LyricsRepository.reschedule(context);
    }
    public JSONObject enqueue(String rawUrl,String rawTitle){
        return enqueueInternal(rawUrl, rawTitle, null);
    }
    public JSONObject enqueueFormat(String rawFormat, String title) {
        JSONObject format = object(rawFormat);
        return enqueueInternal(format.optString("url"), title, format);
    }
    private JSONObject enqueueInternal(String rawUrl,String rawTitle,JSONObject explicitFormat){
        synchronized(LOCK){
            JSONObject result=new JSONObject();final String owner=AccountStore.scope(context);
            try {
                String url=checkedUrl(rawUrl);
                if(StreamingLinks.provider(url)!=null)throw new IllegalArgumentException("Use o aplicativo do serviço para baixar títulos disponíveis offline.");
                new DownloadJobs(context).ensureLegacy();JSONArray records=new JSONArray();
                JSONObject resolved=explicitFormat==null?formatMetadata(url):explicitFormat;
                com.slasher.app.data.DeviceDao dao=com.slasher.app.data.DeviceDatabase.open(context).deviceDao();int offset=0;java.util.List<com.slasher.app.data.DownloadRow> candidates;do{candidates=dao.activeMatchingMarker("\"url\":"+JSONObject.quote(url),offset,200);for(com.slasher.app.data.DownloadRow candidate:candidates){JSONObject existing=Jsons.object(candidate.payload);if(url.equals(existing.optString("url"))&&existing.optString("conversion").equals(resolved.optString("conversion"))&&existing.optString("audioUrl").equals(resolved.optString("audioUrl")))throw new IllegalArgumentException("Este formato já está na fila.");}offset+=candidates.size();}while(candidates.size()==200);
                JSONObject r=new JSONObject();String id=UUID.randomUUID().toString();
                String title=rawTitle==null?"":rawTitle.trim();if(title.isEmpty())title=URLUtil.guessFileName(url,null,null);
                if(title.length()>180)title=title.substring(0,180);
                boolean mp3="mp3".equals(resolved.optString("conversion")),mp4="mp4".equals(resolved.optString("conversion"));
                if(explicitFormat!=null&&!explicitFormat.optString("conversion").isEmpty()&&!mp3&&!mp4)throw new IllegalArgumentException("Conversão não suportada.");
                String guessed=URLUtil.guessFileName(url,null,null);String ext=resolved.optString("extension");
                if(!ext.matches("[a-z0-9]{1,8}"))ext=extension(title);
                if(ext.isEmpty())ext=extension(guessed);
                if(!ext.matches("[a-z0-9]{1,8}"))ext="bin";
                if(mp3)ext="mp3";if(mp4)ext="mp4";
                String mime=mp3?"audio/mpeg":mp4?"video/mp4":resolved.optString("mime",MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext));
                String safe=title.replaceAll("[\\p{Cntrl}/\\\\:*?\"<>|]","_").replaceAll("^\\.+", "").trim();
                if(safe.isEmpty())safe="midia";if(safe.length()>70)safe=safe.substring(0,70);
                if(!safe.toLowerCase(Locale.ROOT).endsWith("."+ext))safe+="."+ext;
                put(r,"ownerScope",owner);put(r,"formatId",resolved.optString("id",resolved.optString("mime")+":"+resolved.optString("bitrate")+":"+resolved.optString("qualityHeight")+":"+resolved.optString("fps")));put(r,"formatLabel",resolved.optString("label"));put(r,"id",id);put(r,"attempt",UUID.randomUUID().toString());put(r,"url",url);put(r,"title",title);put(r,"mime",mime==null?"application/octet-stream":mime);put(r,"formatMime",resolved.optString("mime"));put(r,"status","queued");put(r,"downloaded",0);put(r,"total",-1);put(r,"createdAt",System.currentTimeMillis());put(r,"reason","");put(r,"fileName",id.substring(0,8)+"_"+safe);put(r,"downloadId",0);put(r,"uri","");
                if(mp3||mp4){
                    String sourceMime=resolved.optString("sourceMime",mp4?"video/mp4":"");
                    if(!sourceMime.startsWith("audio/")&&!sourceMime.startsWith("video/"))throw new IllegalArgumentException("O formato de origem não é áudio ou vídeo.");
                    String sourceExt=resolved.optString("sourceExtension",mp4?"mp4":"m4a");
                    if(!sourceExt.matches("[a-z0-9]{1,8}"))sourceExt="m4a";
                    put(r,"conversion",mp4?"mp4":"mp3");put(r,"sourceMime",sourceMime);put(r,"formatMime",sourceMime);
                    put(r,"sourceFileName","."+id+".source."+sourceExt);put(r,"conversionProgress",0);
                    if(mp4){
                        String audioUrl=checkedUrl(resolved.optString("audioUrl"));
                        String audioMime=resolved.optString("audioMime","audio/mp4"),audioExt=resolved.optString("audioExtension","m4a");
                        if(!"video/mp4".equals(sourceMime)||!("audio/mp4".equals(audioMime)||"audio/aac".equals(audioMime)))throw new IllegalArgumentException("O MP4 precisa de vídeo MP4 e áudio AAC compatível.");
                        if(!audioExt.matches("[a-z0-9]{1,8}"))audioExt="m4a";
                        put(r,"audioUrl",audioUrl);put(r,"audioMime",audioMime);put(r,"audioSourceFileName","."+id+".audio."+audioExt);put(r,"audioDownloadId",0);put(r,"audioReady",false);put(r,"mergeProgress",0);
                        
                    }
                }
                for(String key:new String[]{"height","width","qualityHeight","fps","videoBitrate","audioBitrate","bitrate"})if(resolved.has(key))put(r,key,resolved.opt(key));
                for(String key:new String[]{"mediaTitle","artist","sourcePage"})if(resolved.has(key)){String value=resolved.optString(key).replaceAll("[\\p{Cntrl}]"," ").trim();put(r,key,value.substring(0,Math.min(value.length(),key.equals("sourcePage")?4096:300)));}
                String cover=ArtworkStore.checkedArtworkUrl(resolved.optString("artworkUrl"));if(!cover.isEmpty())put(r,"artworkUrl",cover);try{put(r,"trackKey",TrackKeys.canonical(r));}catch(IllegalArgumentException noCanonicalRecording){}
                records.put(r);persist(records);refreshAndSchedule();put(result,"ok",true);put(result,"id",id);
            }catch(Exception ex){put(result,"ok",false);put(result,"error",ex.getMessage()==null?"Não foi possível adicionar o download.":ex.getMessage());}
            return result;
        }
    }
    private JSONArray jobRecords(String id){new DownloadJobs(context).ensureLegacy();com.slasher.app.data.DownloadRow row=com.slasher.app.data.DeviceDatabase.open(context).deviceDao().job(id);return row==null?new JSONArray():new JSONArray().put(Jsons.object(row.payload));}
    private JSONArray records(){return new DownloadJobs(context).records();}
    public void rememberFormats(JSONObject result){synchronized(LOCK){JSONArray formats=result.optJSONArray("formats");if(formats==null)return;JSONArray saved=array(prefs.getString("resolved_formats","[]"));JSONArray next=new JSONArray();HashSet<String> seen=new HashSet<>();for(int i=0;i<formats.length();i++){JSONObject f=formats.optJSONObject(i);if(f==null||!f.optString("conversion").isEmpty())continue;String url=f.optString("url");try{checkedUrl(url);}catch(Exception ignored){continue;}if(seen.add(url)){JSONObject metadata=new JSONObject();put(metadata,"url",url);put(metadata,"id",f.optString("id"));put(metadata,"label",f.optString("label"));put(metadata,"mime",f.optString("mime"));put(metadata,"extension",f.optString("extension"));for(String key:new String[]{"mediaTitle","artist","sourcePage","artworkUrl"})if(f.has(key))put(metadata,key,f.opt(key));next.put(metadata);}}for(int i=0;i<saved.length()&&next.length()<64;i++){JSONObject f=saved.optJSONObject(i);if(f!=null&&seen.add(f.optString("url")))next.put(f);}prefs.edit().putString("resolved_formats",next.toString()).apply();}}
    private JSONObject formatMetadata(String url){JSONArray formats=array(prefs.getString("resolved_formats","[]"));for(int i=0;i<formats.length();i++){JSONObject f=formats.optJSONObject(i);if(f!=null&&url.equals(f.optString("url")))return f;}return new JSONObject();}
    public String mimeForFile(String filename){new DownloadJobs(context).ensureLegacy();com.slasher.app.data.DownloadRow row=com.slasher.app.data.DeviceDatabase.open(context).deviceDao().firstMatchingMarker("\"fileName\":"+JSONObject.quote(filename));return row==null?null:Jsons.object(row.payload).optString("mime");}
    private void persist(JSONArray rows){new DownloadJobs(context).persist(rows);}
    public boolean ownsDownload(long downloadId){synchronized(LOCK){if(downloadId<=0)return false;JSONArray rows=records();for(int i=0;i<rows.length();i++){JSONObject r=rows.optJSONObject(i);if(r!=null&&(r.optLong("downloadId")==downloadId||r.optLong("audioDownloadId")==downloadId))return true;}return false;}}
    private static boolean terminal(String s){return s.equals("completed")||s.equals("failed")||s.equals("canceled");}
    private String reason(int code) {
        switch(code){
            case DownloadManager.ERROR_INSUFFICIENT_SPACE:return "Armazenamento insuficiente.";
            case DownloadManager.ERROR_DEVICE_NOT_FOUND:return "Armazenamento indisponível.";
            case DownloadManager.ERROR_FILE_ALREADY_EXISTS:return "O arquivo de destino já existe.";
            case DownloadManager.ERROR_HTTP_DATA_ERROR:return "A conexão foi interrompida. Tente novamente.";
            case DownloadManager.ERROR_TOO_MANY_REDIRECTS:return "O servidor redirecionou o link muitas vezes.";
            case DownloadManager.PAUSED_WAITING_FOR_NETWORK:return "Aguardando conexão.";
            case DownloadManager.PAUSED_QUEUED_FOR_WIFI:return "Aguardando Wi-Fi.";
            case DownloadManager.PAUSED_WAITING_TO_RETRY:return "A conexão falhou; o Android tentará novamente.";
            default:return code>=400&&code<600?"O servidor respondeu HTTP "+code+".":"Não foi possível baixar este arquivo ("+code+").";
        }
    }
    private static boolean converted(JSONObject row){return "mp3".equals(row.optString("conversion"))||"mp4".equals(row.optString("conversion"));}
    private static boolean paired(JSONObject row){return "mp4".equals(row.optString("conversion"));}
    private static boolean processing(JSONObject row){return "converting".equals(row.optString("status"))||"merging".equals(row.optString("status"))||"exporting".equals(row.optString("status"));}
    private static String workState(JSONObject row){return paired(row)?"merging":"converting";}
    private static String workReason(JSONObject row){return paired(row)?"Unindo áudio e vídeo…":"Convertendo áudio para MP3…";}
    private void beginProcessing(JSONObject row){put(row,"status",workState(row));put(row,"reason",workReason(row));put(row,"conversionProgress",0);if(paired(row))put(row,"mergeProgress",0);}
    private static final class Transfer {
        int status;long bytes,total;String mime,message;
    }
    private Transfer transfer(long id) throws java.io.IOException {
        if(id<=0)throw new java.io.IOException("A transferência não foi registrada no Android.");
        try(Cursor c=manager.query(new DownloadManager.Query().setFilterById(id))){
            if(c==null||!c.moveToFirst())throw new java.io.IOException("O download não está mais disponível no Android.");
            Transfer out=new Transfer();out.status=c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            out.bytes=Math.max(0,c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)));out.total=c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));out.mime=c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_MEDIA_TYPE));
            out.message=reason(c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)));return out;
        }
    }
    private long enqueueTransfer(JSONObject row,JSONObject settings,boolean audio){
        String url=checkedUrl(row.optString(audio?"audioUrl":"url"));
        String filename=row.optString(audio?"audioSourceFileName":"sourceFileName",row.optString("fileName"));
        DownloadManager.Request request=new DownloadManager.Request(Uri.parse(url));
        request.setTitle(row.optString("title")+(audio?" · áudio":"")).setDescription(paired(row)?"Slasher · baixando faixa para MP4":"Slasher · salvando arquivo").setDestinationInExternalFilesDir(context,Environment.DIRECTORY_DOWNLOADS,filename);
        String mime=row.optString(audio?"audioMime":"formatMime");if(!mime.isEmpty())request.setMimeType(mime);
        request.setAllowedOverRoaming(false).setAllowedOverMetered(!settings.optBoolean("wifiOnly"));
        if(settings.optBoolean("wifiOnly"))request.setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI);
        request.setNotificationVisibility(settings.optBoolean("notifications")&&!converted(row)?DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED:DownloadManager.Request.VISIBILITY_VISIBLE);
        request.addRequestHeader("User-Agent",MediaResolver.userAgent());return manager.enqueue(request);
    }
    public void refreshAndSchedule(){
        java.util.ArrayList<JSONObject> lyricsDownloads=new java.util.ArrayList<>();
        synchronized(LOCK){
            new DownloadJobs(context).ensureLegacy();com.slasher.app.data.DeviceDao dao=com.slasher.app.data.DeviceDatabase.open(context).deviceDao();JSONArray rows=new JSONArray();int offset=0;java.util.List<com.slasher.app.data.DownloadRow> batch;do{batch=dao.legacyActiveJobs(offset,200);for(com.slasher.app.data.DownloadRow legacy:batch)rows.put(Jsons.object(legacy.payload));offset+=batch.size();}while(batch.size()==200);int active=dao.activeNetworkCount();
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.optJSONObject(i);if(row==null||terminal(row.optString("status"))||processing(row))continue;
                if(networkManaged(row)){if(!row.optBoolean("userPaused"))active++;continue;}
                if(row.optLong("downloadId")<=0)continue;
                try{
                    Transfer video=transfer(row.optLong("downloadId")),audio=paired(row)?transfer(row.optLong("audioDownloadId")):null;
                    boolean videoDone=video.status==DownloadManager.STATUS_SUCCESSFUL,audioDone=audio==null||audio.status==DownloadManager.STATUS_SUCCESSFUL;
                    put(row,"downloaded",video.bytes+(audio==null?0:audio.bytes));
                    put(row,"total",audio==null?video.total:(video.total>=0&&audio.total>=0?video.total+audio.total:-1));
                    if(converted(row)){put(row,"sourceReady",videoDone&&sourceFile(row).isFile()&&sourceFile(row).length()>0);if(paired(row))put(row,"audioReady",audioDone&&audioFile(row).isFile()&&audioFile(row).length()>0);}
                    if(!converted(row)&&video.mime!=null&&!video.mime.isEmpty()&&row.optString("formatMime").isEmpty())put(row,"mime",video.mime);
                    if(video.status==DownloadManager.STATUS_FAILED||(audio!=null&&audio.status==DownloadManager.STATUS_FAILED)){
                        put(row,"status","failed");put(row,"reason",audio!=null&&audio.status==DownloadManager.STATUS_FAILED?"Áudio: "+audio.message:video.message);
                        if(!videoDone&&video.status!=DownloadManager.STATUS_FAILED){manager.remove(row.optLong("downloadId"));put(row,"downloadId",0);}
                        if(audio!=null&&!audioDone&&audio.status!=DownloadManager.STATUS_FAILED){manager.remove(row.optLong("audioDownloadId"));put(row,"audioDownloadId",0);}
                    }else if(videoDone&&audioDone){
                        if(converted(row)){
                            if(!row.optBoolean("sourceReady")||(paired(row)&&!row.optBoolean("audioReady")))throw new java.io.IOException("Uma faixa baixada não está disponível. Tente novamente.");
                            beginProcessing(row);
                        }else{
                            File file=outputFile(row);if(!file.isFile()||file.length()==0)throw new java.io.IOException("O arquivo baixado não está disponível.");
                            put(row,"status","completed");put(row,"reason","");put(row,"uri",SlasherFileProvider.uriFor(context,file).toString());put(row,"outputSize",file.length());ArtworkStore.remember(context,SlasherFileProvider.uriFor(context,file),row.optString("mediaTitle",row.optString("title")),row.optString("artist"),row.optString("artworkUrl"));
                            markLyricsPending(row);
                            lyricsDownloads.add(object(row.toString()));
                        }
                    }else{
                        active++;
                        boolean running=video.status==DownloadManager.STATUS_RUNNING||(audio!=null&&audio.status==DownloadManager.STATUS_RUNNING);
                        boolean paused=video.status==DownloadManager.STATUS_PAUSED||(audio!=null&&audio.status==DownloadManager.STATUS_PAUSED);
                        put(row,"status",running?"running":paused?"paused":"queued");put(row,"reason",!running&&paused?(video.status==DownloadManager.STATUS_PAUSED?video.message:audio.message):"");
                    }
                }catch(java.io.IOException missing){removeTransfers(row);discardSources(row);put(row,"sourceReady",false);put(row,"audioReady",false);put(row,"status","failed");put(row,"reason",missing.getMessage());}
                catch(Exception exception){put(row,"reason","Não foi possível consultar o download.");active++;}
            }
            JSONObject options=settings();int max=options.optInt("maxDownloads",3);
            for(int i=0;i<rows.length()&&active<max;i++){
                JSONObject row=rows.optJSONObject(i);if(row==null||row.optLong("downloadId")>0||networkManaged(row)||!"queued".equals(row.optString("status")))continue;
                try{
                    put(row,"downloadEngine","probe");put(row,"reason","");active++;
                }catch(Exception exception){removeTransfers(row);put(row,"status","failed");put(row,"reason","Não foi possível iniciar: "+(exception.getMessage()==null?"armazenamento ou conexão indisponível":exception.getMessage()));}
            }
            persist(rows);
            if(hasPendingConversions())ConversionJobService.schedule(context);
            if(hasPendingNetwork())NetworkJobService.schedule(context);
        }
        for(JSONObject completed:lyricsDownloads)queueLyrics(completed);
    }
    private void markLyricsPending(JSONObject completed){
        put(completed,"lyricsPending",completed.optString("mime").startsWith("audio/")&&settings().optBoolean("automaticLyrics",true));
    }
    /** Recover only a durable handoff left by a newly completed download, never backfill old files. */
    public void recoverLyricsDownloads(){new DownloadJobs(context).ensureLegacy();String after="";java.util.List<com.slasher.app.data.DownloadRow> page;do{page=com.slasher.app.data.DeviceDatabase.open(context).deviceDao().pendingLyricsAfter(after,200);for(com.slasher.app.data.DownloadRow row:page){after=row.id;queueLyrics(Jsons.object(row.payload));}}while(page.size()==200);}
    private void queueLyrics(JSONObject completed){
        if(completed==null||!completed.optBoolean("lyricsPending"))return;
        final String id=completed.optString("id"),attempt=completed.optString("attempt"),key=id+":"+attempt;
        if(!LYRICS_ENQUEUED.add(key))return;
        try{LYRICS_QUEUE.execute(()->{
            try{
                boolean accepted=!settings().optBoolean("automaticLyrics",true)||LyricsRepository.scheduleForDownload(context,completed).optBoolean("ok");
                if(accepted)synchronized(LOCK){JSONArray rows=jobRecords(id);JSONObject current=find(rows,id);if(current!=null&&attempt.equals(current.optString("attempt"))&&"completed".equals(current.optString("status"))&&current.optBoolean("lyricsPending")){put(current,"lyricsPending",false);persist(rows);}}
            }catch(RuntimeException unavailable){/* The durable flag permits retry after process restart. */}
            finally{LYRICS_ENQUEUED.remove(key);}
        });}catch(RuntimeException unavailable){LYRICS_ENQUEUED.remove(key);}
    }
    private void removeTransfers(JSONObject row){NetworkJobService.cancelAttempt(row.optString("id"),row.optString("attempt"));put(row,"downloadEngine","android");long video=row.optLong("downloadId"),audio=row.optLong("audioDownloadId");if(video>0)manager.remove(video);if(audio>0)manager.remove(audio);put(row,"downloadId",0);put(row,"audioDownloadId",0);}
    private void discardSources(JSONObject row){try{new DownloadJobs(context).discardStaging(row);}catch(java.io.IOException uncertainOwnership){/* Preserve any file that no longer proves ownership. */}}
    public void cancel(String id){new DownloadJobs(context).command(id,"cancel");}
    public void retry(String id){new DownloadJobs(context).command(id,"restart");}
    public void delete(String id,boolean deleteFile){synchronized(LOCK){DownloadJobs jobs=new DownloadJobs(context);jobs.requireOwn(id);JSONObject row=find(jobRecords(id),id);if(row==null)throw new IllegalStateException("Download indisponível.");if(converted(row)||!terminal(row.optString("status"))||deleteFile)removeTransfers(row);if(deleteFile)deletePublishedFile(row);discardSources(row);jobs.removeRecord(id);refreshAndSchedule();}}
    private void deletePublishedFile(JSONObject row){
        String raw=row.optString("uri");if(raw.isEmpty()||raw.startsWith("content://"+context.getPackageName()+".files/")){File file=outputFile(row);if(file.isFile()&&!file.delete())throw new IllegalStateException("Não foi possível excluir o arquivo.");return;}
        Uri uri=Uri.parse(raw);com.slasher.app.data.MediaFileRow indexed=com.slasher.app.data.DeviceDatabase.open(context).deviceDao().mediaByUri(raw);
        if(indexed==null||!indexed.owned||!indexed.trackKey.equals(row.optString("trackKey")))throw new IllegalStateException("Este arquivo precisa ser removido pelo aplicativo que o criou.");
        try{if(android.provider.DocumentsContract.isDocumentUri(context,uri)){if(!android.provider.DocumentsContract.deleteDocument(context.getContentResolver(),uri))throw new java.io.IOException();}else if("media".equals(uri.getAuthority())){if(context.getContentResolver().delete(uri,null,null)==0)throw new java.io.IOException();}else throw new java.io.IOException();new MediaFileStore(context).unavailable(uri);}catch(Exception failure){throw new IllegalStateException("Não foi possível excluir a cópia escolhida. Autorize a pasta e tente novamente.",failure);}
    }
    private File outputFile(JSONObject row){return new File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),row.optString("fileName"));}
    private File sourceFile(JSONObject row){return new File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),row.optString("sourceFileName",row.optString("fileName")));}
    private File audioFile(JSONObject row){return new File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),row.optString("audioSourceFileName"));}
    private File partialFile(JSONObject row){File output=outputFile(row);return new File(output.getParentFile(),"."+output.getName()+"."+row.optString("attempt","legacy")+".part");}
    private JSONObject find(JSONArray rows,String id){for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row!=null&&id.equals(row.optString("id")))return row;}return null;}
    public boolean hasPendingConversions(){new DownloadJobs(context).ensureLegacy();return com.slasher.app.data.DeviceDatabase.open(context).deviceDao().nextConversionJob()!=null;}

    private static boolean networkManaged(JSONObject row){String engine=row.optString("downloadEngine");return "probe".equals(engine)||"parallel".equals(engine)||"resume".equals(engine);}
    public boolean hasPendingNetwork(){new DownloadJobs(context).ensureLegacy();return com.slasher.app.data.DeviceDatabase.open(context).deviceDao().nextNetworkJob()!=null;}
    private boolean networkAllowed(){
        ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);if(cm==null)return false;
        NetworkCapabilities capabilities=cm.getNetworkCapabilities(cm.getActiveNetwork());
        android.net.NetworkInfo info=cm.getActiveNetworkInfo();
        return capabilities!=null&&info!=null&&!info.isRoaming()&&!(cm.isActiveNetworkMetered()&&cm.getRestrictBackgroundStatus()==ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED)&&capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&(!settings().optBoolean("wifiOnly")||(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)&&!cm.isActiveNetworkMetered()));
    }
    private static final class NetworkPausedException extends java.io.IOException {}
    private File networkFile(JSONObject row,boolean audio){File output=outputFile(row);return new File(output.getParentFile(),"."+row.optString("id")+"."+row.optString("attempt")+(audio?".net-audio":".net-video"));}
    private static void cleanNetworkFile(File file){file.delete();new File(file.getPath()+".assemble").delete();for(int i=0;i<RangeDownloader.CONNECTIONS;i++)new File(file.getPath()+".range-"+i).delete();}
    private JSONObject currentNetwork(JSONArray rows,String id,String attempt){JSONObject row=find(rows,id);return row!=null&&attempt.equals(row.optString("attempt"))&&networkManaged(row)&&!terminal(row.optString("status"))&&!processing(row)&&!row.optBoolean("userPaused")?row:null;}

    /** One durable transfer at a time, up to four sockets, outside the database/repository lock. */
    public void processNetworkTransfers(java.util.concurrent.atomic.AtomicBoolean stopped)throws InterruptedException {
        while(!Thread.currentThread().isInterrupted()){
            new DownloadJobs(context).ensureLegacy();com.slasher.app.data.DownloadRow next=com.slasher.app.data.DeviceDatabase.open(context).deviceDao().nextNetworkJob();JSONObject task=next==null?null:Jsons.object(next.payload);
            if(task==null)return;final String id=task.optString("id"),attempt=task.optString("attempt");final JSONObject chosen=task;File video=networkFile(task,false),audio=networkFile(task,true);JSONObject lyricsCompleted=null;NetworkJobService.registerAttempt(id,attempt);
            try{
                if(!networkAllowed())throw new NetworkPausedException();
                if(task.optBoolean("needsSourceResolve"))task=resolvePendingSource(task);
                synchronized(LOCK){JSONArray rows=jobRecords(id);JSONObject row=currentNetwork(rows,id,attempt);if(row==null)throw new java.util.concurrent.CancellationException();put(row,"downloadEngine","resume");put(row,"status","running");put(row,"reason","");row.remove("_rateAt");row.remove("_rateBytes");put(row,"rateBytesPerSecond",0);put(row,"etaSeconds",JSONObject.NULL);persist(rows);}
                DownloadJobs jobs=new DownloadJobs(context);com.slasher.app.data.DownloadRow owner=com.slasher.app.data.DeviceDatabase.open(context).deviceDao().job(id);
                String key=task.optString("trackKey");if(key.isEmpty())key="download:"+id;String format=task.optString("formatId");if(format.isEmpty())format=task.optString("conversion","original")+":"+task.optString("formatMime")+":"+task.optString("qualityHeight")+":"+task.optString("fps");
                TransferPolicy policy=new TransferPolicy();java.util.Map<String,String> headers=java.util.Collections.singletonMap("User-Agent",MediaResolver.userAgent());
                ResumeTransfer.Spec videoSpec=new ResumeTransfer.Spec(key,format,task.optString("url"),headers).networkPolicy(policy).refreshWith(()->refreshSource(id,attempt,false));
                ResumeTransfer.Result videoResult=RangeDownloader.resume(videoSpec,video,jobs.checkpointOwned(owner,"video"),(done,total)->networkProgress(id,attempt,done,paired(chosen)?-1:total));
                ResumeTransfer.Result audioResult=null;if(paired(task)){ResumeTransfer.Spec audioSpec=new ResumeTransfer.Spec(key,format+":audio",task.optString("audioUrl"),headers).networkPolicy(policy).refreshWith(()->refreshSource(id,attempt,true));audioResult=RangeDownloader.resume(audioSpec,audio,jobs.checkpointOwned(owner,"audio"),(done,total)->networkProgress(id,attempt,videoResult.completedBytes+done,videoResult.contentLength+total));}
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();long total=videoResult.completedBytes+(audioResult==null?0:audioResult.completedBytes);
                synchronized(LOCK){JSONArray rows=jobRecords(id);JSONObject row=currentNetwork(rows,id,attempt);if(row==null)throw new java.util.concurrent.CancellationException();put(row,"canResume",videoResult.resumable&&(audioResult==null||audioResult.resumable));put(row,"downloaded",total);put(row,"total",total);
                    if(converted(row)){put(row,"sourceFileName",video.getName());put(row,"sourceReady",true);if(paired(row)){put(row,"audioSourceFileName",audio.getName());put(row,"audioReady",true);}beginProcessing(row);}
                    else prepareExport(row,video);
                    persist(rows);
                }if(!converted(task)){ConversionJobService.schedule(context);exportReady(id,attempt);}queueLyrics(lyricsCompleted);refreshAndSchedule();
            }catch(NetworkPausedException|ResumeTransfer.NetworkPausedException paused){pauseNetwork(id,attempt);return;}
            catch(InterruptedException interrupted){if(clearUserCancellation(id,attempt,stopped))continue;markNetworkInterrupted(id,attempt);throw interrupted;}
            catch(java.util.concurrent.CancellationException canceled){if(Thread.currentThread().isInterrupted()&&!clearUserCancellation(id,attempt,stopped))throw new InterruptedException();}
            catch(Exception failure){if(Thread.currentThread().isInterrupted()){if(clearUserCancellation(id,attempt,stopped))continue;markNetworkInterrupted(id,attempt);throw new InterruptedException();}if(!networkAllowed()){pauseNetwork(id,attempt);return;}synchronized(LOCK){JSONArray rows=jobRecords(id);JSONObject row=currentNetwork(rows,id,attempt);if(row!=null){put(row,"status","failed");put(row,"reason","A transferência foi interrompida. Os bytes confirmados foram preservados; retome ou reinicie o download.");persist(rows);}}}
            finally{NetworkJobService.unregisterAttempt(id,attempt);}
        }throw new InterruptedException();
    }
    private JSONObject resolvePendingSource(JSONObject intent)throws Exception{
        String id=intent.optString("id"),attempt=intent.optString("attempt"),page=OnlineTrack.canonicalUri(intent.optString("sourcePage"));
        JSONObject selected=OfflineSourcePolicy.choose(sourceResolver.resolve(page));String address=checkedUrl(selected.optString("url"));
        synchronized(LOCK){com.slasher.app.data.DownloadRow saved=com.slasher.app.data.DeviceDatabase.open(context).deviceDao().job(id);if(saved==null||!attempt.equals(saved.attemptId))throw new java.util.concurrent.CancellationException();JSONObject row=Jsons.object(saved.payload);if(row.optBoolean("userPaused")||terminal(row.optString("status")))throw new java.util.concurrent.CancellationException();
            if("mp3".equals(selected.optString("conversion")))put(row,"conversion","mp3");else row.remove("conversion");put(row,"url",address);put(row,"formatId",selected.optString("id"));put(row,"formatLabel",selected.optString("label"));put(row,"formatMime",selected.optString("sourceMime",selected.optString("mime")));put(row,"mime","audio/mpeg");put(row,"needsSourceResolve",false);
            for(String field:new String[]{"sourceMime","sourceExtension","sourceBitrate","bitrate","artworkUrl"})if(selected.has(field))put(row,field,selected.opt(field));persist(new JSONArray().put(row));return object(row.toString());
        }
    }
    private final class TransferPolicy implements ResumeTransfer.NetworkPolicy {private volatile long checkedAt;private volatile boolean allowed;@Override public boolean allowed(){long now=System.nanoTime();if(now-checkedAt>100_000_000L)synchronized(this){if(now-checkedAt>100_000_000L){allowed=networkAllowed();checkedAt=now;}}return allowed;}}
    private void pauseNetwork(String id,String attempt){synchronized(LOCK){JSONArray rows=jobRecords(id);JSONObject row=currentNetwork(rows,id,attempt);if(row!=null){put(row,"status","paused");put(row,"reason",settings().optBoolean("wifiOnly")?"Aguardando Wi-Fi.":"Aguardando conexão permitida.");persist(rows);}}}
    private String refreshSource(String id,String attempt,boolean audio)throws java.io.IOException {
        JSONObject selected;synchronized(LOCK){selected=currentNetwork(jobRecords(id),id,attempt);if(selected==null)throw new java.io.InterruptedIOException("Esta tentativa terminou.");selected=object(selected.toString());}
        String page=selected.optString("sourcePage"),formatId=selected.optString("formatId");if(page.isEmpty()||formatId.isEmpty())throw new java.io.IOException("Analise novamente o link original para atualizar esta origem.");
        try{JSONObject resolved=MediaResolver.resolve(page);JSONArray choices=resolved.optJSONArray("formats");if(choices==null)throw new java.io.IOException("Origem indisponível.");for(int i=0;i<choices.length();i++){JSONObject candidate=choices.optJSONObject(i);if(candidate==null||!formatId.equals(candidate.optString("id")))continue;if(!selected.optString("conversion").equals(candidate.optString("conversion"))||!selected.optString("formatMime").equals(candidate.optString("sourceMime",candidate.optString("mime")))||selected.optInt("qualityHeight")!=candidate.optInt("qualityHeight")||selected.optInt("fps")!=candidate.optInt("fps"))throw new java.io.IOException("O formato mudou. Escolha a qualidade novamente.");String url=checkedUrl(candidate.optString(audio?"audioUrl":"url"));synchronized(LOCK){JSONArray rows=jobRecords(id);JSONObject row=currentNetwork(rows,id,attempt);if(row==null)throw new java.io.InterruptedIOException("Esta tentativa terminou.");put(row,audio?"audioUrl":"url",url);persist(rows);}return url;}throw new java.io.IOException("O formato anterior não está mais disponível.");}catch(java.io.IOException error){throw error;}catch(Exception error){throw new java.io.IOException("Não foi possível atualizar o link original.",error);}
    }
    private boolean clearUserCancellation(String id,String attempt,java.util.concurrent.atomic.AtomicBoolean stopped){if(stopped.get())return false;synchronized(LOCK){if(currentNetwork(jobRecords(id),id,attempt)!=null)return false;Thread.interrupted();return true;}}
    private void markNetworkInterrupted(String id,String attempt){synchronized(LOCK){JSONArray rows=jobRecords(id);JSONObject row=currentNetwork(rows,id,attempt);if(row!=null){put(row,"downloadEngine","resume");put(row,"status","paused");put(row,"reason","Transferência pausada; os bytes confirmados foram preservados.");persist(rows);}}}
    private void networkProgress(String id,String attempt,long done,long total)throws java.io.IOException {
        if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException("Transferência interrompida.");
        if(!networkAllowed())throw new NetworkPausedException();
        synchronized(LOCK){if(!new DownloadJobs(context).progress(id,attempt,done,total))throw new java.util.concurrent.CancellationException();}
    }
    /** Called by the OS job, never holding the repository lock while encoding or muxing. */
    public void processConversions() throws InterruptedException {
        CONVERSIONS.lockInterruptibly();try{processConversionsLocked();}finally{CONVERSIONS.unlock();}
    }
    private void processConversionsLocked() throws InterruptedException {
        while(!Thread.currentThread().isInterrupted()){
            new DownloadJobs(context).ensureLegacy();com.slasher.app.data.DownloadRow next=com.slasher.app.data.DeviceDatabase.open(context).deviceDao().nextConversionJob();JSONObject task=next==null?null:Jsons.object(next.payload);
            if(task==null)return;
            final String id=task.optString("id"),attempt=task.optString("attempt"),state=workState(task);
            if("exporting".equals(task.optString("status"))){exportReady(id,attempt);continue;}
            final boolean mp4=paired(task);
            File input=sourceFile(task),audio=mp4?audioFile(task):null,output=outputFile(task),partial=partialFile(task);
            JSONObject lyricsCompleted=null;boolean exportPrepared=false;
            try{
                if(!input.isFile()||input.length()==0||(mp4&&(!audio.isFile()||audio.length()==0)))throw new java.io.IOException("Uma faixa de origem não está disponível. Baixe novamente o link.");
                long sourceBytes=input.length()+(mp4?audio.length():0);
                if(new StatFs(input.getParent()).getAvailableBytes()<Math.max(8L*1024*1024,mp4?sourceBytes+8L*1024*1024:sourceBytes*2))throw new java.io.IOException("Espaço insuficiente para criar o arquivo. Libere espaço e tente novamente.");
                partial.delete();new File(output.getPath()+".part").delete();final int[] previous={-1};
                Mp3Converter.Progress progress=percentage->{
                    if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
                    synchronized(LOCK){JSONArray rows=jobRecords(id);JSONObject row=find(rows,id);if(row==null||!attempt.equals(row.optString("attempt"))||!state.equals(row.optString("status")))throw new java.util.concurrent.CancellationException();int value=Math.max(0,Math.min(99,percentage));if(value>=previous[0]+2){put(row,"conversionProgress",value);if(mp4)put(row,"mergeProgress",value);persist(rows);previous[0]=value;}}
                };
                if(mp4)Mp4Muxer.mux(input,audio,partial,percentage->progress.onProgress(percentage));else{
                    Mp3Converter.convert(context,input,partial,progress);
                    ArtworkStore.prepareDownload(context,task,partial,SlasherFileProvider.uriFor(context,output),()->{if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();synchronized(LOCK){JSONObject current=find(jobRecords(id),id);if(current==null||!attempt.equals(current.optString("attempt"))||!state.equals(current.optString("status")))throw new java.util.concurrent.CancellationException();}});
                }
                synchronized(LOCK){
                    JSONArray rows=jobRecords(id);JSONObject row=find(rows,id);if(row==null||!attempt.equals(row.optString("attempt"))||!state.equals(row.optString("status")))throw new java.util.concurrent.CancellationException();
                    if(partial.length()==0)throw new java.io.IOException("O arquivo convertido ficou vazio.");put(row,"mime",mp4?"video/mp4":"audio/mpeg");put(row,"conversionProgress",100);if(mp4)put(row,"mergeProgress",100);prepareExport(row,partial);persist(rows);
                }
                exportPrepared=true;exportReady(id,attempt);
                queueLyrics(lyricsCompleted);
            }catch(java.util.concurrent.CancellationException exception){if(!exportPrepared)partial.delete();if(Thread.currentThread().isInterrupted())throw new InterruptedException();}
            catch(InterruptedException exception){if(!exportPrepared)partial.delete();throw exception;}
            catch(Exception exception){if(!exportPrepared)partial.delete();if(Thread.currentThread().isInterrupted())throw new InterruptedException();synchronized(LOCK){JSONArray rows=jobRecords(id);JSONObject row=find(rows,id);if(row!=null&&attempt.equals(row.optString("attempt"))&&state.equals(row.optString("status"))){put(row,"status","failed");put(row,"reason",(mp4?"Falha ao preparar MP4: ":"Falha ao converter MP3: ")+(exception.getMessage()==null?"formato não suportado neste aparelho.":exception.getMessage()));persist(rows);}}}
        }
        throw new InterruptedException();
    }
    private void prepareExport(JSONObject row,File stage)throws java.io.IOException {try(java.io.RandomAccessFile file=new java.io.RandomAccessFile(stage,"rw")){file.getFD().sync();}put(row,"exportStageName",stage.getName());put(row,"exportStageIdentity",ResumeCheckpoint.identity(stage));put(row,"exportSha256",ResumeCheckpoint.hash(stage,0,stage.length()));put(row,"exportBytes",stage.length());put(row,"status","exporting");put(row,"exportFailed",false);put(row,"exportProgress",0);put(row,"reason","");}
    private File exportStage(JSONObject row)throws java.io.IOException {String name=row.optString("exportStageName"),attempt=row.optString("attempt");if(!name.startsWith(".")||name.contains("/")||name.contains("\\")||attempt.isEmpty()||!name.contains(attempt))throw new java.io.IOException("O arquivo de preparo não pertence a esta tentativa.");File parent=context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),stage=new File(parent,name);if(java.nio.file.Files.isSymbolicLink(stage.toPath())||!stage.getCanonicalFile().getParentFile().equals(parent.getCanonicalFile()))throw new java.io.IOException("Pasta temporária inválida.");return stage;}
    private void exportReady(String id,String attempt)throws InterruptedException {
        EXPORTS.lockInterruptibly();try{JSONObject task;synchronized(LOCK){task=find(jobRecords(id),id);if(task==null||!attempt.equals(task.optString("attempt"))||!"exporting".equals(task.optString("status"))||task.optBoolean("exportFailed"))return;task=object(task.toString());}
            try{File stage=exportStage(task);long length=task.optLong("exportBytes");String hash=task.optString("exportSha256");if(!stage.isFile()||stage.length()!=length||!task.optString("exportStageIdentity").equals(ResumeCheckpoint.identity(stage))||!hash.equals(ResumeCheckpoint.hash(stage,0,length)))throw new java.io.IOException("O arquivo concluído mudou. Ele foi preservado; escolha outra cópia.");
                OutputStorage storage=new OutputStorage(context,(uri,done,total)->{if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException("Salvamento interrompido.");synchronized(LOCK){com.slasher.app.data.DeviceDao dao=com.slasher.app.data.DeviceDatabase.open(context).deviceDao();com.slasher.app.data.DownloadRow current=dao.job(id);if(current==null||!attempt.equals(current.attemptId)||!current.state.equals("exporting"))throw new java.io.InterruptedIOException("Esta tentativa terminou.");JSONObject payload=Jsons.object(current.payload);int value=total>0?(int)Math.min(99,done*100/total):0;if(value-payload.optInt("exportProgress")>=2){put(payload,"exportProgress",value);put(payload,"_revision",payload.optLong("_revision")+1);dao.putJob(DownloadJobs.row(payload));}}});
                OutputStorage.PublishedMedia media=storage.publish(stage,task.optString("trackKey"),task.optBoolean("forceLocalOutput")?storage.localDestination(task.optString("fileName"),task.optString("mime")):storage.destination(task.optString("fileName"),task.optString("mime")));JSONObject completed;
                synchronized(LOCK){JSONArray rows=jobRecords(id);JSONObject row=find(rows,id);if(row==null||!attempt.equals(row.optString("attempt"))||!"exporting".equals(row.optString("status")))return;put(row,"trackKey",media.trackKey);put(row,"uri",media.uri.toString());put(row,"outputSize",media.bytes);put(row,"availableOffline",media.availableOffline);put(row,"availability",media.availability);put(row,"status","completed");put(row,"exportProgress",100);put(row,"exportFailed",false);put(row,"reason","");markLyricsPending(row);persist(rows);completed=object(row.toString());}
                rememberCompleted(completed);
                ArtworkStore.remember(context,media.uri,completed.optString("mediaTitle",completed.optString("title")),completed.optString("artist"),completed.optString("artworkUrl"));queueLyrics(completed);ConversionJobService.notifyCompleted(context,completed.optString("title"),id,completed.optString("mime").startsWith("audio/")?"MP3":"MP4");
                // New stages are disposable only after a verified public/document copy and durable completion.
                releaseCompletedInputs(completed);
                if(stage.isFile()&&hash.equals(ResumeCheckpoint.hash(stage,0,stage.length())))stage.delete();
            }catch(Exception failure){if(Thread.currentThread().isInterrupted())throw new InterruptedException();synchronized(LOCK){JSONArray rows=jobRecords(id);JSONObject row=find(rows,id);if(row!=null&&attempt.equals(row.optString("attempt"))&&"exporting".equals(row.optString("status"))){put(row,"exportFailed",true);put(row,"reason","Não foi possível salvar na pasta escolhida. O arquivo concluído está preservado; escolha uma pasta e tente salvar novamente.");persist(rows);}}}
        }finally{EXPORTS.unlock();}
    }
    private void rememberCompleted(JSONObject row){
        String owner=row.optString("ownerScope");
        if(!owner.matches("(?:google|slasher)_[0-9a-f]{64}"))return;
        try{
            String link=RecoveryMedia.source(row.optString("sourcePage"));
            if(link.isEmpty()&&row.optString("conversion").isEmpty())link=RecoveryMedia.source(row.optString("url"));
            new RecoveryMedia(context,owner).remember(Jsons.of("sha256",row.optString("exportSha256"),
                    "trackKey",row.optString("trackKey"),"sourcePage",link,"mime",row.optString("mime"),
                    "title",row.optString("mediaTitle",row.optString("title")),"size",row.optLong("outputSize")),null);
        }catch(RuntimeException ignored){/* Device publication remains complete if account metadata is unavailable. */}
    }
    void recoverCompletedReferences(String scope){
        if(!scope.matches("(?:google|slasher)_[0-9a-f]{64}"))return;
        com.slasher.app.data.DeviceDao dao=com.slasher.app.data.DeviceDatabase.open(context).deviceDao();
        for(int offset=0;scope.equals(AccountStore.scope(context));offset+=200){
            java.util.List<com.slasher.app.data.DownloadRow> rows=dao.completedJobs(offset,200);
            for(com.slasher.app.data.DownloadRow row:rows){
                if(scope.equals(row.ownerScope))rememberCompleted(Jsons.object(row.payload));
            }
            if(rows.size()<200)break;
        }
    }
    private void releaseCompletedInputs(JSONObject completed){
        if(completed.optBoolean("legacy"))return;
        com.slasher.app.data.DownloadRow row=com.slasher.app.data.DeviceDatabase.open(context).deviceDao().job(completed.optString("id"));if(row==null||!"completed".equals(row.state)||!row.attemptId.equals(completed.optString("attempt")))return;
        DownloadJobs jobs=new DownloadJobs(context);for(String part:new String[]{"video","audio"})try{JSONObject checkpoint=Jsons.object(row.payload).optJSONObject(part.equals("video")?"checkpointVideo":"checkpointAudio");if(checkpoint!=null)jobs.checkpointOwned(row,part).cancel(new File(checkpoint.optString("path")));}catch(java.io.IOException uncertainOwnership){/* Keep bytes whose recorded ownership cannot be proved. */}
    }
    public void retryExport(String id){new DownloadJobs(context).requireOwn(id);synchronized(LOCK){JSONArray rows=jobRecords(id);JSONObject row=find(rows,id);if(row!=null&&"exporting".equals(row.optString("status"))){put(row,"exportFailed",false);put(row,"reason","");persist(rows);}}ConversionJobService.schedule(context);}
    public void retryExports(){String scope=AccountStore.scope(context);new DownloadJobs(context).ensureLegacy();String after="";java.util.List<com.slasher.app.data.DownloadRow> page;do{synchronized(LOCK){page=com.slasher.app.data.DeviceDatabase.open(context).deviceDao().failedExportsAfter(scope,after,200);JSONArray updates=new JSONArray();for(com.slasher.app.data.DownloadRow saved:page){after=saved.id;JSONObject row=Jsons.object(saved.payload);put(row,"exportFailed",false);put(row,"reason","");updates.put(row);}persist(updates);}}while(page.size()==200);ConversionJobService.schedule(context);}
    public void addImport(Uri uri){
        synchronized(LOCK){JSONArray rows=array(prefs.getString("imports","[]"));for(int i=0;i<rows.length();i++)if(uri.toString().equals(rows.optString(i)))return;rows.put(uri.toString());prefs.edit().putString("imports",rows.toString()).apply();}
    }
    private void addLibraryItem(JSONArray out,HashSet<String> seen,String id,String title,Uri uri,String mime,long size,long added){
        if(uri==null||!seen.add(uri.toString()))return;JSONObject r=new JSONObject();put(r,"id",id);put(r,"title",title);put(r,"uri",uri.toString());put(r,"mime",mime==null?"application/octet-stream":mime);put(r,"size",size);put(r,"addedAt",added);put(r,"local",MediaFileStore.provenLocalUri(context,uri));out.put(r);
    }
    private boolean permission(String permission){return context.checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED;}
    private JSONArray library(){
        JSONArray out=new JSONArray();HashSet<String> seen=new HashSet<>();
        new DownloadJobs(context).ensureLegacy();com.slasher.app.data.DeviceDao dao=com.slasher.app.data.DeviceDatabase.open(context).deviceDao();JSONArray downloads=new JSONArray();for(com.slasher.app.data.DownloadRow row:dao.completedJobs(0,200))downloads.put(Jsons.object(row.payload));HashSet<String> trackedFiles=new HashSet<>();
        for(int i=downloads.length()-1;i>=0;i--){JSONObject r=downloads.optJSONObject(i);if(r==null)continue;trackedFiles.add(r.optString("fileName"));trackedFiles.add(r.optString("sourceFileName"));trackedFiles.add(r.optString("audioSourceFileName"));if(!"completed".equals(r.optString("status")))continue;Uri published=null;long size=r.optLong("outputSize");String raw=r.optString("uri");if(!raw.isEmpty())try(android.os.ParcelFileDescriptor fd=context.getContentResolver().openFileDescriptor(Uri.parse(raw),"r")){if(fd!=null)published=Uri.parse(raw);}catch(Exception unavailable){}if(published==null&&raw.isEmpty()){File f=outputFile(r);if(f.isFile()&&f.length()>0){published=SlasherFileProvider.uriFor(context,f);size=f.length();}}if(published!=null){int before=out.length();addLibraryItem(out,seen,r.optString("id"),r.optString("title"),published,r.optString("mime"),size,r.optLong("createdAt"));if(out.length()>before){JSONObject item=out.optJSONObject(before);if(!DownloadedAudio.source(r).isEmpty())put(item,"sourcePage",DownloadedAudio.source(r));put(item,"availableOffline",r.optBoolean("availableOffline",MediaFileStore.provenLocalUri(context,published)));}}}
        File dir=context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);File[] files=dir==null?null:dir.listFiles();
        if(files!=null)for(File f:files){if(out.length()>=200)break;if(!f.isFile()||f.getName().startsWith(".")||trackedFiles.contains(f.getName())||dao.unfinishedFileMarker("\"fileName\":"+JSONObject.quote(f.getName()))>0)continue;String mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension(f.getName()));if(mime!=null&&(mime.startsWith("audio/")||mime.startsWith("video/")))addLibraryItem(out,seen,"file:"+f.getName(),f.getName(),SlasherFileProvider.uriFor(context,f),mime,f.length(),f.lastModified());}
        JSONArray imported=array(prefs.getString("imports","[]"));
        for(int i=imported.length()-1;i>=0;i--){Uri uri=Uri.parse(imported.optString(i));try(Cursor c=context.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){if(c!=null&&c.moveToFirst())addLibraryItem(out,seen,"import:"+i,c.getString(0),uri,context.getContentResolver().getType(uri),c.isNull(1)?-1:c.getLong(1),0);}catch(Exception ignored){}}
        boolean old=Build.VERSION.SDK_INT<33&&permission(Manifest.permission.READ_EXTERNAL_STORAGE);
        boolean selectedVideo=Build.VERSION.SDK_INT>=34&&permission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED);
        if(old||permission(Manifest.permission.READ_MEDIA_VIDEO)||selectedVideo)scanMedia(out,seen,MediaStore.Video.Media.EXTERNAL_CONTENT_URI);
        if(old||permission(Manifest.permission.READ_MEDIA_AUDIO))scanMedia(out,seen,MediaStore.Audio.Media.EXTERNAL_CONTENT_URI);
        return out;
    }
    public JSONArray librarySnapshot(){synchronized(LOCK){return library();}}
    /** No network or MediaStore scan. Only a finished download can replace an online source. */
    public JSONObject downloadedAudio(String canonicalUri){
        synchronized(LOCK){
            if(!OnlineTrack.isOnlineUri(canonicalUri))return null;
            JSONObject published=new MediaFileStore(context).preferred(TrackKeys.canonical(Jsons.of("uri",canonicalUri)));if(published!=null&&published.optString("mime").startsWith("audio/"))return Jsons.put(published,"sourcePage",canonicalUri);
            File directory=context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            new DownloadJobs(context).ensureLegacy();JSONObject row=null;int offset=0;java.util.List<com.slasher.app.data.DownloadRow> page;String videoId=canonicalUri.substring(canonicalUri.length()-11);do{page=com.slasher.app.data.DeviceDatabase.open(context).deviceDao().legacyAudioCandidates(videoId,offset,200);JSONArray candidates=new JSONArray();for(int i=page.size()-1;i>=0;i--)candidates.put(Jsons.object(page.get(i).payload));row=DownloadedAudio.find(candidates,directory,canonicalUri);if(row!=null)break;offset+=page.size();}while(page.size()==200);
            if(row==null)return null;
            File file=DownloadedAudio.file(row,directory);if(file==null)return null;
            JSONObject result=new JSONObject();put(result,"uri",SlasherFileProvider.uriFor(context,file).toString());
            put(result,"sourcePage",canonicalUri);put(result,"mime",row.optString("mime"));
            put(result,"title",row.optString("mediaTitle",row.optString("title")));put(result,"artist",row.optString("artist"));
            return result;
        }
    }
    /** Explicit copy of a library file; neither its bytes nor logical collection identities are removed. */
    public JSONObject exportCopy(String raw){
        EXPORTS.lock();try{if(!authorizedUri(raw))throw new IllegalArgumentException("Escolha um arquivo da biblioteca.");Uri source=Uri.parse(raw);MediaFileStore files=new MediaFileStore(context);JSONObject metadata=files.index(source);String mime=context.getContentResolver().getType(source);if(mime==null||MediaFileFormat.extension(mime).isEmpty())throw new IllegalArgumentException("Escolha um formato de mídia compatível.");String name=source.getLastPathSegment();try(Cursor row=context.getContentResolver().query(source,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(row!=null&&row.moveToFirst())name=row.getString(0);}
            File stage=new File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),".export-copy-"+Jsons.digest(raw)+".part");try(java.io.InputStream in=context.getContentResolver().openInputStream(source);java.io.FileOutputStream out=new java.io.FileOutputStream(stage)){if(in==null)throw new java.io.IOException();byte[] buffer=new byte[65536];for(int n;(n=in.read(buffer))!=-1;){if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();out.write(buffer,0,n);}out.getFD().sync();}
            OutputStorage storage=new OutputStorage(context);OutputStorage.PublishedMedia published=storage.publish(stage,metadata.optString("trackKey"),storage.destination(name,mime));ArtworkStore.Metadata artwork=ArtworkStore.read(context,source);ArtworkStore.remember(context,published.uri,artwork.title,artwork.artist,metadata.optString("artworkUrl"));stage.delete();return Jsons.of("ok",true,"uri",published.uri.toString(),"trackKey",published.trackKey,"availableOffline",published.availableOffline);
        }catch(Exception failure){return Jsons.of("ok",false,"error",failure.getMessage()==null?"A cópia não pôde ser salva. O original foi preservado.":failure.getMessage());}finally{EXPORTS.unlock();}
    }
    private void scanMedia(JSONArray out,HashSet<String> seen,Uri base){
        String[] cols={MediaStore.MediaColumns._ID,MediaStore.MediaColumns.DISPLAY_NAME,MediaStore.MediaColumns.MIME_TYPE,MediaStore.MediaColumns.SIZE,MediaStore.MediaColumns.DATE_ADDED};
        try(Cursor c=context.getContentResolver().query(base,cols,null,null,MediaStore.MediaColumns.DATE_ADDED+" DESC")){int count=0;while(c!=null&&c.moveToNext()&&count++<500){long id=c.getLong(0);addLibraryItem(out,seen,"media:"+base.getPath()+":"+id,c.getString(1),ContentUris.withAppendedId(base,id),c.getString(2),c.getLong(3),c.getLong(4)*1000L);}}catch(Exception ignored){}
    }
    public boolean authorizedUri(String raw){
        if(raw==null||!"content".equals(Uri.parse(raw).getScheme()))return false;
        JSONArray rows=library();for(int i=0;i<rows.length();i++){JSONObject r=rows.optJSONObject(i);if(r!=null&&raw.equals(r.optString("uri")))return true;}return false;
    }
    public String mediaTitle(String uri){JSONArray rows=library();for(int i=0;i<rows.length();i++){JSONObject r=rows.optJSONObject(i);if(r!=null&&uri.equals(r.optString("uri")))return r.optString("title");}return "Mídia";}
    /** A bounded snapshot of actual library files, including the selected file. */
    public JSONObject playbackContext(String uri){
        synchronized(LOCK){
            JSONArray rows=library();JSONObject selected=null;
            for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row!=null&&uri.equals(row.optString("uri"))){selected=row;break;}}
            if(selected==null||uri.length()>4096||!"content".equals(Uri.parse(uri).getScheme()))throw new IllegalArgumentException("Este arquivo não está mais disponível. Atualize a biblioteca.");
            boolean audio=selected.optString("mime").startsWith("audio/"),knownKind=audio||selected.optString("mime").startsWith("video/");
            java.util.ArrayList<JSONObject> candidates=new java.util.ArrayList<>();int selectedIndex=0;
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.optJSONObject(i);if(row==null||!knownKind||!row.optString("mime").startsWith(audio?"audio/":"video/"))continue;
                String value=row.optString("uri");if(!"content".equals(Uri.parse(value).getScheme())||value.length()>4096)continue;
                JSONObject item=new JSONObject();put(item,"uri",value);String title=row.optString("title","Mídia");
                if(title.length()>300)title=title.substring(0,300);put(item,"title",title);put(item,"mime",row.optString("mime"));
                if(uri.equals(value))selectedIndex=candidates.size();candidates.add(item);
            }
            JSONArray queue=new JSONArray();int bytes=0,start=Math.max(0,Math.min(selectedIndex-20,candidates.size()-50));
            // Reserve the selected file before adding neighboring files to stay below Binder limits.
            JSONObject chosen=new JSONObject();put(chosen,"uri",uri);put(chosen,"title",selected.optString("title","Mídia"));put(chosen,"mime",selected.optString("mime"));
            if(chosen.optString("title").length()>300)put(chosen,"title",chosen.optString("title").substring(0,300));
            for(int i=start;i<candidates.size()&&queue.length()<49;i++){
                JSONObject item=candidates.get(i);if(uri.equals(item.optString("uri")))continue;
                int length=item.toString().length();if(bytes+length>90*1024)break;bytes+=length;queue.put(item);
            }
            // Put the selected item in the same relative place as the library snapshot.
            JSONArray ordered=new JSONArray();int before=Math.max(0,Math.min(selectedIndex-start,queue.length()));
            for(int i=0;i<=queue.length();i++){if(i==before)ordered.put(chosen);if(i<queue.length())ordered.put(queue.opt(i));}
            JSONObject result=new JSONObject();put(result,"title",chosen.optString("title"));put(result,"mime",chosen.optString("mime"));put(result,"queue",ordered);return result;
        }
    }
    public JSONObject state(String pendingUrl){
        synchronized(LOCK){refreshAndSchedule();String scope=AccountStore.scope(context);JSONObject s=new JSONObject();put(s,"accountScope",scope);put(s,"downloadsTotal",com.slasher.app.data.DeviceDatabase.open(context).deviceDao().jobCount(scope));put(s,"activeDownloadsTotal",com.slasher.app.data.DeviceDatabase.open(context).deviceDao().filteredJobCount(scope,"active"));put(s,"activeDownloads",new DownloadJobs(context).page("active",0,3).optJSONArray("items"));put(s,"appVersion",BuildConfig.VERSION_NAME);put(s,"downloads",new DownloadJobs(context).page(0,200).optJSONArray("items"));JSONArray local=library();put(s,"library",local);if(!"guest".equals(scope))put(s,"recoveryMedia",new RecoveryMedia(context,scope).missingFiles(local));put(s,"settings",settings());put(s,"outputDestination",new OutputStorage(context).state());put(s,"pendingUrl",pendingUrl==null?JSONObject.NULL:pendingUrl);JSONObject storage=new JSONObject();try{File dir=context.getExternalFilesDir(null);StatFs fs=new StatFs((dir==null?context.getFilesDir():dir).getPath());put(storage,"available",fs.getAvailableBytes());put(storage,"total",fs.getTotalBytes());}catch(Exception ignored){}put(s,"storage",storage);boolean allVideos=Build.VERSION.SDK_INT>=33?permission(Manifest.permission.READ_MEDIA_VIDEO):permission(Manifest.permission.READ_EXTERNAL_STORAGE);boolean selectedVideos=Build.VERSION.SDK_INT>=34&&permission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED);boolean audio=Build.VERSION.SDK_INT>=33?permission(Manifest.permission.READ_MEDIA_AUDIO):permission(Manifest.permission.READ_EXTERNAL_STORAGE);put(s,"mediaAccess",allVideos||selectedVideos||audio);put(s,"videoAccess",allVideos?"all":selectedVideos?"selected":"none");if(!scope.equals(AccountStore.scope(context))){put(s,"accountScope",AccountStore.scope(context));put(s,"downloads",new JSONArray());put(s,"activeDownloads",new JSONArray());put(s,"downloadsTotal",0);put(s,"activeDownloadsTotal",0);s.remove("recoveryMedia");}return s;}
    }
}
