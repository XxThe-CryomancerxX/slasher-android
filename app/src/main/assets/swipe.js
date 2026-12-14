// Keep routing, scroll restoration and data loading in the existing hash router.
(() => {
  'use strict';
  const main = document.querySelector('#main');
  const nav = document.querySelector('.bottom-nav');
  const tabs = [...nav.querySelectorAll('[data-route]')];
  const reduced = matchMedia('(prefers-reduced-motion: reduce)');
  const ease = 'cubic-bezier(.18,.78,.22,1)';
  let drag, settling;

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
    nav.style.removeProperty('--tab-shift');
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
    drag = { screen, index, x, y, width: innerWidth, time: event.timeStamp, dx: 0 };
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
    const progress = Math.min(1, distance / (drag.width * .48));
    const shift = drag.next ? dx * .52 : dx * .12;
    drag.screen.style.transform = 'translate3d(' + shift + 'px,0,0)';
    drag.screen.style.opacity = String(1 - progress * (drag.next ? .4 : .06));
    const current = tabs[drag.index];
    const delta = drag.next ? drag.next.offsetLeft - current.offsetLeft : 0;
    nav.style.setProperty('--tab-shift', delta * progress + 'px');
    nav.classList.add('swiping');
  }, { passive: false });

  main.addEventListener('touchend', event => {
    if (!drag?.active) return cancel();
    if (event.cancelable) event.preventDefault();
    const { dx, width, time, next, screen } = drag;
    const distance = Math.abs(dx);
    const flick = distance >= 38 && distance / Math.max(1, event.timeStamp - time) > .55;
    if (!next || (!flick && distance < Math.min(112, width * .23))) return cancel();
    cancel(true);
    const destination = document.querySelector('#screen-' + next.dataset.route);
    location.hash = next.dataset.route;
    window.addEventListener('hashchange', () => {
      if (destination.hidden || !screen.hidden) return;
      settling = animate(destination, {
        transform: 'translate3d(' + (-Math.sign(dx) * width * .32) + 'px,0,0)', opacity: .48
      }, { transform: 'none', opacity: 1 }, 310);
    }, { once: true });
  }, { passive: false });

  main.addEventListener('touchcancel', cancel);
  window.addEventListener('hashchange', cancel);
  window.addEventListener('resize', cancel);
  window.addEventListener('blur', cancel);
})();
