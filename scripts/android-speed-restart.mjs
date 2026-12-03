// Process death on the disposable emulator, without launching the activity to recover.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import {createHash} from 'node:crypto';
import {adb,forward,connect,until,apkSha256} from './android-cdp.mjs';
function rows(){const xml=adb('exec-out','su','0','cat','/data/data/com.slasher.app/shared_prefs/slasher_v1.xml');const value=xml.match(/<string name="downloads">([\s\S]*?)<\/string>/)?.[1]||'[]';return JSON.parse(value.replace(/&quot;/g,'"').replace(/&apos;/g,"'").replace(/&lt;/g,'<').replace(/&gt;/g,'>').replace(/&amp;/g,'&'))}
forward();let c=await connect();const initial=await c.state();assert.equal(initial.appVersion,'0.5.0');
await c.invoke('saveSettings',JSON.stringify({...initial.settings,wifiOnly:false,maxDownloads:1,notifications:false}));
const result=JSON.parse(await c.invoke('enqueueFormat',JSON.stringify({url:'http://127.0.0.1:8767/restart.mp4',mime:'video/mp4',extension:'mp4'}),'Process restart QA.mp4'));assert.equal(result.ok,true,result.error);
const started=await until(async()=>{const r=(await c.state()).downloads.find(x=>x.id===result.id);return r?.downloadEngine==='parallel'&&r.downloaded>0&&r.downloaded<r.total&&r},'partial parallel transfer');
const oldPid=adb('shell','pidof','com.slasher.app').trim();adb('shell','input','keyevent','3');c.close();
adb('shell','su','0','kill','-9',oldPid);
const completed=await until(()=>{const r=rows().find(x=>x.id===result.id);if(r?.status==='failed')throw Error(r.reason);return r?.status==='completed'&&r},'OS restarts job and completes managed download',180000);
assert.equal(completed.downloadEngine,'android');assert.equal(completed.fallbackReason,'background-restart');
const out='/tmp/slasher-speed-restart.mp4';adb('pull','/sdcard/Android/data/com.slasher.app/files/Download/'+completed.fileName,out);
const source=fs.readFileSync('/tmp/slasher-quality-fixtures/merged.mp4'),free=Buffer.alloc(6*1024*1024-source.length);free.writeUInt32BE(free.length);free.write('free',4);
const sha=bytes=>createHash('sha256').update(bytes).digest('hex');assert.equal(sha(fs.readFileSync(out)),sha(Buffer.concat([source,free])));
const files=adb('shell','su','0','ls','-a','/sdcard/Android/data/com.slasher.app/files/Download');assert.ok(!files.includes('.'+result.id+'.'));
assert.notEqual(adb('shell','pidof','com.slasher.app').trim(),oldPid);
const report={testedAt:new Date().toISOString(),buildVariant:'release',apkSha256:apkSha256(),version:'0.5.0',checks:[{name:'OS restarts the persisted job after process death, falls back to Android, and publishes identical complete bytes without activity polling',result:'PASS'}],bytesBeforeKill:started.downloaded,outputBytes:completed.outputSize,outputSha256:sha(fs.readFileSync(out)),fallbackReason:completed.fallbackReason};
fs.writeFileSync('qa/android-speed-restart-0.5.0.json',JSON.stringify(report,null,2)+'\n');console.log('PASS',report.checks[0].name);
adb('shell','am','start','-n','com.slasher.app/.MainActivity');forward();c=await connect();try{await c.invoke('deleteDownload',result.id,true);await c.invoke('saveSettings',JSON.stringify(initial.settings))}finally{c.close()}
