/* Account scope and monthly listening capsules. All listening figures come from native state. */
(() => {
  'use strict';
  const $ = selector => document.querySelector(selector);
  const $$ = selector => [...document.querySelectorAll(selector)];
  const bridge = window.SlasherNative, ui = window.SlasherUI;
  const make = (tag, cls, text) => { const element = document.createElement(tag); if (cls) element.className = cls; if (text !== undefined) element.textContent = text; return element; };
  const clean = (value, length = 160) => String(value == null ? '' : value).slice(0, length);
  const positive = value => Number.isFinite(Number(value)) ? Math.max(0, Number(value)) : 0;
  const monthKey = value => typeof value === 'string' && /^\d{4}-(?:0[1-9]|1[0-2])$/.test(value);
  const minuteText = ms => { const minutes = positive(ms) / 60000; return minutes > 0 && minutes < .1 ? '<0,1' : minutes.toLocaleString('pt-BR', { maximumFractionDigits: minutes < 10 ? 1 : 0 }); };
  let account = { authenticated: false, user: null, legacyLibrary: false };
  let capsule = null, selectedMonth = '', lastCapsuleRead = 0;
  let monthScroll, latestDetail = '';
  const shortDate = new Intl.DateTimeFormat('pt-BR', { month: 'short' });
  const longDate = new Intl.DateTimeFormat('pt-BR', { month: 'long', year: 'numeric' });

  function nativeJson(method) {
    if (!bridge || typeof bridge[method] !== 'function') throw new Error('Abra o APK atualizado do Slasher para usar esta área.');
    const value = JSON.parse(bridge[method]());
    if (!value || typeof value !== 'object' || value.error && method !== 'getAccountState') throw new Error(value && value.error || 'Não foi possível atualizar esta área.');
    return value;
  }
  function action(method) {
    try { if (!bridge || typeof bridge[method] !== 'function') throw new Error('Esta ação está disponível no aplicativo Android Slasher.'); bridge[method](); return true; }
    catch (error) { showAccountStatus(error.message); return false; }
  }
  function avatar(container, user) {
    container.replaceChildren();
    const initial = clean(user && user.name).trim().slice(0, 1).toLocaleUpperCase('pt-BR');
    const preset = { 'preset:bolt': 'ϟ', 'preset:wave': '≈', 'preset:star': '✦', 'preset:headphones': '♫', 'preset:moon': '☾' }; // taste-skill-ignore: Existing user-selected avatar glyphs.
    const social = user?.avatar || '';
    container.textContent = preset[social] || initial || 'S';
    if (/^data:image\/jpeg;base64,[A-Za-z0-9+/]{4,32768}={0,2}$/.test(social)) {
      const image = make('img');
      image.alt = '';
      image.src = social;
      image.addEventListener('error', () => { container.textContent = initial || 'S'; }, { once: true });
      container.replaceChildren(image);
      return;
    }
    try {
      const url = new URL(user && user.picture || '');
      if (!/^https:\/\/slasher\.local\/artwork\/[a-f0-9]{64}$/.test(url.href)) return;
      const image = make('img'); image.alt = ''; image.referrerPolicy = 'no-referrer'; image.addEventListener('error', () => { container.textContent = initial || 'S'; }, { once: true }); image.src = url.href; container.replaceChildren(image);
    } catch (_) { /* The real user's initial is the fallback when no valid picture is available. */ }
  }
  function showAccountStatus(message) { $('#account-status').textContent = clean(message, 500); $('#account-status').hidden = !message; }
  function renderAccount() {
    const signed = Boolean(account.authenticated && account.user), user = signed ? account.user : null;
    $('#account-label').textContent = signed ? clean(user.name || 'Sua conta').split(' ')[0] : 'Entrar';
    $('#account-open').setAttribute('aria-label', signed ? 'Sua conta: ' + clean(user.name || user.email) : 'Entrar ou continuar como convidado');
    if (signed) avatar($('#account-face'), user);
    else { $('#account-face').replaceChildren(); const dot = make('span', 'account-guest-mark', 'S'); $('#account-face').append(dot); }
    $$('[data-account-scope]').forEach(element => { element.textContent = signed ? 'Espaço de ' + clean(user.name || 'sua conta').split(' ')[0] : 'Seu espaço de convidado'; });
    const identity = $('#account-identity'); identity.replaceChildren();
    if (signed) { const face = make('span', 'account-profile-face'); avatar(face, user); const body = make('div'); body.append(make('strong', '', clean(user.name || 'Sua conta'))); if (user.email) body.append(make('span', '', clean(user.email))); identity.append(face, body); }
    identity.hidden = !signed;
    $('#account-title').textContent = signed ? 'Sua conta' : 'Seu espaço no Slasher';
    $('#account-description').textContent = signed
      ? user.username
        ? 'Suas playlists, seu histórico e suas referências de mídia são sincronizados com este perfil.'
        : 'Migre sua conta para sincronizar sua biblioteca.'
      : account.legacyLibrary
        ? 'Sua biblioteca anterior está disponível neste aparelho. Exporte um backup em Ajustes antes de entrar na Conta Slasher para poder importá-lo no novo espaço.'
        : 'Entre com nome de usuário e senha para acessar sua biblioteca.';
    $('#account-sign-in').textContent = signed ? 'Gerenciar Conta Slasher' : 'Entrar na Conta Slasher';
    $('#account-guest').textContent = signed || account.legacyLibrary ? 'Voltar à biblioteca' : 'Continuar como convidado';
    showAccountStatus(account.error || '');
  }
  function readAccount() {
    try { account = nativeJson('getAccountState'); }
    catch (error) { account = { authenticated: false, user: null, error: error.message }; }
    renderAccount();
  }
  function openAccount() {
    readAccount();
    if (account.user?.username) {
      if (location.hash === '#perfil') window.dispatchEvent(new Event('slasher-profile-refresh'));
      else location.hash = 'perfil';
    } else ui.openModal('#account-modal');
  }
  $('#account-open').addEventListener('click', openAccount);
  $('#account-close').addEventListener('click', () => ui.closeModal('#account-modal'));
  $('#account-guest').addEventListener('click', () => ui.closeModal('#account-modal'));
  $('#account-sign-in').addEventListener('click', () => {
    if (action('openSlasherAccount')) ui.closeModal('#account-modal');
  });

  function titleFor(month) {
    return clean(month.title, 100) || longDate.format(new Date(month.key + '-15T12:00:00'));
  }
  function shortMonth(key) { return shortDate.format(new Date(key + '-15T12:00:00')).replace('.', ''); }
  function art(track) {
    const box = make('span', 'music-art capsule-art'); box.setAttribute('aria-hidden', 'true');
    const artwork = typeof track.artworkPath === 'string' && /^https:\/\/slasher\.local\/artwork\/[a-f0-9]{64}$/.test(track.artworkPath) ? track.artworkPath : '';
    const remote = typeof track.uri === 'string' && /^https:\/\/www\.youtube\.com\/watch\?v=[A-Za-z0-9_-]{11}$/.test(track.uri);
    const thumbnail = remote && typeof track.thumbnailPath === 'string' && /^https:\/\/slasher\.local\/thumbnail\/[A-Za-z0-9_-]{11}$/.test(track.thumbnailPath) && track.thumbnailPath.endsWith(track.uri.slice(-11)) ? track.thumbnailPath : '';
    const fallback = () => {
      box.replaceChildren();
      box.classList.add('is-fallback');
    };
    if (artwork || thumbnail) {
      const image = make('img');
      image.alt = '';
      image.loading = 'lazy';
      image.decoding = 'async';
      image.referrerPolicy = 'no-referrer';
      image.addEventListener('error', fallback, { once: true });
      image.src = artwork || thumbnail;
      box.append(image);
    } else fallback();
    return box;
  }
  function playSong(song) { window.dispatchEvent(new CustomEvent('slasher-play-capsule-track', { detail: song })); }
  function renderDetail(month) {
    // Native progress changes on every read. Only redraw if visible content changed.
    const today = new Date();
    const contents = JSON.stringify([month.key, month.title, month.closed, month.detailTruncated,
      month.listenedMs, month.topArtist, month.topSongs, today.toDateString()]);
    if (latestDetail === contents) return;
    const detail = $('#capsule-detail');
    detail.replaceChildren();
    const summary = make('section', 'capsule-summary'), heading = make('div', 'capsule-month-heading');
    heading.append(make('h3', '', titleFor(month)), make('span', 'meta', month.closed ? 'Cápsula fechada' : 'Em andamento')); summary.append(heading);
    const stats = make('div', 'capsule-stats'), time = make('div', 'capsule-time');
    time.append(make('span', 'capsule-stat-label', 'Tempo ouvido')); const value = make('p', 'capsule-time-value'); value.append(make('strong', 'num', minuteText(month.listenedMs)), make('span', '', 'min')); time.append(value); stats.append(time);
    const artist = make('div', 'capsule-artist'), top = month.detailTruncated ? { name: '' } : month.topArtist && typeof month.topArtist === 'object' ? month.topArtist : { name: typeof month.topArtist === 'string' ? month.topArtist : '' };
    artist.append(make('span', 'capsule-stat-label', 'Artista do mês'), make('strong', '', clean(top.name) || '—'));
    if (positive(top.listenedMs)) artist.append(make('span', 'meta num', minuteText(top.listenedMs) + ' min na sua companhia')); stats.append(artist); summary.append(stats);
    const thisKey = today.getFullYear() + '-' + String(today.getMonth() + 1).padStart(2, '0'); // taste-skill-ignore: ISO calendar month key.
    if (!month.closed && month.key === thisKey) {
      const days = new Date(today.getFullYear(), today.getMonth() + 1, 0).getDate(), day = today.getDate();
      const calendar = make('div', 'capsule-calendar'); calendar.append(make('span', 'meta', 'O mês segue tocando'), make('span', 'meta num', day + ' de ' + days + ' dias'));
      const bar = make('div', 'capsule-calendar-track'); bar.setAttribute('role', 'progressbar'); bar.setAttribute('aria-label', 'Dias decorridos neste mês'); bar.setAttribute('aria-valuemin', '0'); bar.setAttribute('aria-valuemax', String(days)); bar.setAttribute('aria-valuenow', String(day)); const fill = make('span'); fill.style.width = day / days * 100 + '%'; bar.append(fill); summary.append(calendar, bar);
    }
    detail.append(summary);
    const ranking = make('section', 'capsule-ranking'); ranking.append(make('h3', '', 'As músicas do seu mês'));
    const songs = !month.detailTruncated && Array.isArray(month.topSongs) ? month.topSongs.slice(0, 20) : [];
    if (!songs.length) {
      const empty = make('div', 'capsule-empty'), recorded = positive(month.listenedMs) > 0;
      const title = month.detailTruncated ? 'Seu tempo ouvido está preservado.' : recorded ? 'Seu tempo ouvido foi registrado.' : month.closed ? 'Nenhuma reprodução registrada neste mês.' : 'Você ainda não ouviu músicas neste mês.';
      const description = month.detailTruncated ? 'O limite de detalhes deste mês foi atingido. O ranking de músicas e artistas não está disponível.' : recorded ? 'Os detalhes das faixas deste mês não estão disponíveis.' : 'Ouça uma música para ela aparecer na sua cápsula.';
      empty.append(make('p', '', title), make('span', 'meta', description));
      if (!recorded && !month.detailTruncated) { const go = make('button', 'text-button', 'Encontrar uma música'); go.type = 'button'; go.addEventListener('click', () => window.dispatchEvent(new CustomEvent('slasher-open-music-tab', { detail: 'suggestions' }))); empty.append(go); }
      ranking.append(empty);
    }
    else {
      const list = make('ol', 'capsule-song-list');
      songs.forEach((song, index) => {
        const row = make('li', 'capsule-song'), rank = make('span', 'capsule-rank num', String(index + 1)), body = make('div', 'capsule-song-body');
        body.append(make('strong', '', clean(song.title, 300) || 'Música sem título'), make('span', 'meta', clean(song.artist) || 'Artista não informado'));
        const listened = make('span', 'capsule-song-time num', minuteText(song.listenedMs) + ' min');
        row.append(rank, art(song), body, listened);
        if (typeof song.uri === 'string' && (/^content:\/\//.test(song.uri) || /^https:\/\/www\.youtube\.com\/watch\?v=[A-Za-z0-9_-]{11}$/.test(song.uri))) { const play = make('button', 'icon-button capsule-song-play'); play.type = 'button'; play.setAttribute('aria-label', 'Ouvir ' + clean(song.title || 'música', 300)); const symbol = document.createElementNS('http://www.w3.org/2000/svg', 'svg'); symbol.setAttribute('viewBox', '0 0 24 24'); symbol.setAttribute('aria-hidden', 'true'); const path = document.createElementNS(symbol.namespaceURI, 'path'); path.setAttribute('d', 'M8 4 20 12 8 20z'); path.setAttribute('fill', 'currentColor'); path.setAttribute('stroke', 'none'); symbol.append(path); play.append(symbol); play.addEventListener('click', () => playSong(song)); row.append(play); }
        list.append(row);
      }); ranking.append(list);
    }
    detail.append(ranking);
    latestDetail = contents;
  }
  // Keep focus and the scroll position of the month strip between selections.
  $('#capsule-months').addEventListener('click', event => {
    const button = event.target.closest('.capsule-month[data-month]');
    if (!button || selectedMonth === button.dataset.month) return;
    const month = capsule?.months.find(item => item.key === button.dataset.month);
    if (!month) return;
    const strip = event.currentTarget;
    strip.querySelector('[aria-pressed="true"]')?.setAttribute('aria-pressed', 'false');
    button.setAttribute('aria-pressed', 'true');
    selectedMonth = month.key;
    renderDetail(month);
    cancelAnimationFrame(monthScroll);
    monthScroll = requestAnimationFrame(() => {
      if (!button.isConnected || $('#music-capsule').hidden) return;
      button.scrollIntoView({ inline: 'nearest', block: 'nearest',
        behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' });
    });
  });
  function renderCapsule(prior) {
    if (!capsule) return;
    const months = capsule.months, selected = months.find(month => month.key === selectedMonth) || months.find(month => month.key === capsule.currentMonth) || months[0];
    $('#capsule-content').hidden = !selected;
    if (!selected) { $('#capsule-status').textContent = 'Sua primeira cápsula aparece quando você começa a ouvir.'; $('#capsule-status').hidden = false; return; }
    selectedMonth = selected.key;
    // Keep DOM focus and horizontal scrolling stable across background refreshes.
    const sameStrip = prior?.months.length === months.length && months.every((month, index) => {
      const old = prior.months[index];
      return month.key === old.key && month.title === old.title && month.listenedMs === old.listenedMs;
    });
    if (!sameStrip) renderMonths(months);
    renderDetail(selected);
    if (!sameStrip || prior.currentMonth !== capsule.currentMonth) renderBars(months);
    $('#capsule-comparison-note').textContent = account.user && account.user.username
      ? 'O mês atual ainda está em andamento. O tempo inclui o histórico sincronizado neste perfil.'
      : 'O mês atual ainda está em andamento. O tempo reflete o que você ouviu neste aparelho.';
    const current = months.find(month => month.key === capsule.currentMonth);
    if (current) $('#home-capsule-caption').textContent = minuteText(current.listenedMs) + ' min em ' + shortMonth(current.key) + '.';
    $('#capsule-notifications').hidden = capsule.notificationsEnabled !== false || !bridge || typeof bridge.enableCapsuleNotifications !== 'function';
    $('#capsule-notification-status').textContent = capsule.notificationsEnabled ? 'Avisos da cápsula ativados neste aparelho.' : 'Receba um aviso para abrir a cápsula fechada.';
  }
  function renderMonths(months) {
    const longest = Math.max(...months.map(month => month.listenedMs));
    $('#capsule-months').replaceChildren(...months.map(month => {
      const button = make('button', 'capsule-month');
      button.type = 'button';
      button.dataset.month = month.key;
      button.setAttribute('aria-pressed', String(month.key === selectedMonth));
      button.setAttribute('aria-label', titleFor(month) + ', ' + minuteText(month.listenedMs) + ' min');
      const meter = make('span', 'capsule-month-meter');
      const fill = make('span');
      fill.style.width = (longest ? month.listenedMs / longest * 100 : 0) + '%';
      meter.append(fill);
      button.append(make('strong', '', shortMonth(month.key)), make('span', 'num', month.key.slice(0, 4)), meter);
      return button;
    }));
  }
  function renderBars(months) {
    const comparisons = months.slice(0, 6).reverse(), maximum = Math.max(0, ...comparisons.map(month => month.listenedMs));
    $('#capsule-bars').replaceChildren(...comparisons.map(month => { const row = make('div', 'capsule-bar-row' + (month.key === capsule.currentMonth ? ' is-current' : '')); row.append(make('span', 'capsule-bar-label', shortMonth(month.key) + ' ' + month.key.slice(0, 4))); const track = make('span', 'capsule-bar-track'), fill = make('span'); fill.style.width = maximum ? month.listenedMs / maximum * 100 + '%' : '0%'; track.append(fill); row.append(track, make('span', 'capsule-bar-value num', minuteText(month.listenedMs) + ' min')); return row; }));
  }
  function readCapsule(force = false) {
    if (typeof bridge?.getTimeCapsuleState !== 'function' && typeof bridge?.getAvailableMonths === 'function') return;
    if (!force && Date.now() - lastCapsuleRead < 3000) return;
    lastCapsuleRead = Date.now();
    try {
      const value = nativeJson('getTimeCapsuleState');
      if (!monthKey(value.currentMonth) || !Array.isArray(value.months)) throw new Error('Não foi possível abrir sua cápsula. Tente atualizar.');
      const seen = new Set(); const months = value.months.filter(month => month && monthKey(month.key) && !seen.has(month.key) && seen.add(month.key)).slice(0, 1200).map(month => ({ ...month, listenedMs: positive(month.listenedMs) })).sort((a, b) => b.key.localeCompare(a.key));
      const prior = capsule;
      capsule = { currentMonth: value.currentMonth, notificationsEnabled: value.notificationsEnabled, months };
      $('#capsule-status').hidden = true;
      renderCapsule(prior);
    } catch (error) { $('#capsule-status').textContent = clean(error.message, 500); $('#capsule-status').hidden = false; $('#capsule-content').hidden = !capsule; }
  }
  function openCapsule() { location.hash = 'musica?tab=capsule'; window.dispatchEvent(new CustomEvent('slasher-open-music-tab', { detail: 'capsule' })); }
  $$('[data-open-capsule]').forEach(element => element.addEventListener('click', openCapsule));
  $('#capsule-refresh').addEventListener('click', () => readCapsule(true));
  $('#capsule-notifications').addEventListener('click', () => { if (bridge && typeof bridge.enableCapsuleNotifications === 'function') { try { bridge.enableCapsuleNotifications(); } catch (_) { ui.toast('Não foi possível ativar os avisos. Tente novamente.'); } } });
  window.addEventListener('slasher-capsule-open', () => readCapsule(true));
  const previousEvent = window.onNativeEvent;
  window.onNativeEvent = event => {
    previousEvent(event); let value = event;
    if (typeof value === 'string') try { value = JSON.parse(value); } catch (_) { return; }
    if (!value || typeof value !== 'object') return;
    if (value.type === 'account') { if (value.scopeChanged !== false) { selectedMonth = ''; capsule = null; latestDetail = ''; $('#capsule-content').hidden = true; $('#home-capsule-caption').textContent = 'Seu mês em músicas.'; } readAccount(); if (typeof value.error === 'string' && value.error.trim()) { account.error = clean(value.error, 500); renderAccount(); } readCapsule(true); }
    else if (value.type === 'capsule') readCapsule(true);
    else if (value.type === 'music' && (!$('#music-capsule').hidden || location.hash.split('?')[0] === '#inicio')) readCapsule();
  };
  document.addEventListener('visibilitychange', () => { if (!document.hidden) { readAccount(); if (!$('#music-capsule').hidden) readCapsule(true); } });
  readAccount(); readCapsule(true);
})();
