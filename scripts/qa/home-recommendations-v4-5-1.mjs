import assert from 'node:assert/strict';
import { writeFile } from 'node:fs/promises';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { browser, delay, until } from './browser.mjs';

const view = await browser();
try {
  const fixture = function () {
    window.scope = 'google_luana';
    window.mixRequests = [];
    window.plays = [];
    window.searches = [];
    window.musicReads = 0;
    window.position = 0;
    const track = (id, title, artist) => ({
      uri: 'https://www.youtube.com/watch?v=' + id,
      trackKey: 'youtube:' + id, title, artist, durationMs: 182000,
      thumbnailPath: 'https://slasher.local/thumbnail/' + id
    });
    const first = track('aaaaaaaaaaa', 'Maré Noturna', 'Estúdio Azul');
    window.tracks = [
      first, { ...first, title: 'Maré Noturna (cópia)' },
      track('bbbbbbbbbbb', 'Amanhecer', 'Estúdio Azul'),
      track('ccccccccccc', 'Manhã de domingo na avenida mais longa da cidade', 'Terra Quente'),
      track('ddddddddddd', 'Tudo em volta', 'Duo Serra'),
      track('eeeeeeeeeee', 'Ponto de encontro', 'Marina Sol'),
      track('fffffffffff', 'Sinal aberto', 'Luz Baixa'),
      track('ggggggggggg', 'Fim da Rua', 'Banda Horizonte')
    ];
    window.staleTrack = track('zzzzzzzzzzz', 'Faixa da outra conta', 'Perfil anterior');
    window.SlasherNative = {
      getState: () => JSON.stringify({
        accountScope: window.scope, appVersion: '4.5.1', settings: { theme: 'dark' },
        downloads: [], library: [], storage: { total: 128000000000, available: 55000000000 - window.position }
      }),
      getAccountState: () => JSON.stringify({ scope: window.scope, authenticated: true, configured: true }),
      getTimeCapsuleState: () => '{"months":[],"currentMonth":"2026-12"}',
      getPlaybackState: () => '{}',
      getMusicState: () => {
        window.musicReads++;
        return JSON.stringify({ accountScope: window.scope, tracks: [], onlineTracks: [] });
      },
      requestMusicMix: (scope, requestId, date) => window.mixRequests.push({ scope, requestId, date }),
      playMusicMix: (...args) => window.plays.push(args),
      searchYoutube: (query, requestId) => window.searches.push({ query, requestId }),
      clearPendingUrl: () => {}
    };
    // The test controls completion order, including replies from a previous account.
    window.reply = (index, items) => new Promise(resolve => {
      queueMicrotask(() => {
        window.onNativeEvent({ type: 'musicMix', ...window.mixRequests[index], items });
        resolve();
      });
    });
    window.switchTo = scope => {
      window.scope = scope;
      window.onNativeEvent({ type: 'account', scope, scopeChanged: true });
    };
    window.hasOldMusic = () => {
      const home = document.querySelector('#home-recommendations');
      return [...window.tracks, window.staleTrack].some(item =>
        home.textContent.includes(item.title) || home.textContent.includes(item.artist)
        || home.innerHTML.includes(item.thumbnailPath) || home.innerHTML.includes(item.trackKey));
    };
  };
  await view.call('Page.addScriptToEvaluateOnNewDocument', { source: '(' + fixture.toString() + ')()' });
  await view.call('Network.enable');
  await view.call('Network.setBlockedURLs', { urls: ['https://slasher.local/*'] });
  await view.call('Page.navigate', { url: pathToFileURL(path.resolve('app/src/main/assets/index.html')).href + '#inicio' });
  await until(() => view.evaluate('document.readyState === "complete"'), 'home ready');
  assert.equal(await view.evaluate('!!document.querySelector("#storage-free, .device-panel")'), false,
    'home no longer displays the device storage panel');
  assert.ok(await view.evaluate('!!document.querySelector("#home-recommendations #home-recommendations-list")'));
  assert.equal(await view.evaluate('window.mixRequests.length'), 0, 'wait until native events can be delivered');
  await view.evaluate('window.onNativeEvent({type:"state"})');
  await until(() => view.evaluate('window.mixRequests.length > 0'), 'daily mix on home');
  const request = await view.evaluate('window.mixRequests[0]');
  assert.equal(request.scope, 'google_luana');
  assert.match(request.date, /^\d{4}-\d{2}-\d{2}$/);
  assert.ok(request.requestId);
  assert.equal(await view.evaluate('window.musicReads'), 0, 'startup avoids a library snapshot');

  const picks = '#home-recommendations-list button.home-pick';
  // A slow first response can still replace the genre shortcuts if it is current.
  await until(() => view.evaluate('document.querySelector("#home-picks-action").textContent === "Tentar de novo"'),
    'slow mix offers retry', 18000);
  await view.evaluate('window.reply(0, window.tracks)');
  await until(() => view.evaluate(`document.querySelectorAll("${picks}[data-track-key]").length >= 3`), 'track recommendations');
  const keys = await view.evaluate(`Array.from(document.querySelectorAll("${picks}[data-track-key]"), b => b.dataset.trackKey)`);
  assert.equal(new Set(keys).size, keys.length, 'duplicate track keys are omitted');
  const tracks = await view.evaluate('window.tracks');
  const artists = keys.map(key => tracks.find(track => track.trackKey === key)?.artist);
  assert.ok(artists.every(Boolean) && new Set(artists).size > 1, 'the selection has different artists');
  await view.evaluate(`for (let i = 0; i < 8; i++) {
    window.position = (i + 1) * 1000;
    window.onNativeEvent({type:'playback', positionMs:window.position});
    window.onNativeEvent({type:'state'});
  }`);
  await delay(350);
  assert.equal(await view.evaluate('window.mixRequests.length'), 1, 'progress does not request another mix');
  assert.equal(await view.evaluate('window.musicReads'), 0, 'progress does not load the library');

  for (const width of [320, 390, 768]) {
    await view.call('Emulation.setDeviceMetricsOverride', { width, height: 844, deviceScaleFactor: 1, mobile: width < 640 });
    await view.evaluate('document.fonts.ready.then(() => new Promise(requestAnimationFrame))');
    assert.ok(await view.evaluate('document.documentElement.scrollWidth <= innerWidth'), 'home fits ' + width);
    assert.ok(await view.evaluate(`(() => {
      const area = document.querySelector('#home-recommendations').getBoundingClientRect();
      const button = document.querySelector('${picks}[data-track-key]').getBoundingClientRect();
      return area.left >= 0 && area.right <= innerWidth && button.width > 0 && button.height >= 44;
    })()`), 'visible, reachable picks at ' + width);
    if (process.env.SLASHER_QA_SCREENSHOTS === '1') {
      const { data } = await view.call('Page.captureScreenshot', { format: 'png' });
      await writeFile(`/tmp/sl451-home-${width}.png`, Buffer.from(data, 'base64'));
    }
  }
  await view.evaluate(`document.querySelectorAll('${picks}[data-track-key]')[1].click()`);
  await view.evaluate('document.querySelector("#home-picks-action").click()');
  assert.deepEqual(await view.evaluate('window.plays'), [
    [request.scope, request.date, '', keys[1]], [request.scope, request.date, '', '']
  ]);
  console.log('PASS personalized home, unique picks, scoped playback, progress costs and responsive layout');

  await view.evaluate('window.switchTo("google_raquel")');
  assert.equal(await view.evaluate('window.hasOldMusic()'), false, 'previous text and covers disappear immediately');
  await until(() => view.evaluate('window.mixRequests.length >= 2'), 'second profile request');
  await view.evaluate('window.switchTo("guest")');
  await until(() => view.evaluate('window.mixRequests.length >= 3'), 'guest request');
  assert.deepEqual(await view.evaluate('window.mixRequests.map(r => r.scope)'), ['google_luana', 'google_raquel', 'guest']);
  await view.evaluate('window.reply(1, [window.staleTrack])');
  assert.equal(await view.evaluate('window.hasOldMusic()'), false, 'late reply cannot populate a different profile');
  await view.evaluate('window.reply(2, [])');
  await until(() => view.evaluate(`!!document.querySelector('${picks}[data-genre]')`), 'genre fallback');
  await view.evaluate('window.reply(0, window.tracks)');
  assert.equal(await view.evaluate('window.hasOldMusic()'), false, 'old mix cannot replace the empty state');
  const genre = await view.evaluate(`(() => {
    const choice = document.querySelector('${picks}[data-genre]');
    choice.click();
    return choice.dataset.genre;
  })()`);
  await until(() => view.evaluate('window.searches.length > 0 && location.hash.startsWith("#musica")'), 'genre search');
  const searches = await view.evaluate('window.searches');
  assert.equal(searches.length, 1);
  assert.ok(genre && searches[0].query.toLowerCase().includes(genre.toLowerCase()), 'selected genre used in search');
  console.log('PASS account isolation, out-of-order replies and genre discovery for an empty account');
} finally {
  await view.close();
}
