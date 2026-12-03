// Persistence and real background queue checks on the disposable QA emulator.
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import fs from 'node:fs';
const device='emulator-5556';
const adb=(...args)=>execFileSync('adb',['-s',device,...args],{encoding:'utf8'}).trim();
const delay=ms=>new Promise(resolve=>setTimeout(resolve,ms));
let socket;
async function connect(){
  const lines=adb('shell','cat','/proc/net/unix').split('\n');
  const row=lines.find(x=>x.includes('webview_devtools_remote'));
  assert.ok(row,'Debug WebView socket available');
  adb('forward','tcp:9223','localabstract:'+row.split('@').at(-1));
  const pages=await(await fetch('http://127.0.0.1:9223/json')).json();
  const page=pages.find(p=>p.url.split('#')[0]==='file:///android_asset/index.html');assert.ok(page);
  socket=new WebSocket(page.webSocketDebuggerUrl);
  await new Promise((resolve,reject)=>{socket.onopen=resolve;socket.onerror=reject;});
  let count=0;const replies=new Map();
  socket.onmessage=e=>{const m=JSON.parse(e.data);if(replies.has(m.id)){replies.get(m.id)(m);replies.delete(m.id);}};
  return async expression=>{
    const id=++count;const response=new Promise(resolve=>replies.set(id,resolve));
    socket.send(JSON.stringify({id,method:'Runtime.evaluate',params:{expression,returnByValue:true,awaitPromise:true}}));
    const m=await response;if(m.error||m.result.exceptionDetails)throw new Error(JSON.stringify(m));return m.result.result.value;
  };
}
function persisted(){
  const raw=adb('exec-out','run-as','com.slasher.app','cat','shared_prefs/slasher_v1.xml');
  const text=raw.match(/<string name="downloads">([\s\S]*?)<\/string>/)?.[1]||'[]';
  return JSON.parse(text.replace(/&quot;/g,'"').replace(/&apos;/g,"'").replace(/&lt;/g,'<').replace(/&gt;/g,'>').replace(/&amp;/g,'&'));
}
async function until(check,message,timeout=65000){const end=Date.now()+timeout;while(Date.now()<end){const value=check();if(value)return value;await delay(600);}throw new Error(message);}
let evaluate=await connect();
const native=(method,...args)=>evaluate(`SlasherNative[${JSON.stringify(method)}](${args.map(JSON.stringify).join(',')})`);
const state=()=>evaluate('JSON.parse(SlasherNative.getState())');
const checks=[];const passed=name=>{checks.push({name,result:'PASS'});console.log('PASS',name);};
try{
  const before=await state();assert.ok(!before.downloads.some(d=>['queued','running','paused'].includes(d.status)),'Run after smoke cleanup');
  await native('saveSettings',JSON.stringify({theme:'light',maxDownloads:1,wifiOnly:false,notifications:false}));
  const first=JSON.parse(await native('enqueue','http://127.0.0.1:8766/slow.wav','Background first.wav'));
  const next=JSON.parse(await native('enqueue','http://127.0.0.1:8766/sample.wav','Background second.wav'));
  assert.ok(first.ok&&next.ok);
  adb('shell','input','keyevent','3'); // Stop MainActivity's UI ticker.
  await delay(1000);
  assert.ok(!adb('shell','dumpsys','activity','activities').split('\n').some(l=>/(?:topResumedActivity|mResumedActivity|ResumedActivity)[=:]/.test(l)&&l.includes('com.slasher.app')),'UI is in background');
  const records=await until(()=>{const d=persisted();return d.find(x=>x.id===next.id)?.status==='completed'&&d;},'Background receiver failed to advance persisted queue');
  assert.equal(records.find(d=>d.id===first.id).status,'completed');
  passed('Background completion advances waiting job without UI refresh');
  socket.close();

  adb('shell','am','force-stop','com.slasher.app');
  adb('shell','am','start','-n','com.slasher.app/.MainActivity');
  await delay(2000);evaluate=await connect();
  let restored=await state();
  assert.equal(restored.settings.theme,'light');assert.equal(restored.settings.maxDownloads,1);
  assert.ok(restored.downloads.some(d=>d.id===next.id&&d.status==='completed'));
  passed('Settings and completed jobs survive process restart');

  const item=restored.downloads.find(d=>d.id===next.id);
  await native('open',item.uri);await delay(1200);
  assert.ok(adb('shell','dumpsys','activity','activities').split('\n').some(l=>/(?:topResumedActivity|mResumedActivity|ResumedActivity)[=:]/.test(l)&&l.includes('PlayerActivity')));
  passed('Downloaded audio opens native player');
  for(let attempt=0;attempt<4;attempt++){if(adb('shell','dumpsys','activity','activities').split('\n').some(l=>/(?:topResumedActivity|mResumedActivity|ResumedActivity)[=:]/.test(l)&&l.includes('.MainActivity')))break;adb('shell','input','keyevent','4');await delay(400);}

  await native('openBrowser','http://127.0.0.1:8766/page');await delay(1200);
  const targets=await(await fetch('http://127.0.0.1:9223/json')).json();
  const external=targets.find(x=>x.url==='http://127.0.0.1:8766/page');assert.ok(external,'External browser loaded fixture');
  const isolated=new WebSocket(external.webSocketDebuggerUrl);
  await new Promise((resolve,reject)=>{isolated.onopen=resolve;isolated.onerror=reject;});
  const result=new Promise(resolve=>isolated.onmessage=e=>{const m=JSON.parse(e.data);if(m.id===1)resolve(m.result.result.value);});
  isolated.send(JSON.stringify({id:1,method:'Runtime.evaluate',params:{expression:'typeof window.SlasherNative',returnByValue:true}}));
  assert.equal(await result,'undefined');isolated.close();
  passed('External browser has no privileged SlasherNative bridge');
  for(let attempt=0;attempt<4;attempt++){if(adb('shell','dumpsys','activity','activities').split('\n').some(l=>/(?:topResumedActivity|mResumedActivity|ResumedActivity)[=:]/.test(l)&&l.includes('.MainActivity')))break;adb('shell','input','keyevent','4');await delay(400);}

  await native('deleteDownload',next.id,false);
  assert.ok((await state()).library.some(d=>d.uri===item.uri));
  passed('Removing a task record without deleteFile retains the media');
  // The explicit keep-file assertion above leaves one generated fixture in this
  // disposable emulator. No production app data is modified by the test.
  await native('deleteDownload',first.id,true);
  await native('saveSettings',JSON.stringify(before.settings));
  fs.mkdirSync('qa',{recursive:true});fs.writeFileSync('qa/android-background.json',JSON.stringify({testedAt:new Date().toISOString(),device,checks},null,2)+'\n');
  console.log(`${checks.length} background, persistence, player and isolation checks passed`);
}finally{socket?.close();}
