// Optional live-service metadata check. No stream bytes are downloaded.
import fs from 'node:fs';
import {execFileSync} from 'node:child_process';
const adb=(...args)=>execFileSync('adb',['-s','emulator-5556',...args],{encoding:'utf8'});
const line=adb('shell','cat','/proc/net/unix').split('\n').find(l=>l.includes('webview_devtools_remote'));
adb('forward','tcp:9223','localabstract:'+line.split('@').at(-1).trim());
const pages=await(await fetch('http://127.0.0.1:9223/json')).json();
const page=pages.find(p=>p.url.split('#')[0]==='file:///android_asset/index.html');
const socket=new WebSocket(page.webSocketDebuggerUrl);
await new Promise((resolve,reject)=>{socket.onopen=resolve;socket.onerror=reject;});
let seq=0;const pending=new Map();
socket.onmessage=e=>{const m=JSON.parse(e.data);if(pending.has(m.id)){pending.get(m.id)(m);pending.delete(m.id);}};
async function evaluate(expression){const id=++seq;const response=new Promise(resolve=>pending.set(id,resolve));socket.send(JSON.stringify({id,method:'Runtime.evaluate',params:{expression,returnByValue:true}}));const m=await response;if(m.error||m.result.exceptionDetails)throw new Error(JSON.stringify(m));return m.result.result.value;}
const url='https://www.youtube.com/watch?v=jNQXAC9IVRw';
try{
  await evaluate(`window.__serviceResult=null;window.__servicePrevious=window.onNativeEvent;window.onNativeEvent=function(e){if(e.type==='resolved'&&e.sourceUrl===${JSON.stringify(url)})window.__serviceResult=e;if(window.__servicePrevious)window.__servicePrevious(e)};SlasherNative.resolve(${JSON.stringify(url)});`);
  const deadline=Date.now()+90000;let event;
  while(Date.now()<deadline){event=await evaluate('window.__serviceResult');if(event)break;await new Promise(r=>setTimeout(r,500));}
  const result={testedAt:new Date().toISOString(),device:'Android 34 emulator',url,downloadedMedia:false,result:event?.error?'unavailable':event?.formats?.length?'PASS':'timeout',title:event?.title??null,formats:event?.formats?.map(f=>({label:f.label,mime:f.mime,extension:f.extension}))??[],error:event?.error??null};
  fs.mkdirSync('qa',{recursive:true});fs.writeFileSync('qa/android-live-service.json',JSON.stringify(result,null,2)+'\n');console.log(JSON.stringify(result,null,2));
}finally{socket.close();}
