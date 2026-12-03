import assert from 'node:assert/strict';
import path from 'node:path';
import {pathToFileURL} from 'node:url';
import {browser,until} from './browser.mjs';
const b=await browser();
try{
 await b.call('Page.addScriptToEvaluateOnNewDocument',{source:`window.activeScope='guest';window.pinCalls=[];window.pin={scope:'guest',collectionId:'owned',pinned:false,totalCount:3,savedCount:1,failedCount:0,unknownSizeCount:1,estimated:true,estimatedAdditionalBytes:null};window.SlasherNative={getState:()=>JSON.stringify({downloads:[],library:[],settings:{theme:'dark'},storage:{total:1,available:1}}),getAccountState:()=>JSON.stringify({scope:window.activeScope}),getMusicState:()=>JSON.stringify({accountScope:window.activeScope,tracks:[],onlineTracks:[],albums:[],playlists:[{id:'owned',type:'playlist',name:'Meu mix',trackCount:3,trackUris:[]}],suggestions:[]}),getTimeCapsuleState:()=>JSON.stringify({months:[],currentSummary:{}}),searchYoutube:()=>{},cancelSearch:()=>{},requestMusicPage:(raw,requestId)=>{const q=JSON.parse(raw);setTimeout(()=>window.onNativeEvent({type:'musicPage',scope:window.activeScope,requestId,items:q.kind==='playlists'?[{id:'owned',type:'playlist',name:'Meu mix',trackCount:3}]:[{id:'file:'+ 'a'.repeat(64),trackKey:'file:'+'a'.repeat(64),uri:'content://owned.cloud/music',mime:'audio/mpeg',requiresNetwork:true,title:'Arquivo do provedor',offlineState:'failed',offlineReason:'Escolha uma cópia local.'},{id:'youtube:abcdefghijk',uri:'https://www.youtube.com/watch?v=abcdefghijk',title:'Música na fila',mime:'audio/mpeg',offlineState:'queued'},{id:'youtube:lmnopqrstuv',uri:'https://www.youtube.com/watch?v=lmnopqrstuv',title:'Música salva',mime:'audio/mpeg',downloaded:true,offlineState:'offline'}],total:q.kind==='playlists'?1:3,nextOffset:-1}),0);},getOfflinePlaylist:(scope,id)=>JSON.stringify(window.pin),getOfflineMemberStates:(scope,id,keys)=>JSON.stringify({scope,collectionId:id,items:JSON.parse(keys).map(trackKey=>({trackKey,...({'youtube:abcdefghijk':{offlineState:'queued',offlineReason:''},'youtube:lmnopqrstuv':{offlineState:'offline',offlineReason:''},['file:'+'a'.repeat(64)]:{offlineState:'failed',offlineReason:'Escolha uma cópia local.'}}[trackKey]||{}),...(window.memberStates?.[trackKey]||{})}))}),setOfflinePlaylist:(scope,id,on)=>{window.pinCalls.push({scope,id,on});window.pin={...window.pin,scope,pinned:on};setTimeout(()=>window.onNativeEvent({type:'offline',scope,collectionId:id}),0);}};`});
 await b.call('Page.navigate',{url:pathToFileURL(path.resolve('app/src/main/assets/index.html')).href+'#musica?tab=playlist'});
 await until(()=>b.evaluate('Boolean(document.querySelector("[data-collection=owned]"))'),'playlist');
 await b.evaluate('document.querySelector("[data-collection=owned]").click()');
 assert.ok(await b.evaluate('Boolean(document.querySelector("#music-offline-toggle"))'),'Playlist needs an Available offline switch');
 await b.evaluate('document.querySelector("#music-offline-toggle").click()');
 assert.deepEqual(await b.evaluate('window.pinCalls.at(-1)'),{scope:'guest',id:'owned',on:true});
 await until(()=>b.evaluate('document.querySelector("#music-offline-toggle").checked'),'pinned UI');
 assert.ok(await b.evaluate('document.querySelector("#music-offline-status").textContent.includes("1 de 3")'),'Real saved/total counts');
 assert.ok(await b.evaluate('document.querySelector("#music-offline-estimate").textContent.toLowerCase().includes("desconhecido")'),'Unknown storage cannot be printed as zero');
 console.log('PASS device-scoped offline toggle, saved counts and unknown storage estimate');
 assert.ok(await b.evaluate('document.querySelector("#music-collection-tracks").textContent.includes("Requer conexão")'),'Cloud document is not on-device audio');
 assert.ok(await b.evaluate('document.querySelector("#music-collection-tracks").textContent.includes("Escolha uma cópia local.")'),'Member failure reason should be visible');
 console.log('PASS external connectivity and individual offline failures are explicit');
 await b.evaluate('window.memberButton=document.querySelector("#music-collection-tracks article[data-track-key=\\"youtube:abcdefghijk\\"] button");window.memberStates={"youtube:abcdefghijk":{offlineState:"running",offlineReason:"Baixando agora"}};window.onNativeEvent({type:"offline",scope:"guest",collectionId:"owned"})');
 assert.ok(await b.evaluate('document.querySelector("#music-collection-tracks").textContent.includes("Baixando agora")'),'Download state changes must refresh the visible member');
 assert.ok(await b.evaluate('window.memberButton.isConnected'),'Progress updates retain the existing play control');
 console.log('PASS live member state refresh preserves the play controls');
 await b.evaluate('window.pin={...window.pin,failedCount:1,unknownSizeCount:0,estimatedAdditionalBytes:24000000};window.onNativeEvent({type:"offline",scope:"guest",collectionId:"owned"})');
 await until(()=>b.evaluate('!document.querySelector("#music-offline-retry").hidden'),'retry failed songs');
 await b.evaluate('document.querySelector("#music-offline-retry").click()');
 assert.equal(await b.evaluate('window.pinCalls.at(-1).on'),true);
 for(const width of [390,768,1440]){await b.call('Emulation.setDeviceMetricsOverride',{width,height:900,deviceScaleFactor:1,mobile:width===390});assert.ok(await b.evaluate('document.documentElement.scrollWidth<=innerWidth'),'No offline-controls overflow at '+width);}
 console.log('PASS failed members can be retried and controls fit390/768/1440');
 await b.evaluate('document.querySelector("#music-offline-toggle").click()');
 assert.equal(await b.evaluate('window.pinCalls.at(-1).on'),false);
 await b.evaluate('window.activeScope="google_next";window.onNativeEvent({type:"account",scope:"google_next",scopeChanged:true})');
 assert.ok(await b.evaluate('document.querySelector("#music-offline").hidden'),'Account switch must clear the old pin controls');
 console.log('PASS unpin retains files and account change clears previous pin state');
}finally{await b.close();}
