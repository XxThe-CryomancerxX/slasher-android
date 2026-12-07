import assert from 'node:assert/strict';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { browser, until } from './browser.mjs';

const view = await browser();
try {
  const fixture = function () {
    const friend = { username: 'amigo', displayName: 'Amigo', avatar: 'preset:wave' };
    const track = { trackKey: 'youtube:abcdefghijk', title: 'Noite azul', artist: 'Estúdio livre' };
    window.calls = [];
    window.state = { scope: 'test-scope', username: 'ouvinte', allowRequests: false, shareListening: false };
    const overview = () => ({
      profile: { username: window.state.username, displayName: '', avatar: 'preset:bolt',
        allowRequests: window.state.allowRequests, shareListening: window.state.shareListening },
      friends: [friend], incoming: [], outgoing: [], blocked: []
    });
    window.SlasherNative = {
      getState: () => JSON.stringify({ settings: {}, library: [], downloads: [], accountScope: window.state.scope }),
      getMusicState: () => JSON.stringify({ tracks: [], accountScope: window.state.scope }),
      getAccountState: () => JSON.stringify({ scope: window.state.scope, authenticated: true,
        user: { name: window.state.username, username: window.state.username } }),
      copyProfileHandle: scope => window.calls.push({ action: 'copy', scope }),
      chooseProfileAvatar: () => {},
      requestSocial: (scope, id, raw) => {
        const action = JSON.parse(raw);
        window.calls.push(action);
        let data = { ok: true };
        if (action.action === 'overview') data = overview();
        if (action.action === 'profile') Object.assign(window.state, action);
        if (action.action === 'taste' || action.action === 'mix') data = { username: 'amigo', tracks: [track] };
        setTimeout(() => window.onNativeEvent({ type: 'social', scope, id, payload: data }), 35);
      }
    };
  };
  await view.call('Page.addScriptToEvaluateOnNewDocument', { source: '(' + fixture.toString() + ')()' });
  await view.call('Page.navigate', { url: pathToFileURL(path.resolve('app/src/main/assets/index.html')).href });
  await until(() => view.evaluate('document.readyState === "complete" && Boolean(document.querySelector("#account-open"))'), 'account control');
  await view.evaluate('document.querySelector("#account-open").click()');
  await until(() => view.evaluate('!document.querySelector("#social-content").hidden'), 'profile ready');
  assert.equal(await view.evaluate('location.hash'), '#perfil');
  assert.equal(await view.evaluate('document.querySelector("#social-sharing").checked'), false);
  assert.equal(await view.evaluate('document.querySelector("#social-requests").checked'), false);
  await view.evaluate('document.querySelector("#social-copy").click()');
  assert.deepEqual(await view.evaluate('calls.find(call=>call.action==="copy")'), { action: 'copy', scope: 'test-scope' });
  await view.evaluate('document.querySelector("#social-sharing").click(); document.querySelector("#social-profile-form").requestSubmit()');
  await until(() => view.evaluate('calls.filter(call=>call.action==="overview").length===2 && !document.querySelector("#social-refresh").disabled'), 'profile saved');
  assert.ok(await view.evaluate('calls.some(call=>call.action==="profile" && call.shareListening)'));
  await view.evaluate('document.querySelector("#social-friends button").click()');
  await until(() => view.evaluate('document.querySelector("#social-top-tracks").textContent.includes("Noite azul")'), 'friend songs');
  await view.evaluate('document.querySelector("#social-preview-mix").click()');
  await until(() => view.evaluate('!document.querySelector("#social-save-mix").hidden'), 'mix preview');
  await view.evaluate('document.querySelector("#social-save-mix").click()');
  await until(() => view.evaluate('document.querySelector("#social-status").textContent==="Mix salvo em Playlists."'), 'playlist saved');
  for (const width of [320, 390, 768, 1440]) {
    await view.call('Emulation.setDeviceMetricsOverride', { width, height: 900, deviceScaleFactor: 1, mobile: width < 640 });
    assert.ok(await view.evaluate('document.documentElement.scrollWidth<=innerWidth'), `profile fits ${width}px`);
  }
  await view.evaluate('window.state.scope="other-scope"; window.state.username="outra"; window.onNativeEvent({type:"account",scopeChanged:true})');
  assert.equal(await view.evaluate('document.querySelector("#social-listening").hidden'), true);
  await until(() => view.evaluate('document.querySelector("#social-handle").textContent==="@outra"'), 'profile switch');
  console.log('PASS profile editing, privacy, friendship, duo mix, profile change and responsive layout');
} finally {
  await view.close();
}
