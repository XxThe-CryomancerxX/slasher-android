import assert from 'node:assert/strict';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { browser, until } from './browser.mjs';

const view = await browser();
try {
  const fixture = () => {
    window.SlasherNative = {
      getState: () => '{"accountScope":"guest","appVersion":"3.3.0"}',
      getAccountState: () => '{"scope":"guest"}',
      getMusicState: () => '{"accountScope":"guest"}',
      resolve: url => { window.resolvedInput = url; },
      enqueueFormat: (json, title) => { window.queued = { format: JSON.parse(json), title }; return '{"ok":true}'; },
      openStreamingService: url => { window.openedService = url; }
    };
  };
  await view.call('Page.addScriptToEvaluateOnNewDocument', { source: '(' + fixture.toString() + ')()' });
  await view.call('Page.navigate', { url: pathToFileURL(path.resolve('app/src/main/assets/index.html')).href + '#inicio' });
  await until(() => view.evaluate('Boolean(window.SlasherUI)'), 'main view');
  await view.evaluate(`
    document.querySelector('#media-url').value = 'https://example.com/video?p=a%2B1 Compartilhado por Ana';
    document.querySelector('#link-form').requestSubmit();`);
  assert.equal(await view.evaluate('window.resolvedInput'), 'https://example.com/video?p=a%2B1');
  await view.evaluate(`window.onNativeEvent({type:'resolved',sourceUrl:window.resolvedInput,title:'Praia',
    formats:[{mime:'video/webm',extension:'webm',url:'https://example.com/video?p=a%2B1'},
      {mime:'video/mp4',extension:'mp4',url:'https://example.com/video.mp4'},
      {mime:'video/quicktime',extension:'mp4',url:'https://example.com/mismatch'},
      {mime:'audio/mpeg',extension:'mp3',url:'https://example.com/audio.mp3'}]});`);
  assert.deepEqual(await view.evaluate('[...document.querySelectorAll(".format-option strong")].map(el => el.textContent)'),
    ['WEBM · Original', 'MP4 · Original', 'MP3 · Original']);
  await view.evaluate('document.querySelector(".format-option").click()');
  assert.equal(await view.evaluate('window.queued.title'), 'Praia.webm');
  assert.equal(await view.evaluate('window.queued.format.mime'), 'video/webm');

  await view.evaluate(`window.SlasherUI.resolveUrl('https://www.netflix.com/watch/12345');
    window.onNativeEvent({type:'resolved',sourceUrl:window.resolvedInput,errorCode:'SUBSCRIPTION_SERVICE',
      error:'Use o aplicativo do serviço para assistir offline.',openUrl:window.resolvedInput,serviceName:'Netflix'});`);
  assert.equal(await view.evaluate('document.querySelectorAll(".format-option").length'), 0);
  assert.equal(await view.evaluate('document.querySelector("#format-list button").textContent'), 'Abrir Netflix');
  await view.evaluate('document.querySelector("#format-list button").click()');
  assert.equal(await view.evaluate('window.openedService'), 'https://www.netflix.com/watch/12345');
  console.log('PASS shared links, public video format selection, and official subscription handoff');
} finally {
  await view.close();
}
