// Helpers for the disposable API 34 emulator; never points at a physical device.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
export const adb=(...args)=>execFileSync('adb',['-s','emulator-5556',...args],{encoding:'utf8'});
export const delay=ms=>new Promise(r=>setTimeout(r,ms));
export async function until(fn,label,timeout=60000){const end=Date.now()+timeout;while(Date.now()<end){const v=await fn();if(v)return v;await delay(200)}throw new Error('Timed out: '+label)}
export const apkSha256=()=>createHash('sha256').update(fs.readFileSync('app/build/outputs/apk/release/app-release.apk')).digest('hex');
export function forward(){const pid=adb('shell','pidof','com.slasher.app').trim();assert.match(pid,/^\d+$/);adb('forward','tcp:9223','localabstract:webview_devtools_remote_'+pid)}
export async function connect(){
 const page=await until(async()=>{try{return(await(await fetch('http://127.0.0.1:9223/json')).json()).find(p=>p.url.split('#')[0]==='file:///android_asset/index.html')}catch{return false}},'Main WebView');
 const socket=new WebSocket(page.webSocketDebuggerUrl);await new Promise((r,j)=>{socket.onopen=r;socket.onerror=j});
 let seq=0;const pending=new Map();socket.onmessage=e=>{const m=JSON.parse(e.data);if(pending.has(m.id)){pending.get(m.id)(m);pending.delete(m.id)}};
 async function call(method,params={}){const id=++seq;let timer;const response=new Promise((r,j)=>{pending.set(id,r);timer=setTimeout(()=>{pending.delete(id);j(new Error('CDP timeout: '+method))},30000)});socket.send(JSON.stringify({id,method,params}));const m=await response;clearTimeout(timer);if(m.error)throw new Error(JSON.stringify(m.error));return m.result}
 async function evaluate(expression){const r=await call('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)throw new Error(JSON.stringify(r.exceptionDetails));return r.result.value}
 const invoke=(method,...args)=>evaluate(`SlasherNative[${JSON.stringify(method)}](${args.map(x=>JSON.stringify(x)).join(',')})`);
 return {call,evaluate,invoke,state:async()=>JSON.parse(await invoke('getState')),close:()=>socket.close()};
}
