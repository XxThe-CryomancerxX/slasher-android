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
    window.opened = [];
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
      open: uri => window.opened.push(uri),
      getPlaybackState: () => JSON.stringify(window.now),
      getMusicState: () => { window.musicReads++; return JSON.stringify({ accountScope: window.scope }); },
      getAccountState: () => JSON.stringify({ scope: window.scope, configured: true }),
      getTimeCapsuleState: () => '{"months":[],"currentMonth":"2026-12"}',
      searchYoutube: (query, requestId) => queueMicrotask(() => window.onNativeEvent({
        type: 'searchResults', query, requestId, items: [
          { title: 'Maré Noturna', uploader: 'Estúdio Azul', url: 'https://www.youtube.com/watch?v=aaaaaaaaaaa' }
        ]
      })),
      playOnlineTrack: raw => {
        const { url, title } = JSON.parse(raw);
        window.now = { ...window.now, scope: window.scope, uri: url, title, playing: true };
        return '{"ok":true}';
      },
      musicCommand: action => {
        window.controls.push(action);
        if (action === 'toggle') window.now.playing = !window.now.playing;
        return '{"ok":true}';
      },
      resumeMusic: () => window.controls.push('open'),
      clearPendingUrl: () => {}
    };
  };
  await view.call('Page.addScriptToEvaluateOnNewDocument', { source: '(' + setup.toString() + ')()' });
  await view.call('Page.navigate', { url: pathToFileURL(path.resolve('app/src/main/assets/index.html')).href + '#inicio' });
  await until(() => view.evaluate('document.querySelector(".playback-dock")?.hidden === false'), 'playback dock on home');
  assert.equal(await view.evaluate('window.pageReads'), 0);
  await view.evaluate('document.querySelector("#recent-list .open-file").click()');
  assert.deepEqual(await view.evaluate('window.opened'), ['content://com.slasher.app.files/music-0.mp3']);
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
  await view.evaluate('window.musicReads = 0; document.querySelector("[data-music-query]").click()');
  await until(() => view.evaluate('!!document.querySelector(".music-listen")'), 'music search results shown');
  await view.evaluate('document.querySelector(".music-listen").click()');
  await until(() => view.evaluate('document.querySelector(".music-listen")?.dataset.playing === "true"'), 'search item playing');
  assert.equal(await view.evaluate('window.musicReads'), 0, 'playing a result updates playback only');
  await view.evaluate('document.querySelector(".music-listen").click()');
  await until(() => view.evaluate('document.querySelector(".music-listen")?.dataset.playing === "false"'), 'search item paused');
  assert.equal(await view.evaluate('window.musicReads'), 0, 'pausing a result updates playback only');
  await view.evaluate('window.onNativeEvent({type:"music"})');
  assert.equal(await view.evaluate('window.musicReads'), 1, 'native music changes still refresh the library');
  await view.call('Emulation.setDeviceMetricsOverride', { width: 320, height: 720, deviceScaleFactor: 1, mobile: true });
  const go = async route => {
    await view.evaluate('location.hash=' + JSON.stringify(route));
    await until(() => view.evaluate('document.body.dataset.screen === ' + JSON.stringify(route)), 'route ' + route);
    await view.evaluate('new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)))');
  };
  await go('inicio');
  await view.evaluate('document.querySelector(".home-capsule-link").click()');
  await until(() => view.evaluate('!document.querySelector("#music-capsule").hidden'), 'capsule opened');
  await go('inicio');
  await view.evaluate('document.querySelector(".home-listen-link").click()');
  await until(() => view.evaluate('document.body.dataset.screen === "musica" && !document.querySelector("#music-suggestions").hidden'), 'mix after capsule');
  for (const route of ['inicio', 'videos', 'downloads', 'biblioteca', 'sites', 'ajustes']) {
    await go(route);
    assert.ok(await view.evaluate('document.documentElement.scrollWidth <= innerWidth'), route + ' fits 320px');
    if (route === 'videos' || route === 'downloads') {
      assert.ok(await view.evaluate('document.querySelector(".screen:not([hidden]) .tabs").scrollWidth <= innerWidth - 32'), route + ' filters fit');
    }
  }
  await view.evaluate('document.querySelectorAll(".settings-jump button")[1].click()');
  await until(() => view.evaluate('document.activeElement.id === "appearance-title" && scrollY > 0'), 'settings jump moves focus');
  // A bridge without the unified capsule API still sends per-month summaries.
  await view.evaluate(`
    delete window.SlasherNative.getTimeCapsuleState;
    window.SlasherNative.getAvailableMonths = () => JSON.stringify({ months: ['2024-02', '2024-01'] });
    window.SlasherNative.getCapsule = month => JSON.stringify({
      month, exists: true, totalMs: month === '2024-02' ? 5400000 : 1200000,
      topTracks: [{ title: '<b>Maré</b>', artist: 'Azul' }],
      topArtists: [{ artist: 'Azul', plays: 1 }], trends: [{ type: 'new_artist', artist: 'Azul' }]
    });
    window.SlasherNative.generateMonthlyPlaylist = month => {
      window.generated = month;
      return '{"ok":true,"name":"Verão"}';
    };
  `);
  await go('inicio');
  await view.evaluate('document.querySelector(".home-capsule-link").click()');
  await until(() => view.evaluate('!!document.querySelector("#capsule-detail .capsule-actions button")'), 'per-month capsule');
  assert.equal(await view.evaluate('document.querySelector("#capsule-detail").hidden'), false);
  assert.equal(await view.evaluate('document.querySelector("#capsule-detail .track-info strong").textContent'), '<b>Maré</b>');
  assert.equal(await view.evaluate('document.querySelector("#capsule-bars [data-month=\\"2024-01\\"] .bar-value").textContent'), '20 min');
  await view.evaluate('document.querySelector("#capsule-detail .capsule-actions button").click()');
  assert.equal(await view.evaluate('window.generated'), '2024-02');
  console.log('PASS legacy capsule details, month comparison and playlist actions');
  console.log('PASS file titles, capsule and mix shortcuts, settings navigation and small-screen filters');
  console.log('PASS search play and pause leave full library reads to native music events');
  console.log('PASS persistent playback, inexpensive progress updates, active-route rendering, scroll recovery, account isolation, dark and light layouts');
} finally {
  await view.close();
}
