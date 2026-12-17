// Keep routing, scroll restoration and data loading in the existing hash router.
(() => {
  'use strict';
  const main = document.querySelector('#main');
  const nav = document.querySelector('.bottom-nav');
  const tabs = [...nav.querySelectorAll('[data-route]')];
  const reduced = matchMedia('(prefers-reduced-motion: reduce)');
  const ease = 'cubic-bezier(.18,.82,.22,1)';
  let drag, settling, pending, frame;
  const selected = () => tabs.findIndex(tab => tab.matches('[aria-current="page"]'));
  let previous = selected();

  // One persistent highlight can move continuously through taps, drags and reversals.
  const marker = document.createElement('span');
  marker.className = 'tab-marker';
  marker.setAttribute('aria-hidden', 'true');
  nav.prepend(marker);
  function position(index) {
    const tab = tabs[index];
    marker.hidden = !tab;
    if (!tab) return;
    const { offsetLeft, offsetWidth, offsetHeight, offsetTop } = tab;
    marker.style.width = offsetWidth + 'px';
    marker.style.height = offsetHeight + 'px';
    marker.style.top = offsetTop + 'px';
    marker.style.transform = 'translate3d(' + offsetLeft + 'px,0,0)';
  }
  position(previous);
  if (reduced.addEventListener) reduced.addEventListener('change', () => {
    if (reduced.matches) { settling?.cancel(); cancel(); }
  });
  window.addEventListener('resize', () => position(selected()));
  window.addEventListener('slasher-route', event => {
    const index = selected();
    const swipe = pending?.route === event.detail ? pending : null;
    pending = null;
    const direction = index < 0 || previous < 0 ? 0 : Math.sign(index - previous);
    previous = index;
    position(index);
    settling?.cancel();
    const screen = document.querySelector('#screen-' + event.detail);
    if (!screen) return;
    const x = direction * (swipe ? Math.min(148, innerWidth * .34) : 28);
    settling = animate(screen, {
      transform: 'translate3d(' + x + 'px,' + (direction ? 0 : 10) + 'px,0)', opacity: swipe ? .76 : .48
    }, { transform: 'none', opacity: 1 }, swipe?.duration || 300);
  });

  function animate(element, from, to, duration) {
    if (reduced.matches || !element.animate) return;
    return element.animate([from, to], { duration, easing: ease });
  }

  function cancel(complete = false) {
    if (!drag) return;
    const { screen, active } = drag;
    drag = null;
    if (!active) return;
    const from = { transform: screen.style.transform, opacity: screen.style.opacity };
    screen.style.transform = screen.style.opacity = '';
    nav.classList.remove('swiping');
    cancelAnimationFrame(frame);
    if (complete !== true) position(selected());
    if (complete !== true) settling = animate(screen, from, { transform: 'none', opacity: 1 }, 210);
  }

  main.addEventListener('touchstart', event => {
    cancel();
    if (event.touches.length !== 1 || !nav.offsetWidth || document.body.classList.contains('modal-open')) return;
    const screen = main.querySelector('.screen:not([hidden])');
    const index = tabs.findIndex(tab => screen?.id === 'screen-' + tab.dataset.route);
    const { clientX: x, clientY: y } = event.touches[0];
    if (index < 0 || x < 22 || x > innerWidth - 22 ||
        event.target.closest('input,textarea,select,video,audio,[contenteditable],[role="slider"],[draggable="true"]')) return;
    for (let el = event.target; el && el !== main; el = el.parentElement) {
      if (el.scrollWidth > el.clientWidth + 1 && /auto|scroll/.test(getComputedStyle(el).overflowX)) return;
    }
    drag = { screen, index, x, y, width: innerWidth, time: event.timeStamp, dx: 0, offsets: tabs.map(tab => tab.offsetLeft) };
  }, { passive: true });

  main.addEventListener('touchmove', event => {
    if (!drag) return;
    if (event.touches.length !== 1 || !event.cancelable) return cancel();
    const { clientX, clientY } = event.touches[0];
    const dx = clientX - drag.x;
    const distance = Math.abs(dx);
    if (!drag.active) {
      const dy = Math.abs(clientY - drag.y);
      if (Math.max(distance, dy) < 9) return;
      if (distance < dy * 1.4) { drag = null; return; }
      settling?.cancel();
      drag.active = true;
    }
    event.preventDefault();
    drag.dx = dx;
    drag.next = tabs[drag.index - Math.sign(dx)];
    if (reduced.matches) return;
    cancelAnimationFrame(frame);
    frame = requestAnimationFrame(() => {
      if (!drag) return;
      const progress = Math.min(1, distance / (drag.width * .42));
      const shift = drag.next ? dx * .62 : Math.sign(dx) * Math.sqrt(distance) * 1.35;
      drag.screen.style.transform = 'translate3d(' + shift + 'px,0,0)';
      drag.screen.style.opacity = String(1 - progress * (drag.next ? .32 : .05));
      const start = drag.offsets[drag.index];
      const end = drag.offsets[drag.index - Math.sign(dx)] ?? start;
      nav.classList.add('swiping');
      marker.style.transform = 'translate3d(' + (start + (end - start) * progress) + 'px,0,0)';
    });
  }, { passive: false });

  main.addEventListener('touchend', event => {
    if (!drag?.active) return cancel();
    if (event.cancelable) event.preventDefault();
    const { dx, width, time, next } = drag;
    const distance = Math.abs(dx);
    const flick = distance >= 38 && distance / Math.max(1, event.timeStamp - time) > .55;
    if (!next || (!flick && distance < Math.min(112, width * .23))) return cancel();
    cancel(true);
    pending = { route: next.dataset.route, duration: flick ? 238 : 320 };
    location.hash = pending.route;
  }, { passive: false });

  main.addEventListener('touchcancel', cancel);
  window.addEventListener('hashchange', cancel);
  window.addEventListener('resize', cancel);
  window.addEventListener('blur', cancel);
})();
