// Actual release UI -> YouTube metadata -> clipboard/picker -> queue -> genuine MP3.
// Runs only when explicitly scheduled on the disposable emulator-5556.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {adb, delay, until, forward, connect, apkSha256} from './android-cdp.mjs';

const version = process.env.SLASHER_EXPECTED_VERSION || '0.5.0';
const baselinePath = process.env.SLASHER_SEARCH_BASELINE || `qa/android-upgrade-baseline-${version}.json`;
const baseline = JSON.parse(fs.readFileSync(baselinePath));
const query = 'jNQXAC9IVRw';
const videoUrl = `https://www.youtube.com/watch?v=${query}`;
const checks = [];
const sha256 = data => createHash('sha256').update(data).digest('hex');
const binaryAdb = (...args) => execFileSync('rtk', ['proxy', 'adb', '-s', 'emulator-5556', ...args], {maxBuffer:64*1024*1024});
const pass = name => { checks.push({name, result: 'PASS'}); console.log('PASS', name); };
const screenshot = name => fs.writeFileSync(`qa/release-${version}-${name}.png`, binaryAdb('exec-out', 'screencap', '-p'));
const localPath = fileName => {
  assert.equal(path.basename(fileName), fileName, 'App output filename has no directory component');
  return '/sdcard/Android/data/com.slasher.app/files/Download/' + fileName;
};

forward();
const main = await connect();
const {evaluate, invoke, state} = main;
let initialSettings;
let report;
async function assertMainOnly() {
  const pages = await (await fetch('http://127.0.0.1:9223/json')).json();
  assert.ok(pages.length > 0);
  assert.ok(pages.every(page => page.url.split('#')[0] === 'file:///android_asset/index.html'), 'No remote page/player WebView was opened');
  assert.match(await evaluate('location.href'), /^file:\/\/\/android_asset\/index\.html(?:#|$)/);
  assert.equal(await evaluate(`document.querySelectorAll('video,audio,iframe').length`), 0, 'The search UI has no embedded media player');
  const activities = adb('shell', 'dumpsys', 'activity', 'activities');
  const resumed = activities.split('\n').filter(line => /mResumedActivity|topResumedActivity/.test(line));
  assert.ok(resumed.length > 0 && resumed.every(line => /com\.slasher\.app\/\.MainActivity/.test(line)), 'MainActivity remains foreground');
}
async function queueUnchanged(ids) {
  assert.deepEqual((await state()).downloads.map(row => row.id).sort(), ids);
}
const rowSelector = `.search-result[data-url="${videoUrl}"]`;
try {
  const initial = await state();
  initialSettings = initial.settings;
  assert.equal(initial.appVersion, version);
  const apkPath = adb('shell', 'pm', 'path', 'com.slasher.app').trim().replace(/^package:/, '');
  assert.match(apkPath, /^\/data\/app\/[^\n]+\/base\.apk$/);
  const digest = apkSha256();
  assert.equal(adb('shell', 'sha256sum', apkPath).trim().split(/\s+/)[0], digest, 'Installed APK matches the exact release artifact');
  const packageDetails = adb('shell', 'dumpsys', 'package', 'com.slasher.app');
  const appFlags = packageDetails.split('\n').find(line => /^\s*flags=\[/.test(line));
  assert.ok(appFlags && !appFlags.includes('DEBUGGABLE'), 'Release app is not debuggable');
  assert.deepEqual(initial.settings, baseline.settings);
  for (const old of baseline.downloads) {
    const current = initial.downloads.find(row => row.id === old.id);
    assert.ok(current, 'Preserved download ID');
    for (const field of ['status', 'fileName', 'uri', 'outputSize']) assert.equal(current[field], old[field], 'Preserved ' + field);
    assert.equal(Number(adb('shell', 'stat', '-c', '%s', localPath(old.fileName)).trim()), old.outputSize);
  }
  for (const old of baseline.library) assert.ok(initial.library.some(row => row.uri === old.uri && row.size === old.size), 'Preserved library entry');
  pass('In-place release upgrade preserves saved settings, completed records, files and library URIs');

  await invoke('saveSettings', JSON.stringify({...initial.settings, wifiOnly: false, notifications: false, maxDownloads: 1}));
  const queueIds = (await state()).downloads.map(row => row.id).sort();
  await evaluate(`(() => { window.__searchSmokeEvents = []; window.__searchSmokePrevious = window.onNativeEvent; window.onNativeEvent = event => { window.__searchSmokeEvents.push(event); window.__searchSmokePrevious?.(event); }; })()`);
  await evaluate(`location.hash = 'busca'`);
  await until(() => evaluate(`location.hash === '#busca' && !document.querySelector('#screen-busca').hidden`), 'Search route visible');
  await evaluate(`document.querySelector('#search-query').value = ${JSON.stringify(query)}; document.querySelector('#search-form').requestSubmit()`);
  const found = await until(async () => {
    const event = await evaluate(`window.__searchSmokeEvents.find(e => e.type === 'searchResults' && e.query === ${JSON.stringify(query)})`);
    if (event?.error) throw new Error(event.errorCode + ': ' + event.error);
    return event?.items?.length && event;
  }, 'Real native YouTube search results', 90000);
  assert.ok(found.items.length > 0 && found.items.length <= 20);
  assert.ok(found.items.every(item => /^https:\/\/www\.youtube\.com\/watch\?v=[A-Za-z0-9_-]{11}$/.test(item.url)));
  assert.ok(found.items.some(item => item.url === videoUrl));
  await until(() => evaluate(`Boolean(document.querySelector(${JSON.stringify(rowSelector)}))`), 'Known video rendered');
  assert.equal(await evaluate(`document.querySelectorAll('#search-results .search-result').length`), found.items.length);
  assert.equal(await evaluate(`document.documentElement.scrollWidth <= innerWidth`), true);
  await assertMainOnly();
  await queueUnchanged(queueIds);
  assert.equal(await evaluate(`window.__searchSmokeEvents.filter(e => e.type === 'resolved').length`), 0);
  pass('Actual search form renders up to20 canonical YouTube videos without resolving streams, enqueuing or opening a remote page');

  await evaluate(`document.querySelector(${JSON.stringify(rowSelector)}).scrollIntoView({block:'center',behavior:'auto'})`);
  const image = await until(() => evaluate(`(() => { const image = document.querySelector(${JSON.stringify(rowSelector + ' img')}); return image?.complete && image.naturalWidth > 0 ? {src:image.getAttribute('src'),width:image.naturalWidth,height:image.naturalHeight} : null; })()`), 'Native registered thumbnail loads', 30000);
  assert.equal(image.src, 'https://slasher.local/thumbnail/' + query);
  const activitySource = fs.readFileSync('app/src/main/java/com/slasher/app/MainActivity.java', 'utf8');
  assert.match(activitySource, /settings\.setBlockNetworkLoads\(true\)/);
  const thumbnailImageSource = await evaluate(`Array.from(document.querySelectorAll('#search-results img')).map(image => image.getAttribute('src'))`);
  assert.ok(thumbnailImageSource.every(src => /^https:\/\/slasher\.local\/thumbnail\/[A-Za-z0-9_-]{11}$/.test(src)));
  screenshot('search-results');
  pass('Real Android WebView renders native-proxied thumbnails with general network loads disabled in the source');

  await evaluate(`document.querySelector(${JSON.stringify(rowSelector + ' .secondary-button')}).click()`);
  assert.equal(await invoke('paste'), videoUrl, 'Clipboard contains the exact canonical result URL');
  await queueUnchanged(queueIds);
  assert.equal(await evaluate('location.hash'), '#busca');
  assert.equal(await evaluate(`document.querySelector('#format-modal').hidden`), true);
  assert.equal(await evaluate(`window.__searchSmokeEvents.filter(e => e.type === 'resolved').length`), 0);
  await assertMainOnly();
  pass('Copiar link writes the canonical clipboard URL without navigation, stream resolution or a new task');

  await evaluate(`document.querySelector(${JSON.stringify(rowSelector + ' .primary-button')}).click()`);
  const resolution = await until(async () => {
    const event = await evaluate(`window.__searchSmokeEvents.find(e => e.type === 'resolved' && e.sourceUrl === ${JSON.stringify(videoUrl)})`);
    if (event?.error) throw new Error(event.errorCode + ': ' + event.error);
    return event?.formats?.length && event;
  }, 'Search result native format resolution', 90000);
  assert.ok(resolution.formats.every(format => ['audio/mpeg', 'video/mp4'].includes(format.mime)));
  const mp3 = resolution.formats.find(format => format.conversion === 'mp3');
  assert.ok(mp3);
  assert.equal(mp3.bitrate, 320);
  await until(() => evaluate(`Array.from(document.querySelectorAll('#format-list .format-option')).some(button => button.querySelector('strong')?.textContent === 'MP3 · 320 kbps')`), '320kbps picker option');
  assert.equal(await evaluate(`document.querySelector('#format-modal').hidden`), false);
  assert.equal(await evaluate('location.hash'), '#busca');
  await queueUnchanged(queueIds);
  await assertMainOnly();
  screenshot('search-formats');
  pass('Baixar opens only the MP3/MP4 picker for the selected result, without a video page/player or premature task');

  // Closing the modal must return to the same result and create no task.
  await evaluate(`document.querySelector('#close-formats').click()`);
  assert.equal(await evaluate('location.hash'), '#busca');
  assert.equal(await evaluate(`Boolean(document.querySelector(${JSON.stringify(rowSelector)}))`), true);
  await queueUnchanged(queueIds);
  pass('Closing the picker retains search results and does not start a download');
  await evaluate(`document.querySelector(${JSON.stringify(rowSelector + ' .primary-button')}).click()`);
  await until(() => evaluate(`!document.querySelector('#format-modal').hidden && Array.from(document.querySelectorAll('#format-list .format-option')).some(button => button.querySelector('strong')?.textContent === 'MP3 · 320 kbps')`), 'Reopened MP3 picker', 90000);
  await evaluate(`Array.from(document.querySelectorAll('#format-list .format-option')).find(button => button.querySelector('strong')?.textContent === 'MP3 · 320 kbps').click()`);
  const enqueued = await until(async () => (await state()).downloads.find(row => !queueIds.includes(row.id)), 'UI starts actual download');
  assert.equal(await evaluate('location.hash'), '#downloads');
  assert.equal(enqueued.mime, 'audio/mpeg');
  const seen = new Set();
  const completed = await until(async () => {
    const current = (await state()).downloads.find(row => row.id === enqueued.id);
    if (!current) return false;
    seen.add(current.status);
    if (current.status === 'failed' || current.status === 'canceled') throw new Error(current.reason || current.status);
    return current.status === 'completed' && current;
  }, 'YouTube MP3 download and 320kbps conversion', 180000);
  assert.equal(completed.conversionProgress, 100);
  assert.equal(completed.mime, 'audio/mpeg');
  assert.ok(completed.outputSize > 1000);
  assert.ok((await state()).library.some(row => row.uri === completed.uri && row.mime === 'audio/mpeg' && row.size === completed.outputSize));
  await assertMainOnly();
  pass('Selecting MP3 runs the real native transfer/conversion queue and publishes its completed file in the library');

  const outputDirectory = `/tmp/slasher-search-${version}`;
  fs.mkdirSync(outputDirectory, {recursive: true});
  const outputPath = path.join(outputDirectory, 'search-result.mp3');
  binaryAdb('pull', localPath(completed.fileName), outputPath);
  const output = fs.readFileSync(outputPath);
  assert.equal(output.length, completed.outputSize);
  const independent = execFileSync('rtk', ['proxy', 'python3', 'scripts/mp3-verify.py', outputDirectory,
    '--pattern', 'search-result.mp3', '--expected-count', '1', '--expected-bitrate', '320',
    '--min-duration', '18.5', '--max-duration', '20.5'], {encoding: 'utf8'});
  fs.writeFileSync(`qa/mp3-search-independent-${version}.txt`, independent);
  const decoded = JSON.parse(fs.readFileSync(path.join(outputDirectory, 'independent-decode-results.json')))[0];
  assert.equal(decoded.result, 'PASS');
  screenshot('search-download-completed');
  pass('Independent libmpg123 decoder verifies audible19-second MPEG LayerIII output at320kbps');

  await invoke('saveSettings', JSON.stringify(initial.settings));
  assert.deepEqual((await state()).settings, initial.settings);
  report = {testedAt: new Date().toISOString(), device: 'isolated Android34 emulator5556',
    buildVariant: 'release', apkSha256: digest, version, fromVersion: baseline.appVersion,
    mainActivitySourceSha256: sha256(activitySource), checks,
    query, resultCount: found.items.length, thumbnail: image, states: [...seen],
    clipboardUrl: videoUrl, selectedFormat: {mime: mp3.mime, bitrate: mp3.bitrate, conversion: mp3.conversion},
    completed: {id: completed.id, status: completed.status, mime: completed.mime,
      outputSize: completed.outputSize, conversionProgress: completed.conversionProgress},
    outputSha256: sha256(output), independentDecode: decoded};
  fs.writeFileSync(`qa/android-search-${version}.json`, JSON.stringify(report, null, 2) + '\n');
  console.log(checks.length + ' release search integration checks passed');
} finally {
  if (initialSettings) await invoke('saveSettings', JSON.stringify(initialSettings)).catch(() => {});
  await evaluate(`if (window.__searchSmokePrevious) window.onNativeEvent = window.__searchSmokePrevious`).catch(() => {});
  main.close();
}
