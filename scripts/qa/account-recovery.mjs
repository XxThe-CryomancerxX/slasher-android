import assert from 'node:assert/strict';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { browser, until } from './browser.mjs';

const view = await browser();
try {
  const fixture = function () {
    window.scope = 'google_test';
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
      getMusicState: () => JSON.stringify({accountScope: window.scope, tracks: [], onlineTracks: [],
        continueListening: window.scope === 'google_test' ? {scope: window.scope, recovered: true,
          title: 'Música restaurada', uri: 'https://www.youtube.com/watch?v=abcdefghijk',
          total: 1, positionMs: 23000} : null}),
      resumeQueue: play => window.calls.push(play ? 'play' : 'open'),
      getTimeCapsuleState: () => '{"months":[],"currentMonth":"2026-11"}',
      clearPendingUrl: () => {},
      openSlasherAccount: () => window.calls.push('manage')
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
  assert.equal(await view.evaluate('document.querySelector("#account-identity").hidden'), false);
  assert.match(await view.evaluate('document.querySelector("#account-description").textContent'), /Migre sua conta/);
  await view.evaluate('document.querySelector("#account-sign-in").click()');
  assert.deepEqual(await view.evaluate('window.calls'), ['manage']);
  assert.equal(await view.evaluate('document.querySelector("#account-modal").hidden'), true);
  await view.evaluate('location.hash="musica"');
  await until(() => view.evaluate('!document.querySelector("#music-continue").hidden'), 'restored last song');
  assert.match(await view.evaluate('document.querySelector("#music-continue").textContent'), /0:23/);
  await view.evaluate('document.querySelector("[data-continue=play]").click()');
  assert.deepEqual(await view.evaluate('window.calls'), ['manage','play']);

  await view.evaluate('window.scope="guest";window.onNativeEvent({type:"account",scope:window.scope,scopeChanged:true})');
  await until(() => view.evaluate('document.querySelector("#account-identity").hidden'), 'account sign-out');
  await view.evaluate('location.hash="biblioteca"');
  await until(() => view.evaluate('!document.querySelector("#screen-biblioteca").hidden'), 'guest library');
  assert.equal(await view.evaluate('document.querySelector("#library-list").textContent.includes("Vídeo salvo em outro aparelho")'), false);
  await view.evaluate('document.querySelector("#account-open").click()');
  assert.equal(await view.evaluate('document.querySelector("#account-sign-in").textContent'), 'Entrar na Conta Slasher');
  await view.evaluate('document.querySelector("#account-guest").click()');
  assert.equal(await view.evaluate('document.querySelector("#account-modal").hidden'), true);
  console.log('PASS saved links, legacy migration prompt, account management, playback recovery and guest isolation');
} finally {
  await view.close();
}
