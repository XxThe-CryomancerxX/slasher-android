#!/usr/bin/env python3
"""Build a separate signed instrumentation APK and run only on our disposable API34 AVD.

The QA-only runner substitutes the public-provider resolution boundary with an original
loopback audio fixture. All decoder, listener, session and handoff code is the real app.
"""
import argparse
import functools
import hashlib
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import subprocess
import tempfile
import threading
import zipfile

ROOT=Path(__file__).resolve().parents[1]
SDK=Path.home()/'Android/Sdk'
ART=ROOT/'qa/playback-preference-0.11.0'

def run(*args,**kwargs):
    return subprocess.run(['rtk','proxy',*map(str,args)],check=True,capture_output=True,text=True,**kwargs).stdout

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--run',action='store_true');parser.add_argument('--expected-sha',required=True);args=parser.parse_args()
    if not args.run:parser.error('Use --run to explicitly execute on the disposable AVD')
    apk=ROOT/'app/build/outputs/apk/release/app-release.apk';digest=hashlib.sha256(apk.read_bytes()).hexdigest()
    assert digest==args.expected_sha,'APK changed before device handoff'
    adb=[SDK/'platform-tools/adb','-s','emulator-5558']
    assert run(*adb,'emu','avd','name').splitlines()[0]=='slasher-011','Only this task-owned AVD is allowed'
    assert run(*adb,'shell','getprop','sys.boot_completed').strip()=='1'
    ART.mkdir(exist_ok=True,parents=True)
    android=SDK/'platforms/android-34/android.jar';tools=SDK/'build-tools/34.0.0';production=ROOT/'app/build/intermediates/javac/release/compileReleaseJavaWithJavac/classes'
    with tempfile.TemporaryDirectory(prefix='slasher-011-instrumentation-') as tmp:
        tmp=Path(tmp);classes=tmp/'classes';classes.mkdir();dex=tmp/'dex';dex.mkdir()
        manifest=tmp/'AndroidManifest.xml';manifest.write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.slasher.qa"><uses-sdk android:minSdkVersion="26" android:targetSdkVersion="34"/><application android:label="Slasher QA"/><instrumentation android:name="com.slasher.qa.PlaybackPreferenceInstrumentation" android:targetPackage="com.slasher.app" android:functionalTest="true"/></manifest>')
        run('javac','--release','17','-cp',str(android)+':'+str(production),'-d',classes,ROOT/'scripts/playback-preference-smoke/PlaybackPreferenceInstrumentation.java')
        run(tools/'d8','--min-api','26','--lib',android,'--classpath',production,'--output',dex,*classes.rglob('*.class'))
        unsigned=tmp/'qa-unsigned.apk';run(tools/'aapt2','link','-I',android,'--manifest',manifest,'-o',unsigned)
        with zipfile.ZipFile(unsigned,'a') as archive:archive.write(dex/'classes.dex','classes.dex')
        signed=tmp/'qa.apk';run(tools/'apksigner','sign','--ks',Path.home()/'.android/debug.keystore','--ks-pass','pass:android','--key-pass','pass:android','--out',signed,unsigned)
        run(*adb,'install','-r',apk);run(*adb,'install','-r',signed);run(*adb,'shell','pm','grant','com.slasher.app','android.permission.POST_NOTIFICATIONS')
        run(*adb,'root');run(*adb,'wait-for-device')
        downloads='/sdcard/Android/data/com.slasher.app/files/Download';run(*adb,'shell','mkdir','-p',downloads)
        fixtures=Path('/tmp/slasher-player-fixtures')
        for name in ['player-audio-01.mp3','player-audio-02.mp3']:run(*adb,'push',fixtures/name,downloads+'/'+name)
        class Quiet(SimpleHTTPRequestHandler):
            def log_message(self,*unused):pass
        server=ThreadingHTTPServer(('127.0.0.1',8768),functools.partial(Quiet,directory=str(fixtures)))
        thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
        try:
            output=run(*adb,'shell','am','instrument','-w','-e','streamUrl','http://10.0.2.2:8768/player-audio-01.mp3','com.slasher.qa/com.slasher.qa.PlaybackPreferenceInstrumentation',timeout=180)
        finally:server.shutdown();server.server_close();thread.join()
        (ART/'instrumentation.txt').write_text(output)
        marker='INSTRUMENTATION_RESULT: report=';report=json.loads(next(line[len(marker):] for line in output.splitlines() if line.startswith(marker)))
        report['apkSha256']=digest;report['fixtures']={p.name:hashlib.sha256(p.read_bytes()).hexdigest() for p in fixtures.glob('player-audio-0*.mp3')}
        report['sourceSha256']={str(p.relative_to(ROOT)):hashlib.sha256(p.read_bytes()).hexdigest() for p in [ROOT/'app/src/main/java/com/slasher/app'/name for name in ['DownloadedAudio.java','DownloadRepository.java','MusicRepository.java','PlaybackService.java','PlaybackEngine.java','ArtworkStore.java','PlayerActivity.java']]}
        report['harnessSha256']={str(p.relative_to(ROOT)):hashlib.sha256(p.read_bytes()).hexdigest() for p in [ROOT/'scripts/android-download-preference.py',ROOT/'scripts/playback-preference-smoke/PlaybackPreferenceInstrumentation.java']}
        for name in ['media-session.txt','notification.txt','native-player.png','quick-settings.png']:
            if report['result']=='PASS':run(*adb,'pull','/sdcard/Android/data/com.slasher.app/files/qa/'+name,ART/name)
        if report['result']=='PASS':
            report['deviceMediaHashesAfterPlayback']={name:run(*adb,'shell','sha256sum',downloads+'/'+name).split()[0] for name in report['fixtures']}
            assert report['deviceMediaHashesAfterPlayback']==report['fixtures'],'Playback changed an original media fixture'
            report['evidence']={p.name:hashlib.sha256(p.read_bytes()).hexdigest() for p in ART.iterdir() if p.is_file()}
        (ROOT/'qa/android-download-preference-0.11.0.json').write_text(json.dumps(report,indent=2,ensure_ascii=False)+'\n')
        print(json.dumps(report,indent=2,ensure_ascii=False));assert report['result']=='PASS'

if __name__=='__main__':main()
