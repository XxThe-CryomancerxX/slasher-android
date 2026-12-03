// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.graphics.BitmapFactory;
import android.net.Uri;
import android.webkit.WebResourceResponse;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** Serves bounded YouTube thumbnails through a native-only virtual origin. No page network access. */
final class SearchThumbnails {
    private static final int MAX_BYTES=256*1024;
    private final ConcurrentHashMap<String,String> registered=new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String,String> saved=new ConcurrentHashMap<>();
    private final Semaphore connections=new Semaphore(3);
    private long registeredGeneration=Long.MIN_VALUE;
    private final Map<String,Picture> cache=new LinkedHashMap<String,Picture>(20,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,Picture> entry){return size()>20;}
    };
    private static final class Picture {
        final byte[] bytes;final String mime;
        Picture(byte[] bytes,String mime){this.bytes=bytes;this.mime=mime;}
    }

    synchronized void register(JSONObject result,long generation){
        if(generation<registeredGeneration)return;
        registeredGeneration=generation;
        registered.clear();JSONArray items=result.optJSONArray("items");if(items==null)return;
        for(int i=0;i<Math.min(items.length(),MediaSearch.RESULT_LIMIT);i++){
            JSONObject item=items.optJSONObject(i);if(item==null)continue;
            try{
                String url=MediaSearch.checkedVideoUrl(item.optString("url"));
                String id=Uri.parse(url).getQueryParameter("v");
                String thumbnail=MediaSearch.checkedThumbnailUrl(item.optString("thumbnailUrl"));
                if(id!=null&&id.matches("[A-Za-z0-9_-]{11}")&&!thumbnail.isEmpty()){
                    registered.put(id,thumbnail);item.put("thumbnailPath","https://slasher.local/thumbnail/"+id);
                }
            }catch(Exception ignored){}
            item.remove("thumbnailUrl");
        }
    }

    /** Saved references retain their real cover when a new search replaces its transient registry. */
    synchronized void registerSaved(JSONArray tracks){
        if(tracks==null)return;
        for(int i=0;i<Math.min(1000,tracks.length());i++){
            JSONObject row=tracks.optJSONObject(i);if(row==null||!OnlineTrack.isOnlineUri(row.optString("uri")))continue;
            String id=row.optString("uri").substring(row.optString("uri").length()-11),url=MediaSearch.checkedThumbnailUrl(row.optString("artworkUrl"));
            if(!url.isEmpty()){saved.put(id,url);DownloadRepository.put(row,"thumbnailPath","https://slasher.local/thumbnail/"+id);}
        }
        while(saved.size()>1500)saved.remove(saved.keys().nextElement());
    }
    String sourceForVideo(String canonical){
        if(!OnlineTrack.isOnlineUri(canonical))return "";String id=canonical.substring(canonical.length()-11),url=registered.get(id);if(url==null)url=saved.get(id);return url==null?"":url;
    }
    synchronized void clearAccount(){registered.clear();saved.clear();synchronized(cache){cache.clear();}}

    WebResourceResponse intercept(Uri uri){
        if(!"slasher.local".equals(uri.getHost()))return null;
        String path=uri.getPath();
        if(!"https".equals(uri.getScheme())||uri.getPort()!=-1||uri.getUserInfo()!=null
                ||uri.getQuery()!=null||path==null||!path.matches("/thumbnail/[A-Za-z0-9_-]{11}"))return missing();
        String url=registered.get(path.substring("/thumbnail/".length()));
        if(url==null)url=saved.get(path.substring("/thumbnail/".length()));
        if(url==null)return missing();
        Picture picture;
        synchronized(cache){picture=cache.get(url);}
        if(picture==null){
            boolean acquired=false;
            try{
                acquired=connections.tryAcquire(2,TimeUnit.SECONDS);if(!acquired)return missing();
                picture=fetch(url);
                if(picture!=null)synchronized(cache){cache.put(url,picture);}
            }catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
            catch(Exception ignored){}
            finally{if(acquired)connections.release();}
        }
        if(picture==null)return missing();
        return new WebResourceResponse(picture.mime,null,200,"OK",headers(),new ByteArrayInputStream(picture.bytes));
    }

    private static Map<String,String> headers(){
        Map<String,String> headers=new LinkedHashMap<>();headers.put("Cache-Control","private, max-age=600");
        headers.put("X-Content-Type-Options","nosniff");headers.put("Access-Control-Allow-Origin","*");return headers;
    }
    private static WebResourceResponse missing(){return new WebResourceResponse("text/plain","UTF-8",404,"Not Found",headers(),new ByteArrayInputStream(new byte[0]));}
    private static Picture fetch(String original)throws Exception{
        String url=original;
        for(int redirect=0;redirect<=2;redirect++){
            url=MediaSearch.checkedThumbnailUrl(url);if(url.isEmpty()||Thread.currentThread().isInterrupted())return null;
            HttpURLConnection connection=(HttpURLConnection)new URL(url).openConnection();
            connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(4000);connection.setReadTimeout(4000);
            connection.setRequestProperty("Accept-Encoding","identity");connection.setRequestProperty("User-Agent",MediaResolver.userAgent());
            try{
                int status=connection.getResponseCode();
                if(status==301||status==302||status==303||status==307||status==308){
                    String location=connection.getHeaderField("Location");if(location==null)return null;
                    url=new URL(new URL(url),location).toExternalForm();continue;
                }
                String type=connection.getContentType();type=type==null?"":type.split(";",2)[0].trim().toLowerCase(java.util.Locale.ROOT);
                if(status!=200||!(type.equals("image/jpeg")||type.equals("image/png")||type.equals("image/webp"))||connection.getContentLengthLong()>MAX_BYTES)return null;
                try(InputStream input=connection.getInputStream();ByteArrayOutputStream output=new ByteArrayOutputStream()){
                    byte[] buffer=new byte[8192];int count;
                    while((count=input.read(buffer))!=-1){if(Thread.currentThread().isInterrupted()||output.size()+count>MAX_BYTES)return null;output.write(buffer,0,count);}
                    byte[] bytes=output.toByteArray();BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
                    BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);
                    if(bounds.outWidth<=0||bounds.outHeight<=0||(long)bounds.outWidth*bounds.outHeight>1280L*1280)return null;
                    return new Picture(bytes,type);
                }
            }finally{connection.disconnect();}
        }
        return null;
    }
}
