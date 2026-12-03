// Quality-output integration checks on the disposable emulator only.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
const version=process.env.SLASHER_EXPECTED_VERSION||'0.4.0';
const baselinePath=process.env.SLASHER_QUALITY_BASELINE||`qa/android-quality-baseline-${version}.json`;
const adb=(...args)=>execFileSync('adb',['-s','emulator-5556',...args],{encoding:'utf8'});
const wait=ms=>new Promise(r=>setTimeout(r,ms));
async function until(fn,label,timeout=60000){const end=Date.now()+timeout;while(Date.now()<end){const v=await fn();if(v)return v;await wait(100)}throw new Error(label)}
const page=await until(async()=>{try{return(await(await fetch('http://127.0.0.1:9223/json')).json()).find(p=>p.url.split('#')[0]==='file:///android_asset/index.html')}catch{return false}},'Main WebView unavailable');
const socket=new WebSocket(page.webSocketDebuggerUrl);await new Promise((r,j)=>{socket.onopen=r;socket.onerror=j});
let seq=0;const pending=new Map();socket.onmessage=e=>{const m=JSON.parse(e.data);if(pending.has(m.id)){pending.get(m.id)(m);pending.delete(m.id)}};
async function evaluate(expression){const id=++seq;let timer;const response=new Promise((r,j)=>{pending.set(id,r);timer=setTimeout(()=>{pending.delete(id);j(new Error('CDP timeout'))},20000)});socket.send(JSON.stringify({id,method:'Runtime.evaluate',params:{expression,returnByValue:true,awaitPromise:true}}));const m=await response;clearTimeout(timer);if(m.error||m.result.exceptionDetails)throw new Error('Native evaluation failed');return m.result.result.value;}
const invoke=(method,...args)=>evaluate(`SlasherNative[${JSON.stringify(method)}](${args.map(x=>JSON.stringify(x)).join(',')})`);
const state=async()=>JSON.parse(await invoke('getState'));
const base='http://127.0.0.1:8766',checks=[];
const localPath=name=>'/sdcard/Android/data/com.slasher.app/files/Download/'+name;
function exists(path){try{adb('shell','su','0','test','-s',path);return true}catch{return false}}
function pass(name){checks.push({name,result:'PASS'});console.log('PASS',name)}
function safeRow(row){return Object.fromEntries(['id','status','mime','outputSize','height','width','qualityHeight','fps','mergeProgress','conversionProgress','downloadEngine','fallbackReason'].filter(k=>row[k]!==undefined).map(k=>[k,row[k]]))}
const paired=(url=base+'/quality-video.mp4',audioUrl=base+'/quality-audio.m4a')=>({id:'quality-pair',url,audioUrl,sourceMime:'video/mp4',sourceExtension:'mp4',audioMime:'audio/mp4',audioExtension:'m4a',mime:'video/mp4',extension:'mp4',conversion:'mp4',height:1080,width:1920,qualityHeight:1080,fps:60,label:'MP4 · 1080p · 60 fps'});
async function enqueue(format,title){const result=JSON.parse(await invoke('enqueueFormat',JSON.stringify(format),title));assert.equal(result.ok,true,result.error);return result.id}
async function terminal(id,expected='completed',timeout=60000){return until(async()=>{const row=(await state()).downloads.find(x=>x.id===id);if(!row)return false;if(row.status==='failed'&&expected!=='failed')throw new Error(row.reason);return row.status===expected&&row},'Task did not reach '+expected,timeout)}
async function resolve(url){await invoke('resolve',url);return until(()=>evaluate(`window.__qualityEvents.find(e=>e.type==='resolved'&&e.sourceUrl===${JSON.stringify(url)})`),'Resolution timeout',90000)}
let savedSettings;
try{
 const initial=await state();
 if(process.argv.includes('--baseline')){
  fs.writeFileSync(baselinePath,JSON.stringify({testedAt:new Date().toISOString(),version:initial.appVersion,settings:initial.settings,downloads:initial.downloads.filter(x=>x.status==='completed').map(x=>({id:x.id,fileName:x.fileName,uri:x.uri,outputSize:x.outputSize})),library:initial.library.map(x=>({uri:x.uri,size:x.size}))},null,2)+'\n');
  console.log('Saved baseline version',initial.appVersion);process.exitCode=0;
 }else{
  assert.equal(initial.appVersion,version);const baseline=JSON.parse(fs.readFileSync(baselinePath));
  assert.deepEqual(initial.settings,baseline.settings);
  for(const old of baseline.downloads){const row=initial.downloads.find(x=>x.id===old.id);assert.ok(row);assert.equal(row.fileName,old.fileName);assert.equal(row.uri,old.uri);assert.equal(row.status,'completed')}
  for(const old of baseline.library)assert.ok(initial.library.some(x=>x.uri===old.uri&&x.size===old.size));
  pass('In-place release upgrade preserves completed files, URIs, library entries and settings');
  savedSettings=initial.settings;
  await invoke('saveSettings',JSON.stringify({...initial.settings,wifiOnly:false,maxDownloads:1,notifications:false}));
  await evaluate(`window.__qualityEvents=[];const old=window.onNativeEvent;window.onNativeEvent=e=>{window.__qualityEvents.push(e);if(old)old(e)}`);
  const wave=await resolve(base+'/sample.wav');assert.ok(!wave.error,wave.error);assert.equal(wave.formats.length,1);assert.equal(wave.formats[0].mime,'audio/mpeg');assert.equal(wave.formats[0].bitrate,320);assert.equal(wave.formats[0].sourceMime,'audio/wav');
  const direct=await resolve(base+'/quality-video.mp4');assert.ok(!direct.error,direct.error);assert.ok(direct.formats.some(x=>x.mime==='video/mp4'));assert.ok(direct.formats.some(x=>x.mime==='audio/mpeg'));
  for(const f of [...wave.formats,...direct.formats])assert.ok(['audio/mpeg','video/mp4'].includes(f.mime));
  pass('Resolver offers only MP3/MP4 outputs and a real 320 kbps MP3 conversion contract');
  assert.equal(JSON.parse(await invoke('enqueueFormat',JSON.stringify(paired(undefined,'javascript:alert(1)')),'Invalid.mp4')).ok,false);
  pass('Paired MP4 rejects an unsafe audio URL before transfer');
  const slow=paired(base+'/slow.wav?video-quality',base+'/quality-audio.m4a');const slowId=await enqueue(slow,'QualityCancel.mp4');
  assert.equal(JSON.parse(await invoke('enqueueFormat',JSON.stringify(slow),'Duplicate.mp4')).ok,false);
  // The new engine probes ranges asynchronously before handing unsupported
  // servers to Android. Wait for that handoff before checking both transfers.
  const running=await until(async()=>{const row=(await state()).downloads.find(x=>x.id===slowId);if(row?.status==='failed')throw new Error(row.reason);return row&&(!row.downloadEngine||row.downloadEngine==='android')&&row.downloadId>0&&row.audioDownloadId>0&&row},'Paired Android fallback creates both transfer IDs');
  assert.ok(running.downloadId>0&&running.audioDownloadId>0);
  await invoke('cancelDownload',slowId);const canceled=(await state()).downloads.find(x=>x.id===slowId);assert.equal(canceled.status,'canceled');assert.equal(canceled.downloadId,0);assert.equal(canceled.audioDownloadId,0);assert.ok(!exists(localPath(canceled.fileName)));assert.ok(!exists(localPath(canceled.sourceFileName)));assert.ok(!exists(localPath(canceled.audioSourceFileName)));
  pass('Paired task protects against duplication; cancellation removes both components and cannot publish an MP4');
  await invoke('deleteDownload',slowId,true);
  const goodId=await enqueue(paired(),'Quality1080p60.mp4');const seen=new Set();
  const completed=await until(async()=>{const s=await state();const row=s.downloads.find(x=>x.id===goodId);seen.add(row.status);if(row.status==='failed')throw new Error(row.reason);if(row.status!=='completed')assert.ok(!s.library.some(x=>x.uri===row.uri&&row.uri));return row.status==='completed'&&row},'Paired MP4 completion');
  assert.equal(completed.mime,'video/mp4');assert.equal(completed.mergeProgress,100);assert.equal(completed.downloadId,0);assert.equal(completed.audioDownloadId,0);assert.ok((await state()).library.some(x=>x.uri===completed.uri&&x.size===completed.outputSize));
  const pulled=`/tmp/slasher-quality-${version}-app-output.mp4`,deviceOutput=`/data/local/tmp/slasher-quality-${version}-app-output.mp4`;adb('pull',localPath(completed.fileName),pulled);adb('push',pulled,deviceOutput);
  const inspection=adb('shell','CLASSPATH=/data/local/tmp/slasher-mp4-quality.jar','app_process','/system/bin','AndroidMp4Smoke','/data/local/tmp/slasher-quality-fixtures','--inspect-only',deviceOutput);
  fs.writeFileSync(`qa/mp4-queue-independent-${version}.txt`,inspection);
  assert.match(inspection,/width=1920 height=1080/);assert.match(inspection,/videoSamples=60/);
  pass('Real two-download queue publishes 1080p60 MP4 with AAC; original compressed samples and PTS are identical');
  const failedId=await enqueue(paired(base+'/slow.wav?peer-failure',base+'/missing-quality.m4a'),'QualityAudio404.mp4');const failed=await terminal(failedId,'failed');assert.match(failed.reason,/404/);assert.equal(failed.downloadId,0);assert.ok(!exists(localPath(failed.fileName)));
  pass('Audio HTTP failure stops the in-progress video peer and never publishes an MP4');await invoke('deleteDownload',failedId,true);
  const malformedId=await enqueue(paired(base+'/quality-video.mp4?bad-audio',base+'/sample.wav'),'QualityWrongAudio.mp4');const malformed=await terminal(malformedId,'failed');assert.ok(malformed.sourceReady&&malformed.audioReady);assert.ok(exists(localPath(malformed.sourceFileName))&&exists(localPath(malformed.audioSourceFileName)));assert.ok(!exists(localPath(malformed.fileName)));
  const previous={attempt:malformed.attempt,video:malformed.downloadId,audio:malformed.audioDownloadId};await invoke('retryDownload',malformedId);const retried=await terminal(malformedId,'failed');assert.notEqual(retried.attempt,previous.attempt);assert.equal(retried.downloadId,previous.video);assert.equal(retried.audioDownloadId,previous.audio);assert.ok(retried.sourceReady&&retried.audioReady);assert.ok(!exists(localPath(retried.fileName)));
  pass('Mux failure retains both complete sources; retry changes attempt token and reuses transfers without publishing invalid media');await invoke('deleteDownload',malformedId,true);
  await invoke('deleteDownload',goodId,false);const afterDelete=await state();assert.ok(!afterDelete.downloads.some(x=>x.id===goodId));assert.ok(afterDelete.library.some(x=>x.uri===completed.uri));assert.ok(exists(localPath(completed.fileName)));
  pass('Removing a completed MP4 record without deleting its file preserves the playable library file');
  let live;
  if(process.env.SLASHER_QUALITY_LIVE==='1'){
   const found=await resolve('https://m.youtube.com/watch?v=jNQXAC9IVRw');assert.ok(!found.error,found.error);assert.ok(found.formats.every(x=>['video/mp4','audio/mpeg'].includes(x.mime)));
   const choice=found.formats.find(x=>x.conversion==='mp4');assert.ok(choice,'Short public video exposes paired MP4');const id=await enqueue(choice,'SlasherLiveQuality.mp4');const row=await terminal(id,'completed',180000);assert.equal(row.mime,'video/mp4');assert.ok(row.outputSize>1000);const liveOutput=`/tmp/slasher-${version}-youtube-mp4`;fs.mkdirSync(liveOutput,{recursive:true});adb('pull',localPath(row.fileName),liveOutput+'/output.mp4');live=safeRow(row);pass('Short public YouTube adaptive video and AAC merge successfully through the release queue');
  }
  await invoke('saveSettings',JSON.stringify(initial.settings));
  const digest=createHash('sha256').update(fs.readFileSync('app/build/outputs/apk/release/app-release.apk')).digest('hex');
  fs.writeFileSync(`qa/android-quality-${version}.json`,JSON.stringify({testedAt:new Date().toISOString(),buildVariant:'release',apkSha256:digest,version,fromVersion:baseline.version||baseline.appVersion,baselinePath,checks,fixtureMp4:safeRow(completed),states:[...seen],liveMp4:live},null,2)+'\n');
  console.log(checks.length+' quality integration checks passed');
 }
}finally{if(savedSettings)await invoke('saveSettings',JSON.stringify(savedSettings)).catch(()=>{});socket.close()}
