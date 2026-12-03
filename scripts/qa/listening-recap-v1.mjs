import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { browser, until } from './browser.mjs';

const view = await browser();
try {
  const fixture = () => {
    window.scope = 'guest';
    window.recapRequests = [];
    const totals = [360000, 0, 720000, 240000, 180000, 840000, 360000, 0, 120000, 180000, 60000, 120000];
    window.recapPayload = {
      listenedMs: totals.reduce((sum, month) => sum + month, 0), plays: 24, trackCount: 5, artistCount: 3,
      closed: true, peakMonth: '2025-06',
      months: totals.map((listenedMs, index) => ({ key: '2025-' + String(index + 1).padStart(2, '0'), listenedMs })),
      topTracks: [
        { title: 'Vento no cais', artist: 'Duo Solar', listenedMs: 840000, plays: 7 },
        { title: 'A Margem', artist: 'Estúdio Luz', listenedMs: 720000, plays: 6 },
        { title: 'Rua Vazia', artist: 'Duo Solar', listenedMs: 660000, plays: 5 },
        { title: 'Céu de Outono', artist: 'Bia Rocha', listenedMs: 540000, plays: 4 },
        { title: 'Pista Azul', artist: 'Estúdio Luz', listenedMs: 420000, plays: 2 }
      ],
      topArtists: [{ name: 'Duo Solar', listenedMs: 1500000 }, { name: 'Estúdio Luz', listenedMs: 1140000 }, { name: 'Bia Rocha', listenedMs: 540000 }]
    };
    window.deliver = (request, data) => window.onNativeEvent({ ...request, type: 'listeningRecap', data });
    window.SlasherNative = {
      getState: () => JSON.stringify({ accountScope: window.scope, appVersion: '3.2.0', settings: { theme: 'dark' } }),
      getAccountState: () => JSON.stringify({ scope: window.scope }),
      getMusicState: () => JSON.stringify({ accountScope: window.scope }),
      getTimeCapsuleState: () => JSON.stringify({ scope: window.scope, currentMonth: '2026-02', months: [{ key: '2026-02', listenedMs: 0 }] }),
      requestListeningRecap(scope, requestId, period) {
        const request = { scope, requestId, period };
        window.recapRequests.push(request);
        if (!period) queueMicrotask(() => window.deliver(request, { months: ['2026-02','2025-06'], years: ['2026','2025'] }));
      },
      shareListeningRecap: (scope, text) => { window.sharedRecap = { scope, text }; }
    };
  };
  await view.call('Page.addScriptToEvaluateOnNewDocument', { source: '(' + fixture.toString() + ')()' });
  await view.call('Page.navigate', { url: pathToFileURL(path.resolve('app/src/main/assets/index.html')).href + '#musica?tab=capsule' });
  await until(() => view.evaluate('Boolean(window.SlasherUI)'), 'capsule shell');
  assert.ok(await view.evaluate('["topTracks","topArtists"].every(key => window.recapPayload[key].reduce((sum,row) => sum + row.listenedMs, 0) === window.recapPayload.listenedMs)'));
  assert.ok(await view.evaluate('Boolean(document.querySelector("#recap-open"))'), 'Retrospective launch control exists');
  await until(() => view.evaluate('!document.querySelector("#recap-open").disabled'), 'recap selections');
  await view.evaluate('document.querySelector("[data-recap-kind=year]").click();document.querySelector("#recap-period").value="2025";document.querySelector("#recap-open").click()');
  assert.equal(await view.evaluate('window.recapRequests.at(-1).period'), '2025');
  await view.evaluate('window.deliver(window.recapRequests.at(-1),{...window.recapPayload,period:"2025"})');
  assert.match(await view.evaluate('document.querySelector("#recap-stage").textContent'), /2025/);
  for (const width of [320, 390, 768, 1440]) {
    await view.call('Emulation.setDeviceMetricsOverride', { width, height: width === 320 ? 640 : 844, deviceScaleFactor: 1, mobile: width < 640 });
    for (let card = 0; card < 6; card++) {
      assert.ok(await view.evaluate('document.documentElement.scrollWidth <= innerWidth'), `recap fits ${width}px, card ${card}`);
      assert.ok(await view.evaluate('document.querySelector("#recap-stage").scrollWidth <= document.querySelector("#recap-stage").clientWidth'), 'story card has no horizontal overflow');
      assert.ok(await view.evaluate('document.querySelector(".recap-story").clientWidth >= Math.min(innerWidth, 460) - 10'), 'story uses its intended width');
      assert.ok(await view.evaluate('document.querySelector("#recap-next").getBoundingClientRect().bottom <= innerHeight'), 'navigation stays on screen');
      if (process.env.SLASHER_QA_SCREENSHOTS && [390, 768, 1440].includes(width)) {
        const { data } = await view.call('Page.captureScreenshot', { format: 'png' });
        await fs.writeFile(`/tmp/slasher-recap-${width}-${card}.png`, Buffer.from(data, 'base64'));
      }
      if (card < 5) await view.evaluate('document.querySelector("#recap-next").click()');
    }
    if (width !== 1440) for (let page = 0; page < 5; page++) await view.evaluate('document.querySelector("#recap-previous").click()');
  }
  await view.evaluate('document.querySelector("#recap-share").click()');
  assert.equal(await view.evaluate('window.sharedRecap.scope'), 'guest');
  assert.match(await view.evaluate('window.sharedRecap.text'), /Vento no cais/);
  await view.evaluate('document.querySelector("#recap-next").click()');
  assert.equal(await view.evaluate('document.querySelector("#recap-dialog").hidden'), true);
  console.log('PASS annual story, six cards, four viewport widths, and explicit sharing');

  await view.evaluate('document.querySelector("[data-recap-kind=month]").click();document.querySelector("#recap-period").value="2025-06";document.querySelector("#recap-open").click()');
  await view.evaluate('window.deliver(window.recapRequests.at(-1),{...window.recapPayload,period:"2025-06"})');
  await view.evaluate(`document.querySelector('#recap-stage').dispatchEvent(new PointerEvent('pointerdown',{pointerId:1,clientX:240,clientY:250,bubbles:true}));
    document.querySelector('#recap-stage').dispatchEvent(new PointerEvent('pointerup',{pointerId:1,clientX:70,clientY:251,bubbles:true}));`);
  assert.match(await view.evaluate('document.querySelector("#recap-stage").textContent'), /Tempo ouvido/);
  await view.evaluate('document.dispatchEvent(new KeyboardEvent("keydown",{key:"ArrowRight",bubbles:true}))');
  assert.match(await view.evaluate('document.querySelector("#recap-stage").textContent'), /Vento no cais/);
  await view.evaluate('document.dispatchEvent(new KeyboardEvent("keydown",{key:"Escape",bubbles:true}))');
  assert.equal(await view.evaluate('document.querySelector("#recap-dialog").hidden'), true);
  await view.evaluate('document.querySelector("#recap-period").value="2026-02";document.querySelector("#recap-open").click()');
  await view.evaluate('window.deliver(window.recapRequests.at(-1),{period:"2026-02",listenedMs:0,closed:false})');
  assert.match(await view.evaluate('document.querySelector("#recap-stage").textContent'), /Nenhuma reprodução/);
  assert.equal(await view.evaluate('window.onSlasherBack()'), true);
  await view.evaluate('document.querySelector("#recap-open").click();window.oldRequest=window.recapRequests.at(-1);window.scope="google_other";window.onNativeEvent({type:"account",scope:window.scope,scopeChanged:true});');
  await view.evaluate('window.deliver(window.oldRequest,{...window.recapPayload,period:"2026-02"})');
  assert.equal(await view.evaluate('document.querySelector("#recap-dialog").hidden'), true);
  assert.doesNotMatch(await view.evaluate('document.querySelector("#recap-stage").textContent'), /Vento no cais/);
  console.log('PASS monthly story, swipes, keyboard, empty period, and stale account isolation');

  await view.evaluate(`
    SlasherNative.startRecapAudio = (...args) => window.soundtrack = args;
    SlasherNative.muteRecapAudio = muted => window.soundtrackMuted = muted;
    SlasherNative.endRecapAudio = () => window.soundtrackEnded = true;
    SlasherNative.exportRecapImage = (scope, data, save) => window.exported = {scope, data, save};
    document.querySelector('#recap-period').value = '2025-06';
    document.querySelector('#recap-open').click();
    const topTracks = [{...window.recapPayload.topTracks[0], trackKey: 'youtube:aaaaaaaaaaa'}];
    window.deliver(window.recapRequests.at(-1), {...window.recapPayload, period:'2025-06', topTracks});
  `);
  assert.equal(await view.evaluate('window.soundtrack[1]'), 'youtube:aaaaaaaaaaa');
  await view.evaluate(`
    document.querySelector('#recap-audio').click();
    document.querySelector('#recap-next').click();
    document.querySelector('#recap-export').click();
    [...document.querySelectorAll('.recap-export-actions button')].find(button => button.textContent === 'Compartilhar').click();
  `);
  assert.equal(await view.evaluate('window.soundtrackMuted'), true);
  assert.equal(await view.evaluate('window.exported.save'), false);
  const bytes = Buffer.from(await view.evaluate('window.exported.data'), 'base64');
  assert.equal(bytes.readUInt32BE(16), 1080);
  assert.equal(bytes.readUInt32BE(20), 1920);
  await view.evaluate('window.soundtrackEnded = false; window.onSlasherBack()');
  await until(() => view.evaluate('window.soundtrackEnded'), 'soundtrack stops on Android Back');
  console.log('PASS soundtrack controls and portrait PNG share preview');
} finally {
  await view.close();
}
