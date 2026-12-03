// 0.7 release integration on the disposable API 34 emulator only.
// Uses real bridge/storage, MediaPlayer, MediaSession and generated audio files.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {connect,forward,until,delay,apkSha256} from './android-cdp.mjs';

if(!process.argv.includes('--run'))throw Error('Pass --run only in the assigned disposable-emulator QA window.');
const device='emulator-5556',pkg='com.slasher.app',version='0.7.0';
const adb=(...args)=>execFileSync('rtk',['proxy','adb','-s',device,...args],{encoding:'utf8',maxBuffer:32*1024*1024});
const adbBytes=(...args)=>execFileSync('rtk',['proxy','adb','-s',device,...args],{maxBuffer:32*1024*1024});
assert.equal(adb('shell','getprop','ro.kernel.qemu').trim(),'1','Disposable emulator only');
const digest=apkSha256(),installed=adb('shell','pm','path',pkg).trim().replace(/^package:/,'');
assert.equal(adb('shell','sha256sum',installed).trim().split(/\s+/)[0],digest,'Installed exact release artifact');
assert.ok(!adb('shell','dumpsys','package',pkg).split('\n').find(x=>/^\s*flags=\[/.test(x))?.includes('DEBUGGABLE'),'Nondebuggable release');
const out='/tmp/slasher-music-'+version;fs.mkdirSync(out,{recursive:true});fs.mkdirSync('qa',{recursive:true});
const helper=out+'/snapshot';fs.mkdirSync(helper,{recursive:true});const sdk=process.env.ANDROID_HOME||'/home/gabrielcamargo/Android/Sdk';
execFileSync('rtk',['proxy','javac','-source','8','-target','8','-cp',sdk+'/platforms/android-34/android.jar','-d',helper,'scripts/player-smoke/PlayerUiSnapshot.java'],{stdio:'pipe'});
execFileSync('rtk',['proxy',sdk+'/build-tools/34.0.0/d8','--lib',sdk+'/platforms/android-34/android.jar','--min-api','26','--output',helper+'/snapshot.jar',helper+'/PlayerUiSnapshot.class'],{stdio:'pipe'});
adb('push',helper+'/snapshot.jar','/data/local/tmp/slasher-player-snapshot.jar');
const native=code=>execFileSync('rtk',['proxy','python3','-c',`import importlib.util,json,sys\ns=importlib.util.spec_from_file_location('q','scripts/android-player-smoke.py');q=importlib.util.module_from_spec(s);s.loader.exec_module(q)
_snapshot=q.hierarchy
def _snapshot_transport_retry():
 for attempt in range(3):
  try:return _snapshot()
  except RuntimeError as error:
   if attempt==2 or not any(message in str(error) for message in ('Killed','Bad file descriptor')):raise
   print('Retrying shell UiAutomation snapshot transport',file=sys.stderr);q.time.sleep(.4)
q.hierarchy=_snapshot_transport_retry
${code}`],{encoding:'utf8',maxBuffer:8*1024*1024});
let c,coverId,initialSettings,initialNotificationGranted,initialKeyguardDisabled,hiddenFixture=false;const ids=[],checks=[],evidence={};
const sha=value=>createHash('sha256').update(value).digest('hex');
const pass=name=>{checks.push({name,result:'PASS'});console.log('PASS',name)};
async function attach(){forward();c=await connect();}
async function music(){return JSON.parse(await c.invoke('getMusicState'));}
async function command(action){return JSON.parse(await c.invoke('musicCommand',action));}
async function mutate(method,...args){const answer=JSON.parse(await c.invoke(method,...args));assert.equal(answer.ok,true,answer.error);return answer;}
function collection(state,id){return[...(state.albums||[]),...(state.playlists||[])].find(x=>x.id===id);}
function localPath(name){assert.equal(path.basename(name),name);return'/sdcard/Android/data/'+pkg+'/files/Download/'+name;}
const shot=name=>fs.writeFileSync('qa/release-'+version+'-music-'+name+'.png',adbBytes('exec-out','screencap','-p'));
function nativeNodes(){return JSON.parse(native(`print(json.dumps([dict(n.attrib) for n in q.views()],ensure_ascii=False))`));}
async function systemMedia(title,label){
 adb('shell','cmd','statusbar','expand-notifications');
 const nodes=await until(()=>{const rows=nativeNodes();return rows.some(n=>(n.text||'').includes(title))&&rows},'Actual Android media card: '+title,20000);
 const controls=nodes.filter(n=>(n['resource-id']||'').startsWith('com.android.systemui:')&&(/media_(play_pause|prev|next)|action[0-9]/.test(n['resource-id'])||/^(Pause|Play|Previous|Next|Pausar|Reproduzir|Anterior|Próxima)$/.test(n['content-desc']||'')));
 assert.ok(controls.length>=2,'System media card exposes actual transport controls');
 fs.writeFileSync('qa/music-system-media-'+version+'-'+label+'.json',JSON.stringify(nodes,null,2)+'\n');shot(label);adb('shell','cmd','statusbar','collapse');return controls;
}
async function terminal(id){return until(async()=>{const row=(await c.state()).downloads.find(x=>x.id===id);if(row?.status==='failed')throw Error(row.reason);return row?.status==='completed'&&row},'Generated MP3 conversion',120000);}
async function playing(uri){return until(async()=>{const row=(await music()).nowPlaying;return row?.uri===uri&&row.playing&&row.duration>30000&&row},'Real service plays selected music',60000);}
function coverFromMp3(bytes){
 assert.equal(bytes.subarray(0,3).toString(),'ID3','Converted MP3 has ID3 metadata');
 const tagSize=((bytes[6]&127)<<21)|((bytes[7]&127)<<14)|((bytes[8]&127)<<7)|(bytes[9]&127);let offset=10;
 while(offset+10<=10+tagSize){const name=bytes.subarray(offset,offset+4).toString();const length=bytes.readUInt32BE(offset+4);if(!name.trim()||length===0)break;assert.ok(offset+10+length<=10+tagSize);const data=bytes.subarray(offset+10,offset+10+length);if(name==='APIC'){assert.equal(data[0],0);let p=data.indexOf(0,1);assert.ok(p>1);assert.equal(data.subarray(1,p).toString(),'image/jpeg');assert.equal(data[++p],3);p=data.indexOf(0,p+1);assert.ok(p>=0);return data.subarray(p+1)}offset+=10+length;}
 throw Error('ID3 APIC cover missing');
}
try{
 const permission=adb('shell','dumpsys','package',pkg).split('\n').find(x=>x.includes('android.permission.POST_NOTIFICATIONS:'))?.trim()||'not reported';
 initialNotificationGranted=/granted=true/.test(permission);evidence.notificationPermissionBefore=permission;
 if(initialNotificationGranted){adb('shell','pm','revoke',pkg,'android.permission.POST_NOTIFICATIONS');adb('shell','am','start','-W','-n',pkg+'/.MainActivity');}
 initialKeyguardDisabled=adb('shell','locksettings','get-disabled').trim();assert.ok(['true','false'].includes(initialKeyguardDisabled));evidence.keyguardInitiallyDisabled=initialKeyguardDisabled==='true';
 await attach();const initial=await c.state();assert.equal(initial.appVersion,version);initialSettings=initial.settings;
 const baselineFile='qa/android-upgrade-baseline-'+version+'.json';
 if(fs.existsSync(baselineFile)){
  const baseline=JSON.parse(fs.readFileSync(baselineFile));assert.deepEqual(initial.settings,baseline.settings);
  for(const old of baseline.downloads.filter(x=>x.status==='completed')){const row=initial.downloads.find(x=>x.id===old.id);assert.ok(row);for(const field of['fileName','uri','outputSize'])assert.equal(row[field],old[field]);}
  for(const old of baseline.library)assert.ok(initial.library.some(x=>x.uri===old.uri&&x.size===old.size));
  pass('In-place upgrade retains prior settings, completed files and library URIs');
 }
 await c.invoke('saveSettings',JSON.stringify({...initial.settings,notifications:false,wifiOnly:false,maxDownloads:2}));
 let state=await music();const one=state.tracks.find(x=>x.uri.endsWith('/player-audio-01.mp3')),two=state.tracks.find(x=>x.uri.endsWith('/player-audio-02.mp3'));
 assert.ok(one&&two,'Generated 60-second MP3 fixtures are authorized audio');
 const sourceBefore=Object.fromEntries(['player-audio-01.mp3','player-audio-02.mp3'].map(name=>[name,adb('shell','sha256sum',localPath(name)).trim().split(/\s+/)[0]]));
 assert.ok(state.tracks.every(x=>x.uri.startsWith('content://')&&x.mime.startsWith('audio/')));assert.ok(state.suggestions.length<=12);
 pass('Music state contains genuine local audio and bounded actual suggestions');

 const suffix=Date.now().toString(36),album=(await mutate('createCollection','album','QA Álbum '+suffix)).id,list=(await mutate('createCollection','playlist','QA Playlist '+suffix)).id;ids.push(album,list);
 assert.equal(JSON.parse(await c.invoke('createCollection','album','QA Álbum '+suffix)).ok,false);
 assert.equal(JSON.parse(await c.invoke('createCollection','album','   ')).ok,false);
 await mutate('addToCollection',album,one.uri);await mutate('addToCollection',list,one.uri);await mutate('addToCollection',list,two.uri);await mutate('addToCollection',list,one.uri);
 assert.equal(JSON.parse(await c.invoke('addToCollection',list,'https://example.org/remote.mp3')).ok,false);
 state=await music();assert.equal(collection(state,album).trackCount,1);assert.equal(collection(state,list).trackCount,2);assert.deepEqual(collection(state,list).trackUris,[one.uri,two.uri]);
 await mutate('moveCollectionTrack',list,two.uri,-1);assert.deepEqual(collection(await music(),list).trackUris,[two.uri,one.uri]);await mutate('moveCollectionTrack',list,two.uri,1);
 await mutate('renameCollection',album,'QA Álbum renomeado '+suffix);await mutate('renameCollection',list,'QA Playlist renomeada '+suffix);
 pass('Real album/playlist CRUD rejects invalid data, deduplicates membership and persists track ordering');

 adb('shell','mv',localPath('player-audio-02.mp3'),localPath('.music-qa-hidden-audio.mp3'));hiddenFixture=true;
 state=await music();assert.equal(collection(state,list).trackCount,2);assert.equal(collection(state,list).missingCount,1);assert.ok(!state.tracks.some(x=>x.uri===two.uri));
 await mutate('removeFromCollection',list,two.uri);assert.equal(collection(await music(),list).trackCount,1);
 adb('shell','mv',localPath('.music-qa-hidden-audio.mp3'),localPath('player-audio-02.mp3'));hiddenFixture=false;await mutate('addToCollection',list,two.uri);
 pass('A genuinely unavailable local file remains counted and removable; restoring it permits adding the same real file again');

 await c.invoke('playCollection',list,one.uri);const start=await playing(one.uri);
 await until(async()=>{const s=await music();return s.tracks.find(x=>x.uri===one.uri)?.artworkPath},'Original embedded cover indexed');
 let track=(await music()).tracks.find(x=>x.uri===one.uri);assert.match(track.artworkPath,/^https:\/\/slasher\.local\/artwork\/[a-f0-9]{64}$/);
 const image=await c.evaluate(`new Promise(resolve=>{const image=new Image();image.onload=()=>resolve({width:image.naturalWidth,height:image.naturalHeight});image.onerror=()=>resolve(null);image.src=${JSON.stringify(track.artworkPath)}})`);assert.ok(image&&image.width>0);
 native(`q.until(lambda: q.description('artwork') == 'Capa do álbum' and q.description('title') == 'Maré de teste', 'Native embedded art and metadata')`);
 shot('player-artwork');pass('Existing MP3 artwork is indexed and served to the offline UI through the native artwork origin');
 native(`q.tap('add_collection');q.tap_label('Criar playlist');field=q.until(lambda: next((n for n in q.views() if n.get('class') == 'android.widget.EditText'),None),'Native name field');q.tap_node(field);q.time.sleep(.6)`);const nativeName='NativePlaylist-'+suffix;adb('shell','input','text',nativeName);native(`q.tap_node(q.until(lambda: next((n for n in q.views() if n.get('resource-id') == 'android:id/button1'),None),'Create and add native action'))`);
 const nativeList=await until(async()=>{const row=(await music()).playlists.find(x=>x.name===nativeName);return row?.trackUris.includes(one.uri)&&row},'Native player creates a playlist and adds its current file');ids.push(nativeList.id);shot('player-create-playlist');
 pass('The native player Add action creates a real playlist containing the currently playing file');
 native(`q.seek_fraction(.03)`);await command('play');

 adb('shell','input','keyevent','3');await delay(3200);const background=await playing(one.uri);assert.ok(background.position>start.position+1500);
 const services=adb('shell','dumpsys','activity','services',pkg);assert.match(services,/PlaybackService/);assert.match(services,/isForeground=true/);
 const sessions=adb('shell','dumpsys','media_session');assert.match(sessions,/Slasher music/);assert.match(sessions,/Maré de teste/);evidence.notificationPermission=adb('shell','dumpsys','package',pkg).split('\n').find(x=>x.includes('android.permission.POST_NOTIFICATIONS:'))?.trim()||'not reported';
 evidence.backgroundPositions={started:start.position,afterHome:background.position};fs.writeFileSync('qa/music-media-session-'+version+'.txt',sessions);
 evidence.systemTransport=await systemMedia('Maré de teste','system-controls');
 pass('Home leaves the real music service playing as an Android foreground media session');

 adb('shell','locksettings','set-disabled','false');const beforeOff=(await music()).nowPlaying.position;adb('shell','input','keyevent','223');await delay(3200);const afterOff=(await music()).nowPlaying;assert.equal(afterOff.playing,true);assert.ok(afterOff.position>beforeOff+1500);
 adb('shell','cmd','media_session','dispatch','pause');await until(async()=>!(await music()).nowPlaying.playing,'Media-session pause while screen is off');
 const paused=(await music()).nowPlaying.position;await delay(1600);assert.ok(Math.abs((await music()).nowPlaying.position-paused)<800);
 adb('shell','cmd','media_session','dispatch','play');await playing(one.uri);adb('shell','cmd','media_session','dispatch','next');await playing(two.uri);
 await until(async()=>{const r=(await music()).nowPlaying;return r.uri===two.uri&&r.position>=1800},'Second playlist track advances');
 adb('shell','input','keyevent','224');await delay(600);const lockNodes=await until(()=>{const rows=nativeNodes();return rows.some(n=>(n.text||'').includes('Segunda faixa'))&&rows},'Actual swipe keyguard shows the selected media cover and controls',20000);
 assert.ok(lockNodes.some(n=>/keyguard|lockscreen/.test(n['resource-id']||'')),'Real SystemUI lock screen is present');assert.ok(lockNodes.some(n=>/actionPlayPause/.test(n['resource-id']||'')),'Lock screen exposes the media play/pause action');
 fs.writeFileSync('qa/music-system-media-'+version+'-lockscreen.json',JSON.stringify(lockNodes,null,2)+'\n');shot('lockscreen-controls');evidence.screenOffPositions={before:beforeOff,after:afterOff.position};
 evidence.keyguard=adb('shell','dumpsys','window','policy');evidence.notificationPermissionDuringLockedPlayback=adb('shell','dumpsys','package',pkg).split('\n').find(x=>x.includes('android.permission.POST_NOTIFICATIONS:'))?.trim();assert.match(evidence.notificationPermissionDuringLockedPlayback,/granted=false/);
 pass('Screen-off playback advances real media; Android media controls pause, play and select the next playlist track');

 adb('shell','su','0','am','broadcast','-a','android.media.AUDIO_BECOMING_NOISY','-p',pkg);await until(async()=>!(await music()).nowPlaying.playing,'Background headset disconnect pauses');
 const beforeAttach=(await music()).nowPlaying.position;adb('shell','input','keyevent','82');adb('shell','am','start','--activity-clear-top','-n',pkg+'/.MainActivity');await c.invoke('resumeMusic');await delay(900);
 let attached=(await music()).nowPlaying;assert.equal(attached.playing,false);assert.equal(attached.uri,two.uri);assert.ok(Math.abs(attached.position-beforeAttach)<800);
 pass('A noisy/headset event pauses background audio and reopening the existing player preserves that pause and position');
 await c.invoke('playCollection',list,two.uri);const explicit=await playing(two.uri);assert.ok(explicit.position>=beforeAttach-500,'An explicit same-selection play resumes without resetting position');
 pass('Explicitly playing the same paused playlist selection resumes it while preserving its position');
 adb('shell','cmd','media_session','dispatch','previous');await playing(one.uri);native(`q.seek_fraction(.96)`);adb('shell','input','keyevent','3');
 const autoNext=await playing(two.uri);await until(async()=>{const r=(await music()).nowPlaying;return r.uri===two.uri&&r.playing&&r.position>=1800},'Natural background playlist transition advances real media',20000);
 assert.match(adb('shell','dumpsys','activity','services',pkg),/isForeground=true/);evidence.naturalAutoNext={uri:autoNext.uri,initialPosition:autoNext.position,afterPosition:(await music()).nowPlaying.position};
 pass('Natural completion while backgrounded advances the playlist through ENDED/LOADING and keeps an active progressing foreground service');

 const video=initial.library.find(x=>x.uri.endsWith('/player-video.mp4'));assert.ok(video);
 adb('shell','am','start','--activity-clear-top','-n',pkg+'/.MainActivity');await c.invoke('open',video.uri);
 native(`q.until(lambda: q.seconds('duration') >= 59 and q.description('play_pause') == 'Pausar', 'Actual foreground video plays')`);
 await until(async()=>!(await music()).nowPlaying.playing,'Video pauses retained background music');
 adb('shell','cmd','media_session','dispatch','pause');native(`q.until(lambda: q.description('play_pause') == 'Reproduzir', 'Media key pauses foreground video')`);
 const videoPaused=Number(native(`print(q.seconds())`).trim());await delay(1500);const videoStill=Number(native(`print(q.seconds())`).trim());assert.ok(Math.abs(videoStill-videoPaused)<=1);assert.equal((await music()).nowPlaying.playing,false);
 adb('shell','cmd','media_session','dispatch','play');native(`q.until(lambda: q.description('play_pause') == 'Pausar', 'Media key resumes foreground video')`);await delay(1500);const videoResumed=Number(native(`print(q.seconds())`).trim());assert.ok(videoResumed>videoStill);assert.equal((await music()).nowPlaying.playing,false);
 adb('shell','input','keyevent','3');await delay(600);assert.equal((await music()).nowPlaying.playing,false);
 adb('shell','am','start','--activity-clear-top','-n',pkg+'/.MainActivity');await c.invoke('resumeMusic');await delay(400);assert.equal((await music()).nowPlaying.playing,false);await command('play');await playing(two.uri);
 evidence.videoMediaKeys={pausedSeconds:videoPaused,stillSeconds:videoStill,resumedSeconds:videoResumed};
 pass('Foreground video pauses retained music; actual Android media keys control video, and returning to music preserves its paused state');
 adb('shell','cmd','media_session','dispatch','stop');await until(async()=>!(await music()).nowPlaying?.active,'Media-session stop clears music');
 const focus=adb('shell','dumpsys','audio');const activeFocus=focus.split('Audio Focus stack entries')[1]?.split('\n').filter(x=>x.trimStart().startsWith('source:'))||[];assert.ok(!activeFocus.some(x=>x.includes(pkg)));evidence.audioFocusAfterStop=activeFocus;
 pass('The actual Android media-session Stop action clears playback and releases active audio focus');

 // The file gets a genuine JPEG APIC frame, not a UI-only placeholder.
 const format={url:'http://127.0.0.1:8766/sample.wav',conversion:'mp3',mime:'audio/mpeg',extension:'mp3',sourceMime:'audio/wav',sourceExtension:'wav',bitrate:320,mediaTitle:'Cover Fixture',artist:'Slasher QA',artworkUrl:'http://127.0.0.1:8766/album-cover.png'};
 const result=JSON.parse(await c.invoke('enqueueFormat',JSON.stringify(format),'Cover Fixture.mp3'));assert.equal(result.ok,true,result.error);coverId=result.id;
 const completed=await terminal(coverId);adb('pull',localPath(completed.fileName),out+'/cover-output.mp3');const mp3=fs.readFileSync(out+'/cover-output.mp3'),cover=coverFromMp3(mp3);assert.equal(cover[0],255);assert.equal(cover[1],216);
 const coverList=(await mutate('createCollection','playlist','QA Cover '+suffix)).id;ids.push(coverList);await mutate('addToCollection',coverList,completed.uri);await c.invoke('playCollection',coverList,completed.uri);
 await until(async()=>{const s=await music(),r=s.tracks.find(x=>x.uri===completed.uri);return r?.artworkPath&&s.nowPlaying?.title==='Cover Fixture'&&r},'Downloaded cover/metadata shared by player');
 await command('pause');track=(await music()).tracks.find(x=>x.uri===completed.uri);const key=track.artworkPath.split('/').at(-1);assert.match(key,/^[a-f0-9]{64}$/);
 const cached=adbBytes('exec-out','su','0','cat','/data/data/'+pkg+'/files/artwork/'+key+'.jpg');assert.equal(sha(cached),sha(cover),'Cached UI/player image is the exact JPEG embedded in downloaded MP3');
 const actualImage=await c.evaluate(`new Promise(resolve=>{const image=new Image();image.onload=()=>resolve({width:image.naturalWidth,height:image.naturalHeight});image.onerror=()=>resolve(null);image.src=${JSON.stringify(track.artworkPath)}})`);assert.ok(actualImage?.width>0);
 native(`q.until(lambda: q.description('artwork') == 'Capa do álbum' and q.description('title') == 'Cover Fixture', 'Native downloaded art and metadata')`);shot('download-cover');
 const independent=execFileSync('rtk',['proxy','python3','scripts/mp3-verify.py',out,'--pattern','cover-output.mp3','--expected-count','1','--expected-bitrate','320','--min-duration','1.8','--max-duration','2.4'],{encoding:'utf8'});fs.writeFileSync('qa/mp3-cover-independent-'+version+'.txt',independent);
 evidence.cover={fileBytes:mp3.length,jpegBytes:cover.length,jpegSha256:sha(cover),cachedJpegSha256:sha(cached),artworkPath:track.artworkPath,dimensions:actualImage};
 pass('A new converted MP3 embeds its real source cover; the cached player image matches its APIC bytes, the offline UI loads it, and independent decoding confirms320kbps audio');
 adb('shell','am','start','--activity-clear-top','-n',pkg+'/.MainActivity');await c.evaluate(`location.hash='#musica';document.querySelector('[data-music-tab="downloaded"]').click();document.querySelector('#music-refresh').click()`);
 await until(async()=>c.evaluate(`(()=>{const row=[...document.querySelectorAll('#music-track-list .music-track')].find(n=>n.dataset.uri===${JSON.stringify(completed.uri)});const image=row?.querySelector('img');return image?.complete&&image.naturalWidth>0&&image.src===${JSON.stringify(track.artworkPath)}})()`),'Downloaded music hub shows the embedded cover');
 await c.evaluate(`document.querySelector('#music-filter').value='Cover Fixture';document.querySelector('#music-filter').dispatchEvent(new Event('input',{bubbles:true}))`);await delay(300);shot('hub-downloaded-cover');
 assert.ok(await c.evaluate(`!document.querySelector('#music-now-playing').hidden && document.querySelector('#music-now-playing img')?.src===${JSON.stringify(track.artworkPath)}`));
 pass('The downloaded music screen and now-playing strip display the same real cover as the enlarged native player');
 await command('stop');await until(async()=>!(await music()).nowPlaying?.active,'Stop before process restart');

 // Restart only after explicit stop, preserving collections rather than asking a killed service to auto-play.
 c.close();adb('shell','am','force-stop',pkg);adb('shell','am','start','-W','-n',pkg+'/.MainActivity');await attach();state=await music();
 assert.equal(collection(state,album).name,'QA Álbum renomeado '+suffix);assert.deepEqual(collection(state,list).trackUris,[one.uri,two.uri]);assert.ok(!(state.nowPlaying?.active));
 await mutate('removeFromCollection',album,one.uri);assert.equal(collection(await music(),album).trackCount,0);await mutate('deleteCollection',album);ids.splice(ids.indexOf(album),1);
 for(const[name,hash]of Object.entries(sourceBefore))assert.equal(adb('shell','sha256sum',localPath(name)).trim().split(/\s+/)[0],hash);
 pass('Albums and ordered playlists survive process restart; removing/deleting groups leaves original music files unchanged');
 for(const id of ids.splice(0))await mutate('deleteCollection',id);await c.invoke('deleteDownload',coverId,true);coverId=null;await c.invoke('saveSettings',JSON.stringify(initialSettings));
 fs.writeFileSync('qa/android-music-'+version+'.json',JSON.stringify({testedAt:new Date().toISOString(),version,buildVariant:'release',apkSha256:digest,harnessSha256:sha(fs.readFileSync('scripts/android-music-smoke.mjs')),device:'isolated Android34 emulator5556',checks,evidence,fixtureManifest:JSON.parse(fs.readFileSync('/tmp/slasher-player-fixtures/manifest.json'))},null,2)+'\n');console.log(checks.length+' music integration checks passed');
}catch(error){
 fs.writeFileSync('qa/android-music-'+version+'-failure.json',JSON.stringify({testedAt:new Date().toISOString(),version,apkSha256:digest,checks,evidence,error:String(error.stack||error)},null,2)+'\n');throw error;
}finally{
 if(hiddenFixture)try{adb('shell','mv',localPath('.music-qa-hidden-audio.mp3'),localPath('player-audio-02.mp3'))}catch{}
 if(c){try{await command('stop')}catch{}for(const id of ids)try{await c.invoke('deleteCollection',id)}catch{}if(coverId)try{await c.invoke('deleteDownload',coverId,true)}catch{}if(initialSettings)try{await c.invoke('saveSettings',JSON.stringify(initialSettings))}catch{}c.close()}
 try{adb('shell','input','keyevent','224');adb('shell','input','keyevent','82');if(initialKeyguardDisabled!==undefined)adb('shell','locksettings','set-disabled',initialKeyguardDisabled);if(initialNotificationGranted)adb('shell','pm','grant',pkg,'android.permission.POST_NOTIFICATIONS')}catch{}
}
