#!/usr/bin/env python3
"""Native 0.9 QA on an exclusively assigned, disposable rooted emulator.

No main-WebView/CDP dependency. Original local audio/LRC only; the public lyrics
provider is deliberately excluded. Installation is a separate release handoff.
"""
import argparse
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import atexit
import time
import traceback
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location('player_qa',ROOT/'scripts/android-player-smoke.py')
q=importlib.util.module_from_spec(spec);spec.loader.exec_module(q)
PACKAGE='com.slasher.app'
OUT=ROOT/'qa'
REPORT=OUT/'android-player-0.9.0.json'
ARTIFACTS=OUT/'player-0.9.0'
FIXTURES=Path('/tmp/slasher-player-fixtures')
SESSION=None
def close_observer():
    if SESSION is not None and SESSION.stdin is not None:
        try:SESSION.stdin.close();SESSION.wait(timeout=3)
        except (OSError,subprocess.TimeoutExpired):pass
ITEMS=[{'uri':f'content://{PACKAGE}.files/player-audio-0{i}.mp3','title':title,'mime':'audio/mpeg'} for i,title in [(1,'Maré de teste'),(2,'Segunda faixa')]]

def shell(*args,**kw):return q.adb('shell',shlex.join(map(str,args)),**kw)
def sha(path):return hashlib.sha256(Path(path).read_bytes()).hexdigest()
def request(action,**values):
    global SESSION
    if SESSION is None:
        SESSION=subprocess.Popen(['rtk','proxy','adb','-s',q.DEVICE,'shell','env','CLASSPATH=/data/local/tmp/slasher-redesign.jar:/system/framework/uiautomator.jar','app_process','/system/bin','RedesignSession'],cwd=ROOT,stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=open('/tmp/slasher-redesign-observer.log','w'),text=True,bufsize=1)
        atexit.register(close_observer)
    SESSION.stdin.write(json.dumps({'action':action,**values})+'\n');SESSION.stdin.flush()
    while True:
        line=SESSION.stdout.readline()
        if not line:raise RuntimeError('Persistent accessibility observer stopped')
        if line.startswith('SLASHERQA:'):
            result=json.loads(line.removeprefix('SLASHERQA:'))
            if not result.get('ok'):raise RuntimeError(str(result))
            return result
def hierarchy():
    for attempt in range(3):
        try:
            root=ET.fromstring(request('snapshot')['xml'])
            tutorial=next((n for n in root.iter('node') if n.get('resource-id')=='android:id/ok' and any(x.get('resource-id')=='android:id/immersive_cling_title' for x in root.iter('node'))),None)
            if tutorial is not None:q.tap_node(tutorial);continue
            return root
        except (RuntimeError,ET.ParseError,subprocess.TimeoutExpired):
            if attempt==2:raise
            time.sleep(.5)
    raise RuntimeError('Accessibility unavailable')
q.hierarchy=hierarchy
def tap_node(n):
    assert n.get('enabled')!='false','Control disabled: '+str(n.attrib);x1,y1,x2,y2=q.bounds(n);request('tap',x=(x1+x2)//2,y=(y1+y2)//2);time.sleep(.15)
q.tap_node=tap_node

def node(name,root=None):
    return next((n for n in (root if root is not None else hierarchy()).iter('node') if n.get('resource-id')==PACKAGE+':id/'+name),None)
def req(name,root=None):
    n=node(name,root);assert n is not None,'Visible native '+name;return n
def click(name):
    observed={}
    def ready():
        n=node(name)
        if n is not None:observed.update(n.attrib)
        return n if n is not None and n.get('enabled')!='false' else None
    try:q.tap_node(q.until(ready,'Enabled native '+name,30))
    except Exception as error:raise RuntimeError(f'{name}: {error}; last observation={observed}') from error
def text(name):
    n=req(name);return n.get('text') or n.get('content-desc') or ''
def set_progress(ms):
    request('progress',value=ms)
    time.sleep(.4)
def capture(name):
    ARTIFACTS.mkdir(exist_ok=True)
    (ARTIFACTS/(name+'.png')).write_bytes(q.adb('exec-out','screencap','-p',text=False,timeout=40))
    (ARTIFACTS/(name+'.xml')).write_bytes(ET.tostring(hierarchy(),encoding='utf-8'))
def launch(index=0,attach=False):
    shell('am','start','-n',PACKAGE+'/.PlayerActivity','-d',ITEMS[index]['uri'],'--es','mime','audio/mpeg','--ez','attachExisting',str(attach).lower(),'--es','title',ITEMS[index]['title'],'--es','queue',json.dumps(ITEMS,ensure_ascii=False),timeout=45)
    def prepared():
        try:return node('player_play_pause') is not None and q.seconds('duration')>=50
        except RuntimeError as error:
            if 'No active accessibility root' in str(error):return False
            raise
    q.until(prepared,'Native MediaPlayer prepared',60)
def labels(root=None):return [n.get('text') or n.get('content-desc') or '' for n in (root if root is not None else hierarchy()).iter('node')]
def lyric_current(root=None):
    return [n.get('text') for n in (root if root is not None else hierarchy()).iter('node') if n.get('resource-id')==PACKAGE+':id/lyrics_line' and (n.get('selected')=='true' or n.get('content-desc','').startswith('Verso atual.'))]
def readreport():return json.loads(REPORT.read_text()) if REPORT.exists() else {'version':'0.9.0','checks':[],'evidence':{},'limitations':['Software API26 emulator, no physical-device listening or hardware frame-rate claim.','Direct native launch; old bundled main WebView and public lyric-provider network lookup are outside this run.']}
report=readreport()
for check in report['checks']:check.setdefault('apkSha256',report.get('apkSha256'))
def save():REPORT.write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n')
def passed(name,details=None):
    report['checks']=[x for x in report['checks'] if x['name']!=name]+[{'name':name,'result':'PASS','apkSha256':report.get('apkSha256'),**({'details':details} if details is not None else {})}];save();print('PASS',name,flush=True)

def identity():
    apk=ROOT/'app/build/outputs/apk/release/app-release.apk';installed=shell('pm','path',PACKAGE).strip().removeprefix('package:')
    pulled=Path('/tmp/slasher-redesign-installed.apk');q.adb('pull',installed,pulled,timeout=90)
    assert sha(pulled)==ARGS.expected_sha==sha(apk),'Installed final APK hash'
    report.setdefault('apkHistory',[])
    if report.get('apkSha256') and report['apkSha256']!=sha(apk) and report['apkSha256'] not in report['apkHistory']:report['apkHistory'].append(report['apkSha256'])
    report['apkSha256']=sha(apk);report['serial']=q.DEVICE;report['androidApi']=shell('getprop','ro.build.version.sdk').strip();save();passed('installed_release_identity',{'sha256':sha(apk)})

def prepare():
    assert shell('getprop','ro.kernel.qemu').strip()=='1','Disposable emulator only'
    q.adb('root');q.adb('wait-for-device')
    identity()
    sdk=Path(os.environ.get('ANDROID_HOME',str(Path.home()/'Android/Sdk')));helper=Path('/tmp/slasher-redesign-helper');helper.mkdir(exist_ok=True)
    sources=[ROOT/'scripts/lyrics-smoke/LyricsUiSnapshot.java',ROOT/'scripts/player-smoke/RedesignMotionProbe.java',ROOT/'scripts/player-smoke/RedesignSession.java']
    q.command('javac','-source','8','-target','8','-cp',sdk/'platforms/android-34/android.jar','-d',helper,*sources)
    q.command(sdk/'build-tools/34.0.0/d8','--lib',sdk/'platforms/android-34/android.jar','--min-api','26','--output',helper/'snapshot.jar',*sorted(helper.glob('*.class')))
    q.adb('push',helper/'snapshot.jar','/data/local/tmp/slasher-redesign.jar')
    shell('am','force-stop',PACKAGE);shell('mkdir','-p',q.APP_DOWNLOADS)
    for i in (1,2):q.adb('push',FIXTURES/f'player-audio-0{i}.mp3',q.APP_DOWNLOADS)
    # Manual cache records intentionally block automatic network requests.
    private='/data/data/'+PACKAGE
    uid=re.search(r'userId=(\d+)',shell('dumpsys','package',PACKAGE)).group(1)
    shell('mkdir','-p',private+'/files/lyrics',private+'/shared_prefs')
    lines=['A maré encontra o horizonte','O vento desenha outro caminho','A luz atravessa esta janela','Cada passo acompanha o som','Nossa história segue devagar','Este verso é um teste original','A cidade respira em silêncio','Voltamos ao início da canção','Os segundos guardam movimento','Um novo compasso para seguir','Esta linha encontra seu lugar','E a música continua aqui','O horizonte volta a aparecer','O tempo acompanha este refrão','Uma pausa para respirar','O som se despede devagar','A última luz fica no ar','Terminamos juntos esta canção','Outro instante para lembrar','E o silêncio encontra seu lugar']
    lrc='\n'.join(f'[{i*3//60:02d}:{i*3%60:02d}.00] {s}' for i,s in enumerate(lines))
    for item in ITEMS:
        row={'uri':item['uri'],'status':'synced','source':'Manual','text':lrc,'manual':True,'userEdited':True,'blockedAuto':True,'revision':1,'offsetMs':0,'instrumental':False,'error':'','updatedAt':int(time.time()*1000)}
        tmp=Path('/tmp/slasher-redesign-lyric.json');tmp.write_text(json.dumps(row,ensure_ascii=False));target=private+'/files/lyrics/'+hashlib.sha256(item['uri'].encode()).hexdigest()+'.json';q.adb('push',tmp,target)
    prefs=Path('/tmp/slasher-redesign-prefs.xml');prefs.write_text('<?xml version="1.0" encoding="utf-8"?><map><string name="settings">{&quot;theme&quot;:&quot;dark&quot;,&quot;automaticLyrics&quot;:false,&quot;wifiOnly&quot;:false}</string></map>')
    q.adb('push',prefs,private+'/shared_prefs/slasher_v1.xml');shell('chown','-R',uid+':'+uid,private+'/shared_prefs',private+'/files/lyrics');shell('restorecon','-R',private)
    report['evidence']['fixtureSource']='Original synthesized 60-second MP3s, 320 kbps, embedded artwork; original 3-second LRC intervals; no provider response.'

def hashes(which):
    result={}
    for i in (1,2):
        name=f'player-audio-0{i}.mp3';target=Path('/tmp')/('slasher-redesign-'+which+'-'+name);q.adb('pull',q.APP_DOWNLOADS+name,target);result[name]=sha(target);assert result[name]==sha(FIXTURES/name),'Media bytes preserved'
    report['evidence']['mediaSha256_'+which]=result;save();passed('media_hash_'+which,result)

def light_theme():
    shell('am','force-stop',PACKAGE)
    path='/data/data/'+PACKAGE+'/shared_prefs/slasher_v1.xml';local=Path('/tmp/slasher-redesign-theme.xml')
    uid=re.search(r'userId=(\d+)',shell('dumpsys','package',PACKAGE)).group(1)
    q.adb('pull',path,local);original=local.read_text();local.write_text(original.replace('&quot;dark&quot;','&quot;light&quot;').replace('"dark"','"light"'));q.adb('push',local,path);shell('chown',uid+':'+uid,path);shell('chmod','600',path);shell('restorecon',path)
    launch();q.set_playing(False);capture('light-theme');assert req('player_artwork').get('content-desc')=='Capa do álbum';passed('light_theme_artwork_player')
    shell('am','force-stop',PACKAGE);local.write_text(original.replace('&quot;light&quot;','&quot;dark&quot;').replace('"light"','"dark"'));q.adb('push',local,path);shell('chown',uid+':'+uid,path);shell('chmod','600',path);shell('restorecon',path);launch();q.set_playing(False)

def layout(name):
    root=hierarchy();density=float(re.findall(r'\d+',shell('wm','density'))[-1])/160
    measured={}
    for control in ('close','more','shuffle','previous','play_pause','next','repeat','seek','lyrics','share','queue','add_collection'):
        n=req('player_'+control,root);x1,y1,x2,y2=q.bounds(n);w=(x2-x1)/density;h=(y2-y1)/density
        assert w>=47.5 and h>=47.5,(control,w,h)
        if control=='play_pause':assert w>=79.5 and h>=79.5
        measured[control]=[round(w,1),round(h,1)]
    assert req('player_artwork',root).get('content-desc')=='Capa do álbum'
    assert req('player_title',root).get('text') in ('Maré de teste','Segunda faixa')
    capture(name);passed('layout_'+name,measured)

def controls():
    launch();q.set_playing(False);click('player_queue');q.tap_label('Maré de teste');q.until(lambda:text('player_title')=='Maré de teste' and req('player_seek').get('enabled')=='true','First queue item prepared');q.set_playing(False);set_progress(12000);a=q.seconds();time.sleep(1.2);b=q.seconds();assert abs(a-b)<=1
    q.set_playing(True);a=q.seconds();time.sleep(2);b=q.seconds();assert b>a,(a,b)
    passed('native_play_pause_seek_clock',{'pausedSeconds':[12,a],'playingSeconds':[a,b]})
    q.set_playing(False);set_progress(20000)
    click('player_more');menu=labels()
    for value in ('Letras da música','Adicionar a álbum ou playlist','Voltar 10 segundos','Avançar 10 segundos','Compartilhar arquivo','Fila de reprodução'):assert value in menu,value
    capture('overflow');q.tap_label('Voltar 10 segundos');assert 8<=q.seconds()<=12
    click('player_more');q.tap_label('Avançar 10 segundos');assert 18<=q.seconds()<=22
    click('player_more');q.tap_label('Velocidade ·',partial=True);q.tap_label('1,5×');click('player_more');assert any('1,5×' in s for s in labels());q.tap_label('Velocidade ·',partial=True);q.tap_label('Normal · 1×')
    passed('native_overflow_skip_speed')
    navigation(False)

def navigation(initialize=True):
    if initialize:
        if 'Fila de reprodução · 2' in labels():q.tap_label('FECHAR')
        click('player_queue');q.tap_label('Maré de teste');q.until(lambda:text('player_title')=='Maré de teste' and req('player_seek').get('enabled')=='true','First queue item prepared');q.set_playing(False)
    click('player_shuffle');assert 'ativada' in q.description('shuffle');click('player_shuffle')
    click('player_repeat');assert 'ativado' in q.description('repeat');click('player_repeat')
    click('player_next');q.until(lambda:text('player_title')=='Segunda faixa','Next real queue item');click('player_previous');q.until(lambda:text('player_title')=='Maré de teste','Previous real queue item')
    click('player_queue');assert 'Fila de reprodução · 2' in labels();q.tap_label('FECHAR')
    click('player_add_collection');q.until(lambda:'Adicionar música a…' in labels() and 'Criar álbum' in labels() and 'Criar playlist' in labels(),'Collection chooser');capture('add-collection');shell('input','keyevent','4')
    passed('native_queue_shuffle_repeat_collection')
    q.set_playing(True);set_progress(5000);before=q.seconds();shell('input','keyevent','3');time.sleep(3);launch(attach=True);after=q.seconds();assert after>before,(before,after);passed('background_media_clock_continues',{'beforeSeconds':before,'afterSeconds':after})

def motion_sample(name,duration=10500):
    data=request('sample',duration=duration)['frames'];(ARTIFACTS/(name+'.json')).write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n')
    bytext={};active_positions={};active_heights={};currents=[]
    for frame in data:
        for row in frame['rows']:
            bytext.setdefault(row['text'],set()).add(row['bounds'][1])
            if row['description'].startswith('Verso atual.'):
                active_positions.setdefault(row['text'],set()).add(row['bounds'][1])
                active_heights[row['text']]=row['bounds'][3]-row['bounds'][1]
                if row['text'] not in currents:currents.append(row['text'])
    partial=any(any(0<abs(b-a)<active_heights[k]*.9 for a,b in zip(sorted(v),sorted(v)[1:])) for k,v in active_positions.items())
    result={'samples':len(data),'distinctActiveLines':currents,'maximumDistinctYPositionsPerLine':max(map(len,bytext.values()),default=0),'maximumDistinctYPositionsPerActiveLine':max(map(len,active_positions.values()),default=0),'observedPartialWithinRowMovement':partial,'activeLinePositions':{k:sorted(v) for k,v in active_positions.items()},'activeLineHeights':active_heights};report['evidence'][name]=result;save();return result

def lyrics():
    q.set_playing(False);set_progress(12000);click('player_lyrics');q.until(lambda:lyric_current(),'Original synced lyric loaded',30);capture('lyrics-initial')
    assert 'Acompanhando' in text('lyrics_follow');click('lyrics_play_pause');sample=motion_sample('lyrics-adjacent-motion');assert len(sample['distinctActiveLines'])>=2,'Playback changes active LRC line'
    assert sample['observedPartialWithinRowMovement'],'Observed partial native movement within one active line (distinct from a whole-row snap)'
    passed('lyrics_adjacent_motion_observed',sample)
    listing=req('lyrics_lines');x1,y1,x2,y2=q.bounds(listing);shell('input','swipe',(x1+x2)//2,y2-40,(x1+x2)//2,y1+40,600);assert text('lyrics_follow')=='Acompanhar';capture('lyrics-drag-interrupt');time.sleep(1);assert text('lyrics_follow')=='Acompanhar';passed('lyrics_drag_interrupts_follow')
    click('lyrics_follow');assert text('lyrics_follow')=='Acompanhando';q.until(lambda:lyric_current(),'Follow current line');capture('lyrics-follow-resumed');passed('lyrics_explicit_follow_resumes')
    click('lyrics_close');q.set_playing(False);set_progress(3000);click('player_lyrics');q.until(lambda:lyric_current()==['O vento desenha outro caminho'],'Backward seek snaps current original line');capture('lyrics-backward-seek');passed('lyrics_backward_seek')
    shell('settings','put','global','animator_duration_scale','0');click('lyrics_play_pause');result=motion_sample('lyrics-reduced-motion',4200);assert len(result['distinctActiveLines'])>=2;capture('lyrics-reduced-motion');passed('lyrics_animators_disabled_still_follow',result)
    shell('settings','put','global','animator_duration_scale','1');q.landscape()
    def rotated_reader():
        r=hierarchy();reader=node('lyrics_root',r)
        if reader is None:return None
        x1,y1,x2,y2=q.bounds(reader)
        return reader if x2-x1>y2-y1 and node('lyrics_play_pause',r) is not None else None
    q.until(rotated_reader,'Landscape lyric reader remains usable',40);capture('rotated-during-lyrics');passed('rotation_during_lyrics_no_crash')
    if node('lyrics_close') is not None:click('lyrics_close')
    q.portrait();q.until(lambda:node('player_play_pause') is not None,'Return portrait')

def main():
    global ARGS
    parser=argparse.ArgumentParser();parser.add_argument('--run',action='store_true');parser.add_argument('--serial',default='emulator-5558');parser.add_argument('--expected-sha',required=True);parser.add_argument('--groups',default='prepare,hash-before,layout,controls,lyrics,hash-after,finish');ARGS=parser.parse_args()
    if not ARGS.run:parser.error('Requires explicit exclusive emulator --run handoff')
    q.DEVICE=ARGS.serial;OUT.mkdir(exist_ok=True);ARTIFACTS.mkdir(exist_ok=True)
    for group in ARGS.groups.split(','):
        try:
            if group=='prepare':prepare()
            elif group=='identity':identity()
            elif group=='start':
                shell('am','force-stop',PACKAGE);q.portrait();launch();q.set_playing(False)
            elif group=='resume':
                if node('lyrics_close') is not None:click('lyrics_close')
                q.portrait();launch(attach=True);q.set_playing(False)
            elif group=='hash-before':hashes('before')
            elif group=='layout':
                launch();q.set_playing(False);q.portrait();layout('portrait');shell('wm','size','480x800');shell('wm','density','240');time.sleep(2);layout('320dp');shell('wm','size','reset');shell('wm','density','reset');time.sleep(2);q.landscape();layout('landscape');q.portrait()
            elif group=='controls':controls()
            elif group=='navigation':navigation()
            elif group=='lyrics':lyrics()
            elif group=='hash-after':hashes('after')
            elif group=='light':light_theme()
            elif group=='light-capture':
                launch();q.set_playing(False);capture('light-theme');assert req('player_artwork').get('content-desc')=='Capa do álbum';passed('light_theme_artwork_player')
            elif group=='compact':shell('wm','size','320x711');shell('wm','density','160');time.sleep(2);q.portrait()
            elif group=='finish':
                shell('wm','size','reset');shell('wm','density','reset');q.portrait();launch();q.set_playing(False);set_progress(10000);capture('final-portrait');passed('portrait_ready_for_rea')
            else:raise ValueError(group)
            recovered=['group_'+group]+(['group_controls'] if group=='navigation' else [])+(['group_light'] if group=='light-capture' else [])
            old=[x for x in report['checks'] if x['name'] in recovered and x['result']=='FAIL']
            if old:
                report.setdefault('harnessRecoveries',[]).extend(old);report['checks']=[x for x in report['checks'] if x not in old];save()
        except Exception as error:
            report['checks']=[x for x in report['checks'] if x['name']!='group_'+group]+[{'name':'group_'+group,'result':'FAIL','error':str(error),'traceback':traceback.format_exc()}];save();raise
    report['result']='PASS' if all(x['result']=='PASS' for x in report['checks']) else 'REVIEW';save()
if __name__=='__main__':main()
