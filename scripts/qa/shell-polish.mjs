import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { browser, until } from './browser.mjs';

const view = await browser();
try {
  const setup = function () {
    window.scope = 'google_fixture';
    window.pageReads = 0;
    window.musicReads = 0;
    window.jobs = [{ id: 'job', status: 'running', title: 'Gravação ao vivo', mime: 'audio/mpeg', total: 1000, downloaded: 400 }];
    window.now = { scope: window.scope, active: true, playing: true, status: 'playing',
      uri: 'content://com.slasher.app.files/music.mp3', mime: 'audio/mpeg',
      title: 'Maré Noturna', artist: 'Estúdio Azul', duration: 180000, positionMs: 42000, queueTotal: 3, globalIndex: 0 };
    window.controls = [];
    window.theme = 'dark';
    window.items = Array.from({ length: 25 }, (_, i) => ({
      id: 'media-' + i, uri: 'content://com.slasher.app.files/music-' + i + '.mp3', mime: 'audio/mpeg',
      title: ['Maré Noturna', 'Fita 02', 'Sala de Ensaio'][i] || 'Gravação ' + i, size: 4000000 + i, addedAt: 100 - i
    }));
    window.SlasherNative = {
      getState: () => JSON.stringify({ accountScope: window.scope, appVersion: '3.0.1',
        library: window.items, downloads: window.jobs, activeDownloadsTotal: window.jobs.length,
        settings: { theme: window.theme }, storage: { total: 256000000000, available: 144000000000 } }),
      getDownloadPage: scope => { window.pageReads++; return JSON.stringify({ scope, total: window.jobs.length, items: window.jobs }); },
      getPlaybackState: () => JSON.stringify(window.now),
      getMusicState: () => { window.musicReads++; return JSON.stringify({ accountScope: window.scope }); },
      getAccountState: () => JSON.stringify({ scope: window.scope, configured: true }),
      getTimeCapsuleState: () => '{"months":[],"currentMonth":"2026-12"}',
      musicCommand: action => { window.controls.push(action); return '{"ok":true}'; },
      resumeMusic: () => window.controls.push('open'),
      clearPendingUrl: () => {}
    };
  };
  await view.call('Page.addScriptToEvaluateOnNewDocument', { source: '(' + setup.toString() + ')()' });
  await view.call('Page.navigate', { url: pathToFileURL(path.resolve('app/src/main/assets/index.html')).href + '#inicio' });
  await until(() => view.evaluate('document.querySelector(".playback-dock")?.hidden === false'), 'playback dock on home');
  assert.equal(await view.evaluate('window.pageReads'), 0);
  assert.equal(await view.evaluate('window.musicReads'), 0);
  assert.equal(await view.evaluate('document.querySelectorAll(".bottom-nav > a").length'), 5);
  await view.evaluate(`window.homeRow = document.querySelector('#recent-list article');
    window.playControl = document.querySelector('[data-now-action="toggle"]');
    window.now.positionMs = 49000; window.jobs[0].downloaded = 600; window.onNativeEvent({type:'state'});`);
  assert.equal(await view.evaluate('window.homeRow === document.querySelector("#recent-list article")'), true);
  assert.equal(await view.evaluate('window.playControl === document.querySelector(\'[data-now-action="toggle"]\')'), true);
  assert.equal(await view.evaluate('document.querySelector(".playback-progress").value'), 49000);
  assert.equal(await view.evaluate('window.pageReads'), 0);
  await view.evaluate(`document.querySelector('[data-now-action="toggle"]').click();
    document.querySelector('[data-now-action="next"]').click();`);
  assert.deepEqual(await view.evaluate('window.controls'), ['toggle', 'next']);
  await view.evaluate('location.hash="biblioteca"');
  await until(() => view.evaluate('document.querySelectorAll("#library-list article").length === 25'), 'library shown');
  await view.evaluate('new Promise(requestAnimationFrame).then(() => window.scrollTo(0,500))');
  const scroll = await view.evaluate('window.scrollY');
  assert.ok(scroll >= 480);
  await view.evaluate('location.hash="downloads"');
  await until(() => view.evaluate('window.pageReads > 0'), 'visible download page loaded');
  await view.evaluate('location.hash="biblioteca"');
  await until(() => view.evaluate(`Math.abs(window.scrollY - ${scroll}) < 3`), 'library scroll restored');
  await view.evaluate('location.hash="inicio"');
  await until(() => view.evaluate('document.querySelector("#screen-inicio")?.hidden === false'), 'home shown');
  for (const theme of ['dark', 'light']) {
    await view.evaluate(`window.theme="${theme}"; window.onNativeEvent({type:"state"});`);
    for (const width of [320, 390, 768, 1440]) {
      await view.call('Emulation.setDeviceMetricsOverride', { width, height: 844, deviceScaleFactor: 1, mobile: width < 640 });
      assert.ok(await view.evaluate('document.documentElement.scrollWidth <= innerWidth'), `home fits ${width}px`);
      assert.ok(await view.evaluate('document.querySelector(".playback-dock").getBoundingClientRect().right <= innerWidth'), 'dock fits');
      const height = await view.evaluate('document.querySelector(".playback-dock").offsetHeight');
      assert.ok(height >= 56 && height <= 58, `compact dock at ${width}px in ${theme}`);
      assert.ok(await view.evaluate(`document.querySelector('[data-now-action="toggle"]').offsetHeight >= 44`), 'play target stays accessible');
      if (process.env.SLASHER_QA_SCREENSHOTS) {
        const { data } = await view.call('Page.captureScreenshot', { format: 'png' });
        await fs.writeFile(`/tmp/slasher-polish-${theme}-${width}.png`, Buffer.from(data, 'base64'));
      }
    }
  }
  const glass = () => view.evaluate('getComputedStyle(document.querySelector(".topbar")).backdropFilter');
  assert.match(await glass(), /blur\(30px\)/, 'navigation uses real backdrop blur');
  await view.evaluate('document.documentElement.dataset.transparency = "reduced"');
  assert.equal(await glass(), 'none', 'reduced transparency disables blur');
  assert.equal(await view.evaluate('getComputedStyle(document.querySelector(".playback-dock-art")).display'), 'none');
  await view.call('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-reduced-motion', value: 'reduce' }] });
  await view.evaluate('window.SlasherUI.openModal("#confirm-modal")');
  assert.equal(await view.evaluate('getComputedStyle(document.querySelector("#confirm-modal .modal")).animationName'), 'none');
  await view.evaluate('window.SlasherUI.closeModal("#confirm-modal")');
  await view.evaluate('window.scope="google_other";window.onNativeEvent({type:"account",scope:window.scope,scopeChanged:true})');
  assert.equal(await view.evaluate('document.querySelector(".playback-dock").hidden'), true);
  await view.evaluate('location.hash="musica"');
  await until(() => view.evaluate('document.querySelector("#screen-musica").hidden === false'), 'music shown');
  await view.evaluate('window.musicReads = 0; window.onNativeEvent({type:"state"})');
  assert.equal(await view.evaluate('window.musicReads'), 0);
  await view.evaluate('window.items.pop(); window.onNativeEvent({type:"state"})');
  assert.equal(await view.evaluate('window.musicReads'), 1);
  console.log('PASS persistent playback, inexpensive progress updates, active-route rendering, scroll recovery, account isolation, dark and light layouts');
} finally {
  await view.close();
}
