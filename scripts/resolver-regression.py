#!/usr/bin/env python3
"""Compile/test the actual Java resolver. --live also probes public media bytes.

Uses the application's pinned dependencies from Gradle cache; a desktop-only
org.json JAR is downloaded to a temporary directory if the earlier test copy is
not available. Android itself supplies org.json in the APK.
"""
import argparse
import http.server
import json
import pathlib
import subprocess
import tempfile
import threading
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[1]
CACHE = pathlib.Path.home() / '.gradle/caches/modules-2/files-2.1'
DEPENDENCIES = [
    ('com.github.teamnewpipe/NewPipeExtractor/v0.26.5', '*.jar'),
    ('com.github.TeamNewPipe/nanojson/e9d656ddb49a412a5a0a5d5ef20ca7ef09549996', '*.jar'),
    ('org.jsoup/jsoup/1.22.2', '*.jar'),
    ('com.google.code.findbugs/jsr305/3.0.2', '*.jar'),
    ('com.google.protobuf/protobuf-javalite/4.35.1', '*.jar'),
    ('org.mozilla/rhino/1.8.1', '*.jar'),
    ('org.mozilla/rhino-engine/1.8.1', '*.jar'),
]

JAVA = r'''
import com.slasher.app.MediaResolver;
import org.json.*;
import java.net.*;
import java.io.*;
import java.util.*;
import javax.net.ssl.SSLException;
import org.schabi.newpipe.extractor.exceptions.*;
import org.schabi.newpipe.extractor.stream.*;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.services.youtube.ItagItem;
public final class ResolverRegression {
  static int assertions;
  static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);assertions++;}
  static void reject(String url)throws Exception{
    try{MediaResolver.resolve(url);throw new AssertionError("accepted invalid URL");}
    catch(IOException expected){assertions++;}
  }
  static void category(Throwable cause,String expected){
    IOException wrapped=new IOException("retained root",cause);
    MediaResolver.ResolutionException result=MediaResolver.explainFailure(wrapped);
    check(result.getCode().equals(expected),expected+" category");
    check(result.getCause()==wrapped,"original cause retained");
  }
  static VideoStream video(String id,String base,int height,int fps,int rate,boolean only,MediaFormat format,String codec)throws Exception{
    ItagItem itag=new ItagItem(ItagItem.getItag(299));itag.setHeight(height);itag.setFps(fps);itag.setBitrate(rate);itag.setCodec(codec);
    return new VideoStream.Builder().setId(id).setContent(base+"/"+id,true).setMediaFormat(format)
      .setResolution(height+"p"+(fps>30?fps:"")).setIsVideoOnly(only).setItagItem(itag).build();
  }
  static VideoStream portrait(String id,String base,int width,int height,int fps)throws Exception{
    ItagItem itag=new ItagItem(ItagItem.getItag(299));itag.setWidth(width);itag.setHeight(height);itag.setFps(fps);itag.setBitrate(5000000);itag.setCodec("avc1");
    return new VideoStream.Builder().setId(id).setContent(base+"/"+id,true).setMediaFormat(MediaFormat.MPEG_4)
      .setResolution(width+"p"+fps).setIsVideoOnly(true).setItagItem(itag).build();
  }
  static AudioStream audio(String id,String base,int kbps,MediaFormat format){
    return new AudioStream.Builder().setId(id).setContent(base+"/"+id,true).setMediaFormat(format).setAverageBitrate(kbps).build();
  }
  static JSONArray choices(StreamInfo info)throws Exception{
    java.lang.reflect.Method method=MediaResolver.class.getDeclaredMethod("selectServiceFormats",StreamInfo.class);method.setAccessible(true);
    return (JSONArray)method.invoke(null,info);
  }
  static void quality(String base)throws Exception{
    StreamInfo info=new StreamInfo(0,"quality",base,StreamType.VIDEO_STREAM,"Quality","",0);
    info.setAudioStreams(Arrays.asList(audio("aac128",base,128,MediaFormat.M4A),audio("opus192",base,192,MediaFormat.WEBMA_OPUS),audio("aac160",base,160,MediaFormat.M4A)));
    info.setVideoStreams(Arrays.asList(video("muxed360",base,360,30,500000,false,MediaFormat.MPEG_4,"avc1")));
    info.setVideoOnlyStreams(Arrays.asList(video("hd30",base,1080,30,4000000,true,MediaFormat.MPEG_4,"avc1"),
      video("hd60-low",base,1080,60,4500000,true,MediaFormat.MPEG_4,"avc1"),video("hd60-best",base,1080,60,5000000,true,MediaFormat.MPEG_4,"avc1"),
      video("720p60",base,720,60,2000000,true,MediaFormat.MPEG_4,"avc1"),video("uhd",base,2160,60,10000000,true,MediaFormat.MPEG_4,"avc1"),
      video("120fps",base,1080,120,7000000,true,MediaFormat.MPEG_4,"avc1"),video("webm",base,1080,60,6000000,true,MediaFormat.WEBM,"vp9"),
      video("av1",base,1080,60,7000000,true,MediaFormat.MPEG_4,"av01")));
    JSONArray formats=choices(info);check(formats.length()==5,"four MP4 quality rows plus MP3 only");
    JSONObject best=formats.getJSONObject(0);check(best.getInt("height")==1080&&best.getInt("fps")==60,"true1080p60 ranks first");
    check(best.getString("url").equals(base+"/hd60-best"),"highest bitrate rendition wins duplicate quality");
    check(best.getString("audioUrl").equals(base+"/aac160"),"MP4 pairs highest-rate compatible AAC");
    check(best.getString("conversion").equals("mp4")&&best.getString("sourceMime").equals("video/mp4"),"adaptive MP4 has explicit merge contract");
    check(best.getString("audioMime").equals("audio/mp4")&&best.getInt("audioBitrate")==160000,"AAC pairing MIME and real bitrate retained");
    check(best.getBoolean("recommended"),"best available MP4 marked recommended");
    check(formats.getJSONObject(1).getInt("height")==1080&&formats.getJSONObject(1).getInt("fps")==30,"resolution then fps quality order");
    check(formats.getJSONObject(2).getInt("height")==720,"720p follows1080p");
    check(!formats.getJSONObject(3).has("audioUrl"),"complete progressive MP4 stays direct");
    JSONObject mp3=formats.getJSONObject(4);check(mp3.getInt("bitrate")==320,"MP3 output is320kbps");
    check(mp3.getString("url").equals(base+"/opus192"),"MP3 uses higher-rate Opus instead of lower-rate AAC bias");
    check(mp3.getString("sourceMime").equals("audio/webm")&&mp3.getInt("sourceBitrate")==192000,"MP3 input quality separate from output bitrate");
    for(int i=0;i<formats.length();i++){JSONObject f=formats.getJSONObject(i);check(f.getString("mime").equals("video/mp4")||f.getString("mime").equals("audio/mpeg"),"only requested output containers");}
    info.setVideoStreams(Collections.emptyList());
    info.setVideoOnlyStreams(Arrays.asList(portrait("portrait1080",base,1080,1920,60),portrait("portrait1440",base,1440,2560,60)));
    JSONArray portraits=choices(info);check(portraits.length()==2,"1080shortedge portrait plus MP3;1440shortedge capped");
    JSONObject vertical=portraits.getJSONObject(0);check(vertical.getInt("height")==1920&&vertical.getInt("width")==1080,"portrait physical dimensions retained");
    check(vertical.getInt("qualityHeight")==1080&&vertical.getInt("fps")==60,"portrait normalized1080p60 quality retained");
    check(vertical.getString("label").contains("1080p")&&!vertical.getString("label").contains("1920p"),"portrait quality label uses shorter edge");
    info.setAudioStreams(Arrays.asList(audio("only-opus",base,160,MediaFormat.WEBMA_OPUS)));
    JSONArray noAac=choices(info);check(noAac.length()==1&&noAac.getJSONObject(0).getString("mime").equals("audio/mpeg"),"no AAC means no silent video-only MP4 choice");
    info.setAudioStreams(Arrays.asList(audio("source-mp3",base,128,MediaFormat.MP3)));info.setVideoOnlyStreams(Collections.emptyList());
    JSONObject original=choices(info).getJSONObject(0);check(!original.has("conversion")&&original.getInt("bitrate")==128,"original MP3 preserves real bitrate without fake320label");
  }
  public static void main(String[] args)throws Exception{
    String id="jNQXAC9IVRw",canonical="https://www.youtube.com/watch?v="+id;
    for(String link:new String[]{"https://m.youtube.com/watch?v="+id+"&list=demo&t=2s",
      "https://music.youtube.com/watch?v="+id,"http://youtube.com/watch?v="+id,
      "https://youtu.be/"+id+"?si=share","https://www.youtube.com/shorts/"+id,
      "https://www.youtube.com/embed/"+id,"https://www.youtube.com/live/"+id})
        check(MediaResolver.normalizeSourceUrl(link).equals(canonical),"canonical video URL");
    String lookalike="https://youtube.com.example.invalid/watch?v="+id;
    check(MediaResolver.normalizeSourceUrl(lookalike).equals(lookalike),"lookalike host unchanged");
    for(String link:new String[]{"file:///tmp/media.mp3","https://name:password@youtube.com/watch?v="+id,
      "https://m.youtube.com/watch?v=short","https://www.youtube.com/playlist?list=test"})reject(link);
    category(new UnknownHostException("host"),"NETWORK_DNS");
    category(new SSLException("tls"),"NETWORK_TLS");
    category(new SocketTimeoutException("timeout"),"NETWORK_TIMEOUT");
    category(new ConnectException("connect"),"NETWORK_CONNECTION");
    category(new PrivateContentException("private"),"PRIVATE_CONTENT");
    category(new AgeRestrictedContentException("age"),"AGE_RESTRICTED");
    category(new PaidContentException("paid"),"PAID_CONTENT");
    category(new GeographicRestrictionException("country"),"REGION_RESTRICTED");
    category(new SignInConfirmNotBotException("verify"),"SOURCE_VERIFICATION");
    category(new ParsingException("changed"),"EXTRACTOR_CHANGED");
    category(new ParsingException("Could not get ytInitialData"),"YOUTUBE_BOOTSTRAP");
    category(new ParsingException("Could not get ytInitialData",new SignInConfirmNotBotException("verify")),"SOURCE_VERIFICATION");
    String base=args[0];
    quality(base);
    JSONObject wave=MediaResolver.resolve(base+"/audio.wav");
    JSONArray formats=wave.getJSONArray("formats");
    check(formats.length()==1,"WAV exposes only requested MP3 output");
    JSONObject mp3=formats.getJSONObject(0);
    check(mp3.getString("mime").equals("audio/mpeg"),"only MP3 output MIME exposed");
    check(mp3.getString("conversion").equals("mp3")&&mp3.getString("extension").equals("mp3"),"conversion is explicit");
    check(mp3.getInt("bitrate")==320,"MP3 output rate is explicit");
    check(mp3.getString("sourceMime").equals("audio/wav")&&mp3.getString("sourceExtension").equals("wav"),"source container preserved");
    check(mp3.getString("url").equals(base+"/audio.wav"),"conversion uses real source URL");
    check(MediaResolver.resolve(base+"/original.mp3").getJSONArray("formats").length()==1,"already MP3 is not relabeled conversion");
    reject(base+"/html");reject(base+"/stream.m3u8");reject(base+"/missing.wav");

    JSONObject page=MediaResolver.resolve(base+"/html5");
    check(page.getString("extraction").equals("page"),"HTML5 discovery is explicit");
    check(page.getString("title").equals("Áudio público & local"),"HTML title decoded as text");
    check(page.getJSONArray("formats").length()==1,"HTML audio exposes only MP3 choice");
    check(page.getJSONArray("formats").getJSONObject(0).getString("url").equals(base+"/audio.wav"),"relative HTML source resolved");
    check(page.getJSONArray("formats").getJSONObject(0).getString("sourceMime").equals("audio/wav"),"HTML conversion preserves validated source MIME");
    JSONObject og=MediaResolver.resolve(base+"/opengraph");
    check(og.getString("title").equals("Faixa & teste"),"Open Graph title");
    check(og.getJSONArray("formats").length()==2,"Open Graph sources deduplicated");
    check(og.getJSONArray("formats").getJSONObject(0).getString("mime").equals("video/mp4"),"Open Graph video header validated");
    JSONObject structured=MediaResolver.resolve(base+"/structured");
    check(structured.getJSONArray("formats").length()==1,"nested JSON-LD exposes MP3 output");
    check(structured.getJSONArray("formats").getJSONObject(0).getString("sourceExtension").equals("wav"),"extensionless contentUrl source inferred from actual headers");
    JSONObject fallback=MediaResolver.resolve(base+"/fallback-page");
    check(fallback.getJSONArray("formats").length()==1,"bad source does not hide MP3 fallback");
    JSONObject redirected=MediaResolver.resolve(base+"/page-redirect");
    check(redirected.getString("sourceUrl").equals(base+"/page-redirect"),"callback retains original redirected page input");
    check(redirected.getString("canonicalUrl").equals(base+"/nested/start.html"),"page canonical URL follows redirects");
    check(redirected.getJSONArray("formats").getJSONObject(0).getString("url").equals(base+"/audio.wav"),"relative source resolves against final redirected URL");
    JSONObject basePage=MediaResolver.resolve(base+"/base-page");
    check(basePage.getJSONArray("formats").getJSONObject(0).getString("url").equals(base+"/audio.wav"),"HTML base URI respected");
    JSONObject headFallback=MediaResolver.resolve(base+"/headless.wav");
    check(headFallback.getJSONArray("formats").getJSONObject(0).getString("sourceMime").equals("audio/wav"),"HEAD 405 falls back to bounded GET headers");
    JSONObject mismatch=MediaResolver.resolve(base+"/mislabeled.mp4");
    check(mismatch.getJSONArray("formats").getJSONObject(0).getString("mime").equals("audio/mpeg"),"actual audio MIME wins over misleading video filename");
    check(mismatch.getJSONArray("formats").getJSONObject(0).getString("extension").equals("mp3"),"output extension follows actual media MIME");
    check(mismatch.getJSONArray("formats").length()==1,"mislabeled original MP3 not re-encoded");
    JSONObject alias=MediaResolver.resolve(base+"/alias.wav");
    check(alias.getJSONArray("formats").getJSONObject(0).getString("sourceExtension").equals("wav"),"WAV MIME aliases keep correct extension");
    check(alias.getJSONArray("formats").getJSONObject(0).getString("sourceMime").equals("audio/wav"),"MIME alias canonicalized");
    JSONObject unicode=MediaResolver.resolve(base+"/áudio.wav?nome=café");
    check(unicode.getString("sourceUrl").equals(base+"/áudio.wav?nome=café"),"Unicode request correlation stays exact");
    check(unicode.getJSONArray("formats").getJSONObject(0).getString("url").contains("%C3%A1udio.wav"),"Unicode transfer path safely percent encoded");
    JSONObject directRedirect=MediaResolver.resolve(base+"/direct-redirect");
    check(directRedirect.getString("sourceUrl").equals(base+"/direct-redirect"),"direct redirect preserves request source");
    check(directRedirect.getJSONArray("formats").getJSONObject(0).getString("url").equals(base+"/audio.wav"),"direct transfer uses final URL");
    for(String route:new String[]{"/unsafe-page","/false-media-page","/iframe-page","/segmented-page"}){
      try{MediaResolver.resolve(base+route);throw new AssertionError("accepted unsupported page "+route);}
      catch(MediaResolver.ResolutionException e){check(e.getCode().equals("NO_PUBLIC_MEDIA"),"unsupported page has actionable diagnostic");}
    }
    try{MediaResolver.resolve(base+"/oversize-page");throw new AssertionError("accepted oversized page");}
    catch(MediaResolver.ResolutionException e){check(e.getCode().equals("PAGE_TOO_LARGE"),"HTML response limit enforced");}
    try{Thread.currentThread().interrupt();MediaResolver.resolve(base+"/html5");throw new AssertionError("ignored cancellation");}
    catch(InterruptedIOException e){check(Thread.currentThread().isInterrupted(),"interruption retained");}
    finally{Thread.interrupted();}

    JSONArray live=new JSONArray();boolean allLiveAvailable=true;
    for(int index=1;index<args.length;index++){
      String input=args[index];JSONObject row=new JSONObject().put("input",input);
      try{
        JSONObject result=MediaResolver.resolve(input);JSONArray found=result.getJSONArray("formats");
        row.put("title",result.getString("title")).put("formats",found.length()).put("canonicalUrl",result.optString("canonicalUrl"));
        JSONArray mp4Qualities=new JSONArray();JSONObject bestMp4=null;
        for(int i=0;i<found.length();i++){
          JSONObject f=found.getJSONObject(i);
          check(f.optString("mime").equals("video/mp4")||f.optString("mime").equals("audio/mpeg"),"only MP3/MP4 visible live");
          if(f.optString("mime").equals("video/mp4")){
            if(bestMp4==null)bestMp4=f;
            mp4Qualities.put(new JSONObject().put("height",f.optInt("height")).put("width",f.optInt("width")).put("qualityHeight",f.optInt("qualityHeight")).put("fps",f.optInt("fps"))
              .put("videoBitrate",f.optInt("videoBitrate")).put("requiresMerge",f.has("audioUrl")));
          }
        }
        row.put("mp4Qualities",mp4Qualities);
        if(bestMp4!=null&&bestMp4.has("audioUrl")){
          JSONArray componentProbes=new JSONArray();
          for(String key:new String[]{"url","audioUrl"}){
            HttpURLConnection probe=(HttpURLConnection)new URL(bestMp4.getString(key)).openConnection();
            probe.setConnectTimeout(15000);probe.setReadTimeout(15000);probe.setRequestProperty("User-Agent",MediaResolver.userAgent());probe.setRequestProperty("Range","bytes=0-31");
            int status=probe.getResponseCode(),read=0;if(status>=200&&status<300)try(InputStream stream=probe.getInputStream()){read=stream.read(new byte[32]);}
            componentProbes.put(new JSONObject().put("component",key.equals("url")?"video":"audio").put("httpStatus",status).put("mediaBytesRead",Math.max(0,read)).put("mime",probe.getContentType()));probe.disconnect();
            check((status==200||status==206)&&read>0,"highest MP4 component bytes available");
          }
          row.put("bestMp4Probes",componentProbes);
        }
        JSONObject choice=null;
        for(int i=0;i<found.length();i++){JSONObject f=found.getJSONObject(i);if("mp3".equals(f.optString("conversion")))choice=f;}
        if(choice==null)for(int i=0;i<found.length();i++){JSONObject f=found.getJSONObject(i);if(f.optString("mime").startsWith("audio/")){choice=f;break;}}
        if(choice==null&&found.length()>0)choice=found.getJSONObject(0);
        check(choice!=null,"public source exposes a transferable format");
        row.put("mp3SourceMime",choice.optString("sourceMime",choice.optString("mime"))).put("mp3OutputBitrate",choice.optInt("bitrate")).put("mp3SourceBitrate",choice.optInt("sourceBitrate"));
        row.put("extraction",result.optString("extraction"));
        row.put("serviceName",result.optString("serviceName"));
        HttpURLConnection c=(HttpURLConnection)new URL(choice.getString("url")).openConnection();
        c.setConnectTimeout(15000);c.setReadTimeout(15000);c.setRequestProperty("User-Agent",MediaResolver.userAgent());
        c.setRequestProperty("Range","bytes=0-4095");int status=c.getResponseCode();int read=0;
        if(status>=200&&status<300)try(InputStream stream=c.getInputStream()){read=stream.read(new byte[32]);}
        row.put("httpStatus",status).put("mime",c.getContentType()).put("mediaBytesRead",Math.max(0,read));c.disconnect();
        check((status==200||status==206)&&read>0,"real audio bytes available");row.put("result","PASS");
      }catch(Exception e){allLiveAvailable=false;row.put("result","unavailable").put("code",MediaResolver.explainFailure(e).getCode()).put("message",MediaResolver.explainFailure(e).getMessage());}
      live.put(row);
    }
    System.out.println(new JSONObject().put("testedAt",java.time.Instant.now().toString()).put("assertions",assertions).put("deterministic","PASS").put("result",allLiveAvailable?"PASS":"PARTIAL").put("live",live).toString(2));
  }
}
'''


class Fixture(http.server.BaseHTTPRequestHandler):
    def do_HEAD(self): self.respond(False)
    def do_GET(self): self.respond(True)
    def log_message(self, *_): pass
    def respond(self, body):
        route = self.path.split('?', 1)[0]
        html = {
            '/html5': '<title>Áudio público &amp; local</title><audio controls><source src="/audio.wav" type="audio/wav"></audio>',
            '/opengraph': '<title>Ignored</title><meta property="og:title" content="Faixa &amp; teste"><meta property="og:video" content="/video.mp4"><meta property="og:video:secure_url" content="/video.mp4">',
            '/structured': '<script type="application/ld+json">{"@graph":[{"@type":"AudioObject","contentUrl":"/media?clip=wav"}]}</script>',
            '/fallback-page': '<video><source src="/missing.wav"><source src="/audio.wav"></video>',
            '/nested/start.html': '<audio src="../audio.wav"></audio>',
            '/base-page': '<base href="/nested/"><audio src="../audio.wav"></audio>',
            '/unsafe-page': '<video src="javascript:alert(1)"></video><audio src="file:///tmp/a.mp3"></audio><source src="data:audio/wav;base64,AAAA"><meta property="og:video" content="https://name:secret@example.invalid/video.mp4"><audio src="blob:https://example.org/id"></audio>',
            '/false-media-page': '<video><source src="/html-as-video.mp4" type="video/mp4"></video>',
            '/iframe-page': '<iframe src="/audio.wav"></iframe>',
            '/segmented-page': '<video src="/stream.m3u8"></video><meta property="og:video" content="/segmented">',
            '/oversize-page': '<title>Oversize</title>' + 'x' * (1024 * 1024),
        }
        redirects = {'/page-redirect': '/nested/start.html', '/direct-redirect': '/audio.wav',
                     '/service-redirect': 'https://teaganbear.bandcamp.com/track/just-for-the-halibut'}
        if route in redirects:
            self.send_response(302)
            self.send_header('Location', redirects[route])
            self.end_headers()
            return
        if route == '/headless.wav' and not body:
            self.send_response(405)
            self.end_headers()
            return
        types = {'/audio.wav': 'audio/wav', '/%C3%A1udio.wav': 'audio/wav', '/original.mp3': 'audio/mpeg',
                 '/html': 'text/html', '/html-as-video.mp4': 'text/html',
                 '/video.mp4': 'video/mp4', '/headless.wav': 'audio/wav',
                 '/mislabeled.mp4': 'audio/mpeg', '/alias.wav': 'audio/x-wav',
                 '/media': 'audio/wav', '/segmented': 'application/vnd.apple.mpegurl',
                 '/stream.m3u8': 'application/vnd.apple.mpegurl'}
        if route not in types and route not in html:
            self.send_error(404)
            return
        data = html[route].encode() if route in html else b'fixture bytes; decoder is tested separately'
        self.send_response(200)
        self.send_header('Content-Type', 'text/html; charset=utf-8' if route in html else types[route])
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        if body:
            try: self.wfile.write(data)
            except (BrokenPipeError, ConnectionResetError): pass



def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--live', action='store_true')
    parser.add_argument('--url', action='append', default=[])
    args = parser.parse_args()
    jars = []
    for folder, pattern in DEPENDENCIES:
        found = [p for p in (CACHE / folder).rglob(pattern) if not p.name.endswith('-sources.jar')]
        if not found:
            raise SystemExit(f'Missing cached dependency: {folder}; build the Android app first.')
        jars.append(str(found[0]))
    server = http.server.ThreadingHTTPServer(('127.0.0.1', 0), Fixture)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        with tempfile.TemporaryDirectory(prefix='slasher-resolver-') as directory:
            temp = pathlib.Path(directory)
            desktop_json = pathlib.Path('/tmp/slasher-extractor/json.jar')
            if not desktop_json.exists():
                desktop_json = temp / 'json.jar'
                desktop_json.write_bytes(urllib.request.urlopen('https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar', timeout=30).read())
            jars.append(str(desktop_json))
            source = temp / 'ResolverRegression.java'; source.write_text(JAVA)
            cp = ':'.join(jars)
            subprocess.run(['javac', '-cp', cp, '-d', str(temp),
                str(ROOT / 'app/src/main/java/com/slasher/app/MediaResolver.java'), str(source)], check=True)
            urls = args.url or (['https://m.youtube.com/watch?v=jNQXAC9IVRw',
                'https://music.youtube.com/watch?v=dQw4w9WgXcQ'] if args.live else [])
            subprocess.run(['java', '-cp', str(temp) + ':' + cp, 'ResolverRegression',
                f'http://127.0.0.1:{server.server_port}', *urls], check=True)
    finally:
        server.shutdown(); server.server_close()


if __name__ == '__main__': main()
