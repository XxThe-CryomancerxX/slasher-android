// Real release APK lyrics integration; run only during an assigned disposable emulator window.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {connect,forward,until,delay,apkSha256} from './android-cdp.mjs';
if(!process.argv.includes('--run'))throw Error('An exclusive disposable emulator window and --run are required.');
const pkg='com.slasher.app',device='emulator-5556',version='0.8.0',sdk=process.env.ANDROID_HOME||'/home/gabrielcamargo/Android/Sdk';
const adb=(...a)=>execFileSync('rtk',['proxy','adb','-s',device,...a],{encoding:'utf8',maxBuffer:16*1024*1024});
const adbBytes=(...a)=>execFileSync('rtk',['proxy','adb','-s',device,...a],{maxBuffer:16*1024*1024});
const sha=a=>createHash('sha256').update(a).digest('hex');
assert.equal(adb('shell','getprop','ro.kernel.qemu').trim(),'1');
const digest=apkSha256(),apk=adb('shell','pm','path',pkg).trim().replace(/^package:/,'');
assert.equal(adb('shell','sha256sum',apk).trim().split(/\s+/)[0],digest,'Installed APK must be the final release artifact');
assert.ok(!adb('shell','dumpsys','package',pkg).split('\n').find(x=>/^\s*flags=\[/.test(x))?.includes('DEBUGGABLE'));
const out='/tmp/slasher-lyrics-qa-'+version;fs.mkdirSync(out,{recursive:true});fs.mkdirSync('qa',{recursive:true});
execFileSync('rtk',['proxy','javac','-source','8','-target','8','-cp',sdk+'/platforms/android-34/android.jar','-d',out,'scripts/lyrics-smoke/LyricsUiSnapshot.java'],{stdio:'pipe'});
execFileSync('rtk',['proxy',sdk+'/build-tools/34.0.0/d8','--lib',sdk+'/platforms/android-34/android.jar','--min-api','26','--output',out+'/snapshot.jar',out+'/LyricsUiSnapshot.class'],{stdio:'pipe'});
adb('push',out+'/snapshot.jar','/data/local/tmp/slasher-lyrics-snapshot.jar');
const native=code=>execFileSync('rtk',['proxy','python3','-c',`import importlib.util,json,sys,base64,xml.etree.ElementTree as ET
s=importlib.util.spec_from_file_location('q','scripts/android-player-smoke.py');q=importlib.util.module_from_spec(s);s.loader.exec_module(q)
def helper(*args):
 for attempt in range(3):
  try:return q.adb('shell','CLASSPATH=/data/local/tmp/slasher-lyrics-snapshot.jar:/system/framework/uiautomator.jar','app_process','/system/bin','LyricsUiSnapshot',*args)
  except RuntimeError as error:
   if attempt==2 or not any(m in str(error) for m in ('Killed','Bad file descriptor')):raise
   q.time.sleep(.4)
def hierarchy():
 for attempt in range(3):
  try:
   helper('/data/local/tmp/slasher-lyrics-ui.xml')
   return ET.fromstring(q.adb('exec-out','cat','/data/local/tmp/slasher-lyrics-ui.xml'))
  except RuntimeError as error:
   if attempt==2 or not any(m in str(error) for m in ('Killed','Bad file descriptor')):raise
   q.time.sleep(.4)
q.hierarchy=hierarchy
def control(name):
 return next((n for n in q.views() if n.get('resource-id')=='com.slasher.app:id/'+name),None)
def required(name):
 return q.until(lambda:control(name),'Visible native control '+name)
def tap(name):q.tap_node(required(name))
def text(name):return required(name).get('text')or required(name).get('content-desc')or''
def selected():return next((n.get('text') for n in q.views() if n.get('resource-id')=='com.slasher.app:id/lyrics_line'and(n.get('selected')=='true'or(n.get('content-desc')or'').startswith('Verso atual.'))),None)
${code}`],{encoding:'utf8',maxBuffer:8*1024*1024});
const manualLrc="[00:00.00] A primeira luz chegou\n[00:15.00] Uma linha acompanha o som\n[00:30.00] O teste segue seu compasso\n[01:00.00] A canção desenha o caminho\n[01:30.00] O horizonte ganha outra cor\n[02:00.00] Cada passo acompanha o tempo\n[02:30.00] Um novo verso pode começar\n[03:00.00] A janela deixa a luz entrar\n[03:40.00] O nosso teste encontra o fim";
const manualPlain='A música permanece aqui.\nEstas linhas são originais do teste.\nTexto sem tempos continua sem sincronização.';
const checks=[],evidence={syntheticAudioIsNotNamedPerformance:true,providerLyricsContentStoredInArtifacts:false};
let c,initialSettings,initialAirplane,initialDensity,initialRotation,initialAccelerometer;const downloads=[],groups=[];let first,second;
const pass=name=>{checks.push({name,result:'PASS'});console.log('PASS',name)};
async function attach(){forward();c=await connect()}
async function music(){return JSON.parse(await c.invoke('getMusicState'))}
async function command(action){const r=JSON.parse(await c.invoke('musicCommand',action));assert.equal(r.ok,true,r.error)}
async function invoke(method,...args){const r=JSON.parse(await c.invoke(method,...args));assert.equal(r.ok,true,r.error);return r}
function record(uri){const name=sha(uri);try{return JSON.parse(adb('exec-out','su','0','cat','/data/data/'+pkg+'/files/lyrics/'+name+'.json'))}catch{return null}}
function cleanSummary(row){return{status:row.status,source:row.source,manual:row.manual,offsetMs:row.offsetMs,revision:row.revision,providerId:row.providerId,title:row.title,artist:row.artist,durationMs:row.durationMs,textSha256:sha(row.text||''),timedLines:(row.text||'').split('\n').filter(l=>/^\[\d+:\d/.test(l)).length}}
const shot=name=>{const path='qa/release-'+version+'-lyrics-'+name+'.png';fs.writeFileSync(path,adbBytes('exec-out','screencap','-p'));return{path,sha256:sha(fs.readFileSync(path))}};
function setText(id,value){native(`helper('--set-text','com.slasher.app:id/${id}',${JSON.stringify(Buffer.from(value).toString('base64'))})`)}
function tap(id){native(`tap(${JSON.stringify(id)})`)}
function selected(){return native('print(json.dumps(selected(),ensure_ascii=False))').trim();}
async function paused(){await until(async()=>!(await music()).nowPlaying.playing,'Music pauses');}
async function current(uri){return until(async()=>{const r=(await music()).nowPlaying;return r?.uri===uri&&r.duration>230000&&r},'Real selected audio initialized')}
async function setPosition(ms){tap('lyrics_close');native(`helper('--set-progress','com.slasher.app:id/player_seek',${JSON.stringify(String(ms))})`);await until(async()=>Math.abs((await music()).nowPlaying.position-ms)<700,'Native seek reaches requested position');tap('player_lyrics');await delay(400)}
async function saveLyrics(value){tap('lyrics_edit');native(`required('lyrics_editor')`);setText('lyrics_editor',value);tap('lyrics_save');await until(()=>record((first||{}).uri)?.text?.trim()===value.trim(),'Native editor persists manual lyrics');native("q.until(lambda: 'Manual' in text('lyrics_status'), 'Saved manual reader state')");await delay(250)}
async function download(tag){const r=await invoke('enqueueFormat',JSON.stringify({url:'http://127.0.0.1:8766/lyrics/audio.mp3?case='+tag+'-'+Date.now(),mime:'audio/mpeg',extension:'mp3',mediaTitle:'I Want to Live',artist:'Borislav Slavov'}),'Lyrics '+tag+' '+Date.now()+'.mp3');downloads.push(r.id);return until(async()=>{const row=(await c.state()).downloads.find(x=>x.id===r.id);if(row?.status==='failed')throw Error('Fixture download failed: '+row.reason);return row?.status==='completed'&&row},'Real233-second fixture download',120000)}
function geometry(label){const values=JSON.parse(native(`root=required('lyrics_root');visible=[]
for n in q.views():
 if n.get('clickable')=='true'and(n.get('resource-id')or'').startswith('com.slasher.app:id/lyrics_'):
  b=q.bounds(n);visible.append({'id':n.get('resource-id'),'bounds':b})
print(json.dumps({'root':q.bounds(root),'controls':visible},ensure_ascii=False))`));assert.ok(values.controls.length>=6);const density=Number(adb('shell','wm','density').trim().split(/\s+/).at(-1))/160;for(const node of values.controls){const[x1,y1,x2,y2]=node.bounds;assert.ok((x2-x1)/density>=47.5,node.id+' width');assert.ok((y2-y1)/density>=47.5,node.id+' height');assert.ok(x1>=values.root[0]&&x2<=values.root[2],node.id+' horizontal bounds');assert.ok(y1>=values.root[1]&&y2<=values.root[3],node.id+' vertical bounds')}evidence[label]={...values,screenshot:shot(label)}}
try{
 initialAirplane=adb('shell','settings','get','global','airplane_mode_on').trim();initialDensity=adb('shell','wm','density').trim();initialRotation=adb('shell','settings','get','system','user_rotation').trim();initialAccelerometer=adb('shell','settings','get','system','accelerometer_rotation').trim();
 adb('shell','input','keyevent','224');adb('shell','input','keyevent','82');adb('shell','am','start','-W','--activity-clear-top','-n',pkg+'/.MainActivity');await attach();const before=await c.state();assert.equal(before.appVersion,version);initialSettings=before.settings;assert.equal(before.settings.automaticLyrics,true,'Migrated settings enable the requested default lookup');
 const baseline=JSON.parse(fs.readFileSync('qa/android-upgrade-baseline-'+version+'.json'));for(const[k,v]of Object.entries(baseline.settings))assert.deepEqual(before.settings[k],v);const ms=await music();for(const id of[baseline.albumId,baseline.playlistId]){const old=[...baseline.music.albums,...baseline.music.playlists].find(x=>x.id===id),now=[...ms.albums,...ms.playlists].find(x=>x.id===id);assert.deepEqual(now,old)}for(const old of baseline.library)assert.ok(before.library.some(x=>x.uri===old.uri&&x.size===old.size));
 pass('Upgrade retains settings, downloaded files, albums and ordered playlists while defaulting automatic lyrics on');
 await c.invoke('saveSettings',JSON.stringify({...before.settings,wifiOnly:false,automaticLyrics:true,notifications:false,maxDownloads:2}));
 first=await download('automatic');
 const auto=await until(()=>{const row=record(first.uri);if(row?.status==='error'&&row.attempts>=3)throw Error('Provider unavailable after automatic retries');return row?.status==='synced'&&row},'Download-triggered synced lyrics before opening player',180000);assert.equal(auto.source,'LRCLIB');assert.ok(!auto.manual);assert.ok((auto.text||'').split('\n').length>10);evidence.automatic=cleanSummary(auto);evidence.fixture=JSON.parse(fs.readFileSync('/tmp/slasher-lyrics-fixtures/manifest.json'));
 pass('Completed music download automatically retrieves timed lyrics through real LRCLIB before the player is opened');
 await c.invoke('saveSettings',JSON.stringify({...initialSettings,wifiOnly:false,automaticLyrics:false,notifications:false,maxDownloads:2}));second=await download('disabled');await delay(2500);assert.ok(!record(second.uri)||record(second.uri).status==='empty');
 pass('Disabling automatic lyrics prevents a newly completed audio file from entering the lookup queue');
 await c.invoke('open',first.uri);await current(first.uri);await command('pause');await paused();tap('player_lyrics');await delay(350);await saveLyrics(manualLrc);assert.equal(record(first.uri).manual,true);assert.equal(record(first.uri).status,'synced');
 evidence.syncedPortrait=shot('synced-portrait');pass('The native editor saves original timestamped LRC as a manual override with real synced status');
 await setPosition(1000);await until(()=>JSON.parse(selected())==='A primeira luz chegou','First lyric becomes active after reader initialization');const p0=(await music()).nowPlaying.position;await delay(1200);assert.ok(Math.abs((await music()).nowPlaying.position-p0)<700);assert.equal(JSON.parse(selected()),'A primeira luz chegou');
 await setPosition(35000);await until(()=>JSON.parse(selected())==='O teste segue seu compasso','Seek updates active lyric');evidence.seekPosition=(await music()).nowPlaying.position;
 pass('Paused lyrics remain stable and native seeking selects the line matching actual media position');
 tap('lyrics_offset_plus');await until(()=>record(first.uri)?.offsetMs===500,'Positive lyric offset saves');native(`q.tap_node(q.until(lambda:next((n for n in q.views()if n.get('resource-id')=='com.slasher.app:id/lyrics_line'and n.get('text')=='O teste segue seu compasso'),None),'Timed line'))`);await until(async()=>Math.abs((await music()).nowPlaying.position-30500)<700,'Timed line tap seeks using saved offset');await until(()=>JSON.parse(selected())==='O teste segue seu compasso','Adjusted timed line remains active');tap('lyrics_offset_reset');await until(()=>record(first.uri)?.offsetMs===0,'Offset reset saves');
 pass('Half-second offset persists and tapping a timed line seeks to its adjusted media time; reset restores zero');
 await setPosition(14000);tap('lyrics_play_pause');await until(async()=>(await music()).nowPlaying.playing,'Lyrics play action');await until(()=>JSON.parse(selected())==='Uma linha acompanha o som','Active line advances with real media',20000);tap('lyrics_play_pause');await paused();
 pass('Real playback advances the active lyric line and the reader play/pause controls operate the service');
 native(`n=required('lyrics_lines');x1,y1,x2,y2=q.bounds(n);q.adb('shell','input','swipe',(x1+x2)//2,y2-30,(x1+x2)//2,y1+30,'300')`);await delay(300);assert.match(native("print(text('lyrics_follow'))"),/Acompanhar/);tap('lyrics_follow');assert.match(native("print(text('lyrics_follow'))"),/Acompanhando/);
 pass('Manual scrolling suspends follow and the explicit follow action returns to the current line');
 tap('lyrics_close');await c.invoke('open',second.uri);await current(second.uri);await command('pause');tap('player_lyrics');tap('lyrics_search');tap('lyrics_search_submit');const explicit=await until(()=>record(second.uri)?.status==='synced'&&record(second.uri),'Explicit search with automatic lookup disabled',180000);assert.equal(explicit.source,'LRCLIB');
 // Replace provider text before any screenshots or reports of this reader.
 first={...first};tap('lyrics_edit');setText('lyrics_editor',manualPlain);tap('lyrics_save');await until(()=>record(second.uri)?.text?.trim()===manualPlain.trim(),'Second track manual plain text saved');assert.equal(record(second.uri).status,'plain');native("q.until(lambda: 'Sem sincronização' in text('lyrics_status') and 'Manual' in text('lyrics_status'), 'Manual plain reader')");evidence.plain=shot('plain');
 pass('Explicit lookup works with automatic search disabled, and plain manual text is clearly marked unsynchronized');
 tap('lyrics_edit');tap('lyrics_remove');native(`q.tap_node(q.until(lambda:next((n for n in q.views()if n.get('resource-id')=='android:id/button1'),None),'Confirm manual removal'))`);await until(()=>record(second.uri)?.status==='empty','Clear leaves durable empty lyric');tap('lyrics_search');native("required('lyrics_search_title')");tap('lyrics_editor_cancel');tap('lyrics_edit');setText('lyrics_editor',manualPlain);tap('lyrics_save');await until(()=>record(second.uri)?.status==='plain','Restore original plain lyrics');
 pass('Removing saved lyrics preserves the audio and permits a later explicit search');
 tap('lyrics_close');const group=await invoke('createCollection','playlist','Lyrics QA '+Date.now());groups.push(group.id);await invoke('addToCollection',group.id,first.uri);await invoke('addToCollection',group.id,second.uri);await c.invoke('playCollection',group.id,first.uri);await current(first.uri);await command('pause');tap('player_lyrics');tap('lyrics_next');await current(second.uri);await command('pause');await until(()=>/Sem sincronização/.test(native("print(text('lyrics_status'))")),'Next song displays its own plain lyrics');tap('lyrics_previous');await current(first.uri);await command('pause');await until(()=>/Sincronizada/.test(native("print(text('lyrics_status'))")),'Previous restores its own timed lyrics');
 pass('Reader next/previous actions use each song’s own lyrics rather than retaining the preceding text');
 tap('lyrics_play_pause');await until(async()=>(await music()).nowPlaying.playing,'Background music start');const preHome=(await music()).nowPlaying.position;adb('shell','input','keyevent','3');await delay(2200);assert.ok((await music()).nowPlaying.position>preHome+1200);await command('pause');
 pass('Opening or leaving the lyrics screen preserves real background playback');
 c.close();c=null;adb('shell','am','force-stop',pkg);adb('shell','cmd','connectivity','airplane-mode','enable');assert.equal(adb('shell','settings','get','global','airplane_mode_on').trim(),'1');adb('shell','am','start','-W','-n',pkg+'/.MainActivity');await attach();await c.invoke('open',first.uri);await current(first.uri);await command('pause');tap('player_lyrics');await until(()=>/Sincronizada.*Manual/.test(native("print(text('lyrics_status'))")),'Manual cached lyrics reload offline after process restart');assert.equal(record(first.uri).text.trim(),manualLrc.trim());evidence.offline=shot('offline-cached');
 pass('Manual lyrics survive process restart and render from local cache with airplane mode enabled');
 adb('shell','cmd','connectivity','airplane-mode',initialAirplane==='1'?'enable':'disable');
 tap('lyrics_close');adb('shell','am','start','-W','--activity-clear-top','-n',pkg+'/.MainActivity');await c.invoke('saveSettings',JSON.stringify({...initialSettings,theme:'light',automaticLyrics:false,wifiOnly:false,notifications:false}));c.close();c=null;adb('shell','wm','density','540');adb('shell','settings','put','system','accelerometer_rotation','0');adb('shell','settings','put','system','user_rotation','0');await delay(900);adb('shell','am','start','-W','--activity-clear-top','-n',pkg+'/.MainActivity');await attach();await c.invoke('open',first.uri);await current(first.uri);await command('pause');tap('player_lyrics');await delay(500);geometry('light-320-portrait');
 adb('shell','settings','put','system','user_rotation','1');await delay(800);geometry('320-landscape');
 pass('The timed reader retains48dp controls within320dp portrait and landscape window bounds');
 const manifest=JSON.parse(fs.readFileSync('/tmp/slasher-lyrics-fixtures/manifest.json'));evidence.finalAudioHashes=[];for(const row of[first,second]){const target=out+'/unchanged-'+row.id+'.mp3';adb('pull','/sdcard/Android/data/'+pkg+'/files/Download/'+row.fileName,target);const actual=sha(fs.readFileSync(target));assert.equal(actual,manifest.sha256);evidence.finalAudioHashes.push({id:row.id,sha256:actual})}
 pass('Lyrics editing, clearing, timing and playback leave the downloaded MP3 bytes unchanged');
 fs.writeFileSync('qa/android-lyrics-'+version+'.json',JSON.stringify({result:'PASS',testedAt:new Date().toISOString(),version,apkSha256:digest,harnessSha256:sha(fs.readFileSync('scripts/android-lyrics-smoke.mjs')),device:'isolatedAndroid14/API34 emulator-5556',checks,evidence,providerAudioCaveat:'Original synthetic tone tagged with a documented provider lookup signature. This tests metadata retrieval and player clock behavior; it is not the named recording or acoustic recognition.'},null,2)+'\n');fs.rmSync('qa/android-lyrics-'+version+'-failure.json',{force:true});console.log(checks.length+' lyrics integration checks passed');
}catch(error){fs.writeFileSync('qa/android-lyrics-'+version+'-failure.json',JSON.stringify({result:'FAIL',testedAt:new Date().toISOString(),version,apkSha256:digest,checks,error:String(error.stack||error)},null,2)+'\n');throw error}
finally{
 if(c){c.close();c=null}
 try{adb('shell','cmd','connectivity','airplane-mode',initialAirplane==='1'?'enable':'disable');if(initialRotation!==undefined)adb('shell','settings','put','system','user_rotation',initialRotation);if(initialAccelerometer!==undefined)adb('shell','settings','put','system','accelerometer_rotation',initialAccelerometer);const override=initialDensity?.match(/Override density:\s*(\d+)/);adb('shell','wm','density',override?override[1]:'reset')}catch{}
 if(!c)try{adb('shell','am','start','-W','--activity-clear-top','-n',pkg+'/.MainActivity');await attach()}catch{}
 if(c){try{const raw=JSON.parse(await c.invoke('musicCommand','stop'))}catch{}for(const id of groups)try{await c.invoke('deleteCollection',id)}catch{}for(const id of downloads)try{await c.invoke('deleteDownload',id,true)}catch{}if(initialSettings)try{await c.invoke('saveSettings',JSON.stringify(initialSettings))}catch{}c.close()}
}
