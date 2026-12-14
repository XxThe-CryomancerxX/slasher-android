import assert from 'node:assert/strict';
import { browser, delay, until } from './browser.mjs';

const { call, evaluate, close } = await browser(390, 844);
const route = () => evaluate('document.querySelector(".screen:not([hidden])").id.slice(7)');
async function gesture(dx, dy = 0, cancel = false) {
  const x = dx < 0 ? 310 : 75;
  const touch = (type, t) => call('Input.dispatchTouchEvent', {
    type, touchPoints: t == null ? [] : [{ x: x + dx * t, y: 395 + dy * t }]
  });
  await touch('touchStart', 0);
  for (let i = 1; i <= 6; i++) await touch('touchMove', i / 6);
  const moved = await evaluate('!!document.querySelector(".screen:not([hidden])").style.transform');
  await touch(cancel ? 'touchCancel' : 'touchEnd');
  await delay(380);
  assert.equal(await evaluate('document.querySelectorAll(".bottom-nav.swiping").length'), 0);
  return moved;
}

try {
  await call('Emulation.setTouchEmulationEnabled', { enabled: true });
  await call('Page.navigate', { url: new URL('../../app/src/main/assets/index.html', import.meta.url).href });
  await until(() => evaluate('!!window.SlasherUI'), 'app');
  // A horizontal scroller and a range control must retain their own gestures.
  await evaluate(`(() => {
    const rail = document.createElement('div');
    rail.id = 'qa-rail';
    rail.style.cssText = 'position:fixed;inset:350px 0 auto;height:100px;overflow:auto;z-index:9000';
    const child = document.createElement('div');
    child.style.cssText = 'width:1200px;height:99px';
    rail.append(child);
    document.querySelector('#main').append(rail);
  })()`);
  assert.equal(await gesture(-180), false);
  assert.equal(await route(), 'inicio');
  assert.ok(await evaluate('document.querySelector("#qa-rail").scrollLeft > 0'));
  await evaluate(`(() => {
    const input = document.createElement('input');
    input.type = 'range';
    input.style.cssText = 'width:100%;height:90px';
    document.querySelector('#qa-rail').replaceChildren(input);
  })()`);
  assert.equal(await gesture(-180), false);
  assert.equal(await route(), 'inicio');
  await evaluate('document.querySelector("#qa-rail").remove()');
  await gesture(180);
  assert.equal(await route(), 'inicio');
  await gesture(-30);
  assert.equal(await route(), 'inicio');
  await gesture(-165, 0, true);
  assert.equal(await route(), 'inicio');
  for (const next of ['musica','videos','downloads','biblioteca']) {
    assert.equal(await gesture(-180), true, next);
    assert.equal(await route(), next);
  }
  await gesture(-180);
  assert.equal(await route(), 'biblioteca');
  await gesture(15, -150);
  assert.equal(await route(), 'biblioteca');
  await call('Emulation.setEmulatedMedia', {features:[{name:'prefers-reduced-motion', value:'reduce'}]});
  assert.equal(await gesture(180), false);
  assert.equal(await route(), 'downloads');
  console.log('Swipe navigation, limits, cancellation, vertical lock and reduced motion passed');
} finally {
  await close();
}
