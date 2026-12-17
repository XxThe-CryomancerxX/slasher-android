import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import {spawn} from 'node:child_process';
export const delay=ms=>new Promise(r=>setTimeout(r,ms));
export async function until(fn,label,timeout=15000){const end=Date.now()+timeout;while(Date.now()<end){const value=await fn();if(value)return value;await delay(80);}throw Error('Timed out: '+label);}
export async function browser(width=390,height=844){
 const profile=fs.mkdtempSync(path.join(os.tmpdir(),'slasher-qa-browser-'));
 const chrome=process.env.CHROME_PATH||'/usr/bin/google-chrome';
 const processHandle=spawn('rtk',['proxy',chrome,'--headless=new','--remote-debugging-port=0','--user-data-dir='+profile,'--no-first-run','--no-default-browser-check','--no-sandbox','--disable-gpu','about:blank'],{stdio:'ignore'});
 let socket;
 try{
  const portFile=path.join(profile,'DevToolsActivePort');
  // Chrome can create the file before writing its port and target.
  const port=await until(()=>{
   if(!fs.existsSync(portFile))return;
   const [value,target]=fs.readFileSync(portFile,'utf8').split('\n');
   return target && Number(value)>0 && Number(value);
  },'owned Chrome port');
  const target=(await(await fetch('http://127.0.0.1:'+port+'/json')).json()).find(t=>t.type==='page');
  socket=new WebSocket(target.webSocketDebuggerUrl);await new Promise((r,j)=>{socket.onopen=r;socket.onerror=j;});let seq=0;const pending=new Map();
  socket.onmessage=e=>{const m=JSON.parse(e.data);if(pending.has(m.id)){pending.get(m.id)(m);pending.delete(m.id);}};
  async function call(method,params={}){const id=++seq;let timeout;const reply=new Promise((resolve,reject)=>{pending.set(id,resolve);timeout=setTimeout(()=>{pending.delete(id);reject(Error('CDP timeout: '+method));},20000);});socket.send(JSON.stringify({id,method,params}));const response=await reply;clearTimeout(timeout);if(response.error)throw Error(JSON.stringify(response.error));return response.result;}
  async function evaluate(expression){const r=await call('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)throw Error(JSON.stringify(r.exceptionDetails));return r.result.value;}
  await call('Page.enable');await call('Runtime.enable');await call('Emulation.setDeviceMetricsOverride',{width,height,deviceScaleFactor:1,mobile:width<600});
  return {call,evaluate,close:async()=>{socket.close();processHandle.kill('SIGTERM');await delay(100);fs.rmSync(profile,{recursive:true,force:true,maxRetries:5,retryDelay:100});}};
 }catch(e){socket?.close();processHandle.kill('SIGTERM');fs.rmSync(profile,{recursive:true,force:true,maxRetries:5,retryDelay:100});throw e;}
}
