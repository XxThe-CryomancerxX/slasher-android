// The hash router owns page state. During a drag the neighbour is a read-only
// view of its existing DOM, so a cancelled gesture never loads a queue or a tab.
(() => {
  'use strict';
  const main = document.querySelector('#main');
  const nav = document.querySelector('.bottom-nav');
  const tabs = [...nav.querySelectorAll('[data-route]')];
  const screens = tabs.map(tab => document.querySelector('#screen-' + tab.dataset.route));
  const reduced = matchMedia('(prefers-reduced-motion: reduce)');
  const selected = () => tabs.findIndex(tab => tab.matches('[aria-current="page"]'));
  const translate = x => 'translate3d(' + x + 'px,0,0)';
  const ease = 'cubic-bezier(.2,.78,.24,1)';
  const marker = document.createElement('span');
  marker.className = 'tab-marker';
  marker.setAttribute('aria-hidden', 'true');
  nav.prepend(marker);
  let previous = selected(), drag, pending, frame, settling;
  // After switching profiles, each hidden page has to be rendered once before
  // it is safe to preview again.
  const previewable = new Set(screens);

  function position(index) {
    const tab = tabs[index];
    marker.hidden = !tab;
    if (!tab) return;
    const { offsetLeft, offsetWidth, offsetHeight, offsetTop } = tab;
    marker.style.width = offsetWidth + 'px';
    marker.style.height = offsetHeight + 'px';
    marker.style.top = offsetTop + 'px';
    marker.style.transform = translate(offsetLeft);
  }
  position(previous);

  function unstage(screen) {
    if (!screen) return;
    screen.classList.remove('swipe-peer');
    screen.removeAttribute('inert');
    for (const prop of ['left', 'top', 'width', 'transform']) screen.style.removeProperty(prop);
  }

  function stage(screen, gesture, top) {
    screen.setAttribute('inert', '');
    screen.classList.add('swipe-peer');
    screen.style.left = gesture.left + 'px';
    screen.style.top = top + 'px';
    screen.style.width = gesture.contentWidth + 'px';
  }

  function finish() {
    if (!settling) return;
    for (const animation of settling.animations) animation.cancel();
    unstage(settling.peer);
    settling = null;
  }

  function slide(screen, start, end, duration, peer, offset = 0) {
    if (reduced.matches || !screen?.animate || start === end) {
      unstage(peer);
      return;
    }
    const animate = (element, delta) => element.animate([
      { transform: translate(start + delta) }, { transform: translate(end + delta) }
    ], { duration, easing: ease, fill: 'both' });
    const animations = [animate(screen, 0)];
    if (peer) animations.push(animate(peer, offset));
    settling = { animations, peer, screen };
    animations[0].onfinish = () => { if (settling?.animations === animations) finish(); };
  }

  function draw() {
    frame = null;
    if (!drag?.active || reduced.matches) return;
    const g = drag;
    const direction = Math.sign(g.shift);
    const next = g.index - direction;
    const adjacent = direction && screens[next];
    const peer = previewable.has(adjacent) ? adjacent : null;
    if (peer !== g.peer) {
      unstage(g.peer);
      g.peer = peer;
      if (peer) stage(peer, g, g.origin - window.SlasherUI.scrollForRoute(tabs[next].dataset.route));
    }
    // Resist the first/last edge. Within bounds one CSS pixel follows one pixel of touch.
    const distance = Math.abs(g.shift);
    const x = adjacent ? g.shift : g.shift / (1 + distance / (g.width * .14));
    g.screen.style.transform = translate(x);
    if (peer) peer.style.transform = translate(x - direction * g.width);
    const start = g.offsets[g.index];
    const target = g.offsets[next] ?? start;
    marker.style.transform = translate(start + (target - start) * distance / g.width);
    g.drawn = x;
  }

  function reset() {
    cancelAnimationFrame(frame);
    frame = null;
    finish();
    const g = drag || pending;
    drag = pending = null;
    if (g?.active) {
      g.screen.style.removeProperty('transform');
      unstage(g.peer);
    }
    nav.classList.remove('swiping');
    position(selected());
  }

  function release(commit, velocity = 0) {
    const g = drag;
    if (!g?.active) { drag = null; return; }
    if (frame != null) { cancelAnimationFrame(frame); draw(); }
    drag = null;
    const direction = Math.sign(g.shift);
    const next = tabs[g.index - direction];
    if (commit && direction && next) {
      // Hold the last drawn frame until the router has the next page in place.
      g.duration = Math.round(Math.max(165, Math.min(310,
        175 + 148 * (1 - Math.abs(g.shift) / g.width) - 28 * Math.abs(velocity))));
      g.route = next.dataset.route;
      pending = g;
      location.hash = g.route;
      return;
    }
    nav.classList.remove('swiping');
    position(g.index);
    g.screen.style.removeProperty('transform');
    slide(g.screen, g.drawn, 0, 215, g.peer, -direction * g.width);
  }

  window.addEventListener('slasher-route', event => {
    const index = selected();
    const g = pending?.route === event.detail ? pending : null;
    const screen = document.querySelector('#screen-' + event.detail);
    if (drag || (pending && !g)) reset();
    finish();
    pending = null;
    previewable.add(screen);
    nav.classList.remove('swiping');
    position(index);
    if (g) {
      const offset = Math.sign(g.shift) * g.width;
      unstage(g.peer);
      g.screen.style.removeProperty('transform');
      if (!reduced.matches) stage(g.screen, g, g.top);
      slide(screen, g.drawn - offset, 0, g.duration, g.screen, offset);
    } else {
      const direction = index < 0 || previous < 0 ? 0 : Math.sign(index - previous);
      slide(screen, direction * 30, 0, 255);
    }
    previous = index;
  });

  main.addEventListener('touchstart', event => {
    if (drag) reset();
    if (pending || event.touches.length !== 1 || !nav.offsetWidth ||
        document.body.classList.contains('modal-open')) return;
    const index = screens.findIndex(screen => !screen.hidden);
    const { clientX: x, clientY: y } = event.touches[0];
    if (index < 0 || x < 22 || x > innerWidth - 22 ||
        event.target.closest('input,textarea,select,video,audio,[contenteditable],[role="slider"],[draggable="true"]')) return;
    for (let el = event.target; el && el !== main; el = el.parentElement) {
      if (el.scrollWidth > el.clientWidth + 1 && /auto|scroll/.test(getComputedStyle(el).overflowX)) return;
    }
    drag = { index, screen: screens[index], x, y, lastX: x, time: event.timeStamp,
      width: innerWidth, velocity: 0, shift: 0, drawn: 0, base: 0, peer: null };
  }, { passive: true });

  main.addEventListener('touchmove', event => {
    const g = drag;
    if (!g) return;
    if (event.touches.length !== 1 || !event.cancelable) return release(false);
    const { clientX, clientY } = event.touches[0];
    const dx = clientX - g.x;
    if (!g.active) {
      const dy = Math.abs(clientY - g.y);
      if (Math.max(Math.abs(dx), dy) < 8) return;
      if (Math.abs(dx) < dy * 1.35) { drag = null; return; }
      // Measure only once, before any writes. A second swipe can catch a page in flight.
      const rect = g.screen.getBoundingClientRect();
      if (settling?.screen === g.screen) {
        const transform = getComputedStyle(g.screen).transform;
        if (transform !== 'none') g.base = new DOMMatrixReadOnly(transform).m41;
      }
      g.left = rect.left - g.base;
      g.top = rect.top;
      g.origin = rect.top + scrollY;
      g.contentWidth = rect.width;
      g.offsets = tabs.map(tab => tab.offsetLeft);
      finish();
      g.active = true;
      if (!reduced.matches) nav.classList.add('swiping');
    }
    event.preventDefault();
    // A time-based velocity filter behaves the same at 60, 90 and 120 Hz.
    const dt = Math.max(1, event.timeStamp - g.time);
    g.velocity += ((clientX - g.lastX) / dt - g.velocity) * (1 - Math.exp(-dt / 42));
    g.lastX = clientX;
    g.time = event.timeStamp;
    g.shift = Math.max(-g.width, Math.min(g.width, g.base + dx));
    if (!reduced.matches && frame == null) frame = requestAnimationFrame(draw);
  }, { passive: false });

  main.addEventListener('touchend', event => {
    if (!drag?.active) { drag = null; return; }
    if (event.cancelable) event.preventDefault();
    const distance = Math.abs(drag.shift);
    const velocity = drag.velocity * Math.exp(-Math.max(0, event.timeStamp - drag.time) / 70);
    const projected = distance + Math.sign(drag.shift) * velocity * 100;
    release(distance >= 36 && projected >= Math.min(124, drag.width * .26), velocity);
  }, { passive: false });

  main.addEventListener('touchcancel', () => release(false));
  if (reduced.addEventListener) reduced.addEventListener('change', reset);
  window.addEventListener('slasher-account-reset', () => { reset(); previewable.clear(); });
  window.addEventListener('resize', reset);
  window.addEventListener('blur', reset);
  document.addEventListener('visibilitychange', () => { if (document.hidden) reset(); });
})();
