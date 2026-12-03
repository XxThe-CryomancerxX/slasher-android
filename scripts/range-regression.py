#!/usr/bin/env python3
"""Exercise the actual Android-free range engine against hostile and throttled HTTP fixtures."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import random
import re
import subprocess
import tempfile
import threading
import time

ROOT=Path(__file__).resolve().parents[1]
DATA=random.Random(20261030).randbytes(8*1024*1024)
ETAG='"slasher-range-qa-v1"'
MODIFIED='Wed, 21 Oct 2015 07:28:00 GMT'
COUNTS={'active':0,'maxConnections':0,'ifRangeRequests':0,'rangeRequests':0}
LOCK=threading.Lock()
class Handler(BaseHTTPRequestHandler):
    protocol_version='HTTP/1.1'
    def log_message(self,*args):pass
    def do_GET(self):
        endpoint=self.path.split('?')[0].strip('/')
        if endpoint=='redirect':
            self.send_response(302);self.send_header('Location','/good');self.send_header('Content-Length','0');self.end_headers();return
        data=DATA[:256*1024] if endpoint=='small' else DATA
        match=re.fullmatch(r'bytes=(\d+)-(\d+)',self.headers.get('Range',''))
        probe=bool(match and match.groups()==('0','0'))
        ranged=bool(match) and endpoint!='no-ranges' and not(endpoint=='ignored-after-probe' and not probe)
        start,end=(map(int,match.groups()) if ranged else (0,len(data)-1))
        if start>=len(data) or end>=len(data) or end<start:
            self.send_error(416);return
        if ranged:
            with LOCK:
                COUNTS['rangeRequests']+=1
                if self.headers.get('If-Range') in (ETAG,MODIFIED):COUNTS['ifRangeRequests']+=1
        content=data[start:end+1]
        if endpoint=='extra' and not probe:content+=b'!'
        if endpoint=='empty' and not probe:content=b''
        self.send_response(206 if ranged else 200)
        if endpoint=='modified':self.send_header('Last-Modified',MODIFIED)
        elif endpoint=='weak':self.send_header('ETag','W/'+ETAG)
        elif endpoint=='changed' and not probe:self.send_header('ETag','"changed"')
        else:self.send_header('ETag',ETAG)
        if endpoint=='compressed' or(endpoint=='compressed-after-probe' and not probe):self.send_header('Content-Encoding','gzip')
        if ranged:
            content_range=f'bytes {start}-{end}/{len(data)}'
            if endpoint=='wrong-probe' and probe:content_range=f'bytes 1-1/{len(data)}'
            if endpoint=='bad-range' and not probe:content_range=f'bytes {start+1}-{end}/{len(data)}'
            if endpoint=='unknown-total':content_range=f'bytes {start}-{end}/*'
            self.send_header('Content-Range',content_range)
        self.send_header('Content-Type','video/mp4');self.send_header('Content-Length',str(len(content)));self.end_headers()
        tracked=endpoint=='good' and not probe
        if tracked:
            with LOCK:
                COUNTS['active']+=1;COUNTS['maxConnections']=max(COUNTS['maxConnections'],COUNTS['active'])
        try:
            if endpoint=='short' and not probe:
                self.wfile.write(content[:len(content)//2]);self.wfile.flush();self.close_connection=True;return
            throttled=(endpoint in ('good','sequential','cancel','modified')) and not probe
            for offset in range(0,len(content),16384):
                self.wfile.write(content[offset:offset+16384]);self.wfile.flush()
                if throttled:time.sleep(.004 if endpoint!='cancel' else .02)
        except (BrokenPipeError,ConnectionResetError):pass
        finally:
            if tracked:
                with LOCK:COUNTS['active']-=1

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--out',default='qa/range-regression-0.5.0.json');args=parser.parse_args()
    server=ThreadingHTTPServer(('127.0.0.1',0),Handler);thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
    try:
        with tempfile.TemporaryDirectory(prefix='slasher-range-') as temp:
            classes=Path(temp)/'classes';classes.mkdir()
            subprocess.run(['rtk','proxy','javac','-d',str(classes),str(ROOT/'app/src/main/java/com/slasher/app/RangeDownloader.java'),str(ROOT/'scripts/range-smoke/RangeSmoke.java')],check=True)
            result=subprocess.run(['rtk','proxy','java','-cp',str(classes),'com.slasher.app.RangeSmoke',f'http://127.0.0.1:{server.server_port}',hashlib.sha256(DATA).hexdigest(),str(Path(temp)/'output')],check=True,text=True,capture_output=True)
            report=json.loads(result.stdout)
            assert COUNTS['maxConnections']==4,COUNTS
            assert COUNTS['ifRangeRequests']>=12,COUNTS
            report.update({'status':'passed','engineSha256':hashlib.sha256((ROOT/'app/src/main/java/com/slasher/app/RangeDownloader.java').read_bytes()).hexdigest(),'fixtureBytes':len(DATA),'maxConnections':COUNTS['maxConnections'],'rangeRequests':COUNTS['rangeRequests'],'ifRangeRequests':COUNTS['ifRangeRequests'],'scope':'Controlled per-connection throttled localhost fixture; not a promise for external servers.'})
            output=ROOT/args.out;output.parent.mkdir(parents=True,exist_ok=True);output.write_text(json.dumps(report,indent=2)+'\n');print(json.dumps(report,indent=2))
    finally:server.shutdown();server.server_close()
if __name__=='__main__':main()
