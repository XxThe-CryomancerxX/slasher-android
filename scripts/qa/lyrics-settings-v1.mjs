import assert from 'node:assert/strict';
import path from 'node:path';
import {pathToFileURL} from 'node:url';
import {browser,until} from './browser.mjs';
const b=await browser();
try{
 await b.call('Page.addScriptToEvaluateOnNewDocument',{source:`window.readerWrites=[];window.readerAccount='google_a';window.readerValues={google_a:{textScale:1,expanded:false},google_b:{textScale:1,expanded:false}};window.SlasherNative={getState:()=>JSON.stringify({appVersion:'1.0.0-dev.1',downloads:[],library:[],accountScope:window.readerAccount,lyricsReader:{scope:window.readerAccount,...window.readerValues[window.readerAccount]},settings:{theme:'dark'},storage:{available:1,total:1}}),getMusicState:()=>JSON.stringify({accountScope:window.readerAccount,tracks:[],onlineTracks:[],albums:[],playlists:[],suggestions:[]}),getAccountState:()=>JSON.stringify({scope:window.readerAccount,authenticated:true,configured:true}),getTimeCapsuleState:()=>JSON.stringify({months:[],currentSummary:{listenedMs:0,plays:0},currentMonth:'2026-11'}),setLyricsPreferences:raw=>{const value=JSON.parse(raw);window.readerWrites.push(value);if(value.scope!==window.readerAccount)return JSON.stringify({ok:false,error:'Conta alterada'});window.readerValues[value.scope]={textScale:value.textScale,expanded:value.expanded};return JSON.stringify({ok:true,scope:value.scope});}};`});
 await b.call('Page.navigate',{url:pathToFileURL(path.resolve('app/src/main/assets/index.html')).href+'#ajustes'});
 await until(()=>b.evaluate('Boolean(window.SlasherUI)'),'settings page');
 assert.ok(await b.evaluate('Boolean(document.querySelector("#lyrics-text-scale") && document.querySelector("#lyrics-expanded"))'),'Account lyric text and expanded controls must exist');
 await b.evaluate('document.querySelector("#lyrics-text-scale").value="1.5";document.querySelector("#lyrics-text-scale").dispatchEvent(new Event("change"))');
 assert.deepEqual((await b.evaluate('window.readerWrites')).at(-1),{scope:'google_a',textScale:1.5,expanded:false});
 await b.evaluate('document.querySelector("#lyrics-expanded").checked=true;document.querySelector("#lyrics-expanded").dispatchEvent(new Event("change"))');
 assert.equal((await b.evaluate('window.readerValues.google_a')).expanded,true);console.log('PASS lyric preferences save in the displayed account');
 await b.evaluate('window.readerAccount="google_b";window.onNativeEvent({type:"account",scope:"google_b",scopeChanged:true});');
 assert.equal(await b.evaluate('document.querySelector("#lyrics-text-scale").value'),'1');assert.equal(await b.evaluate('document.querySelector("#lyrics-expanded").checked'),false);console.log('PASS account switch resets reader controls');
 await b.evaluate('window.readerAccount="google_a";document.querySelector("#lyrics-text-scale").value="2";document.querySelector("#lyrics-text-scale").dispatchEvent(new Event("change"))');
 assert.equal((await b.evaluate('window.readerValues.google_a')).textScale,1.5);assert.equal((await b.evaluate('window.readerValues.google_b')).textScale,1);console.log('PASS stale account save is rejected and controls reload');
 for(const width of [390,768,1440]){await b.call('Emulation.setDeviceMetricsOverride',{width,height:900,deviceScaleFactor:1,mobile:width<600});assert.ok(await b.evaluate('document.documentElement.scrollWidth<=innerWidth'),'Settings overflow at'+width);}
 console.log('PASS reader settings fit390/768/1440');
}finally{await b.close();}
