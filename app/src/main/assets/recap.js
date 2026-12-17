/* Calendar retrospectives rendered from account-scoped audible listening totals. */
(() => {
  'use strict';
  const $ = selector => document.querySelector(selector);
  const bridge = window.SlasherNative, ui = window.SlasherUI;
  const dialog = $('#recap-dialog'), stage = $('#recap-stage');
  const periodSelect = $('#recap-period'), launch = $('#recap-open');
  const status = $('#recap-catalog-status'), catalogRetry = $('#recap-catalog-retry');
  const progress = $('#recap-progress'), footer = $('#recap-story-footer');
  const previous = $('#recap-previous'), next = $('#recap-next');
  const audio = $('#recap-audio'), exportButton = $('#recap-export');
  const selectLabel = $('label[for="recap-period"]');
  const modeButtons = [...document.querySelectorAll('[data-recap-kind]')];
  const periodPattern = /^\d{4}(?:-(?:0[1-9]|1[0-2]))?$/;
  const formatted = new Intl.NumberFormat('pt-BR');
  const fullMonth = new Intl.DateTimeFormat('pt-BR', { month: 'long', year: 'numeric', timeZone: 'UTC' });
  const monthOnly = new Intl.DateTimeFormat('pt-BR', { month: 'long', timeZone: 'UTC' });
  const shortMonth = new Intl.DateTimeFormat('pt-BR', { month: 'short', timeZone: 'UTC' });
  const localized = (key, format) => format.format(new Date(key + '-15T12:00:00Z'));
  const label = key => key.length === 4 ? key : localized(key, fullMonth);
  const titleCase = value => value.charAt(0).toLocaleUpperCase('pt-BR') + value.slice(1);
  const amount = value => Number.isFinite(Number(value)) ? Math.max(0, Number(value)) : 0;
  let scope = '', kind = 'month', catalog, transaction, timer, counter = 0;
  let report, cards = [], position = 0, touch, preview = false, muted = false;
  const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
  let dragFrame = null, settle;

  function element(tag, css, content) {
    const node = document.createElement(tag);
    if (css) node.className = css;
    if (content !== undefined) node.textContent = content;
    return node;
  }
  function time(ms) {
    const seconds = Math.floor(amount(ms) / 1000);
    if (seconds < 60) return [seconds ? formatted.format(seconds) : ms > 0 ? '<1' : '0', 's'];
    return [formatted.format(Math.floor(seconds / 60)), 'min'];
  }
  const timeText = ms => time(ms).join(' ');
  function reportAccount() {
    if (scope) return scope;
    try { return JSON.parse(bridge.getAccountState()).scope || ''; }
    catch (_) { return ui.accountScope() || ''; }
  }
  function showError(period, message) {
    if (!period) {
      status.hidden = false; status.textContent = message; catalogRetry.hidden = false;
    } else if (!dialog.hidden) {
      showMessage('Retrospectiva indisponível', message, () => request(period));
    }
  }
  function request(period) {
    clearTimeout(timer);
    if (period) showMessage('Preparando sua retrospectiva', 'Carregando histórico…');
    else {
      status.hidden = false; status.textContent = 'Carregando períodos…'; catalogRetry.hidden = true;
    }
    if (!bridge || typeof bridge.requestListeningRecap !== 'function') {
      status.hidden = false; status.textContent = 'Disponível no aplicativo Android Slasher.';
      return;
    }
    scope = reportAccount();
    if (!scope) { showError(period, 'Não foi possível identificar seu espaço.'); return; }
    transaction = { scope, period, requestId: 'recap_' + Date.now() + '_' + ++counter };
    timer = setTimeout(() => {
      if (!transaction) return;
      transaction = null;
      showError(period, 'A consulta demorou. Tente novamente.');
    }, 12000);
    try { bridge.requestListeningRecap(scope, transaction.requestId, period); }
    catch (_) {
      clearTimeout(timer); transaction = null;
      showError(period, 'Não foi possível carregar seu histórico.');
    }
  }
  function choices() {
    const values = catalog?.[kind === 'year' ? 'years' : 'months'] || [];
    const prior = periodSelect.value;
    periodSelect.replaceChildren(...values.map(period => {
      const option = element('option', '', titleCase(label(period)));
      option.value = period;
      return option;
    }));
    if (values.includes(prior)) periodSelect.value = prior;
    launch.disabled = periodSelect.disabled = !values.length;
    selectLabel.textContent = kind === 'year' ? 'Ano da retrospectiva' : 'Mês da retrospectiva';
    modeButtons.forEach(button => button.setAttribute('aria-pressed', String(button.dataset.recapKind === kind)));
  }
  function syncCatalog() {
    if (!$('#music-capsule').hidden && !catalog && !transaction) request('');
  }
  function openStory() {
    const period = periodSelect.value;
    if (!periodPattern.test(period)) return;
    $('#recap-dialog-title').textContent = period.length === 4 ? 'Retrospectiva anual' : 'Retrospectiva mensal';
    $('#recap-story-date').textContent = titleCase(label(period));
    ui.openModal('#recap-dialog');
    request(period);
  }
  function closeStory() {
    if (!dialog.hidden) ui.closeModal('#recap-dialog');
  }
  function showMessage(title, description, retry) {
    resetGesture();
    report = null; cards = []; position = 0;
    progress.hidden = footer.hidden = true;
    audio.hidden = exportButton.hidden = true;
    const content = element('article', 'recap-card recap-quiet');
    content.append(element('h3', '', title), element('p', '', description));
    if (retry) {
      const button = element('button', 'recap-action', 'Tentar novamente');
      button.type = 'button'; button.addEventListener('click', retry); content.append(button);
    }
    stage.replaceChildren(content);
    $('#recap-announcement').textContent = title;
  }
  function cover(track) {
    if (!track) return null;
    const local = /^https:\/\/slasher\.local\/artwork\/[a-f0-9]{64}$/.test(track.artworkPath) ? track.artworkPath : '';
    const video = /^https:\/\/www\.youtube\.com\/watch\?v=([\w-]{11})$/.exec(track.uri);
    const thumbnail = video && track.thumbnailPath === 'https://slasher.local/thumbnail/' + video[1] ? track.thumbnailPath : '';
    if (!(local || thumbnail)) return null;
    const image = element('img', 'recap-lead-art');
    image.alt = ''; image.src = local || thumbnail; image.referrerPolicy = 'no-referrer';
    image.addEventListener('error', () => image.remove(), { once: true });
    return image;
  }
  function ranking(rows, artists) {
    const list = element('ol', 'recap-rank');
    const maximum = Math.max(0, ...rows.map(row => amount(row.listenedMs)));
    rows.forEach((row, index) => {
      const item = element('li');
      const name = element('div', 'recap-rank-name');
      name.append(element('strong', '', artists ? row.name : row.title));
      if (!artists && row.artist) name.append(element('span', '', row.artist));
      if (maximum) {
        const bar = element('span', 'recap-rank-bar');
        bar.setAttribute('aria-hidden', 'true');
        bar.style.width = amount(row.listenedMs) / maximum * 100 + '%';
        name.append(bar);
      }
      const rank = element('span', 'recap-rank-number', index + 1);
      rank.setAttribute('aria-hidden', 'true');
      item.append(rank, name, element('span', 'recap-rank-time', timeText(row.listenedMs)));
      list.append(item);
    });
    return list;
  }
  function chart(months, peakMonth) {
    const bars = element('ul', 'recap-chart');
    bars.setAttribute('aria-label', 'Tempo ouvido por mês');
    const maximum = Math.max(...months.map(row => amount(row.listenedMs)), 1);
    for (const month of months) {
      const name = localized(month.key, monthOnly);
      const value = timeText(month.listenedMs);
      const bar = element('li', month.key === peakMonth ? 'recap-peak' : '');
      bar.title = name + ' · ' + value;
      const track = element('span', 'recap-bar');
      const fill = element('span');
      fill.style.height = amount(month.listenedMs) / maximum * 100 + '%';
      track.append(fill);
      const caption = element('abbr', '', localized(month.key, shortMonth).replace('.', ''));
      caption.title = name;
      track.setAttribute('aria-hidden', 'true'); caption.setAttribute('aria-hidden', 'true');
      bar.append(track, caption, element('span', 'sr-only', name + ', ' + value));
      bars.append(bar);
    }
    return bars;
  }
  function share() {
    const lines = ['Minha retrospectiva Slasher · ' + titleCase(label(report.period)), timeText(report.listenedMs) + ' de escuta'];
    if (report.topTracks.length) lines.push('Música mais ouvida · ' + report.topTracks[0].title);
    if (report.topArtists.length) lines.push('Artista mais ouvido · ' + report.topArtists[0].name);
    try { bridge.shareListeningRecap(scope, lines.join('\n').slice(0, 2400)); }
    catch (_) { ui.toast('Não foi possível compartilhar a retrospectiva.'); }
  }
  function exportRows(card) {
    switch (card) {
      case 'time':
        return [[timeText(report.listenedMs), 'Tempo ouvido'],
          [formatted.format(amount(report.plays)), 'Reproduções registradas']];
      case 'tracks':
        return report.topTracks.map(row => [row.title, [row.artist, timeText(row.listenedMs)].filter(Boolean).join(' · ')]);
      case 'artists':
        return report.topArtists.map(row => [row.name, timeText(row.listenedMs)]);
      case 'rhythm':
        return report.months.filter(row => amount(row.listenedMs)).sort((a, b) => b.listenedMs - a.listenedMs)
          .slice(0, 5).map(row => [titleCase(localized(row.key, monthOnly)), timeText(row.listenedMs)]);
      default:
        return [[timeText(report.listenedMs), 'Tempo ouvido'],
          ...report.topTracks.slice(0, 1).map(row => [row.title, 'Música mais ouvida']),
          ...report.topArtists.slice(0, 1).map(row => [row.name, 'Artista mais ouvido'])];
    }
  }
  function previewImage() {
    const page = cards[position];
    if (!page || preview) return;
    resetGesture();
    const canvas = document.createElement('canvas');
    canvas.width = 1080; canvas.height = 1920;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;
    const palette = getComputedStyle(stage.closest('.recap-story'));
    const accent = palette.getPropertyValue('--recap-highlight').trim();
    const ink = palette.getPropertyValue('--recap-ink').trim();
    const muted = palette.getPropertyValue('--recap-muted').trim();
    const text = (value, y, size, color, weight = 500) => {
      ctx.font = `${weight} ${size}px 'Bricolage Grotesque', sans-serif`;
      ctx.fillStyle = color;
      const original = String(value || '');
      let characters = Array.from(original);
      while (ctx.measureText(characters.join('') + '…').width > 900 && characters.length) characters.pop();
      const line = characters.join('') + (characters.length === Array.from(original).length ? '' : '…');
      ctx.fillText(line, 90, y);
    };
    ctx.fillStyle = palette.getPropertyValue('--recap-frame').trim();
    ctx.fillRect(0, 0, 1080, 1920);
    ctx.fillStyle = accent; ctx.fillRect(0, 0, 1080, 24);
    ctx.save(); ctx.translate(792, 1460); ctx.rotate(.45);
    ctx.globalAlpha = .22; ctx.fillRect(0, 0, 42, 610); ctx.fillRect(92, -30, 42, 610); ctx.restore();
    text('SLASHER', 162, 44, accent, 800);
    text(titleCase(label(report.period)), 386, 50, accent, 650);
    text(page.title, 480, 59, ink, 800);
    exportRows(page.name).forEach(([value, detail], index) => {
      const y = 660 + index * 211;
      text(value, y, 60, ink, 720);
      text(detail, y + 68, 35, muted);
      ctx.fillStyle = palette.getPropertyValue('--recap-rule').trim();
      ctx.fillRect(90, y + 115, 900, 2);
    });
    const png = canvas.toDataURL('image/png');
    const image = element('img', 'recap-export-image');
    image.src = png; image.alt = page.title + ' · ' + titleCase(label(report.period));
    const card = element('section', 'recap-card recap-export-card');
    const actions = element('div', 'recap-export-actions');
    const button = (label, handler) => {
      const node = element('button', 'recap-action', label);
      node.type = 'button'; node.addEventListener('click', handler); return node;
    };
    const send = save => bridge.exportRecapImage(scope, png.slice(png.indexOf(',') + 1), save);
    const back = button('Voltar ao cartão', () => { preview = false; render(); exportButton.focus(); });
    actions.append(back, button('Salvar imagem', () => send(true)), button('Compartilhar', () => send(false)));
    card.append(image, actions);
    preview = true; footer.hidden = exportButton.hidden = true;
    stage.replaceChildren(card); stage.scrollTop = 0; back.focus();
  }
  function makeCards() {
    const annual = report.period.length === 4;
    const pages = [
      { name: 'overview', title: annual ? 'Seu ano em músicas' : 'Seu mês em músicas', content: card => {
        card.classList.toggle('is-year', annual);
        const image = cover(report.topTracks[0]);
        if (image) card.prepend(image);
        card.append(element('p', 'recap-period-display', annual ? report.period : titleCase(localized(report.period, monthOnly))));
        if (!report.closed) card.append(element('p', '', 'O que você ouviu até agora.'));
      } },
      { name: 'time', title: 'Tempo ouvido', content: card => {
        const [value, unit] = time(report.listenedMs);
        const timeRow = element('p', 'recap-time-value');
        timeRow.append(element('strong', '', value), element('span', '', unit));
        card.append(timeRow, element('p', '', formatted.format(amount(report.plays)) + (report.plays === 1 ? ' reprodução registrada' : ' reproduções registradas')));
      } },
    ];
    if (report.topTracks.length) pages.push({ name: 'tracks', title: 'Músicas mais ouvidas', content: card => {
      const image = cover(report.topTracks[0]);
      if (image) card.append(image);
      card.append(ranking(report.topTracks, false));
    } });
    if (report.topArtists.length) pages.push({ name: 'artists', title: 'Artistas mais ouvidos', content: card => {
      card.append(ranking(report.topArtists, true));
    } });
    if (annual && report.peakMonth && report.months.length) pages.push({ name: 'rhythm', title: 'Seu ritmo no ano', content: card => {
      const peak = report.months.find(month => month.key === report.peakMonth);
      if (peak) card.append(element('p', 'recap-peak-title', titleCase(localized(peak.key, monthOnly))),
        element('p', '', 'Mês mais ouvido · ' + timeText(peak.listenedMs)));
      card.append(chart(report.months, report.peakMonth));
    } });
    pages.push({ name: 'summary', title: 'Sua escuta em resumo', content: card => {
      const summary = element('dl', 'recap-summary');
      const line = (name, value) => {
        const row = element('div');
        row.append(element('dt', '', name), element('dd', '', value));
        summary.append(row);
      };
      line('Tempo ouvido', timeText(report.listenedMs));
      if (!report.detailsIncomplete) line('Faixas ouvidas', formatted.format(amount(report.trackCount)));
      if (report.topTracks.length) line('Música mais ouvida', report.topTracks[0].title);
      if (report.topArtists.length) line('Artista mais ouvido', report.topArtists[0].name);
      card.append(summary);
      if (report.detailsIncomplete) card.append(element('p', 'recap-detail-note', 'Algumas faixas do histórico estão sem identificação.'));
      if (typeof bridge.exportRecapImage === 'function') {
        const replay = element('button', 'recap-action', 'Rever retrospectiva');
        replay.type = 'button'; replay.addEventListener('click', () => { position = 0; render(); next.focus(); });
        card.append(replay);
      } else if (typeof bridge.shareListeningRecap === 'function') {
        const button = element('button', 'recap-action', 'Compartilhar resumo');
        button.id = 'recap-share'; button.type = 'button'; button.addEventListener('click', share); card.append(button);
      }
    } });
    return pages;
  }
  function render(direction = 1) {
    resetGesture();
    const page = cards[position];
    const card = element('article', 'recap-card recap-' + page.name);
    card.style.setProperty('--recap-entry', direction < 0 ? '-18px' : '18px');
    card.append(element('h3', '', page.title)); page.content(card);
    stage.replaceChildren(card); stage.scrollTop = 0;
    progress.replaceChildren(...cards.map((_, index) => element('span', index <= position ? 'visited' : '')));
    const announcement = (position + 1) + ' de ' + cards.length + ' · ' + page.title;
    progress.setAttribute('aria-valuemin', '0');
    progress.setAttribute('aria-valuemax', String(cards.length));
    progress.setAttribute('aria-valuenow', String(position + 1));
    progress.setAttribute('aria-valuetext', announcement);
    progress.hidden = footer.hidden = false;
    exportButton.hidden = typeof bridge.exportRecapImage !== 'function';
    $('#recap-announcement').textContent = announcement;
    if (!position && document.activeElement === previous) next.focus();
    previous.disabled = !position;
    next.firstChild.nodeValue = position === cards.length - 1 ? 'Concluir' : 'Próximo';
  }
  function advance(delta) {
    if (!cards.length || preview || dialog.hidden || position + delta < 0) return;
    if (position + delta === cards.length) { closeStory(); return; }
    if (stage.contains(document.activeElement)) next.focus();
    position += delta; render(delta);
  }
  function receive(event) {
    if (!transaction || event.scope !== transaction.scope || event.requestId !== transaction.requestId
        || event.period !== transaction.period) return;
    clearTimeout(timer); transaction = null;
    if (event.period && dialog.hidden) return;
    const data = event.data;
    if (event.error || !data) { showError(event.period, 'Não foi possível abrir a retrospectiva.'); return; }
    if (!event.period) {
      catalog = { months: (data.months || []).filter(key => periodPattern.test(key) && key.length === 7),
        years: (data.years || []).filter(key => periodPattern.test(key) && key.length === 4) };
      choices(); status.hidden = catalogRetry.hidden = true;
      return;
    }
    if (data.period !== event.period) { showError(event.period, 'O período retornado não está disponível.'); return; }
    if (!amount(data.listenedMs)) {
      showMessage('Nenhuma reprodução registrada', 'A retrospectiva aparece quando há escuta registrada para o período.');
      return;
    }
    report = { ...data, topTracks: (data.topTracks || []).slice(0, 5), topArtists: (data.topArtists || []).slice(0, 5),
      months: (data.months || []).filter(month => periodPattern.test(month.key) && month.key.length === 7).slice(0, 12) };
    cards = makeCards(); position = 0; preview = false; render();
    if (report.topTracks[0]?.trackKey && typeof bridge.startRecapAudio === 'function') {
      muted = false;
      audio.hidden = false;
      audio.setAttribute('aria-pressed', 'false');
      audio.setAttribute('aria-label', 'Silenciar trilha');
      bridge.startRecapAudio(scope, report.topTracks[0].trackKey);
    }
  }

  modeButtons.forEach(button => button.addEventListener('click', () => { kind = button.dataset.recapKind; choices(); }));
  launch.addEventListener('click', openStory);
  catalogRetry.addEventListener('click', () => request(''));
  $('#capsule-refresh').addEventListener('click', () => { if (!transaction) request(''); });
  $('#recap-close').addEventListener('click', closeStory);
  exportButton.addEventListener('click', previewImage);
  audio.addEventListener('click', () => {
    muted = !muted;
    audio.setAttribute('aria-pressed', String(muted));
    audio.setAttribute('aria-label', muted ? 'Ativar trilha' : 'Silenciar trilha');
    bridge.muteRecapAudio(muted);
  });
  new MutationObserver(() => {
    if (dialog.hidden) {
      resetGesture();
      audio.hidden = true;
      bridge?.endRecapAudio?.();
    }
  }).observe(dialog, { attributeFilter: ['hidden'] });
  previous.addEventListener('click', () => advance(-1));
  next.addEventListener('click', () => advance(1));
  // One compositor transform per displayed frame, even if the digitizer samples faster.
  // Keep vertical scrolling native (the stage has touch-action: pan-y).
  function paintDrag() {
    dragFrame = null;
    if (!touch || reducedMotion.matches) return;
    const { card, dx } = touch;
    const atEnd = dx > 0 ? position === 0 : position === cards.length - 1;
    const offset = (atEnd ? 18 : 94) * Math.tanh(dx / 128);
    card.style.transform = 'translate3d(' + offset + 'px,0,0)';
  }
  function resetGesture(springBack = false) {
    if (dragFrame !== null) cancelAnimationFrame(dragFrame);
    dragFrame = null;
    settle?.cancel();
    settle = null;
    if (!touch) return;
    const { card } = touch;
    touch = null;
    const from = card.style.transform;
    card.style.removeProperty('transform');
    if (springBack && from && !reducedMotion.matches && card.animate) {
      settle = card.animate([{ transform: from }, { transform: 'none' }],
        { duration: 190, easing: 'cubic-bezier(.18,.82,.22,1)' });
    }
  }
  stage.addEventListener('pointerdown', event => {
    const multiTouch = touch && touch.id !== event.pointerId;
    resetGesture();
    if (multiTouch || !cards.length || dialog.hidden || preview || event.button !== 0 ||
        event.target.closest('button, a, input, select, textarea')) return;
    touch = { id: event.pointerId, x: event.clientX, y: event.clientY,
      time: event.timeStamp, dx: 0, card: stage.firstElementChild };
  }, { passive: true });
  stage.addEventListener('pointermove', event => {
    if (touch?.id !== event.pointerId) return;
    const dx = event.clientX - touch.x;
    if (!touch.active) {
      const dy = event.clientY - touch.y;
      if (Math.max(Math.abs(dx), Math.abs(dy)) < 7) return;
      if (Math.abs(dx) <= 1.4 * Math.abs(dy)) { resetGesture(); return; }
      touch.active = true;
      // Capture only after a horizontal intent, leaving taps and page scroll alone.
      try { stage.setPointerCapture(event.pointerId); } catch (_) { /* Pointer already released. */ }
    }
    touch.dx = dx;
    if (!reducedMotion.matches && dragFrame === null) dragFrame = requestAnimationFrame(paintDrag);
  }, { passive: true });
  stage.addEventListener('pointerup', event => {
    if (touch?.id !== event.pointerId) return;
    const dx = event.clientX - touch.x, dy = event.clientY - touch.y;
    const distance = Math.abs(dx), elapsed = Math.max(1, event.timeStamp - touch.time);
    const swipe = distance >= 50 || (distance >= 28 && distance / elapsed >= .55);
    const delta = dx < 0 ? 1 : -1;
    const move = swipe && distance > 1.4 * Math.abs(dy)
      && position + delta >= 0 && position + delta < cards.length;
    resetGesture(!move);
    if (move) advance(delta);
  }, { passive: true });
  for (const type of ['pointercancel', 'lostpointercapture']) {
    stage.addEventListener(type, event => {
      // An implicit capture on a child ends when capture transfers to the stage.
      if (type === 'lostpointercapture' && event.target !== stage) return;
      if (event.pointerId === touch?.id) resetGesture(true);
    }, { passive: true });
  }
  reducedMotion.addEventListener?.('change', () => resetGesture());
  document.addEventListener('visibilitychange', () => { if (document.hidden) resetGesture(); });
  document.addEventListener('keydown', event => {
    if (dialog.hidden || !cards.length || preview) return;
    if (event.key === 'ArrowLeft' || event.key === 'ArrowRight') {
      event.preventDefault();
      if (event.key === 'ArrowLeft') advance(-1);
      else if (position < cards.length - 1) advance(1);
    }
  });
  window.addEventListener('slasher-capsule-open', syncCatalog);
  window.addEventListener('hashchange', () => { if ($('#music-capsule').hidden) closeStory(); else syncCatalog(); });
  const onNativeEvent = window.onNativeEvent;
  window.onNativeEvent = value => {
    onNativeEvent(value);
    let event;
    try { event = typeof value === 'string' ? JSON.parse(value) : value; } catch (_) { return; }
    if (event?.type === 'listeningRecap') receive(event);
    else if (event?.type === 'recapAudio' && ['unavailable', 'idle'].includes(event.status)) audio.hidden = true;
    else if (event?.type === 'account' && event.scopeChanged !== false) {
      closeStory(); clearTimeout(timer);
      transaction = catalog = report = null; scope = event.scope || ''; cards = [];
      stage.replaceChildren(); choices(); syncCatalog();
    } else if (event?.type === 'drive' && dialog.hidden && !$('#music-capsule').hidden && !transaction) request('');
  };
  syncCatalog();
})();
