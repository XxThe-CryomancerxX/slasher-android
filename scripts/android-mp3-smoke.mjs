// Real Slasher queue -> background decode/encode -> MP3 file integration check.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import {execFileSync} from 'node:child_process';
const pages=await(await fetch('http://127.0.0.1:9223/json')).json();
const page=pages.find(p=>p.url.split('#')[0]==='file:///android_asset/index.html');assert.ok(page);
const socket=new WebSocket(page.webSocketDebuggerUrl);
await new Promise((resolve,reject)=>{socket.onopen=resolve;socket.onerror=reject;});
let seq=0;const pending=new Map();
socket.onmessage=e=>{const m=JSON.parse(e.data);if(pending.has(m.id)){pending.get(m.id)(m);pending.delete(m.id);}};
async function evaluate(expression){const id=++seq;const response=new Promise(resolve=>pending.set(id,resolve));socket.send(JSON.stringify({id,method:'Runtime.evaluate',params:{expression,returnByValue:true,awaitPromise:true}}));const m=await response;if(m.error||m.result.exceptionDetails)throw new Error(JSON.stringify(m));return m.result.result.value;}
const invoke=(method,...args)=>evaluate(`SlasherNative[${JSON.stringify(method)}](${args.map(x=>JSON.stringify(x)).join(',')})`);
const state=()=>evaluate('JSON.parse(SlasherNative.getState())');
async function until(check,label,timeout=60000){const end=Date.now()+timeout;while(Date.now()<end){const r=await check();if(r)return r;await new Promise(r=>setTimeout(r,300));}throw new Error(label);}
const checks=[];
const version=process.env.SLASHER_EXPECTED_VERSION||'0.4.0';
try{
  await evaluate('(()=>{window.__mp3Events=[];const previous=window.onNativeEvent;window.onNativeEvent=e=>{window.__mp3Events.push(e);if(previous)previous(e)}})()');
  const url=process.env.SLASHER_MP3_TEST_URL||'http://127.0.0.1:8766/sample.wav';
  await invoke('resolve',url);
  const resolution=await until(()=>evaluate(`window.__mp3Events.find(e=>e.type==='resolved'&&e.sourceUrl===${JSON.stringify(url)})`),'resolution timeout');
  assert.ok(!resolution.error,resolution.error);
  const mp3=resolution.formats.find(f=>f.conversion==='mp3');assert.ok(mp3,'MP3 output option');
  assert.equal(mp3.mime,'audio/mpeg');assert.equal(mp3.extension,'mp3');
  checks.push('MP3 option identifies source separately from genuine output MIME');
  const answer=JSON.parse(await invoke('enqueueFormat',JSON.stringify(mp3),'Teste de áudio Slasher.mp3'));assert.equal(answer.ok,true,answer.error);
  const seen=new Set();
  const background=process.env.SLASHER_MP3_BACKGROUND==='1';
  if(background)execFileSync('adb',['-s','emulator-5556','shell','input','keyevent','3']);
  function persistedDownloads(){
    // Release QA may explicitly use root on the disposable emulator; never a physical device.
    const command=process.env.SLASHER_QA_EMULATOR_ROOT==='1'?['su','0','cat','/data/data/com.slasher.app/shared_prefs/slasher_v1.xml']:['run-as','com.slasher.app','cat','shared_prefs/slasher_v1.xml'];
    const xml=execFileSync('adb',['-s','emulator-5556','exec-out',...command],{encoding:'utf8'});
    const value=xml.match(/<string name="downloads">([\s\S]*?)<\/string>/)?.[1]||'[]';
    return JSON.parse(value.replace(/&quot;/g,'"').replace(/&apos;/g,"'").replace(/&lt;/g,'<').replace(/&gt;/g,'>').replace(/&amp;/g,'&'));
  }
  const completed=await until(async()=>{const row=(background?persistedDownloads():(await state()).downloads).find(d=>d.id===answer.id);if(row)seen.add(row.status);if(row?.status==='failed')throw new Error(row.reason);return row?.status==='completed'&&row;},'MP3 conversion timeout',120000);
  assert.equal(completed.conversionProgress,100);assert.equal(completed.mime,'audio/mpeg');assert.ok(completed.outputSize>1000);
  if(background){checks.push('Conversion completed with UI paused; verification read persisted state only');execFileSync('adb',['-s','emulator-5556','shell','am','start','-n','com.slasher.app/.MainActivity']);}
  const library=(await state()).library.find(f=>f.uri===completed.uri);assert.ok(library);assert.equal(library.mime,'audio/mpeg');assert.equal(library.size,completed.outputSize);
  checks.push('Queue finishes only after conversion; library exposes final MP3');
  const testCase=process.env.SLASHER_MP3_TEST_CASE||'wave';
  const out=process.env.SLASHER_MP3_OUTPUT_DIR||'qa/mp3-'+version+'/'+testCase;fs.mkdirSync(out,{recursive:true});
  execFileSync('adb',['-s','emulator-5556','pull','/sdcard/Android/data/com.slasher.app/files/Download/'+completed.fileName,out+'/queue-conversion.mp3'],{stdio:'pipe'});
  const data=fs.readFileSync(out+'/queue-conversion.mp3');
  assert.equal(data.length,completed.outputSize);
  assert.notEqual(data.subarray(0,4).toString(),'RIFF');assert.notEqual(data.subarray(4,8).toString(),'ftyp');
  fs.writeFileSync(out+'/queue-conversion.mp3',data);
  checks.push('Output is a new encoded file, not renamed RIFF/MP4 input');
  fs.writeFileSync('qa/android-mp3-'+testCase+'-'+version+'.json',JSON.stringify({testedAt:new Date().toISOString(),source:url,checks,states:[...seen],outputBytes:data.length,outputFile:out+'/queue-conversion.mp3'},null,2)+'\n');
  console.log(JSON.stringify({checks,states:[...seen],bytes:data.length},null,2));
}finally{socket.close();}
