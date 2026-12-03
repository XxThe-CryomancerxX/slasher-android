import assert from 'node:assert/strict';
import path from 'node:path';
import {pathToFileURL} from 'node:url';
import {browser,until,delay} from './browser.mjs';
const b=await browser();try{
 await b.call('Page.addScriptToEvaluateOnNewDocument',{source:`window.resumeCommands=[];window.accountScope='guest';window.SlasherNative={getState:()=>JSON.stringify({appVersion:'1.0.0-dev.1',downloads:[],library:[],settings:{theme:'dark'},storage:{total:1,available:1}}),getMusicState:()=>JSON.stringify({accountScope:window.accountScope,tracks:[],onlineTracks:[],albums:[],playlists:[],suggestions:[],continueListening:window.accountScope==='guest'?{scope:'guest',queueId:'saved-queue',currentEntryId:'entry-A',currentTrackKey:'youtube:aaaaaaaaaaa',uri:'https://www.youtube.com/watch?v=aaaaaaaaaaa',title:'Saved song',artist:'Known artist',positionMs:12000,total:10000,wantsPlayback:false}:null}),getAccountState:()=>JSON.stringify({scope:window.accountScope,authenticated:false,configured:true}),getTimeCapsuleState:()=>JSON.stringify({months:[],currentSummary:{listenedMs:0,plays:0},currentMonth:'2026-11'}),resumeQueue:autoplay=>window.resumeCommands.push(autoplay),searchYoutube:()=>{},cancelSearch:()=>{},requestMusicPage:()=>{}};`});
 await b.call('Page.navigate',{url:pathToFileURL(path.resolve('app/src/main/assets/index.html')).href+'#musica'});
 await until(()=>b.evaluate('Boolean(window.SlasherUI)'),'music hub');await delay(150);
 assert.ok(await b.evaluate('Boolean(document.querySelector("#music-continue:not([hidden])"))'),'Paused Continue listening card must appear');
 assert.ok(await b.evaluate('document.querySelector("#music-continue").textContent.includes("Saved song")'));assert.ok(await b.evaluate('document.querySelector("#music-continue").textContent.includes("0:12")'));assert.deepEqual(await b.evaluate('window.resumeCommands'),[],'Restoring the card cannot autoplay');
 await b.evaluate('document.querySelector("#music-continue [data-continue=play]").click()');assert.deepEqual(await b.evaluate('window.resumeCommands'),[true]);
 await b.evaluate('window.accountScope="other";window.onNativeEvent({type:"account",scope:"other",scopeChanged:true})');assert.ok(await b.evaluate('document.querySelector("#music-continue").hidden'),'Previous account card must disappear');console.log('PASS restored queue card,12000ms,explicit play only,account switch');
}finally{await b.close();}
