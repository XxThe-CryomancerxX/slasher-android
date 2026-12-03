import assert from 'node:assert/strict';
import path from 'node:path';
import {pathToFileURL} from 'node:url';
import {browser,until} from './browser.mjs';
const b=await browser();
try {
 await b.call('Page.addScriptToEvaluateOnNewDocument',{source:`window.folderCalls=0;window.folderState={kind:'mediaStore',title:'Música e vídeo · Slasher',available:true,canUseMediaStore:true};window.SlasherNative={getState:()=>JSON.stringify({appVersion:'1.0.0-dev.1',downloads:window.fixtureDownloads||[],library:window.fixtureLibrary||[],outputDestination:window.folderState,settings:{theme:'dark'},storage:{available:1,total:1}}),getMusicState:()=>JSON.stringify({accountScope:'guest',tracks:[],onlineTracks:[],albums:[],playlists:[],suggestions:[]}),getAccountState:()=>JSON.stringify({scope:'guest',authenticated:false}),getTimeCapsuleState:()=>JSON.stringify({months:[],currentSummary:{listenedMs:0,plays:0}}),exportCopy:uri=>{window.exportedCopy=uri;},retryExport:id=>{window.retriedExport=id;},chooseOutputFolder:()=>{window.folderCalls++;window.folderState={kind:'documentTree',title:'Minha pasta de música',available:true,canUseMediaStore:true};window.onNativeEvent({type:'state'});},useDefaultOutputFolder:()=>{window.folderState={kind:'mediaStore',title:'Música e vídeo · Slasher',available:true,canUseMediaStore:true};window.onNativeEvent({type:'state'});return JSON.stringify({ok:true});}};`});
 await b.call('Page.navigate',{url:pathToFileURL(path.resolve('app/src/main/assets/index.html')).href+'#ajustes'});
 await until(()=>b.evaluate('Boolean(window.SlasherUI)'),'settings');
 assert.ok(await b.evaluate('Boolean(document.querySelector("#choose-output-folder") && document.querySelector("#default-output-folder") && document.querySelector("#output-folder-label"))'),'Output folder controls must exist');
 await b.evaluate('document.querySelector("#choose-output-folder").click()');
 assert.equal(await b.evaluate('window.folderCalls'),1);
 await until(()=>b.evaluate('document.querySelector("#output-folder-label").textContent.includes("Minha pasta")'),'selected native folder');
 console.log('PASS folder selection calls the native picker and refreshes the displayed destination');
 await b.evaluate('document.querySelector("#default-output-folder").click()');
 await until(()=>b.evaluate('document.querySelector("#output-folder-label").textContent.includes("Slasher")'),'default destination');
 console.log('PASS default folders can be restored');
 await b.evaluate('window.folderState={kind:"documentTree",title:"Pasta " + "m".repeat(160),available:false,canUseMediaStore:true};window.onNativeEvent({type:"state"})');
 for(const width of [390,768,1440]) {await b.call('Emulation.setDeviceMetricsOverride',{width,height:900,deviceScaleFactor:1,mobile:width===390});assert.ok(await b.evaluate('document.documentElement.scrollWidth<=innerWidth'),'No folder-settings overflow at '+width);}
 assert.ok(await b.evaluate('document.querySelector("#output-folder-label").textContent.toLowerCase().includes("acesso")'),'Revoked access must be visible');
 console.log('PASS revoked access is shown and long folder names fit390/768/1440');
 await b.evaluate('window.fixtureDownloads=[{id:"owned-export",title:"Música concluída",status:"exporting",exportFailed:true,exportProgress:45,reason:"Escolha outra pasta"}];window.onNativeEvent({type:"state"});location.hash="downloads"');
 await until(()=>b.evaluate('document.querySelector("#downloads-list").textContent.includes("Música concluída")'),'failed export row');
 assert.ok(await b.evaluate('Array.from(document.querySelectorAll("#downloads-list button")).some(b=>b.textContent==="Salvar novamente")'),'A failed export must offer retry');
 await b.evaluate('Array.from(document.querySelectorAll("#downloads-list button")).find(b=>b.textContent==="Salvar novamente").click()');
 assert.equal(await b.evaluate('window.retriedExport'),'owned-export');
 assert.equal(await b.evaluate('document.querySelector("#downloads-list [role=progressbar]").getAttribute("aria-valuenow")'),'45');
 console.log('PASS failed publication offers a native retry and reports save progress');
 await b.evaluate('window.fixtureLibrary=[{id:"legacy",title:"Meu arquivo MP3",uri:"content://com.slasher.app.files/legacy.mp3",mime:"audio/mpeg",size:1000}];window.onNativeEvent({type:"state"});location.hash="biblioteca"');
 await until(()=>b.evaluate('document.querySelector("#library-list").textContent.includes("Meu arquivo MP3")'),'legacy library row');
 assert.ok(await b.evaluate(`Boolean(document.querySelector('#library-list button[aria-label="Salvar cópia de Meu arquivo MP3"]'))`),'Legacy library files must have an explicit copy action');
 await b.evaluate(`document.querySelector('#library-list button[aria-label="Salvar cópia de Meu arquivo MP3"]').click()`);
 assert.equal(await b.evaluate('window.exportedCopy'),'content://com.slasher.app.files/legacy.mp3');
 console.log('PASS library copy action calls the native export');
} finally {await b.close();}
