import assert from 'node:assert/strict';
import { browser, until } from './browser.mjs';

const view = await browser(390, 844);
const { evaluate } = view;
try {
  await view.call('Page.navigate', { url: new URL('../../app/src/main/assets/index.html', import.meta.url).href });
  await until(() => evaluate('!!window.SlasherUI'), 'app loaded');

  // Synthetic input stamps test the trajectory at different sample rates, not
  // the physical refresh rate of the browser hosting this test.
  await evaluate(`(() => {
    let target;
    window.touchAt = (type, x, time) => {
      if (type === 'touchstart') target = document.querySelector('.screen:not([hidden])');
      const finger = new Touch({identifier:1, target, clientX:x, clientY:212});
      const event = new TouchEvent(type, {bubbles:true, cancelable:true,
        touches:type === 'touchend' || type === 'touchcancel' ? [] : [finger]});
      Object.defineProperty(event, 'timeStamp', { value: time });
      target.dispatchEvent(event);
    };
    window.frame = () => new Promise(resolve => requestAnimationFrame(() => resolve(true)));
    window.dragAt = async (hz, sign, length, ms) => {
      const x = sign < 0 ? 300 : 90;
      touchAt('touchstart', x, 0);
      const steps = Math.round(hz * ms / 1000);
      for (let i=1; i<=steps; i++) touchAt('touchmove',x + sign * length*i/steps, ms*i/steps);
      await frame();
    };
  })()`);
  const ready = route => until(() => evaluate(`(() => {
    const screen = document.querySelector('.screen:not([hidden])');
    return screen.id === 'screen-${route}' && !screen.style.transform &&
      !document.querySelector('.swipe-peer, .swiping, .screen[inert]') &&
      !screen.getAnimations().length;
  })()`), 'settled on ' + route);

  for (const hz of [60, 90, 120]) {
    await evaluate(`dragAt(${hz}, -1, 195, 300)`);
    const [dx, separation, inert, hidden, count] = await evaluate(`(() => {
      const current = document.querySelector('#screen-inicio');
      const peer = document.querySelector('#screen-musica');
      return [new DOMMatrix(current.style.transform).m41,
        peer.getBoundingClientRect().left - current.getBoundingClientRect().left,
        peer.inert, peer.hidden, document.querySelectorAll('.screen:not([hidden])').length];
    })()`);
    assert.equal(dx, -195);
    assert.equal(separation, 390);
    assert.ok(inert && hidden && count === 1, 'neighbour is visible but not interactive');
    await evaluate("touchAt('touchcancel', 105, 310)");
    await ready('inicio');
    await evaluate(`dragAt(${hz}, -1, 62, 500).then(() => touchAt('touchend',238,500))`);
    await ready('inicio');
    await evaluate(`dragAt(${hz}, -1, 62, 60).then(() => touchAt('touchend',238,60))`);
    await ready('musica');
    // Reverse midway. The old neighbour must be hidden in the same frame.
    await evaluate(`dragAt(${hz}, -1, 100, 200).then(() => {
      touchAt('touchmove', 375, 295);
      return frame();
    })`);
    assert.equal(await evaluate("document.querySelector('.swipe-peer').id"), 'screen-inicio');
    assert.equal(await evaluate("document.querySelectorAll('.swipe-peer').length"), 1);
    await evaluate("touchAt('touchend',375,300)");
    await ready('inicio');
  }
  // A profile change must discard visible preview content, including a queued frame.
  await evaluate("dragAt(120, -1, 130, 250).then(() => dispatchEvent(new Event('slasher-account-reset')))");
  await ready('inicio');
  await evaluate("dragAt(120, -1, 150, 220)");
  assert.equal(await evaluate("!!document.querySelector('.swipe-peer')"), false);
  await evaluate("touchAt('touchcancel',150,240)");
  await ready('inicio');
  console.log('PASS 60/90/120 Hz input, two-page alignment, speed, cancellation, reversal and profile reset');
} finally {
  await view.close();
}
