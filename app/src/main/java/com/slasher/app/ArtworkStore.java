// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.webkit.WebResourceResponse;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import org.json.JSONObject;

/** One local artwork source for library, player and lock-screen. Metadata methods run off main. */
public final class ArtworkStore {
    private static final Object LOCK=new Object();
    private static final int MAX_IMAGE=4*1024*1024,MAX_COVER=2*1024*1024;
    public static final class Metadata {
        public String title="",artist="",album="",mime="";
        public int durationMs,width,height;
        public Bitmap artwork;
    }
    private ArtworkStore() { }
    private static SharedPreferences prefs(Context context){return context.getSharedPreferences("slasher_artwork_v1",Context.MODE_PRIVATE);}
    private static File folder(Context context){File dir=new File(context.getFilesDir(),"artwork");if(!dir.isDirectory())dir.mkdirs();return dir;}
    public static String key(Uri uri){try{byte[] digest=MessageDigest.getInstance("SHA-256").digest(uri.toString().getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder(64);for(byte b:digest)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();}catch(Exception impossible){throw new IllegalStateException(impossible);}}
    private static File file(Context context,String key){return new File(folder(context),key+".jpg");}
    private static JSONObject cached(Context context,String key){try{return new JSONObject(prefs(context).getString(key,"{}"));}catch(Exception ignored){return new JSONObject();}}
    public static boolean indexed(Context context,Uri uri){return cached(context,key(uri)).optBoolean("indexed");}
    public static boolean needsIndex(Context context,Uri uri){JSONObject value=cached(context,key(uri));long now=System.currentTimeMillis();if(!value.optBoolean("indexed"))return now>=value.optLong("indexRetryAt");return !file(context,key(uri)).isFile()&&!checkedArtworkUrl(value.optString("sourceArtwork")).isEmpty()&&now>=value.optLong("coverRetryAt");}

    public static Metadata read(Context context,Uri uri){
        Metadata result=new Metadata();if(uri==null||!"content".equals(uri.getScheme()))return result;
        String key=key(uri);JSONObject saved=cached(context,key);result.title=saved.optString("title");result.artist=saved.optString("artist");result.album=saved.optString("album");result.mime=saved.optString("mime");result.durationMs=saved.optInt("durationMs");
        boolean opened=false,embeddedCover=saved.optBoolean("embeddedCover");MediaMetadataRetriever reader=new MediaMetadataRetriever();
        try{
            reader.setDataSource(context,uri);opened=true;
            result.title=prefer(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),result.title,300);
            result.artist=prefer(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),result.artist,160);
            result.album=prefer(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),result.album,160);
            result.mime=prefer(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE),result.mime,100);
            result.durationMs=number(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            result.width=number(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));result.height=number(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            if(!Thread.currentThread().isInterrupted()){
                byte[] embedded=reader.getEmbeddedPicture();embeddedCover=false;if(embedded!=null&&embedded.length<=8*1024*1024){byte[] jpeg=jpeg(embedded);if(jpeg!=null){embeddedCover=true;storeImage(context,key,jpeg);result.artwork=decode(jpeg);}}
            }
        }catch(Exception ignored){}finally{try{reader.release();}catch(Exception ignored){}}
        if(result.artwork==null)try{File cover=file(context,key);if(cover.isFile()&&cover.length()<=MAX_COVER)try(InputStream in=new FileInputStream(cover)){result.artwork=decode(readLimited(in,MAX_COVER));}}catch(Exception ignored){}
        if(opened&&!Thread.currentThread().isInterrupted()){
            JSONObject value=saved;DownloadRepository.put(value,"uri",uri.toString());DownloadRepository.put(value,"title",result.title);DownloadRepository.put(value,"artist",result.artist);DownloadRepository.put(value,"album",result.album);DownloadRepository.put(value,"mime",result.mime);DownloadRepository.put(value,"durationMs",result.durationMs);DownloadRepository.put(value,"embeddedCover",embeddedCover);DownloadRepository.put(value,"indexed",true);save(context,key,value);
        }else if(!opened&&!Thread.currentThread().isInterrupted()){
            DownloadRepository.put(saved,"indexRetryAt",System.currentTimeMillis()+60_000);save(context,key,saved);
        }
        return result;
    }
    public static Bitmap load(Context context,Uri uri){return read(context,uri).artwork;}
    /** Online artwork/metadata only. Audio is streamed by MediaPlayer, never retrieved here. */
    public static Metadata readOnline(Context context,JSONObject track){
        Metadata result=new Metadata();if(track==null||!OnlineTrack.isOnlineUri(track.optString("uri")))return result;
        Uri uri=Uri.parse(track.optString("uri"));String key=key(uri);JSONObject saved=cached(context,key);
        result.title=prefer(track.optString("title"),saved.optString("title"),300);result.artist=prefer(track.optString("artist"),saved.optString("artist"),160);result.album=clean(track.optString("album"),160);result.mime="audio/*";result.durationMs=(int)Math.max(0,Math.min(Integer.MAX_VALUE,track.optLong("durationMs")));
        File cover=file(context,key);String source=OnlineTrack.artworkUrl(track.optString("artworkUrl"));
        if(!Thread.currentThread().isInterrupted()&&!source.isEmpty()&&(!cover.isFile()||!source.equals(saved.optString("sourceArtwork")))&&System.currentTimeMillis()>=saved.optLong("coverRetryAt")){
            try{byte[] image=fetch(source);if(image!=null){check();storeImage(context,key,image);DownloadRepository.put(saved,"sourceArtwork",source);DownloadRepository.put(saved,"coverRetryAt",0);}else DownloadRepository.put(saved,"coverRetryAt",System.currentTimeMillis()+60_000);}
            catch(CancellationException canceled){throw canceled;}catch(IOException unavailable){DownloadRepository.put(saved,"coverRetryAt",System.currentTimeMillis()+60_000);}
        }
        check();try{if(cover.isFile()&&cover.length()<=MAX_COVER)try(InputStream in=new FileInputStream(cover)){result.artwork=decode(readLimited(in,MAX_COVER));}}catch(IOException ignored){}
        for(String name:new String[]{"title","artist","album"})DownloadRepository.put(saved,name,"title".equals(name)?result.title:"artist".equals(name)?result.artist:result.album);
        DownloadRepository.put(saved,"uri",uri.toString());DownloadRepository.put(saved,"durationMs",result.durationMs);DownloadRepository.put(saved,"indexed",true);save(context,key,saved);return result;
    }
    /** Only cached values: safe for bounded bridge-state serialization, without file decoding. */
    public static void enrich(Context context,JSONObject row){
        String uri=row.optString("uri");if(!uri.startsWith("content://")&&!OnlineTrack.isOnlineUri(uri))return;
        String local=row.optString("localUri",row.optString("playbackUri"));
        if(row.optBoolean("downloaded")&&local.startsWith("content://"))uri=local;
        String key=key(Uri.parse(uri));JSONObject value=cached(context,key);
        for(String name:new String[]{"title","artist","album"})if(!value.optString(name).isEmpty())DownloadRepository.put(row,name,value.optString(name));
        if(value.optInt("durationMs")>0)DownloadRepository.put(row,"durationMs",value.optInt("durationMs"));
        if(file(context,key).isFile()||value.optBoolean("embeddedCover"))DownloadRepository.put(row,"artworkPath","https://slasher.local/artwork/"+key);
    }
    /** Register a local playlist lead for lazy extraction when its artwork is first displayed. */
    static void preparePlaylistCover(Context context,JSONObject row){
        if(!row.optString("artworkPath").isEmpty())return;
        String source=row.optString("localUri",row.optString("uri"));
        if(!source.startsWith("content://")||row.optBoolean("missing"))return;
        Uri uri=Uri.parse(source);
        String key=key(uri);
        synchronized(LOCK){
            JSONObject value=cached(context,key);
            if(value.optBoolean("indexed")||System.currentTimeMillis()<value.optLong("indexRetryAt"))return;
            if(!source.equals(value.optString("uri"))){
                Jsons.put(value,"uri",source);
                save(context,key,value);
            }
        }
        Jsons.put(row,"artworkPath","https://slasher.local/artwork/"+key);
    }
    /** Records associated source metadata without changing existing MP3 audio bytes. */
    public static void remember(Context context,Uri uri,String title,String artist,String artworkUrl){
        if(uri==null)return;String key=key(uri);JSONObject value=cached(context,key);
        if(value.optString("title").isEmpty())DownloadRepository.put(value,"title",clean(title,300));
        if(value.optString("artist").isEmpty())DownloadRepository.put(value,"artist",clean(artist,160));
        String url=checkedArtworkUrl(artworkUrl);if(!url.isEmpty())DownloadRepository.put(value,"sourceArtwork",url);save(context,key,value);
    }
    /** Called by conversion workers before atomic publication. Artwork failure never ruins audio. */
    public static void prepareDownload(Context context,JSONObject task,File mp3,Uri finalUri,Runnable guard)throws IOException{
        check();guard.run();String url=checkedArtworkUrl(task.optString("artworkUrl"));byte[] cover=null;
        if(!url.isEmpty())try{cover=fetch(url,guard);}catch(IOException unavailable){check();guard.run();}
        String title=task.optString("mediaTitle",task.optString("title")).replaceFirst("(?i)\\.mp3$","");String artist=task.optString("artist");
        check();guard.run();try{Mp3Tags.write(mp3,title,artist,cover,guard);}catch(IOException tagFailure){check();guard.run();}
        guard.run();remember(context,finalUri,title,artist,url);if(cover!=null)try{storeImage(context,key(finalUri),cover);}catch(IOException unavailable){check();guard.run();}
    }
    /** Background index may obtain a retained original-source cover for an untagged original MP3. */
    public static void index(Context context,Uri uri){
        read(context,uri);if(Thread.currentThread().isInterrupted())return;String key=key(uri);JSONObject data=cached(context,key);
        if(!file(context,key).isFile()&&System.currentTimeMillis()>=data.optLong("coverRetryAt")){
            String url=checkedArtworkUrl(data.optString("sourceArtwork"));
            if(!url.isEmpty())try{byte[] bytes=fetch(url);if(bytes!=null)storeImage(context,key,bytes);}catch(Exception ignored){}
            int failures=file(context,key).isFile()?0:Math.min(6,data.optInt("coverFailures")+1);DownloadRepository.put(data,"coverFailures",failures);DownloadRepository.put(data,"coverRetryAt",failures==0?0:System.currentTimeMillis()+Math.min(3_600_000L,60_000L*(1L<<(failures-1))));save(context,key,data);
        }
    }
    public static WebResourceResponse intercept(Context context,Uri uri){
        if(!"slasher.local".equals(uri.getHost())||uri.getPath()==null||!uri.getPath().startsWith("/artwork/"))return null;
        if(!"https".equals(uri.getScheme())||uri.getPort()!=-1||uri.getUserInfo()!=null||uri.getQuery()!=null||!uri.getPath().matches("/artwork/[a-f0-9]{64}"))return missing();
        File cover=file(context,uri.getPath().substring(9));
        if(!cover.isFile())try{
            String key=uri.getPath().substring(9);
            JSONObject value=cached(context,key);
            String source=value.optString("uri");
            boolean needsEmbedded=value.optBoolean("embeddedCover")||!value.optBoolean("indexed");
            if(needsEmbedded&&source.startsWith("content://")&&key(Uri.parse(source)).equals(key)
                    &&System.currentTimeMillis()>=value.optLong("indexRetryAt")){
                Metadata metadata=read(context,Uri.parse(source));
                if(metadata.artwork!=null)metadata.artwork.recycle();
            }
        }catch(Exception ignored){}
        try{if(!cover.isFile()||cover.length()>MAX_COVER)return missing();byte[] bytes;try(InputStream in=new FileInputStream(cover)){bytes=readLimited(in,MAX_COVER);}return new WebResourceResponse("image/jpeg",null,200,"OK",headers(),new ByteArrayInputStream(bytes));}catch(Exception ignored){return missing();}
    }
    private static java.util.Map<String,String> headers(){HashMap<String,String> h=new HashMap<>();h.put("Cache-Control","private, max-age=300");h.put("X-Content-Type-Options","nosniff");h.put("Access-Control-Allow-Origin","*");return h;}
    private static WebResourceResponse missing(){return new WebResourceResponse("text/plain","UTF-8",404,"Not Found",headers(),new ByteArrayInputStream(new byte[0]));}
    public static String checkedArtworkUrl(String raw){
        if(raw==null||raw.length()>4096||raw.chars().anyMatch(c->c<=32||c==127))return "";
        try{URI uri=new URI(raw);String host=uri.getHost();boolean fixture="http".equalsIgnoreCase(uri.getScheme())&&("127.0.0.1".equals(host)||"10.0.2.2".equals(host));
            if(host==null||uri.getRawUserInfo()!=null||uri.getPort() < -1||uri.getPort()>65535||!(fixture||"https".equalsIgnoreCase(uri.getScheme())))return "";return uri.toASCIIString();
        }catch(Exception invalid){return "";}
    }
    private static byte[] fetch(String raw)throws IOException{
        return fetch(raw,()->{});
    }
    private static byte[] fetch(String raw,Runnable guard)throws IOException{
        long deadline=System.nanoTime()+15_000_000_000L;
        String url=raw;for(int redirects=0;redirects<=3;redirects++){
            checkedFetch(guard,deadline);url=checkedArtworkUrl(url);if(url.isEmpty())return null;HttpURLConnection connection=(HttpURLConnection)new URL(url).openConnection();
            connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(5000);connection.setReadTimeout(5000);connection.setRequestProperty("Accept-Encoding","identity");connection.setRequestProperty("User-Agent",MediaResolver.userAgent());
            try{
                int status=connection.getResponseCode();checkedFetch(guard,deadline);if(status==301||status==302||status==303||status==307||status==308){String location=connection.getHeaderField("Location");if(location==null)return null;url=new URL(new URL(url),location).toExternalForm();continue;}
                String mime=connection.getContentType();mime=mime==null?"":mime.split(";",2)[0].trim().toLowerCase(Locale.ROOT);
                if(status!=200||!(mime.equals("image/jpeg")||mime.equals("image/png")||mime.equals("image/webp"))||connection.getContentLengthLong()>MAX_IMAGE)return null;
                try(InputStream in=connection.getInputStream()){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[16384];int count;while(true){checkedFetch(guard,deadline);count=in.read(buffer);checkedFetch(guard,deadline);if(count==-1)break;if(out.size()+count>MAX_IMAGE)throw new IOException("Capa muito grande.");out.write(buffer,0,count);}return jpeg(out.toByteArray());}
            }finally{connection.disconnect();}
        }return null;
    }
    private static void checkedFetch(Runnable guard,long deadline)throws IOException{check();guard.run();if(System.nanoTime()>deadline)throw new IOException("A capa demorou para responder.");}
    private static byte[] jpeg(byte[] input){
        Bitmap image=decode(input);if(image==null)return null;try{
            BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(input,0,input.length,bounds);
            if(input.length<=MAX_COVER&&"image/jpeg".equals(bounds.outMimeType)&&bounds.outWidth<=1024&&bounds.outHeight<=1024)return input;
            ByteArrayOutputStream output=new ByteArrayOutputStream();image.compress(Bitmap.CompressFormat.JPEG,90,output);return output.size()<=MAX_COVER?output.toByteArray():null;
        }finally{image.recycle();}
    }
    private static Bitmap decode(byte[] input){
        BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(input,0,input.length,options);
        if(options.outWidth<=0||options.outHeight<=0||options.outWidth>16384||options.outHeight>16384||(long)options.outWidth*options.outHeight>64L*1024*1024)return null;
        options.inSampleSize=1;while(options.outWidth/options.inSampleSize>1024||options.outHeight/options.inSampleSize>1024)options.inSampleSize*=2;options.inJustDecodeBounds=false;return BitmapFactory.decodeByteArray(input,0,input.length,options);
    }
    private static byte[] readLimited(InputStream in,int limit)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[16384];int count;while((count=in.read(buffer))!=-1){check();if(out.size()+count>limit)throw new IOException("Capa muito grande.");out.write(buffer,0,count);}return out.toByteArray();}
    private static void storeImage(Context context,String key,byte[] bytes)throws IOException{
        if(bytes==null||bytes.length>MAX_COVER)return;synchronized(LOCK){
            File destination=file(context,key),temp=new File(destination.getPath()+".tmp");try(FileOutputStream out=new FileOutputStream(temp)){out.write(bytes);out.getFD().sync();}catch(IOException failure){temp.delete();throw failure;}
            if(!temp.renameTo(destination)){temp.delete();throw new IOException("Não foi possível guardar a capa.");}
            File[] files=folder(context).listFiles((dir,name)->name.matches("[a-f0-9]{64}\\.jpg"));if(files!=null){long total=0;for(File f:files)total+=f.length();Arrays.sort(files,(a,b)->Long.compare(a.lastModified(),b.lastModified()));for(int i=0;i<files.length&&(files.length-i>256||total>64L*1024*1024);i++){long length=files[i].length();if(files[i].delete())total-=length;}}
        }
    }
    private static void save(Context context,String key,JSONObject value){synchronized(LOCK){SharedPreferences p=prefs(context);SharedPreferences.Editor edit=p.edit();if(p.getAll().size()>=600&&!p.contains(key))edit.clear();edit.putString(key,value.toString()).apply();}}
    private static String prefer(String value,String fallback,int length){String clean=clean(value,length);return clean.isEmpty()?fallback:clean;}
    private static String clean(String value,int maximum){if(value==null)return "";String s=value.replaceAll("[\\p{Cntrl}]"," ").trim();return s.codePointCount(0,s.length())>maximum?s.substring(0,s.offsetByCodePoints(0,maximum)):s;}
    private static int number(String value){try{return (int)Math.min(Integer.MAX_VALUE,Math.max(0,Long.parseLong(value)));}catch(Exception ignored){return 0;}}
    private static void check(){if(Thread.currentThread().isInterrupted())throw new CancellationException("Capa cancelada.");}
}
