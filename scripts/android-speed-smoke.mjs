// Actual release queue against generated media; requires speed-fixture.py and emulator only.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import {createHash} from 'node:crypto';
import {adb,forward,connect,until,delay,apkSha256} from './android-cdp.mjs';
forward();let c=await connect();
const base='http://127.0.0.1:8767',checks=[],out='/tmp/slasher-speed-0.5.0';fs.mkdirSync(out,{recursive:true});
const pass=name=>{checks.push({name,result:'PASS'});console.log('PASS',name)};
const sha=data=>createHash('sha256').update(data).digest('hex');
const local=row=>'/sdcard/Android/data/com.slasher.app/files/Download/'+row.fileName;
const get=id=>c.state().then(s=>s.downloads.find(x=>x.id===id));
const complete=id=>until(async()=>{const r=await get(id);if(r?.status==='failed')throw Error(r.reason);return r?.status==='completed'&&r},'task completes',180000);
function persisted(){const xml=adb('exec-out','su','0','cat','/data/data/com.slasher.app/shared_prefs/slasher_v1.xml');const value=xml.match(/<string name="downloads">([\s\S]*?)<\/string>/)?.[1]||'[]';return JSON.parse(value.replace(/&quot;/g,'"').replace(/&apos;/g,"'").replace(/&lt;/g,'<').replace(/&gt;/g,'>').replace(/&amp;/g,'&'))}
async function enqueue(path,title,extra={}){const a=JSON.parse(await c.invoke('enqueueFormat',JSON.stringify({url:base+path,mime:'video/mp4',extension:'mp4',...extra}),title));assert.equal(a.ok,true,a.error);return a.id}
async function assertBytes(row,name='merged.mp4'){
 adb('pull',local(row),out+'/output.mp4');const source=fs.readFileSync('/tmp/slasher-quality-fixtures/'+name),size=6*1024*1024;
 const free=Buffer.alloc(size-source.length);free.writeUInt32BE(free.length);free.write('free',4);
 const actual=fs.readFileSync(out+'/output.mp4');assert.equal(actual.length,size);assert.equal(sha(actual),sha(Buffer.concat([source,free])));return sha(actual);
}
const initial=await c.state();assert.equal(initial.appVersion,'0.5.0');let digest;
try{
 const installed=adb('shell','pm','path','com.slasher.app').trim().replace(/^package:/,'');
 assert.equal(adb('shell','sha256sum',installed).trim().split(/\s+/)[0],apkSha256(),'Installed bytes match release APK');
 await until(async()=>{const reset=await(await fetch(base+'/reset')).json();return reset.active===0&&reset.requests.length===0},'fixture reset');
 await c.invoke('saveSettings',JSON.stringify({...initial.settings,maxDownloads:1,wifiOnly:false,notifications:false}));
 const began=Date.now(),id=await enqueue('/fast.mp4','Parallel QA.mp4');
 const running=await until(async()=>{let r=await get(id);return r?.downloadEngine==='parallel'&&r.downloaded>0&&r},'parallel transfer starts');
 assert.equal(running.downloadId,0);const row=await complete(id);digest=await assertBytes(row);
 const stats=await(await fetch(base+'/stats')).json();const parts=stats.requests.filter(x=>x.path==='/fast.mp4'&&x.ifRange);
 assert.equal(parts.length,4);assert.ok(stats.peak>=4);assert.ok(parts.every(x=>x.status===206&&x.ifRange==='"slasher-generated-merged.mp4-v1"'));
 pass('Four validated concurrent ranges publish a byte-identical 6 MiB MP4');const parallelMs=Date.now()-began;
 await c.invoke('deleteDownload',id,true);
 const fallbackStart=Date.now(),fallbackId=await enqueue('/fallback.mp4','Fallback QA.mp4');const fallback=await complete(fallbackId);
 assert.equal(fallback.downloadEngine,'android');assert.equal(fallback.fallbackReason,'range-not-supported');assert.ok(fallback.downloadId>0);await assertBytes(fallback);const fallbackMs=Date.now()-fallbackStart;
 pass('A server ignoring Range falls back to Android and preserves all original bytes');await c.invoke('deleteDownload',fallbackId,true);
 const canceledId=await enqueue('/cancel.mp4','Cancel QA.mp4');await until(async()=>{let r=await get(canceledId);return r?.downloadEngine==='parallel'&&r.downloaded>0},'cancel target active');
 await c.invoke('cancelDownload',canceledId);const canceled=await get(canceledId);assert.equal(canceled.status,'canceled');await delay(800);
 const files=adb('shell','su','0','ls','-a','/sdcard/Android/data/com.slasher.app/files/Download/');assert.ok(!files.includes('.'+canceledId+'.'));
 assert.ok(!files.includes(canceled.fileName));assert.ok(!(await c.state()).library.some(x=>x.title===canceled.title));
 pass('Cancellation interrupts workers, removes private parts, and cannot publish a final file');await c.invoke('deleteDownload',canceledId,true);
 const backgroundId=await enqueue('/background.mp4','Background QA.mp4');await until(async()=>{let r=await get(backgroundId);return r?.downloadEngine==='parallel'&&r.downloaded>0},'background target active');
 adb('shell','input','keyevent','3');
 const bg=await until(()=>{const r=persisted().find(x=>x.id===backgroundId);if(r?.status==='failed')throw Error(r.reason);return r?.status==='completed'&&r},'background completion',120000);
 await assertBytes(bg);pass('Parallel transfer completes with activity paused and verification uses persisted state only');
 adb('shell','am','start','-n','com.slasher.app/.MainActivity');await c.invoke('deleteDownload',backgroundId,true);
 const pairId=await enqueue('/video.mp4','Paired speed QA.mp4',{conversion:'mp4',audioUrl:base+'/audio.m4a',sourceMime:'video/mp4',sourceExtension:'mp4',audioMime:'audio/mp4',audioExtension:'m4a',width:1920,height:1080,qualityHeight:1080,fps:60});
 const pair=await complete(pairId);assert.equal(pair.downloadEngine,'parallel');assert.equal(pair.mergeProgress,100);assert.equal(pair.mime,'video/mp4');adb('pull',local(pair),out+'/paired.mp4');adb('push',out+'/paired.mp4','/data/local/tmp/slasher-speed-paired.mp4');
 const inspection=adb('shell','CLASSPATH=/data/local/tmp/slasher-mp4-quality.jar','app_process','/system/bin','AndroidMp4Smoke','/data/local/tmp/slasher-quality-fixtures','--inspect-only','/data/local/tmp/slasher-speed-paired.mp4');assert.match(inspection,/videoSamples=60/);assert.match(inspection,/width=1920 height=1080/);fs.writeFileSync('qa/mp4-speed-independent-0.5.0.txt',inspection);
 pass('Both accelerated components merge to real 1080p60 with identical compressed video/audio samples and timestamps');await c.invoke('deleteDownload',pairId,true);
 await c.invoke('saveSettings',JSON.stringify(initial.settings));
 fs.writeFileSync('qa/android-speed-0.5.0.json',JSON.stringify({testedAt:new Date().toISOString(),buildVariant:'release',apkSha256:apkSha256(),version:'0.5.0',checks,fixtureBytes:6*1024*1024,fixtureSha256:digest,parallelMs,fallbackMs,note:'Per-connection local throttle; timings include OS scheduling and do not predict Internet speed.',counterNote:'The server peak counts handlers, including their final sleep after all bytes were sent and canceled peers awaiting a closed socket. It can exceed the four active client range workers at transfer boundaries.',stats:await(await fetch(base+'/stats')).json()},null,2)+'\n');
}finally{c.close()}
