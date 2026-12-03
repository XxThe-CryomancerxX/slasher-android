import assert from 'node:assert/strict';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { browser, until } from './browser.mjs';

const view = await browser();
try {
  const fixture = function () {
    window.scope = 'google_test';
    window.drivePhase = 'auth_failed';
    window.calls = [];
    const saved = { id: 'restored-video', title: 'Vídeo salvo em outro aparelho',
      mime: 'video/mp4', missing: true, sourcePage: 'https://www.youtube.com/watch?v=abcdefghijk' };
    window.SlasherNative = {
      getState: () => JSON.stringify({
        accountScope: window.scope, downloads: [], library: [],
        recoveryMedia: window.scope === 'google_test' ? [saved] : []
      }),
      getAccountState: () => JSON.stringify({
        scope: window.scope, authenticated: window.scope === 'google_test', configured: true,
        user: { name: 'Alex', email: 'alex@example.com' }
      }),
      getDriveStatus: () => JSON.stringify({
        scope: window.scope, phase: window.drivePhase, driveConnected: window.drivePhase === 'ready'
      }),
      getMusicState: () => JSON.stringify({accountScope: window.scope, tracks: [], onlineTracks: [],
        continueListening: window.scope === 'google_test' ? {scope: window.scope, recovered: true,
          title: 'Música restaurada', uri: 'https://www.youtube.com/watch?v=abcdefghijk',
          total: 1, positionMs: 23000} : null}),
      resumeQueue: play => window.calls.push(play ? 'play' : 'open'),
      getTimeCapsuleState: () => '{"months":[],"currentMonth":"2026-11"}',
      clearPendingUrl: () => {},
      connectDrive: () => window.calls.push('authorize'),
      syncNow: () => window.calls.push('sync')
    };
  };
  await view.call('Page.addScriptToEvaluateOnNewDocument', {source: '(' + fixture.toString() + ')()'});
  await view.call('Page.navigate', {
    url: pathToFileURL(path.resolve('app/src/main/assets/index.html')).href + '#biblioteca'
  });
  await until(() => view.evaluate('Boolean(document.querySelector("#library-list .row-action"))'), 'saved file');
  assert.equal(await view.evaluate('document.querySelector("#library-audio-total").textContent'), '0');
  await view.evaluate('document.querySelector("#library-list .row-action").click()');
  assert.equal(await view.evaluate('document.querySelector("#media-url").value'),
    'https://www.youtube.com/watch?v=abcdefghijk');

  await view.evaluate('document.querySelector("#account-open").click()');
  await view.evaluate('document.querySelector("#account-drive").click()');
  assert.deepEqual(await view.evaluate('window.calls'), ['authorize']);
  assert.equal(await view.evaluate('document.querySelector("#account-drive").disabled'), true);
  await view.evaluate('window.drivePhase="ready";window.onNativeEvent({type:"drive",scope:window.scope})');
  assert.equal(await view.evaluate('document.querySelector("#account-status").textContent'),
    'Biblioteca e histórico sincronizados.');
  await view.evaluate('document.querySelector("#account-drive").click()');
  assert.deepEqual(await view.evaluate('window.calls'), ['authorize','sync']);

  await view.evaluate('document.querySelector("#account-guest").click();location.hash="musica";');
  await until(() => view.evaluate('!document.querySelector("#music-continue").hidden'), 'restored last song');
  assert.match(await view.evaluate('document.querySelector("#music-continue").textContent'), /0:23/);
  await view.evaluate('document.querySelector("[data-continue=play]").click()');
  assert.deepEqual(await view.evaluate('window.calls'), ['authorize','sync','play']);

  await view.evaluate('window.scope="guest";window.onNativeEvent({type:"account",scope:window.scope,scopeChanged:true})');
  await until(() => view.evaluate('document.querySelector("#account-drive").hidden'), 'account sign-out');
  console.log('PASS saved links, Drive consent and sync status, account switching');
} finally {
  await view.close();
}
