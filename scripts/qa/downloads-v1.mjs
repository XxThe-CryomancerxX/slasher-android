import assert from 'node:assert/strict';
import path from 'node:path';
import {pathToFileURL} from 'node:url';
import {browser,until} from './browser.mjs';
const b=await browser();
try{
 await b.call('Page.addScriptToEvaluateOnNewDocument',{source:`window.activeScope='guest';window.downloadCalls=[];window.fixtureJobs=Array.from({length:10000},(_,i)=>({id:String(i+1),title:'Download '+(i+1),mime:'audio/mpeg',status:i===0?'running':i<3?'paused':'completed',userPaused:i===1,downloadEngine:i===2?'android':'resume',resumeMode:i===2?'restartOnly':'resume',uri:'content://media/audio/'+i,createdAt:10000-i,downloaded:1048576,total:10485760,rateBytesPerSecond:i===0?1048576:0,etaSeconds:i===0?9:null}));window.SlasherNative={getState:()=>JSON.stringify({accountScope:window.activeScope,activeDownloadsTotal:window.activeScope==='guest'?3:0,downloads:window.activeScope==='guest'?window.fixtureJobs.slice(0,200):[],library:[],settings:{theme:'dark'},storage:{available:1,total:1}}),getAccountState:()=>JSON.stringify({scope:window.activeScope}),getMusicState:()=>JSON.stringify({accountScope:window.activeScope,tracks:[],onlineTracks:[],albums:[],playlists:[],suggestions:[]}),getTimeCapsuleState:()=>JSON.stringify({months:[],currentSummary:{}}),getDownloadPage:(scope,kind,offset,limit)=>{let rows=window.activeScope==='guest'?window.fixtureJobs:[];rows=rows.filter(f=>kind==='all'||kind==='active'&&['queued','running','paused','converting','merging','exporting'].includes(f.status)||kind==='completed'&&f.status==='completed'||kind==='failed'&&['failed','canceled'].includes(f.status));return JSON.stringify({ok:true,scope:window.activeScope,items:rows.slice(offset,offset+limit),total:rows.length,nextOffset:offset+limit<rows.length?offset+limit:null});},downloadCommand:(scope,id,action)=>{window.downloadCalls.push({scope,id,action});const row=window.fixtureJobs.find(f=>f.id===id);row.status=action==='pause'?'paused':action==='cancel'?'canceled':'queued';row.userPaused=action==='pause';return JSON.stringify({ok:scope===window.activeScope});}};`});
 await b.call('Page.navigate',{url:pathToFileURL(path.resolve('app/src/main/assets/index.html')).href+'#downloads'});
 await until(()=>b.evaluate('Boolean(window.SlasherUI)'),'downloads');
 assert.ok(await b.evaluate('Boolean(document.querySelector("#downloads-next-page"))'),'Download queue needs bounded native paging');
 assert.equal(await b.evaluate('document.querySelectorAll("#downloads-list article").length'),200);
 assert.ok(await b.evaluate('document.querySelector("#downloads-page-range").textContent.includes("10.000")'));
 await b.evaluate('document.querySelector("#downloads-next-page").click()');
 assert.ok(await b.evaluate('document.querySelector("#downloads-list").textContent.includes("Download 201")'));
 assert.ok(await b.evaluate('document.querySelector("#downloads-subtitle").textContent.includes("3 arquivos")'),'Global active count must survive later pages');
 await b.evaluate('document.querySelector("#downloads-previous-page").click()');
 assert.ok(await b.evaluate('document.querySelector("#downloads-subtitle").textContent.includes("3 arquivos")'),'Global active count must survive a page containing completed downloads');
 console.log('PASS10000 jobs stay within200 DOM rows and later pages remain reachable');
 await b.evaluate('Array.from(document.querySelectorAll("#downloads-list article")).find(row=>row.textContent.includes("Download 1")).querySelector("button[data-download-action=pause]").click()');
 assert.deepEqual(await b.evaluate('window.downloadCalls.at(-1)'),{scope:'guest',id:'1',action:'pause'});
 await b.evaluate('document.querySelector(\'article[data-download-id="1"] button[data-download-action=resume]\').click()');
 assert.equal(await b.evaluate('window.downloadCalls.at(-1).action'),'resume');
 assert.ok(!await b.evaluate('Boolean(document.querySelector(\'article[data-download-id="3"] button[data-download-action=resume]\'))'));
 assert.ok(await b.evaluate('Boolean(document.querySelector(\'article[data-download-id="3"] button[data-download-action=restart]\'))'));
 console.log('PASS pause/resume remain distinct from Android-managed restart');
 await b.evaluate('window.fixtureJobs[0].status="running";window.onNativeEvent({type:"state"})');
 assert.ok(await b.evaluate('document.querySelector(\'article[data-download-id="1"]\').textContent.includes("MB/s")'),'Show measured speed');
 assert.ok(await b.evaluate('document.querySelector(\'article[data-download-id="1"]\').textContent.includes("9 s")'),'Show measured ETA');
 for(const width of [390,768,1440]){await b.call('Emulation.setDeviceMetricsOverride',{width,height:900,deviceScaleFactor:1,mobile:width===390});assert.ok(await b.evaluate('document.documentElement.scrollWidth<=innerWidth'),'No queue overflow at '+width);}
 await b.evaluate('window.activeScope="google_next";window.onNativeEvent({type:"account",scope:"google_next",scopeChanged:true})');
 assert.equal(await b.evaluate('document.querySelectorAll("#downloads-list article").length'),0);
 console.log('PASS measured rate/ETA, responsive actions and account change');
}finally{await b.close();}
