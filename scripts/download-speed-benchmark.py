#!/usr/bin/env python3
"""Compare the actual previous/current range engines; controlled localhost, no Internet promise."""
import argparse
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import random
import re
import statistics
import subprocess
import tempfile
import threading
import time
from urllib.parse import urlsplit
import zipfile
ROOT=Path(__file__).resolve().parents[1]
DATA=random.Random(20261109).randbytes(64*1024*1024)
DIGEST=hashlib.sha256(DATA).hexdigest();ETAG='"slasher-speed-0.9-original"'
LOCK=threading.Lock();STATS={'active':0,'peak':0,'ranges':0,'validated':0}
class Handler(BaseHTTPRequestHandler):
 protocol_version='HTTP/1.1'
 def log_message(self,*args):pass
 def do_GET(self):
  endpoint=urlsplit(self.path).path
  m=re.fullmatch(r'bytes=(\d+)-(\d+)',self.headers.get('Range',''))
  if not m:self.send_error(400);return
  start,end=map(int,m.groups());probe=start==end==0
  if not(0<=start<=end<len(DATA)):self.send_error(416);return
  with LOCK:
   STATS['ranges']+=1
   if not probe:
    STATS['active']+=1;STATS['peak']=max(STATS['peak'],STATS['active'])
    if self.headers.get('If-Range')==ETAG:STATS['validated']+=1
  try:
   self.send_response(206);self.send_header('ETag',ETAG);self.send_header('Content-Length',str(end-start+1));self.send_header('Content-Range',f'bytes {start}-{end}/{len(DATA)}');self.end_headers()
   for at in range(start,end+1,65536):
    self.wfile.write(DATA[at:min(at+65536,end+1)]);self.wfile.flush()
    if not probe and endpoint=='/throttled':time.sleep(.005)
  except(BrokenPipeError,ConnectionResetError):pass
  finally:
   if not probe:
    with LOCK:STATS['active']-=1
HELPER=r'''package com.slasher.app;
import java.io.*;import java.nio.file.*;import java.security.*;import java.util.*;
public final class RangeBenchmark {
 static Map<String,Long> io(){Map<String,Long> m=new HashMap<>();try{for(String s:Files.readAllLines(Path.of("/proc/self/io"))){String[] p=s.split(":");m.put(p[0],Long.parseLong(p[1].trim()));}}catch(Exception ignored){}return m;}
 static String sha(File f)throws Exception{MessageDigest d=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(f)){byte[] b=new byte[262144];int n;while((n=in.read(b))!=-1)d.update(b,0,n);}return HexFormat.of().formatHex(d.digest());}
 public static void main(String[] a)throws Exception{
  RangeDownloader.Plan plan=RangeDownloader.probe(a[0],"Slasher-Speed-QA");if(plan==null)throw new AssertionError("No validated range plan");
  File out=new File(a[2]);Map<String,Long> before=io();long start=System.nanoTime();RangeDownloader.download(plan,out,null);long nanos=System.nanoTime()-start;Map<String,Long> after=io();
  if(!sha(out).equals(a[1]))throw new AssertionError("Bytes changed");long size=out.length();out.delete();
  System.out.print("{\"bytes\":"+size+",\"elapsedMs\":"+nanos/1000000.0+",\"MiBps\":"+(size/(1024.0*1024)*1e9/nanos)+",\"sha256\":\""+a[1]+"\"");
  for(String k:new String[]{"rchar","wchar","read_bytes","write_bytes"})if(before.containsKey(k)&&after.containsKey(k))System.out.print(",\""+k+"\":"+(after.get(k)-before.get(k)));System.out.println("}");
 }
}'''
def run(*args):return subprocess.run(['rtk','proxy',*map(str,args)],cwd=ROOT,capture_output=True,text=True,check=True).stdout

def main():
 parser=argparse.ArgumentParser();parser.add_argument('--baseline',type=Path,default=ROOT/'dist/Slasher-0.8.0-source.zip');parser.add_argument('--out',type=Path,default=ROOT/'qa/download-speed-0.9.0.json');parser.add_argument('--rounds',type=int,default=3);args=parser.parse_args()
 assert 1<=args.rounds<=7
 with zipfile.ZipFile(args.baseline)as z:
  names=[n for n in z.namelist()if n.endswith('/app/src/main/java/com/slasher/app/RangeDownloader.java')];assert len(names)==1;baseline=z.read(names[0])
 current=(ROOT/'app/src/main/java/com/slasher/app/RangeDownloader.java').read_bytes()
 server=ThreadingHTTPServer(('127.0.0.1',0),Handler);threading.Thread(target=server.serve_forever,daemon=True).start();results=[]
 try:
  with tempfile.TemporaryDirectory(prefix='slasher-speed-compare-')as directory:
   temp=Path(directory);classes={}
   for name,data in [('before',baseline),('after',current)]:
    folder=temp/name;folder.mkdir();(folder/'RangeDownloader.java').write_bytes(data);(folder/'RangeBenchmark.java').write_text(HELPER);classes[name]=folder/'classes';classes[name].mkdir();run('javac','--release','17','-d',classes[name],folder/'RangeDownloader.java',folder/'RangeBenchmark.java')
   for mode in ['fast','throttled']:
    for round in range(args.rounds):
     for name in (['before','after']if round%2==0 else['after','before']):
      value=json.loads(run('java','-cp',classes[name],'com.slasher.app.RangeBenchmark',f'http://127.0.0.1:{server.server_port}/{mode}',DIGEST,temp/f'{mode}-{round}-{name}.bin'));value.update(engine=name,mode=mode,round=round+1);results.append(value)
      print(json.dumps({'engine':name,'mode':mode,'round':round+1,'elapsedMs':value['elapsedMs']}),flush=True)
  summaries=[]
  for mode in ['fast','throttled']:
   summary={'mode':mode}
   for name in ['before','after']:
    rows=[r for r in results if r['mode']==mode and r['engine']==name];summary[name]={k:statistics.median(r[k]for r in rows)for k in['elapsedMs','MiBps','rchar','wchar']if all(k in r for r in rows)}
   summary['medianTimeReductionPercent']=100*(summary['before']['elapsedMs']-summary['after']['elapsedMs'])/summary['before']['elapsedMs'];summary['observedSpeedRatio']=summary['before']['elapsedMs']/summary['after']['elapsedMs'];summaries.append(summary)
  assert STATS['peak']==4 and STATS['validated']==4*len(results),STATS
  report={'result':'PASS','testedAt':__import__('datetime').datetime.now(__import__('datetime').timezone.utc).isoformat(),'baselineVersion':'0.8.0','beforeEngineSha256':hashlib.sha256(baseline).hexdigest(),'afterEngineSha256':hashlib.sha256(current).hexdigest(),'fixtureBytes':len(DATA),'fixtureSha256':DIGEST,'roundsPerCase':args.rounds,'scope':'Actual Java engine on Linux host; alternating old/new order, localhost fast and per-connection64KiB/5ms throttle. Not an Android-device or Internet-speed guarantee.','structuralChange':{'before':'Four range files plus a full serial assembly copy,5syncs','after':'Four disjoint writers to one private assembly,1sync','maximumDataConnections':4},'server':STATS,'summary':summaries,'runs':results}
  args.out.parent.mkdir(parents=True,exist_ok=True);args.out.write_text(json.dumps(report,indent=2)+'\n');print(json.dumps(report,indent=2))
 finally:server.shutdown();server.server_close()
if __name__=='__main__':main()
