import assert from 'node:assert/strict';
import path from 'node:path';
import { writeFile } from 'node:fs/promises';
import { pathToFileURL } from 'node:url';
import { browser, until } from './browser.mjs';

const view = await browser();
try {
  const fixture = function () {
    window.genreRequests = [];
    window.genrePlays = [];
    window.genreSaves = [];
    window.scope = 'guest';
    const tracks = Array.from({ length: 9 }, (_, i) => ({
      trackKey: 'youtube:aaaaaaaaaa' + i,
      uri: 'https://www.youtube.com/watch?v=aaaaaaaaaa' + i,
      title: ['Noite Azul', 'Sinal Aberto', 'Fim da Rua'][i % 3],
      artist: 'Estúdio ' + i,
      durationMs: 180000
    }));
    const mix = (id, variant, i, approximate = false) => ({
      id, variant, name: variant, basis: i ? 'library' : 'history', approximate, items: tracks.slice(i, i + 3)
    });
    window.groups = [
      { id: 'rock', label: 'Rock', mixes: [
        mix('rock-selection', 'Para revisitar', 0),
        mix('rock-explore', 'Para explorar', 3, true)
      ] },
      { id: 'pop', label: 'Pop', mixes: [mix('pop-selection', 'Seleção', 6)] }
    ];
    window.SlasherNative = {
      getState: () => JSON.stringify({ accountScope: window.scope, library: [], downloads: [] }),
      getMusicState: () => JSON.stringify({ accountScope: window.scope, tracks: [],
        onlineTracks: tracks, suggestions: [], albums: [], playlists: [] }),
      requestMusicMix: (scope, requestId) => setTimeout(() =>
        window.onNativeEvent({ type: 'musicMix', scope, requestId, items: tracks.slice(0, 3) }), 20),
      requestGenreMixes: (scope, requestId, date) => window.genreRequests.push({ scope, requestId, date }),
      playGenreMix: (...args) => window.genrePlays.push(args),
      saveGenreMix: (...args) => window.genreSaves.push(args)
    };
  };
  await view.call('Page.addScriptToEvaluateOnNewDocument', { source: '(' + fixture.toString() + ')()' });
  await view.call('Page.navigate', { url: pathToFileURL(path.resolve('app/src/main/assets/index.html')).href + '#musica' });
  await until(() => view.evaluate('window.genreRequests.length === 1'), 'genre request');
  await view.evaluate('window.onNativeEvent({...genreRequests[0],type:"genreMixes",groups})');
  assert.deepEqual(await view.evaluate('Array.from(document.querySelectorAll(".genre-playlist h4"), h => h.textContent)'),
    ['Para revisitar', 'Para explorar']);
  assert.match(await view.evaluate('document.querySelector(".genre-evidence").textContent'), /estilo estimado/);
  await view.evaluate('document.querySelector(".genre-playlist-actions button").click()');
  await view.evaluate('document.querySelector(".genre-playlist-actions button[aria-expanded]").click()');
  await view.evaluate('document.querySelectorAll(".genre-playlist .mix-track")[1].click()');
  assert.deepEqual(await view.evaluate('genrePlays.map(call=>[call[0],call[2],call[3]])'),
    [['guest', 'rock-selection', ''], ['guest', 'rock-selection', 'youtube:aaaaaaaaaa1']]);
  await view.evaluate('document.querySelector(".genre-playlist-actions button:nth-child(2)").click()');
  assert.equal(await view.evaluate('document.querySelector(".genre-playlist-actions button:nth-child(2)").disabled'), true);
  await view.evaluate(`window.onNativeEvent({type:'genreMixSaved',scope:'guest',previewId:genreSaves[0][1],
      mixId:genreSaves[0][2],id:'playlist-demo',ok:true})`);
  assert.equal(await view.evaluate('document.querySelector(".genre-playlist-actions button:nth-child(2)").textContent'), 'Ver playlist');
  await view.evaluate('document.querySelector(".genre-mix-styles button:last-child").click()');
  assert.equal(await view.evaluate('document.querySelector(".genre-mix-styles [aria-pressed=true]").textContent'), 'Pop');
  assert.equal(await view.evaluate('document.querySelectorAll(".genre-playlist").length'), 1);
  await view.evaluate('document.querySelector(".genre-mix-styles button:first-child").click()');

  for (const width of [320, 390, 768, 1440]) {
    await view.call('Emulation.setDeviceMetricsOverride', { width, height: 900, deviceScaleFactor: 1, mobile: width < 640 });
    await view.evaluate('document.querySelector(".genre-mixes").scrollIntoView({block:"center"})');
    assert.ok(await view.evaluate('document.documentElement.scrollWidth <= innerWidth'), `music hub fits ${width}px`);
    assert.ok(await view.evaluate(`Array.from(document.querySelectorAll(".genre-playlist-actions button"))
        .every(button => button.getBoundingClientRect().right <= innerWidth - 12)`), 'actions stay in their panel');
    assert.equal(await view.evaluate('getComputedStyle(document.querySelector(".genre-playlist")).borderRadius'), '8px');
    if (process.env.SLASHER_QA_SCREENSHOTS) {
      const { data } = await view.call('Page.captureScreenshot', { format: 'png' });
      await writeFile(`/tmp/slasher-genre-mixes-${width}.png`, Buffer.from(data, 'base64'));
    }
  }
  await view.evaluate('window.scope="other";window.onNativeEvent({type:"account",scope:window.scope,scopeChanged:true})');
  await until(() => view.evaluate('window.genreRequests.length === 2'), 'changed profile request');
  await view.evaluate('window.onNativeEvent({...genreRequests[0],type:"genreMixes",groups})');
  assert.equal(await view.evaluate('document.querySelectorAll(".genre-playlist").length'), 0);
  await view.evaluate(`window.onNativeEvent({...genreRequests[1],type:'genreMixes',groups:[
    {id:'library',label:'Da sua biblioteca',mixes:[{...groups[0].mixes[0],id:'library',basis:'library',
    name:'Seleção da biblioteca',variant:''}]}]})`);
  assert.match(await view.evaluate('document.querySelector("#genre-mixes-status").textContent'), /estilo identificado/);
  await view.evaluate('document.querySelector(".genre-playlist-actions button:nth-child(2)").click()');
  await view.evaluate(`window.onNativeEvent({type:'genreMixSaved',scope:'other',previewId:genreSaves[1][1],
      mixId:genreSaves[1][2],id:'playlist-other',ok:true})`);
  await view.evaluate('document.querySelector(".genre-playlist-actions button:nth-child(2)").click()');
  assert.equal(await view.evaluate('document.querySelector("#music-collection-detail").hidden'), false);
  assert.match(await view.evaluate('document.querySelector("#music-collection-name").textContent'), /Seleção da biblioteca/);
  console.log('PASS genre playlists, exact preview actions, saving, scope isolation, fallback, and responsive layout');
} finally {
  await view.close();
}
