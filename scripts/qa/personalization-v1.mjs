import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { browser, until } from './browser.mjs';

const view = await browser();
try {
  const fixture = () => {
    window.scope = 'guest';
    window.settings = { theme: 'dark' };
    window.playlist = { id: 'waves', type: 'playlist', name: 'Depois da meia-noite', trackCount: 0 };
    window.coverPath = 'https://slasher.local/playlist-cover/' + 'a'.repeat(64) + '/' + 'b'.repeat(64) + '/1';
    window.SlasherNative = {
      getState: () => JSON.stringify({ appVersion: '3.1.0', accountScope: window.scope, settings: window.settings }),
      saveSettings: raw => { window.settings = JSON.parse(raw); },
      getAccountState: () => JSON.stringify({ scope: window.scope }),
      getMusicState: () => JSON.stringify({ accountScope: window.scope, playlists: [window.playlist] }),
      requestMusicPage: (raw, requestId) => {
        const { kind } = JSON.parse(raw);
        const items = kind === 'playlists' ? [window.playlist] : [];
        const scope = window.scope;
        queueMicrotask(() => window.onNativeEvent({ type: 'musicPage', scope, requestId,
          items, total: items.length, nextOffset: -1 }));
      },
      choosePlaylistCover: (scope, id) => {
        window.chosen = { scope, id };
        window.playlist.coverPath = window.coverPath;
        window.onNativeEvent({ type: 'playlistCover', scope, id, coverPath: window.coverPath });
      },
      removePlaylistCover: (scope, id) => {
        window.playlist.coverPath = '';
        window.onNativeEvent({ type: 'playlistCover', scope, id, coverPath: '' });
      },
      customizePlaylist: (scope, id, name, description) => {
        window.saved = { scope, id, name, description };
        window.playlist = { ...window.playlist, name, description };
        return '{"ok":true}';
      }
    };
  };
  await view.call('Page.addScriptToEvaluateOnNewDocument', { source: '(' + fixture.toString() + ')()' });
  await view.call('Page.navigate', { url: pathToFileURL(path.resolve('app/src/main/assets/index.html')).href + '#ajustes' });
  await until(() => view.evaluate('Boolean(window.SlasherUI)'), 'settings loaded');
  await view.evaluate(`document.querySelector('[data-accent="#55a7ff"]').click();
    let control=document.querySelector('#theme-accent'); control.value='#ffffff';control.dispatchEvent(new Event('change'));
    let mode=document.querySelector('#theme-select');mode.value='light';mode.dispatchEvent(new Event('change'));`);
  assert.equal(await view.evaluate('window.settings.accent'), '#ffffff');
  assert.equal(await view.evaluate('document.documentElement.dataset.theme'), 'light');
  assert.notEqual(await view.evaluate('getComputedStyle(document.documentElement).getPropertyValue("--accent").trim()'), '#ffffff');
  await view.evaluate('window.onNativeEvent({type:"state"})');
  assert.equal(await view.evaluate('document.querySelector("#theme-accent").value'), '#ffffff');
  for (const width of [320, 390, 768, 1440]) {
    await view.call('Emulation.setDeviceMetricsOverride', { width, height: 900, deviceScaleFactor: 1, mobile: width < 640 });
    assert.ok(await view.evaluate('document.documentElement.scrollWidth <= innerWidth'), `appearance fits ${width}px`);
    if (process.env.SLASHER_QA_SCREENSHOTS) {
      const { data } = await view.call('Page.captureScreenshot', { format: 'png' });
      await fs.writeFile(`/tmp/slasher-31-appearance-${width}.png`, Buffer.from(data, 'base64'));
    }
  }
  await view.evaluate('document.querySelector("[data-accent=\x27\x27]").click()');
  assert.equal(await view.evaluate('window.settings.accent'), '');
  assert.equal(await view.evaluate('document.documentElement.style.getPropertyValue("--accent")'), '');
  console.log('PASS theme persistence, contrast adjustment, reset, and four viewport widths');

  await view.evaluate('location.hash="musica?tab=playlist"');
  await until(() => view.evaluate('Boolean(document.querySelector("[data-collection=waves]"))'), 'playlist grid loaded');
  await view.evaluate('document.querySelector("[data-collection=waves]").click();document.querySelector("#music-collection-rename").click()');
  await view.evaluate(`document.querySelector('#playlist-name').value='Ondas curtas';
    document.querySelector('#playlist-description').value='Faixas para a volta para casa';
    document.querySelector('.playlist-cover-editor .secondary-button').click();`);
  assert.deepEqual(await view.evaluate('window.chosen'), { scope: 'guest', id: 'waves' });
  assert.equal(await view.evaluate('document.querySelector(".playlist-cover-editor .secondary-button").textContent'), 'Trocar capa');
  assert.equal(await view.evaluate('document.querySelector("#playlist-description").value'), 'Faixas para a volta para casa');
  await view.evaluate('document.querySelector(".playlist-cover-editor .text-button").click()');
  assert.equal(await view.evaluate('document.querySelector(".playlist-cover-editor .text-button").hidden'), true);
  await view.evaluate('document.querySelector(".playlist-editor").requestSubmit()');
  assert.deepEqual(await view.evaluate('window.saved'), { scope: 'guest', id: 'waves', name: 'Ondas curtas', description: 'Faixas para a volta para casa' });
  assert.equal(await view.evaluate('document.querySelector("#music-collection-description").textContent'), 'Faixas para a volta para casa');
  await view.evaluate('document.querySelector("#music-collection-rename").click();window.scope="google_other";window.onNativeEvent({type:"account",scope:window.scope});');
  assert.equal(await view.evaluate('document.querySelector("#music-dialog").hidden'), true);
  console.log('PASS playlist editor, scoped cover actions, description save, and account switching');
} finally {
  await view.close();
}
