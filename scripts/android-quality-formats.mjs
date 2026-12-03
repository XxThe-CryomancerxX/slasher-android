// Capture real release format-picker metadata without downloading the long public video.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import {execFileSync} from 'node:child_process';
const pages=await(await fetch('http://127.0.0.1:9223/json')).json();const page=pages.find(p=>p.url.split('#')[0]==='file:///android_asset/index.html');assert.ok(page);
const socket=new WebSocket(page.webSocketDebuggerUrl);await new Promise((r,j)=>{socket.onopen=r;socket.onerror=j});let seq=0;const pending=new Map();socket.onmessage=e=>{const m=JSON.parse(e.data);if(pending.has(m.id)){pending.get(m.id)(m);pending.delete(m.id)}};
async function evaluate(expression){const id=++seq;const promise=new Promise(r=>pending.set(id,r));socket.send(JSON.stringify({id,method:'Runtime.evaluate',params:{expression,returnByValue:true,awaitPromise:true}}));const result=await promise;if(result.error||result.result.exceptionDetails)throw new Error('Native UI evaluation failed');return result.result.result.value}
const delay=ms=>new Promise(r=>setTimeout(r,ms));
try{
 await evaluate(`location.hash='inicio';document.querySelector('#media-url').value='https://www.youtube.com/watch?v=aqz-KE-bpKQ';document.querySelector('#link-form').requestSubmit()`);
 let labels;
 for(let i=0;i<180;i++){
  await delay(500);labels=await evaluate(`[...document.querySelectorAll('.format-option strong')].map(x=>x.textContent)`);
  if(labels.length)break;
  const error=await evaluate(`document.querySelector('#format-title').textContent==='Não foi possível buscar'`);if(error)throw new Error('Public source unavailable for native picker screenshot');
 }
 assert.ok(labels.length);assert.match(labels[0],/1080p.*60/);assert.ok(labels.some(x=>/MP3.*320/.test(x)));assert.ok(labels.every(x=>/^MP[34]/.test(x)));
 await evaluate(`document.querySelector('#format-modal .modal').scrollTop=0`);await delay(200);
 fs.writeFileSync('qa/release-0.4.0-formats-top.png',execFileSync('adb',['-s','emulator-5556','exec-out','screencap','-p']));
 await evaluate(`(()=>{const sheet=document.querySelector('#format-modal .modal');sheet.scrollTop=sheet.scrollHeight})()`);await delay(200);
 fs.writeFileSync('qa/release-0.4.0-formats-mp3.png',execFileSync('adb',['-s','emulator-5556','exec-out','screencap','-p']));
 fs.writeFileSync('qa/android-quality-picker-0.4.0.json',JSON.stringify({testedAt:new Date().toISOString(),source:'https://www.youtube.com/watch?v=aqz-KE-bpKQ',labels,result:'PASS',note:'Actual release UI resolution; no complete download of this long video.'},null,2)+'\n');
 await evaluate(`document.querySelector('#close-formats').click()`);
 console.log('Native picker shows highest1080p60first and onlyMP4/MP3 with320kbpsMP3');
}finally{socket.close()}
