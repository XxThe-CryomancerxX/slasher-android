import assert from 'node:assert/strict';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { browser, until } from './browser.mjs';

const view = await browser();
try {
  const fixture = function () {
    window.scope = 'guest';
    window.requests = [];
    window.plays = [];
    window.preferences = [];
    const ids = ['aaaaaaaaaaa', 'bbbbbbbbbbb', 'ccccccccccc'];
    window.mixItems = ids.map((id, index) => ({
      trackKey: 'youtube:' + id,
      uri: 'https://www.youtube.com/watch?v=' + id,
      title: ['Noite Azul', 'Sinal Aberto', 'Fim da Rua'][index],
      artist: ['Estúdio Azul', 'Estúdio Azul', 'Outro Artista'][index],
      durationMs: 180000
    }));
    window.SlasherNative = {
      getState: () => JSON.stringify({ accountScope: window.scope, library: [], downloads: [] }),
      getMusicState: () => JSON.stringify({ accountScope: window.scope, tracks: [],
        onlineTracks: window.mixItems, suggestions: [], albums: [], playlists: [] }),
      getExclusions: () => '{"tracks":[],"artists":[]}',
      setDailyMixMode: (...args) => { window.preferences.push(args); return true; },
      requestMusicMix: (scope, requestId, date) => window.requests.push({ scope, requestId, date }),
      playMusicMix: (...args) => window.plays.push(args),
      clearPendingUrl: () => {}
    };
  };
  await view.call('Page.addScriptToEvaluateOnNewDocument', { source: '(' + fixture.toString() + ')()' });
  await view.call('Page.navigate', { url: pathToFileURL(path.resolve('app/src/main/assets/index.html')).href + '#musica' });
  await until(() => view.evaluate('window.requests.length === 1'), 'guest recommendation request');
  assert.equal(await view.evaluate('document.querySelector("#music-mix-play").disabled'), true);
  await view.evaluate('window.onNativeEvent({...window.requests[0],type:"musicMix",items:window.mixItems.map(item=>({...item,mixReason:"Estilo que você ouve"})),mixMode:"familiar",hasSkipFeedback:true})');
  await until(() => view.evaluate('document.querySelectorAll(".mix-track").length === 3'), 'queue preview');
  assert.equal(await view.evaluate('document.querySelectorAll("#music-mix-art .music-art").length'), 3);
  await view.evaluate('document.querySelector("#music-mix-play").click();document.querySelectorAll(".mix-track")[1].click()');
  assert.deepEqual(await view.evaluate('window.plays.map(call => [call[0], call[2], call[3]])'),
    [['guest', '', ''], ['guest', '', 'youtube:bbbbbbbbbbb']]);
  await view.evaluate('document.querySelector(".mix-rows .icon-button").click()');
  await view.evaluate('Array.from(document.querySelectorAll(".music-dialog-row")).find(button => button.textContent==="Tocar músicas parecidas").click()');
  assert.equal(await view.evaluate('window.plays.at(-1)[2]'), 'youtube:aaaaaaaaaaa');
  for (const width of [320, 390, 768, 1440]) {
    await view.call('Emulation.setDeviceMetricsOverride', { width, height: 844, deviceScaleFactor: 1, mobile: width < 640 });
    assert.ok(await view.evaluate('document.documentElement.scrollWidth <= innerWidth'), `music hub fits ${width}px`);
    assert.ok(await view.evaluate('document.querySelector(".music-mix").getBoundingClientRect().right <= innerWidth - 12'),
      `mix panel keeps its right gutter at ${width}px`);
    if (process.env.SLASHER_QA_SCREENSHOTS) {
      const { data } = await view.call('Page.captureScreenshot', { format: 'png' });
      const fs = await import('node:fs/promises');
      await fs.writeFile(`/tmp/slasher-mix-${width}.png`, Buffer.from(data, 'base64'));
    }
  }
  await view.evaluate('window.scope="google_demo";window.onNativeEvent({type:"account",scope:window.scope,scopeChanged:true})');
  await until(() => view.evaluate('window.requests.length === 2'), 'new profile recommendation request');
  await view.evaluate('window.onNativeEvent({...window.requests[0],type:"musicMix",items:window.mixItems})');
  assert.equal(await view.evaluate('document.querySelectorAll(".mix-track").length'), 0);
  assert.equal(await view.evaluate('document.querySelector("#music-mix-art").hidden'), true);
  await view.evaluate('window.onNativeEvent({...window.requests[1],type:"musicMix",items:[]})');
  assert.match(await view.evaluate('document.querySelector("#music-daily-mix").textContent'), /Ouça ou salve/);
  await view.evaluate(`document.querySelector('#daily-mix-mode').value='discovery';
    document.querySelector('#daily-mix-mode').dispatchEvent(new Event('change'))`);
  await until(() => view.evaluate('window.requests.length === 3'), 'refreshed discovery mix');
  assert.deepEqual(await view.evaluate('window.preferences'), [['google_demo', 'discovery', false]]);
  await view.evaluate('window.onNativeEvent({...window.requests[2],type:"musicMix",items:window.mixItems,mixMode:"discovery",hasSkipFeedback:true})');
  await view.evaluate('document.querySelector("#daily-mix-reset").click()');
  assert.deepEqual(await view.evaluate('window.preferences.at(-1)'), ['google_demo', 'discovery', true]);
  console.log('PASS guest mix, seed and preview playback, account isolation, layout at four widths');
} finally {
  await view.close();
}
