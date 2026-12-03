#!/usr/bin/env python3
"""0.10 native QA on the exclusively assigned, disposable API26 emulator.

Preserves prior reports/media. It never installs an APK; installation needs the
release owner's explicit final-hash handoff. Only metadata/playlists are seeded.
"""
import argparse
import importlib.util
import json
import os
from pathlib import Path
import re
import shlex
import time
import traceback
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location('native_player_09',ROOT/'scripts/android-redesign-smoke.py')
m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
PACKAGE='com.slasher.app'
ART=ROOT/'qa/online-music-0.10.0'
REPORT=ROOT/'qa/android-online-music-0.10.0.json'
ONLINE={'uri':'https://www.youtube.com/watch?v=jNQXAC9IVRw','title':'Me at the zoo','artist':'jawed','mime':'audio/*','durationMs':19000,'remote':True,'source':'youtube','requiresNetwork':True,'artworkUrl':'https://i.ytimg.com/vi/jNQXAC9IVRw/hqdefault.jpg'}
LOCAL={'uri':'content://com.slasher.app.files/player-audio-01.mp3','title':'Maré de teste','mime':'audio/mpeg'}
SECOND={'uri':'content://com.slasher.app.files/player-audio-02.mp3','title':'Segunda faixa','mime':'audio/mpeg'}
report=json.loads(REPORT.read_text()) if REPORT.exists() else {'version':'0.10.0','checks':[],'evidence':{},'limitations':['Software API26 emulator; no physical-device listening/frame-rate claim.','Direct native Views; old main WebView is outside this run.','AOSP image has no GMS; interactive Google login is not tested or simulated.','Live streaming fixture is a public nineteen-second source; no audio recording is retained.']}
m.REPORT=REPORT;m.ARTIFACTS=ART;m.report=report
original_hierarchy=m.hierarchy
def native_hierarchy():
    value=original_hierarchy();nodes=list(value.iter('node'));labels=[n.get('text','') for n in nodes]
    if any("System UI isn't responding" in s for s in labels):
        wait=next((n for n in nodes if n.get('text','').casefold()=='wait'),None)
        if wait is None:raise RuntimeError('System UI ANR overlay has no Wait action')
        report.setdefault('environmentRecoveries',[]).append({'kind':'System UI ANR','action':'Wait','time':time.time()});save();m.q.tap_node(wait);time.sleep(.5);return original_hierarchy()
    return value
m.hierarchy=native_hierarchy;m.q.hierarchy=native_hierarchy

def shell(*args,**kwargs):return m.shell(*args,**kwargs)
def save():REPORT.write_text(json.dumps(report,indent=2,ensure_ascii=False)+'\n')
def passed(name,details=None):
    report['checks']=[x for x in report['checks'] if x['name']!=name]+[{'name':name,'result':'PASS','apkSha256':report.get('apkSha256'),**({'details':details} if details is not None else {})}]
    save();print('PASS',name,flush=True)
def until(check,label,timeout=60):
    end=time.monotonic()+timeout;last=None
    while time.monotonic()<end:
        try:
            value=check()
            if isinstance(value,ET.Element) or value:return value
        except RuntimeError as error:
            if 'No active accessibility root' not in str(error):raise
            last=str(error)
        time.sleep(.25)
    raise AssertionError(label+': '+str(last))
def capture(name):m.capture(name)
def click(name):m.click(name)
def text(name):return m.text(name)
def duration_seconds():
    view=m.node('player_duration')
    if view is None:return 0
    value=view.get('text','');match=re.search(r'(\d+):(\d{2})(?::(\d{2}))?',value)
    if match is None:return 0  # a real, expected unresolved-stream state
    a,b,c=match.groups();return int(a)*60+int(b) if c is None else int(a)*3600+int(b)*60+int(c)
def pause():
    until(lambda:m.node('player_play_pause') is not None,'Playback control ready')
    if m.req('player_play_pause').get('content-desc')=='Pausar':click('player_play_pause')
    until(lambda:m.req('player_play_pause').get('content-desc')=='Reproduzir','Player paused')
def play():
    if m.req('player_play_pause').get('content-desc')!='Pausar':click('player_play_pause')
    until(lambda:m.req('player_play_pause').get('content-desc')=='Pausar','Player playing')
def label(value):
    target=until(lambda:next((n for n in m.hierarchy().iter('node') if value.casefold()==(n.get('text') or n.get('content-desc') or '').casefold()),None),'Label '+value)
    m.q.tap_node(target)
def sha(path):return m.sha(path)
def downloads():return sorted(shell('ls','-1',m.q.APP_DOWNLOADS).splitlines())
def pull_text(path):return m.q.adb('exec-out','cat',path)
def preferences(name):
    raw=pull_text('/data/data/'+PACKAGE+'/shared_prefs/'+name+'.xml')
    return {n.attrib['name']:n.text or '' for n in ET.fromstring(raw) if n.tag=='string'}
def service_state():
    for attempt in range(4):
        try:return json.loads(preferences('slasher_music_service_v1').get('last','{}'))
        except (ET.ParseError,json.JSONDecodeError):time.sleep(.1)
    raise RuntimeError('Service checkpoint is being written; no stable snapshot')
def history():
    files=shell('ls','-1','/data/data/'+PACKAGE+'/shared_prefs').splitlines()
    months={}
    for name in files:
        if re.fullmatch(r'slasher_listening_v1_[0-9]{4}-[0-9]{2}\.xml',name):
            try:row=preferences(name[:-4]);months[name]=json.loads(row.get('data','{}'))
            except (ET.ParseError,json.JSONDecodeError):continue  # retry through the bounded checkpoint wait
            except RuntimeError as error:
                if 'No such file' not in str(error):raise
    return {'listenedMs':sum(x.get('listenedMs',0) for x in months.values()),'plays':sum(x.get('plays',0) for x in months.values()),'months':months}
def media_hashes(which):
    values={}
    for name in ('player-audio-01.mp3','player-audio-02.mp3'):
        path=ART/(which+'-'+name+'.hash-input');m.q.adb('pull',m.q.APP_DOWNLOADS+name,path,timeout=90);values[name]=sha(path);path.unlink()
    report['evidence']['mediaHashes_'+which]=values;save();return values
def baseline():
    assert shell('getprop','ro.kernel.qemu').strip()=='1','Disposable emulator only'
    m.q.adb('root');m.q.adb('wait-for-device')
    installed=shell('pm','path',PACKAGE).strip().removeprefix('package:');path=ART/'baseline-installed.apk.hash-input'
    m.q.adb('pull',installed,path,timeout=90);digest=sha(path);path.unlink()
    baseline_apk=ROOT/'dist/Slasher-0.9.0.apk';assert digest==sha(baseline_apk),'Preserved installed0.9 release'
    report['evidence']['baseline']={'apkSha256':digest,'media':media_hashes('before'),'downloads':downloads(),'history':history()}
    passed('preserved_09_upgrade_baseline',{'apkSha256':digest})
def observer():
    sdk=Path(os.environ.get('ANDROID_HOME',str(Path.home()/'Android/Sdk')));out=Path('/tmp/slasher-online10-observer');out.mkdir(exist_ok=True)
    # Include decorative views only in this QA observer, to measure the duplicate large cover.
    observer_source=out/'RedesignSession.java'
    observer_text=(ROOT/'scripts/player-smoke/RedesignSession.java').read_text().replace('info.flags|=AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS','info.flags|=AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS|AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS|AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS')
    observer_text=observer_text.replace('a.getRootInActiveWindow()','rootOf(a)')
    fallback='''private static AccessibilityNodeInfo rootOf(UiAutomation a){AccessibilityNodeInfo root=a.getRootInActiveWindow();if(root!=null)return root;java.util.List<android.view.accessibility.AccessibilityWindowInfo> windows=a.getWindows();for(android.view.accessibility.AccessibilityWindowInfo window:windows)if(window.isFocused()||window.isActive()){root=window.getRoot();if(root!=null)return root;}for(android.view.accessibility.AccessibilityWindowInfo window:windows)if(window.getType()==android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION){root=window.getRoot();if(root!=null)return root;}return null;}\n    '''
    observer_text=observer_text.replace('private static void event(',fallback+'private static void event(');observer_source.write_text(observer_text)
    sources=[ROOT/'scripts/lyrics-smoke/LyricsUiSnapshot.java',ROOT/'scripts/player-smoke/RedesignMotionProbe.java',observer_source]
    m.q.command('javac','-source','8','-target','8','-cp',sdk/'platforms/android-34/android.jar','-d',out,*sources)
    m.q.command(sdk/'build-tools/34.0.0/d8','--lib',sdk/'platforms/android-34/android.jar','--min-api','26','--output',out/'observer.jar',*sorted(out.glob('*.class')))
    m.q.adb('push',out/'observer.jar','/data/local/tmp/slasher-redesign.jar')
    until(lambda:m.hierarchy() is not None,'Persistent accessibility observer',90)
def identity():
    assert ARGS.expected_sha,'Requires final release SHA from owner'
    installed=shell('pm','path',PACKAGE).strip().removeprefix('package:');path=ART/'installed.apk.hash-input';m.q.adb('pull',installed,path,timeout=90)
    digest=sha(path);path.unlink();assert digest==ARGS.expected_sha==sha(ROOT/'app/build/outputs/apk/release/app-release.apk')
    report['apkSha256']=digest;report['serial']=m.q.DEVICE;report['androidApi']=shell('getprop','ro.build.version.sdk').strip();report['stage']='Final APK installed; integration checks in progress';save();passed('installed_final_release_identity')
def launch(queue=None,index=0,paused=False,attach=False):
    queue=queue or [LOCAL,SECOND];track=queue[index];raw=json.dumps(queue,ensure_ascii=False)
    if paused:
        shell('am','start-foreground-service','-n',PACKAGE+'/.PlaybackService','-a','com.slasher.app.music.QUEUE','-d',track['uri'],'--es','queue',raw,'--es','mime',track['mime'],'--es','title',track['title'],'--es','accountScope','guest','--ez','autoplay','false','--ez','restart','true',timeout=70)
    shell('am','start','-n',PACKAGE+'/.PlayerActivity','-d',track['uri'],'--es','mime',track['mime'],'--es','title',track['title'],'--es','queue',raw,'--es','accountScope','guest','--ez','attachExisting',str(attach or paused).lower(),timeout=70)
    until(lambda:m.node('player_play_pause') is not None,'Native player visible',90)
    until(lambda:m.node('player_retry') is not None or duration_seconds()>0,'Prepared source or meaningful error',120)
def check_layout(name):
    def artwork_ready():
        value=m.hierarchy();art=m.node('player_artwork',value);return value if art is not None and art.get('content-desc')=='Capa do álbum' else None
    root=until(artwork_ready,'Real cover loaded before layout capture',30);density=float(re.findall(r'\d+',shell('wm','density'))[-1])/160;bounds={}
    for name_id in ('close','more','shuffle','previous','play_pause','next','repeat','seek','lyrics','share','queue','add_collection'):
        n=m.req('player_'+name_id,root);a,b,c,d=m.q.bounds(n);w=(c-a)/density;h=(d-b)/density
        assert w>=47.5 and h>=47.5,(name_id,w,h)
        if name_id=='play_pause':assert w>=79.5 and h>=79.5
        bounds[name_id]=[round(w,1),round(h,1)]
    art=m.req('player_artwork',root);a,b,c,d=m.q.bounds(art);bounds['artwork']=[round((c-a)/density,1),round((d-b)/density,1)]
    assert art.get('content-desc')=='Capa do álbum','Real artwork loaded'
    if 'landscape' not in name:
        hero=m.req('player_cover',root);a,b,c,d=m.q.bounds(hero);bounds['heroCover']=[round((c-a)/density,1),round((d-b)/density,1)];assert (c-a)/density>=112,'Prominent clear portrait cover'
    capture(name);passed('layout_'+name,bounds)
def local():
    launch(paused=True);pause();check_layout('portrait-320dp')
    h0=history();start=time.monotonic();play();time.sleep(6.2);pause()
    def persisted_audible():
        value=history();return value if value['listenedMs']-h0['listenedMs']>=4500 else None
    h1=until(persisted_audible,'Audible checkpoint durably persisted',20)
    delta=h1['listenedMs']-h0['listenedMs'];elapsed=round((time.monotonic()-start)*1000)
    assert 4500<=delta<=elapsed+1500,(delta,elapsed);passed('actual_audible_time_recorded',{'addedMs':delta,'observedWallMs':elapsed,'history':h1})
    m.set_progress(45000);time.sleep(2);h2=history();assert h2['listenedMs']==h1['listenedMs'],(h1,h2);passed('pause_and_seek_do_not_inflate_capsule',{'beforeMs':h1['listenedMs'],'afterMs':h2['listenedMs']})
    m.q.landscape();until(lambda:m.q.bounds(m.req('player_root'))[2]>m.q.bounds(m.req('player_root'))[3],'Landscape player',40);check_layout('landscape')
    m.q.portrait();until(lambda:m.node('player_lyrics') is not None,'Portrait actions');m.set_progress(12000);click('player_lyrics');until(lambda:m.lyric_current(),'Original cached LRC');m.q.landscape();until(lambda:m.node('lyrics_lines') is not None,'Rotated lyric reader');capture('lyrics-rotation');assert not any('keeps stopping' in s.lower() for s in m.labels());passed('lyric_rotation_regression')
    click('lyrics_close');m.q.portrait()
def seed_playlist():
    shell('am','force-stop',PACKAGE);uid=re.search(r'userId=(\d+)',shell('dumpsys','package',PACKAGE)).group(1)
    name='slasher_music_v1';path='/data/data/'+PACKAGE+'/shared_prefs/'+name+'.xml'
    try:root=ET.fromstring(pull_text(path))
    except Exception:root=ET.Element('map')
    values={n.attrib.get('name'):n for n in root}
    def update(key,value):
        n=values.get(key)
        if n is None:n=ET.SubElement(root,'string',{'name':key})
        n.text=json.dumps(value,ensure_ascii=False)
    old_online=json.loads(values['onlineTracks'].text) if 'onlineTracks' in values else []
    old_groups=json.loads(values['collections'].text) if 'collections' in values else []
    online=[x for x in old_online if x.get('uri')!=ONLINE['uri']]+[ONLINE]
    group={'id':'playlist-qa-online-010','type':'playlist','name':'Escuta online QA','trackUris':[ONLINE['uri'],LOCAL['uri']]}
    update('onlineTracks',online);update('collections',[x for x in old_groups if x.get('id')!=group['id']]+[group])
    local=ART/'seeded-catalog.xml';local.write_bytes(ET.tostring(root,encoding='utf-8',xml_declaration=True));m.q.adb('push',local,path);shell('chown',uid+':'+uid,path);shell('chmod','600',path);shell('restorecon',path)
    assert all('googlevideo' not in json.dumps(x) for x in online);passed('online_playlist_metadata_only_persisted',{'collection':group,'onlineTrack':ONLINE})
def streaming():
    before=downloads();launch([ONLINE],paused=True);until(lambda:m.node('player_retry') is not None or 10<=duration_seconds()<=25,'Real online audio prepared',120)
    if m.node('player_retry') is not None:
        capture('online-provider-error');raise AssertionError('Online provider/decoder error: '+str(m.labels()))
    pause();until(lambda:service_state().get('uri')==ONLINE['uri'],'Canonical online source is active');assert 10<=duration_seconds()<=25
    until(lambda:m.req('player_seek').get('enabled')=='true','Online decoder prepared and seek control enabled',120)
    before_seconds=m.q.seconds();play();time.sleep(3.2);after_seconds=m.q.seconds();assert after_seconds>before_seconds,(before_seconds,after_seconds)
    assert service_state().get('uri')==ONLINE['uri'],'Playback sample must belong to online source'
    capture('online-playing');pause();assert downloads()==before,'Streaming did not create a download'
    state=service_state();queue=state['queue'];assert state['uri']==ONLINE['uri'] and len(queue)==1;assert 'googlevideo' not in json.dumps(state),'No expiring stream URL persisted'
    passed('live_online_audio_without_download',{'source':ONLINE['uri'],'activeUri':state['uri'],'title':text('player_title'),'nativeDurationSeconds':duration_seconds(),'positionSeconds':[before_seconds,after_seconds],'downloadFilesUnchanged':True})
    launch([ONLINE,LOCAL],paused=True);pause();assert service_state().get('uri')==ONLINE['uri'];assert len(service_state().get('queue',[]))==2
    click('player_next');until(lambda:text('player_title')==LOCAL['title'] and m.req('player_seek').get('enabled')=='true','Mixed queue advanced to local');pause();passed('mixed_online_local_queue')
    click('player_add_collection');until(lambda:any('Escuta online QA' in s for s in m.labels()),'Persisted online playlist recognized by native catalog');capture('online-playlist-chooser');shell('input','keyevent','4');passed('persisted_online_playlist_native_catalog')
def finish():
    values=media_hashes('after');assert values==report['evidence']['mediaHashes_before'];passed('original_media_bytes_unchanged')
    launch(paused=True);pause();m.set_progress(10000);capture('final-player')
    report['evidence']['finalDownloads']=downloads();report['evidence']['finalHistory']=history();passed('final_portrait_ready')
def main():
    global ARGS
    parser=argparse.ArgumentParser();parser.add_argument('--run',action='store_true');parser.add_argument('--serial',default='emulator-5558');parser.add_argument('--expected-sha');parser.add_argument('--groups',default='identity,observer,local,seed-playlist,streaming,finish');ARGS=parser.parse_args()
    if not ARGS.run:parser.error('Requires explicit exclusive device handoff --run')
    m.q.DEVICE=ARGS.serial;ART.mkdir(parents=True,exist_ok=True);m.ARGS=ARGS
    for group in ARGS.groups.split(','):
        try:
            {'baseline':baseline,'observer':observer,'identity':identity,'local':local,'seed-playlist':seed_playlist,'streaming':streaming,'finish':finish}[group]()
            old=[x for x in report['checks'] if x['name']=='group_'+group]
            if old:report.setdefault('recoveredAttempts',[]).extend(old);report['checks']=[x for x in report['checks'] if x not in old];save()
        except Exception as error:
            report['checks']=[x for x in report['checks'] if x['name']!='group_'+group]+[{'name':'group_'+group,'result':'FAIL','apkSha256':report.get('apkSha256'),'error':str(error),'traceback':traceback.format_exc()}]
            report['result']='REVIEW';save();raise
    required={'installed_final_release_identity','layout_portrait-320dp','actual_audible_time_recorded','pause_and_seek_do_not_inflate_capsule','layout_landscape','lyric_rotation_regression','online_playlist_metadata_only_persisted','live_online_audio_without_download','mixed_online_local_queue','persisted_online_playlist_native_catalog','original_media_bytes_unchanged','final_portrait_ready'}
    if any(x['result']!='PASS' for x in report['checks']):report['result']='REVIEW'
    elif not report.get('apkSha256'):report['result']='PREPARED'
    elif not required.issubset({x['name'] for x in report['checks']}):report['result']='IN_PROGRESS'
    else:report['result']='PASS';report['stage']='Native integration completed'
    save()
if __name__=='__main__':main()
