import assert from 'node:assert/strict';
import path from 'node:path';
import {pathToFileURL} from 'node:url';
import {browser,until} from './browser.mjs';
const b=await browser();
try{
 const fixture=function(){window.scope='guest';window.archiveCalls=[];window.archive={scope:'guest',phase:'idle'};window.SlasherNative={getState:()=>JSON.stringify({downloads:[],library:[],settings:{theme:'dark'},storage:{total:1,available:1}}),getAccountState:()=>JSON.stringify({scope:window.scope}),getMusicState:()=>JSON.stringify({accountScope:window.scope,tracks:[],onlineTracks:[],albums:[],playlists:[],suggestions:[]}),getTimeCapsuleState:()=>JSON.stringify({months:[],currentSummary:{}}),getArchiveState:()=>JSON.stringify(window.archive),chooseArchiveExport:(scope,media)=>window.archiveCalls.push({action:'export',scope,media}),chooseArchiveVerify:scope=>window.archiveCalls.push({action:'verify',scope}),chooseArchiveImport:scope=>window.archiveCalls.push({action:'import',scope}),confirmArchiveImport:(scope,token,other)=>{window.archiveCalls.push({action:'confirm',scope,token,other});return JSON.stringify({ok:true});}};};
 await b.call('Page.addScriptToEvaluateOnNewDocument',{source:'('+fixture.toString()+')()'});
 await b.call('Page.navigate',{url:pathToFileURL(path.resolve('app/src/main/assets/index.html')).href+'#ajustes'});
 await until(()=>b.evaluate('Boolean(window.SlasherUI)'),'settings');
 assert.ok(await b.evaluate('Boolean(document.querySelector("#archive-export") && document.querySelector("#archive-import"))'),'Portable backup controls must exist');
 await b.evaluate('document.querySelector("#archive-export").click()');assert.deepEqual(await b.evaluate('window.archiveCalls.at(-1)'),{action:'export',scope:'guest',media:false});
 await b.evaluate('document.querySelector("#archive-include-media").click();document.querySelector("#archive-export").click()');assert.equal(await b.evaluate('window.archiveCalls.at(-1).media'),true);
 assert.ok(await b.evaluate('document.querySelector("#archive-help").textContent.includes("sem senha")'));console.log('PASS metadata default, explicit attachments and native export picker');
 await b.evaluate('document.querySelector("#archive-verify").click()');
 assert.deepEqual(await b.evaluate('window.archiveCalls.at(-1)'),{action:'verify',scope:'guest'});
 await b.evaluate('window.onNativeEvent({type:"archive",scope:"guest",phase:"done",result:{ok:true,verified:true}})');
 assert.match(await b.evaluate('document.querySelector("#archive-status").textContent'),/arquivos incluídos/);
 assert.ok(await b.evaluate('document.querySelector("#archive-preview").hidden'));
 await b.evaluate('document.querySelector("#archive-import").click()');assert.equal(await b.evaluate('window.archiveCalls.at(-1).action'),'import');
 await b.evaluate('window.onNativeEvent({type:"archive",scope:"guest",phase:"preview",preview:{token:"owned-preview",ok:true,owner:"google_other",counts:{tracks:2,collections:1,members:2},requiredBytes:24000000,conflicts:["Outra conta"]}})');
 assert.ok(await b.evaluate('!document.querySelector("#archive-preview").hidden'));assert.equal(await b.evaluate('document.querySelector("#archive-confirm").disabled'),true);
 await b.evaluate('document.querySelector("#archive-other-owner").click();document.querySelector("#archive-confirm").click()');assert.deepEqual(await b.evaluate('window.archiveCalls.at(-1)'),{action:'confirm',scope:'guest',token:'owned-preview',other:true});console.log('PASS owner/counts/space preview and explicit other-account import');
 await b.evaluate('window.onNativeEvent({type:"archive",scope:"guest",phase:"restoring",bytes:1048576,items:8})');assert.ok(await b.evaluate('document.querySelector("#archive-status").textContent.includes("1 MB")'));assert.ok(await b.evaluate('document.querySelector("#archive-export").disabled'));
 await b.evaluate('window.onNativeEvent({type:"archive",scope:"guest",phase:"done",result:{ok:false,error:"Arquivo corrompido. Biblioteca preservada.",counts:{},missingFiles:[]}})');assert.ok(await b.evaluate('document.querySelector("#archive-status").textContent.includes("Biblioteca preservada")'));assert.equal(await b.evaluate('document.querySelector("#archive-export").disabled'),false);console.log('PASS progress, busy controls and actionable failure');
 for(const width of [390,768,1440]){await b.call('Emulation.setDeviceMetricsOverride',{width,height:900,deviceScaleFactor:1,mobile:width===390});assert.ok(await b.evaluate('document.documentElement.scrollWidth<=innerWidth'),'No archive UI overflow at '+width);}
 await b.evaluate('window.scope="google_next";window.archive={scope:"google_next",phase:"idle"};window.onNativeEvent({type:"account",scope:"google_next",scopeChanged:true});window.onNativeEvent({type:"archive",scope:"guest",phase:"preview",token:"stale",preview:{owner:"guest",counts:{tracks:999},requiredBytes:1}})');assert.ok(await b.evaluate('document.querySelector("#archive-preview").hidden'));assert.equal(await b.evaluate('document.querySelector("#archive-other-owner").checked'),false);console.log('PASS responsive controls and old account preview rejection');
}finally{await b.close();}
