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
  let account = { authenticated: false, configured: false, user: null }, accountBusy = false;
  let drive = null;
  let capsule = null, selectedMonth = '', lastCapsuleRead = 0;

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
    container.textContent = initial || 'S';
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
    if (signed) { const face = make('span', 'account-profile-face'); avatar(face, user); const body = make('div'); body.append(make('strong', '', clean(user.name || 'Sua conta')), make('span', '', clean(user.email))); identity.append(face, body); }
    identity.hidden = !signed;
    $('#account-title').textContent = signed ? 'Sua conta' : 'Seu espaço no Slasher';
    $('#account-description').textContent = signed ? 'Recupere suas playlists, seu histórico e seus links salvos pelo Google Drive.' : 'Entre com Google para recuperar sua biblioteca e seu histórico neste aparelho.';
    $('#account-sign-in').hidden = signed; $('#account-sign-out').hidden = !signed;
    $('#account-sign-in').disabled = accountBusy || !account.configured;
    $('#account-sign-out').disabled = accountBusy;
    $('#account-sign-in').textContent = accountBusy ? 'Conectando ao Google…' : 'Entrar com Google';
    $('#account-guest').textContent = signed ? 'Voltar à sua música' : 'Continuar como convidado';
    const driveButton = $('#account-drive');
    const canConnect = signed && typeof bridge?.connectDrive === 'function';
    const syncing = drive?.phase === 'syncing' || drive?.message === 'Conectando ao Google Drive…';
    driveButton.hidden = !canConnect;
    driveButton.disabled = syncing;
    driveButton.textContent = syncing ? 'Restaurando…' : drive?.driveConnected && drive?.phase !== 'auth_failed'
      ? 'Sincronizar agora' : 'Autorizar Google Drive';
    const progress = signed && (drive?.message || (syncing ? 'Recuperando sua biblioteca e seu histórico…'
      : drive?.phase === 'ready' ? 'Biblioteca e histórico sincronizados.' : ''));
    if (!accountBusy) showAccountStatus(account.error || progress || (!signed && !account.configured ? 'A entrada com Google ainda não está disponível nesta versão. Você pode continuar como convidado.' : ''));
  }
  function readAccount() {
    try { account = nativeJson('getAccountState'); }
    catch (error) { account = { authenticated: false, configured: false, user: null, error: error.message }; }
    readDrive();
  }
  function readDrive() {
    drive = null;
    if (account.authenticated) {
      try {
        const current = nativeJson('getDriveStatus');
        if (current.scope === account.scope) drive = current;
      } catch (_) { /* Google login is usable when Drive is unavailable. */ }
    }
    renderAccount();
  }
  function openAccount() { readAccount(); ui.openModal('#account-modal'); }
  $('#account-open').addEventListener('click', openAccount);
  if (bridge?.hasStagingAccount?.()) {
    const stagingAccount = $('#account-staging');
    stagingAccount.hidden = false;
    stagingAccount.addEventListener('click', () => {
      ui.closeModal('#account-modal');
      action('openStagingAccount');
    });
  }
  $('#account-drive').addEventListener('click', () => {
    const connected = drive?.driveConnected && drive.phase !== 'auth_failed';
    if (action(connected ? 'syncNow' : 'connectDrive')) {
      drive = { ...drive, phase: 'syncing', message: '' };
      renderAccount();
    }
  });
  $('#account-close').addEventListener('click', () => ui.closeModal('#account-modal'));
  $('#account-guest').addEventListener('click', () => ui.closeModal('#account-modal'));
  $('#account-sign-in').addEventListener('click', () => { if (!account.configured || accountBusy) return; accountBusy = true; renderAccount(); showAccountStatus('Escolha sua conta Google para continuar.'); if (!action('signInGoogle')) { accountBusy = false; renderAccount(); } });
  $('#account-sign-out').addEventListener('click', () => { if (accountBusy) return; accountBusy = true; renderAccount(); showAccountStatus('Saindo desta conta…'); if (!action('signOutGoogle')) { accountBusy = false; renderAccount(); } });

  function titleFor(month) {
    return clean(month.title, 100) || new Date(month.key + '-15T12:00:00').toLocaleDateString('pt-BR', { month: 'long', year: 'numeric' });
  }
  function shortMonth(key) { return new Date(key + '-15T12:00:00').toLocaleDateString('pt-BR', { month: 'short' }).replace('.', ''); }
  function art(track) {
    const box = make('span', 'music-art capsule-art'); box.setAttribute('aria-hidden', 'true');
    const artwork = typeof track.artworkPath === 'string' && /^https:\/\/slasher\.local\/artwork\/[a-f0-9]{64}$/.test(track.artworkPath) ? track.artworkPath : '';
    const remote = typeof track.uri === 'string' && /^https:\/\/www\.youtube\.com\/watch\?v=[A-Za-z0-9_-]{11}$/.test(track.uri);
    const thumbnail = remote && typeof track.thumbnailPath === 'string' && /^https:\/\/slasher\.local\/thumbnail\/[A-Za-z0-9_-]{11}$/.test(track.thumbnailPath) && track.thumbnailPath.endsWith(track.uri.slice(-11)) ? track.thumbnailPath : '';
    if (artwork || thumbnail) { const image = make('img'); image.alt = ''; image.loading = 'lazy'; image.referrerPolicy = 'no-referrer'; image.src = artwork || thumbnail; image.addEventListener('error', () => { box.textContent = 'S'; box.classList.add('is-fallback'); }, { once: true }); box.append(image); }
    else { box.textContent = 'S'; box.classList.add('is-fallback'); }
    return box;
  }
  function playSong(song) { window.dispatchEvent(new CustomEvent('slasher-play-capsule-track', { detail: song })); }
  function renderDetail(month) {
    const detail = $('#capsule-detail'); detail.replaceChildren();
    const summary = make('section', 'capsule-summary'), heading = make('div', 'capsule-month-heading');
    heading.append(make('h3', '', titleFor(month)), make('span', 'meta', month.closed ? 'Cápsula fechada' : 'Em andamento')); summary.append(heading);
    const stats = make('div', 'capsule-stats'), time = make('div', 'capsule-time');
    time.append(make('span', 'capsule-stat-label', 'Tempo ouvido')); const value = make('p', 'capsule-time-value'); value.append(make('strong', 'num', minuteText(month.listenedMs)), make('span', '', 'min')); time.append(value); stats.append(time);
    const artist = make('div', 'capsule-artist'), top = month.detailTruncated ? { name: '' } : month.topArtist && typeof month.topArtist === 'object' ? month.topArtist : { name: typeof month.topArtist === 'string' ? month.topArtist : '' };
    artist.append(make('span', 'capsule-stat-label', 'Artista do mês'), make('strong', '', clean(top.name) || '—'));
    if (positive(top.listenedMs)) artist.append(make('span', 'meta num', minuteText(top.listenedMs) + ' min na sua companhia')); stats.append(artist); summary.append(stats);
    // taste-skill-ignore: ISO calendar month key, not decorative index numbering.
    const today = new Date(), thisKey = today.getFullYear() + '-' + String(today.getMonth() + 1).padStart(2, '0');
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
      const title = month.detailTruncated ? 'Seu tempo ouvido está preservado.' : recorded ? 'Seu tempo ouvido foi registrado.' : month.closed ? 'Nenhuma reprodução registrada neste mês.' : 'Cada play começa a contar sua história.';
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
  }
  function renderCapsule() {
    if (!capsule) return;
    const months = capsule.months, selected = months.find(month => month.key === selectedMonth) || months.find(month => month.key === capsule.currentMonth) || months[0];
    $('#capsule-content').hidden = !selected;
    if (!selected) { $('#capsule-status').textContent = 'Sua primeira cápsula aparece quando você começa a ouvir.'; $('#capsule-status').hidden = false; return; }
    selectedMonth = selected.key;
    $('#capsule-months').replaceChildren(...months.map(month => { const button = make('button', 'capsule-month'); button.type = 'button'; button.setAttribute('aria-pressed', String(month.key === selectedMonth)); button.setAttribute('aria-label', titleFor(month)); button.append(make('strong', '', shortMonth(month.key)), make('span', 'num', month.key.slice(0, 4))); button.addEventListener('click', () => { selectedMonth = month.key; renderCapsule(); }); return button; }));
    renderDetail(selected);
    const comparisons = months.slice(0, 6).reverse(), maximum = Math.max(0, ...comparisons.map(month => month.listenedMs));
    $('#capsule-bars').replaceChildren(...comparisons.map(month => { const row = make('div', 'capsule-bar-row' + (month.key === capsule.currentMonth ? ' is-current' : '')); row.append(make('span', 'capsule-bar-label', shortMonth(month.key) + ' ' + month.key.slice(0, 4))); const track = make('span', 'capsule-bar-track'), fill = make('span'); fill.style.width = maximum ? month.listenedMs / maximum * 100 + '%' : '0%'; track.append(fill); row.append(track, make('span', 'capsule-bar-value num', minuteText(month.listenedMs) + ' min')); return row; }));
    $('#capsule-comparison-note').textContent = 'O mês atual ainda está em andamento. O tempo reflete o que você ouviu neste aparelho.';
    const current = months.find(month => month.key === capsule.currentMonth);
    if (current) $('#home-capsule-caption').textContent = minuteText(current.listenedMs) + ' min em ' + shortMonth(current.key) + '.';
    $('#capsule-notifications').hidden = capsule.notificationsEnabled !== false || !bridge || typeof bridge.enableCapsuleNotifications !== 'function';
    $('#capsule-notification-status').textContent = capsule.notificationsEnabled ? 'Avisos da cápsula ativados neste aparelho.' : 'Receba um aviso para abrir a cápsula fechada.';
  }
  function readCapsule(force = false) {
    if (!force && Date.now() - lastCapsuleRead < 3000) return;
    lastCapsuleRead = Date.now();
    try {
      const value = nativeJson('getTimeCapsuleState');
      if (!monthKey(value.currentMonth) || !Array.isArray(value.months)) throw new Error('Não foi possível abrir sua cápsula. Tente atualizar.');
      const seen = new Set(); const months = value.months.filter(month => month && monthKey(month.key) && !seen.has(month.key) && seen.add(month.key)).slice(0, 1200).map(month => ({ ...month, listenedMs: positive(month.listenedMs) })).sort((a, b) => b.key.localeCompare(a.key));
      capsule = { currentMonth: value.currentMonth, notificationsEnabled: value.notificationsEnabled, months }; $('#capsule-status').hidden = true; renderCapsule();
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
    if (value.type === 'account') { accountBusy = false; if (value.scopeChanged !== false) { selectedMonth = ''; capsule = null; $('#capsule-content').hidden = true; $('#home-capsule-caption').textContent = 'Seu mês em músicas.'; } readAccount(); if (typeof value.error === 'string' && value.error.trim()) { account.error = clean(value.error, 500); renderAccount(); } readCapsule(true); }
    else if (value.type === 'drive' && value.scope === account.scope) readDrive();
    else if (value.type === 'capsule') readCapsule(true);
    else if (value.type === 'music' && (!$('#music-capsule').hidden || location.hash.split('?')[0] === '#inicio')) readCapsule();
  };
  document.addEventListener('visibilitychange', () => { if (!document.hidden) { readAccount(); if (!$('#music-capsule').hidden) readCapsule(true); } });
  readAccount(); readCapsule(true);
})();
