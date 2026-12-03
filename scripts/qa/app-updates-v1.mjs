import assert from 'node:assert/strict';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { browser, until } from './browser.mjs';

const view = await browser(320, 680);
try {
  const fixture = () => {
    const defaultFeed = 'https://example.org/slasher-update.json';
    window.update = { currentVersion: '3.3.9', feed: defaultFeed, status: 'idle', release: null };
    window.SlasherNative = {
      getAppUpdateState: () => JSON.stringify(window.update),
      setAppUpdateFeed: feed => {
        window.update.feed = feed || defaultFeed;
        return '{"ok":true}';
      },
      checkAppUpdate: () => {
        window.update.status = 'checking';
        setTimeout(() => {
          const available = window.update.feed === defaultFeed;
          window.update.status = available ? 'available' : 'current';
          window.update.release = available ? {
            versionName: '3.4.0', size: 4194304, notes: '<b>Notas da atualização</b>',
          } : null;
        }, 100);
      },
      downloadAppUpdate: () => Object.assign(window.update, { status: 'downloading', downloaded: 1048576 }),
      installAppUpdate: () => { window.installerOpened = true; },
    };
  };
  await view.call('Page.addScriptToEvaluateOnNewDocument', { source: '(' + fixture.toString() + ')()' });
  await view.call('Page.navigate', { url: pathToFileURL(path.resolve('app/src/main/assets/index.html')).href + '#ajustes' });
  const read = (id, prop = 'textContent') => view.evaluate(`document.getElementById(${JSON.stringify(id)})?.${prop}`);
  const click = id => view.evaluate(`document.getElementById(${JSON.stringify(id)}).click()`);
  const waitText = (id, text) => until(async () => (await read(id))?.includes(text), text);
  await waitText('update-installed', '3.3.9');
  await click('update-check');
  assert.equal(await read('update-check', 'disabled'), true);
  await waitText('update-status', 'Slasher 3.4.0');
  assert.equal(await read('update-action', 'hidden'), false);
  assert.equal(await view.evaluate('document.querySelector(".settings-link").dataset.update'), 'true');
  assert.equal(await read('update-notes'), '<b>Notas da atualização</b>');
  assert.equal(await view.evaluate('document.querySelector("#update-notes").childElementCount'), 0);
  await click('update-action');
  assert.equal(await read('update-progress', 'hidden'), false);
  assert.equal(await read('update-progress', 'value'), 1048576);
  await view.evaluate('Object.assign(window.update,{status:"available",error:"Falha de rede"})');
  await waitText('update-status', 'Falha de rede');
  await click('update-action');
  await view.evaluate('Object.assign(window.update,{status:"ready",error:""})');
  await waitText('update-action', 'Instalar atualização');
  await click('update-action');
  assert.equal(await view.evaluate('window.installerOpened'), true);
  await view.evaluate(`document.querySelector('#update-source').open = true;
    document.querySelector('#update-feed').value = 'https://mirror.example/slasher-update.json';
    document.querySelector('#update-feed-form').requestSubmit();`);
  await waitText('update-status', 'versão mais recente');
  assert.equal(await read('update-feed', 'value'), 'https://mirror.example/slasher-update.json');
  assert.equal(await view.evaluate('document.documentElement.scrollWidth <= innerWidth'), true);
  await click('update-default');
  await waitText('update-status', 'Slasher 3.4.0');
  assert.equal(await read('update-action', 'hidden'), false);
  assert.equal(await read('update-feed', 'value'), 'https://example.org/slasher-update.json');
  console.log('PASS update discovery, progress, retry, installer handoff, plain-text notes and source settings at 320px');
} finally {
  await view.close();
}
