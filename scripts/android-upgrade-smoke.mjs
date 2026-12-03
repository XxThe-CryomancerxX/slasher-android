// Runs after adb install -r upgrades the isolated emulator from the saved 0.2.0 baseline.
// Start qa_fixture.py (8766) and upgrade-fixture.py (8767), adb reverse both ports,
// and forward this app's WebView DevTools socket to9223. Never targets a personal device.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
const adb=(...args)=>execFileSync('adb',['-s','emulator-5556',...args]);
const delay=ms=>new Promise(r=>setTimeout(r,ms));
const checks=[];
async function until(fn,label,timeout=30000){const end=Date.now()+timeout;while(Date.now()<end){const value=await fn();if(value)return value;await delay(250)}throw new Error(label)}
async function connect(match){
 const page=await until(async()=>{try{return (await (await fetch('http://127.0.0.1:9223/json')).json()).find(match)}catch{return false}},'WebView not available');
 const socket=new WebSocket(page.webSocketDebuggerUrl);await new Promise((r,j)=>{socket.onopen=r;socket.onerror=j});let next=0;const pending=new Map();
 socket.onmessage=e=>{const m=JSON.parse(e.data);if(pending.has(m.id)){pending.get(m.id)(m);pending.delete(m.id)}};
 return {close:()=>socket.close(),async eval(expression){const id=++next;let timer;const reply=new Promise((resolve,reject)=>{pending.set(id,resolve);timer=setTimeout(()=>{pending.delete(id);reject(new Error('CDP evaluation timeout'))},15000)});socket.send(JSON.stringify({id,method:'Runtime.evaluate',params:{expression,returnByValue:true,awaitPromise:true}}));const m=await reply;clearTimeout(timer);if(m.error||m.result.exceptionDetails)throw new Error(JSON.stringify(m));return m.result.result.value;}};
}
function pass(name){checks.push({name,result:'PASS'});console.log('PASS',name)}
async function nativeTap(text){
 await delay(300);adb('shell','uiautomator','dump','/data/local/tmp/slasher-upgrade-ui.xml');const xml=adb('exec-out','cat','/data/local/tmp/slasher-upgrade-ui.xml').toString();
 const labels=Array.isArray(text)?text:[text];const node=[...xml.matchAll(/<node\b[^>]+>/g)].map(m=>m[0]).find(s=>labels.some(label=>s.includes(`text="${label}"`)||s.includes(`content-desc="${label}"`)));
 assert.ok(node,'Native control: '+text);const b=node.match(/bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/);assert.ok(b);adb('shell','input','tap',String(Math.round((+b[1]+ +b[3])/2)),String(Math.round((+b[2]+ +b[4])/2)));
}
await until(()=>{try{const pid=adb('shell','pidof','com.slasher.app').toString().trim();if(!pid)return false;adb('forward','tcp:9223','localabstract:webview_devtools_remote_'+pid);return true}catch{return false}},'Application process not ready');
const main=await connect(p=>p.url.split('#')[0]==='file:///android_asset/index.html');
const invoke=(method,...args)=>main.eval(`SlasherNative[${JSON.stringify(method)}](${args.map(x=>JSON.stringify(x)).join(',')})`);
const state=async()=>JSON.parse(await invoke('getState'));
const baseline=JSON.parse(fs.readFileSync('qa/android-upgrade-baseline-0.3.0.json'));
const base='http://127.0.0.1:8767';
try{
 const current=await state();assert.equal(current.appVersion,'0.3.0');assert.deepEqual(current.settings,baseline.settings);
 const migrated=current.downloads.find(x=>x.id===baseline.download.id);assert.ok(migrated);assert.equal(migrated.status,'completed');assert.equal(migrated.uri,baseline.download.uri);assert.equal(migrated.fileName,baseline.download.fileName);assert.ok(current.library.some(x=>x.uri===baseline.download.uri&&x.size===baseline.libraryEntry.size));
 pass('In-place release upgrade preserves download ID/file/URI/library and all saved settings');
 fs.writeFileSync('qa/release-0.3.0-upgrade-light.png',adb('exec-out','screencap','-p'));
 for(const url of ['javascript:alert(1)','content://private/file','https://name:password@example.com/file','https://example.com/a b','https://example.com/a\u0001b'])assert.equal(JSON.parse(await invoke('enqueue',url,'Invalid')).ok,false);
 pass('Unsafe download URL schemes, credentials and whitespace remain rejected');
 await main.eval(`window.__upgradeEvents=[];const old=window.onNativeEvent;window.onNativeEvent=e=>{window.__upgradeEvents.push(e);if(old)old(e)}`);
 for(const path of ['/html-media','/og-audio','/json-audio','/redirect-page']){
  const url=base+path;await invoke('resolve',url);
  const event=await until(()=>main.eval(`window.__upgradeEvents.find(e=>e.type==='resolved'&&e.sourceUrl===${JSON.stringify(url)})`),'HTML resolution '+path);assert.ok(!event.error,event.error);
  const source=event.formats.find(f=>!f.conversion);const mp3=event.formats.find(f=>f.conversion==='mp3');assert.ok(source&&mp3);assert.equal(source.mime,'audio/wav');assert.equal(mp3.sourceMime,'audio/wav');assert.equal(new URL(mp3.url).pathname,'/sample.wav');assert.equal(mp3.mime,'audio/mpeg');
 }
 pass('HTML5, Open Graph, JSON-LD and redirected HTML pages discover verified audio plus MP3 output');
 const emptyUrl=base+'/empty-page';await invoke('resolve',emptyUrl);const empty=await until(()=>main.eval(`window.__upgradeEvents.find(e=>e.type==='resolved'&&e.sourceUrl===${JSON.stringify(emptyUrl)})`),'Empty HTML error');assert.ok(empty.error);assert.equal(empty.formats.length,0);
 pass('A page without public media returns an explicit resolution error and no fictitious formats');
 await invoke('saveSettings',JSON.stringify({...baseline.settings,theme:'dark'}));await delay(300);
 for(const route of ['inicio','sites','downloads','biblioteca','ajustes']){
  await main.eval(`location.hash=${JSON.stringify(route)}`);await delay(250);assert.equal(await main.eval('location.hash'),'#'+route);assert.equal(await main.eval('document.querySelectorAll("h1").length'),1);
  assert.equal(await main.eval('document.documentElement.scrollWidth<=innerWidth'),true);
  fs.writeFileSync('qa/release-0.3.0-'+route+'.png',adb('exec-out','screencap','-p'));
 }
 pass('Home, sites, downloads, library and settings routes render one title without horizontal overflow');
 await main.eval(`location.hash='sites';document.querySelector('#site-search').value='Bandcamp';document.querySelector('#site-search').dispatchEvent(new Event('input'))`);await delay(150);
 assert.ok(await main.eval(`document.body.innerText.includes('Bandcamp')`));
 pass('Sites catalog search finds Bandcamp');
 // DOM capture of JavaScript-assigned media without a privileged bridge in the remote WebView.
 for(const path of ['/dynamic-media','/multiple-media']){
  await main.eval(`document.querySelector('#media-url').value=''`);
  await invoke('openBrowser','http://127.0.0.1:8766'+path);const remote=await connect(p=>p.url.startsWith('http://127.0.0.1:8766'+path));
  assert.equal(await remote.eval('typeof SlasherNative'),'undefined');
  await until(()=>remote.eval('Boolean(document.querySelector("audio")?.src||document.querySelector("video")?.src)'), 'DOM media assigned');remote.close();
  fs.writeFileSync('qa/release-0.3.0-browser'+(path==='/dynamic-media'?'-dynamic':'-multiple')+'.png',adb('exec-out','screencap','-p'));
  await nativeTap(['Usar link da página','Salvar mídia encontrada']);
  if(path==='/multiple-media'){
   await delay(400);fs.writeFileSync('qa/release-0.3.0-browser-chooser.png',adb('exec-out','screencap','-p'));
   await nativeTap('sample.wav · 127.0.0.1');
  }
  await until(()=>main.eval(`document.querySelector('#media-url').value==='http://127.0.0.1:8766/sample.wav'`),'Browser media returned to home');
 }
 pass('Isolated browser returns JavaScript DOM media and explicit multi-media choice to home');
 await main.eval(`location.hash='inicio';document.querySelector('#search-service').value='bandcamp';document.querySelector('#media-url').value='Slasher teste';document.querySelector('#link-form').requestSubmit()`);
 const search=await connect(p=>p.url.startsWith('https://bandcamp.com/search')&&p.url.includes('Slasher'));
 assert.equal(await search.eval('typeof SlasherNative'),'undefined');search.close();await nativeTap('Fechar navegador');
 pass('Home text query opens selected public service search in isolated browser');
 await invoke('saveSettings',JSON.stringify(baseline.settings));
 const apk=fs.readFileSync('app/build/outputs/apk/release/app-release.apk');
 fs.writeFileSync('qa/android-upgrade-0.3.0.json',JSON.stringify({testedAt:new Date().toISOString(),device:'isolated Android34 emulator5556',buildVariant:'release',apkSha256:createHash('sha256').update(apk).digest('hex'),fromVersion:baseline.version,toVersion:'0.3.0',checks},null,2)+'\n');
 console.log(checks.length+' upgrade/runtime checks passed');
}finally{main.close()}
