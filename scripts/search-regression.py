#!/usr/bin/env python3
"""Test the real YouTube metadata search serializer and optional live search.

Uses only pinned app dependencies from Gradle cache. The desktop org.json test
dependency is downloaded to a temporary directory, never bundled in Android.
Live audit records host/path/method only, so queries, cookies and media URLs
are not emitted by the network trace.
"""
import argparse
import hashlib
import importlib.util
import json
from pathlib import Path
import subprocess
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location('resolver_test', ROOT / 'scripts/resolver-regression.py')
resolver = importlib.util.module_from_spec(spec)
spec.loader.exec_module(resolver)

JAVA = r'''
package com.slasher.app;
import java.io.*;
import java.net.URI;
import java.util.*;
import org.json.*;
import org.schabi.newpipe.extractor.*;
import org.schabi.newpipe.extractor.downloader.*;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.stream.*;
public final class SearchRegression {
 static int assertions;
 static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);assertions++;}
 static StreamInfoItem video(String id){return new StreamInfoItem(0,"https://www.youtube.com/watch?v="+id,"Title "+id,StreamType.VIDEO_STREAM);}
 static void rejected(String value)throws Exception{try{MediaSearch.checkedQuery(value);throw new AssertionError("Invalid query accepted");}catch(IOException expected){assertions++;}}
 public static void main(String[] args)throws Exception{
  check(MediaSearch.checkedQuery("  música   日本語  ").equals("música 日本語"),"Whitespace normalized without destroying Unicode");
  for(String invalid:new String[]{null,"","  ","line\nline","tab\ttext","bad\u0001value","bad\u007fvalue","x".repeat(201)})rejected(invalid);
  check(MediaSearch.checkedQuery("x".repeat(200)).length()==200,"Query max boundary accepted");
  String emoji="\ud83c\udfb5";check(MediaSearch.checkedQuery(emoji.repeat(200)).codePointCount(0,400)==200,"Query limit counts Unicode codepoints");
  rejected(emoji.repeat(201));
  String canonical="https://www.youtube.com/watch?v=jNQXAC9IVRw";
  check(MediaSearch.checkedVideoUrl("https://youtu.be/jNQXAC9IVRw?t=1").equals(canonical),"Search/copy URL canonicalization");
  for(String invalid:new String[]{"javascript:alert(1)","https://youtube.com.example.org/watch?v=jNQXAC9IVRw","https://www.youtube.com/playlist?list=abc","https://www.youtube.com/channel/abc","https://www.youtube.com/watch?v=short","https://name:secret@youtube.com/watch?v=jNQXAC9IVRw"}){
   try{MediaSearch.checkedVideoUrl(invalid);throw new AssertionError("Invalid video accepted");}catch(IOException expected){assertions++;}
  }
  for(String valid:new String[]{"https://i.ytimg.com/vi/jNQXAC9IVRw/mqdefault.jpg","https://i9.ytimg.com/vi/jNQXAC9IVRw/a.webp","https://img.youtube.com/vi/jNQXAC9IVRw/0.jpg"})check(!MediaSearch.checkedThumbnailUrl(valid).isEmpty(),"Allowed thumbnail host");
  for(String invalid:new String[]{"http://i.ytimg.com/vi/x.jpg","https://i.ytimg.com.example.org/x.jpg","https://name:secret@i.ytimg.com/x.jpg","https://i.ytimg.com:444/x.jpg","file:///tmp/image.jpg","data:image/png;base64,AAAA","https://example.org/pixel","https://i.ytimg.com/x\n.jpg"})check(MediaSearch.checkedThumbnailUrl(invalid).isEmpty(),"Unsafe thumbnail rejected");
  StreamInfoItem first=video("jNQXAC9IVRw");first.setUploaderName("Criador & 日本語");first.setDuration(19);first.setViewCount(0);first.setTextualUploadDate("há muitos anos");
  first.setThumbnails(Arrays.asList(new Image("https://example.org/tracker.jpg",180,320,Image.ResolutionLevel.MEDIUM),new Image("https://i.ytimg.com/vi/jNQXAC9IVRw/hqdefault.jpg",360,480,Image.ResolutionLevel.HIGH),new Image("https://i.ytimg.com/vi/jNQXAC9IVRw/mqdefault.jpg",180,320,Image.ResolutionLevel.MEDIUM)));
  StreamInfoItem unknown=video("aqz-KE-bpKQ");unknown.setUploaderName(null);
  ArrayList<InfoItem> list=new ArrayList<>();list.add(first);list.add(unknown);list.add(new StreamInfoItem(0,"https://youtu.be/jNQXAC9IVRw","Duplicate",StreamType.VIDEO_STREAM));
  list.add(null);list.add(new InfoItem(InfoItem.InfoType.CHANNEL,0,"https://youtube.com/channel/abc","Channel"){});
  list.add(new StreamInfoItem(1,canonical,"Other service",StreamType.VIDEO_STREAM));
  list.add(new StreamInfoItem(0,canonical,"Live",StreamType.LIVE_STREAM));
  for(ContentAvailability state:new ContentAvailability[]{ContentAvailability.UPCOMING,ContentAvailability.PAID,ContentAvailability.MEMBERSHIP}){StreamInfoItem blocked=video("dQw4w9WgXcQ");blocked.setContentAvailability(state);list.add(blocked);}
  list.add(new StreamInfoItem(0,"https://example.org/watch?v=dQw4w9WgXcQ","Lookalike",StreamType.VIDEO_STREAM));
  JSONObject result=MediaSearch.results("música 日本語",list,false);JSONArray items=result.getJSONArray("items");
  check(items.length()==2&&result.getInt("count")==2,"Only deduplicated public video results returned");
  check(result.getString("serviceName").equals("YouTube")&&result.getString("query").equals("música 日本語"),"Search correlation metadata retained");
  check(result.getInt("limit")==20&&!result.getBoolean("hasMore"),"Bounded result metadata honest");
  JSONObject one=items.getJSONObject(0),two=items.getJSONObject(1);
  check(one.getString("url").equals(canonical)&&one.getLong("durationSeconds")==19,"Video URL and duration retained");
  check(one.getLong("viewCount")==0,"A real zero is retained");
  check(one.getString("uploader").equals("Criador & 日本語"),"Uploader Unicode preserved");
  check(one.getString("thumbnailUrl").endsWith("mqdefault.jpg"),"Safe thumbnail closest to320px chosen");
  check(!two.has("durationSeconds")&&!two.has("viewCount")&&two.getString("uploader").equals(""),"Missing metadata not fabricated");
  StreamInfoItem archived=new StreamInfoItem(0,"https://www.youtube.com/watch?v=dQw4w9WgXcQ","Archived live",StreamType.POST_LIVE_STREAM);
  check(MediaSearch.results("archive",Collections.singletonList(archived),false).getInt("count")==1,"Completed live video is downloadable search content");
  StreamInfoItem audio=new StreamInfoItem(0,"https://www.youtube.com/watch?v=dQw4w9WgXcQ","Audio only",StreamType.AUDIO_STREAM);
  check(MediaSearch.results("audio",Collections.singletonList(audio),false).getInt("count")==0,"Audio-only search entries are omitted");
  StreamInfoItem longText=new StreamInfoItem(0,"https://www.youtube.com/watch?v=dQw4w9WgXcQ",emoji.repeat(301),StreamType.VIDEO_STREAM);longText.setUploaderName("creator\n"+"x".repeat(180));longText.setTextualUploadDate("date\t"+"y".repeat(110));
  JSONObject bounded=MediaSearch.results("bounds",Collections.singletonList(longText),false).getJSONArray("items").getJSONObject(0);
  check(bounded.getString("title").codePointCount(0,bounded.getString("title").length())==300&&bounded.getString("title").endsWith(emoji),"Title truncation preserves complete Unicode characters");
  check(bounded.getString("uploader").length()==160&&!bounded.getString("uploader").contains("\n"),"Uploader is bounded and control characters removed");
  check(bounded.getString("uploaded").length()==100&&!bounded.getString("uploaded").contains("\t"),"Upload date is bounded and control characters removed");
  ArrayList<InfoItem> many=new ArrayList<>();for(int i=0;i<30;i++)many.add(video(String.format(Locale.ROOT,"v%010d",i)));
  JSONObject capped=MediaSearch.results("many",many,false);check(capped.getJSONArray("items").length()==20&&capped.getBoolean("hasMore")&&capped.getBoolean("limited"),"Result cap and additional-results signal");
  check(MediaSearch.results("next",Collections.singletonList(first),true).getBoolean("hasMore"),"Upstream next-page signal retained without exposing URL/token");
  check(MediaSearch.results("none",Collections.emptyList(),false).getInt("count")==0,"Empty results remain empty");
  check(MediaSearch.results("none",null,false).getInt("count")==0,"Absent results remain empty");
  ArrayList<InfoItem> pathological=new ArrayList<>(Collections.nCopies(200,null));pathological.add(first);
  check(MediaSearch.results("bounded scan",pathological,false).getInt("count")==0,"Serialization scans at most200 upstream entries");
  try{Thread.currentThread().interrupt();MediaSearch.results("cancel",many,false);throw new AssertionError("Ignored cancellation");}catch(InterruptedIOException expected){check(Thread.currentThread().isInterrupted(),"Serialization respects interruption");}finally{Thread.interrupted();}
  JSONArray live=new JSONArray(),requests=new JSONArray();boolean available=true;
  if(args.length>0){
   MediaResolver.initializeExtractor();final Downloader delegate=NewPipe.getDownloader();
   NewPipe.init(new Downloader(){@Override public Response execute(Request request)throws IOException,org.schabi.newpipe.extractor.exceptions.ReCaptchaException{
    URI uri=URI.create(request.url());synchronized(requests){requests.put(new JSONObject().put("host",uri.getHost()).put("path",uri.getPath()).put("method",request.httpMethod()));}return delegate.execute(request);
   }},new Localization("pt","BR"));
   for(String query:args){JSONObject row=new JSONObject().put("query",query);try{JSONObject found=MediaSearch.searchYoutube(query);check(found.getInt("count")>0,"Live search contains videos");check(found.getInt("count")<=20,"Live result bound");boolean target=false;
    for(int i=0;i<found.getJSONArray("items").length();i++){JSONObject item=found.getJSONArray("items").getJSONObject(i);check(MediaSearch.checkedVideoUrl(item.getString("url")).equals(item.getString("url")),"Live canonical video link");if(item.getString("url").contains("jNQXAC9IVRw"))target=true;}
    if(query.equals("jNQXAC9IVRw"))check(target,"Known public test video appears in search");row.put("result","PASS").put("response",found);
   }catch(Exception failure){available=false;row.put("result","unavailable").put("code",MediaResolver.explainFailure(failure).getCode()).put("message",MediaResolver.explainFailure(failure).getMessage());}live.put(row);}
   boolean watch=false,media=false;for(int i=0;i<requests.length();i++){JSONObject request=requests.getJSONObject(i);watch|=request.optString("path").equals("/watch");media|=request.optString("host").endsWith("googlevideo.com");}
   check(!watch&&!media,"Search fetched neither watch pages nor media playback URLs");
  }
  System.out.println(new JSONObject().put("testedAt",java.time.Instant.now().toString()).put("deterministic","PASS").put("assertions",assertions).put("result",available?"PASS":"PARTIAL").put("live",live).put("searchRequests",requests).toString(2));
 }
}
'''


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--live', action='store_true')
    parser.add_argument('--query', action='append', default=[])
    parser.add_argument('--output', type=Path)
    args = parser.parse_args()
    jars = []
    for folder, pattern in resolver.DEPENDENCIES:
        found = [p for p in (resolver.CACHE / folder).rglob(pattern) if not p.name.endswith('-sources.jar')]
        if not found:
            raise SystemExit(f'Missing cached dependency: {folder}; compile app first.')
        jars.append(str(found[0]))
    with tempfile.TemporaryDirectory(prefix='slasher-search-') as directory:
        temp = Path(directory)
        desktop_json = temp / 'json.jar'
        desktop_json.write_bytes(urllib.request.urlopen('https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar', timeout=30).read())
        jars.append(str(desktop_json))
        source = temp / 'SearchRegression.java'; source.write_text(JAVA)
        cp = ':'.join(jars)
        subprocess.run(['javac', '-cp', cp, '-d', str(temp),
                        str(ROOT / 'app/src/main/java/com/slasher/app/MediaResolver.java'),
                        str(ROOT / 'app/src/main/java/com/slasher/app/MediaSearch.java'), str(source)], check=True)
        queries = args.query or (['jNQXAC9IVRw', 'Big Buck Bunny 60fps'] if args.live else [])
        result = subprocess.run(['java', '-cp', str(temp) + ':' + cp,
                                 'com.slasher.app.SearchRegression', *queries], check=True,
                                text=True, stdout=subprocess.PIPE)
        report = json.loads(result.stdout)
        report['sourceSha256'] = {
            name: hashlib.sha256((ROOT / name).read_bytes()).hexdigest()
            for name in ('app/src/main/java/com/slasher/app/MediaSearch.java',
                         'app/src/main/java/com/slasher/app/MediaResolver.java',
                         'scripts/search-regression.py')
        }
        output = json.dumps(report, ensure_ascii=False, indent=2) + '\n'
        print(output, end='')
        if args.output:
            args.output.parent.mkdir(parents=True, exist_ok=True)
            args.output.write_text(output)


if __name__ == '__main__':
    main()
