/* Slasher UI. The native bridge is available only to this bundled document. */
(() => {
  'use strict';
  const $ = (s, root = document) => root.querySelector(s);
  const $$ = (s, root = document) => [...root.querySelectorAll(s)];
  const native = window.SlasherNative || null;
  const empty = { appVersion: '—', downloads: [], library: [], recoveryMedia: [], settings: { theme: 'dark', accent: '', wifiOnly: false, notifications: true, automaticLyrics: true, maxDownloads: 3 }, storage: { available: 0, total: 0 }, pendingUrl: null };
  let state = empty;
  let readerPreferences = { textScale: 1, expanded: false };
  let route = 'inicio';
  let renderedRoute;
  let scrollRestore;
  const routeScroll = new Map();
  const renderedRows = new WeakMap();
  let downloadFilter = 'all', downloadOffset = 0, downloadScope = '';
  let libraryFilter = 'all';
  let siteFilter = 'all';
  let videoFilter = 'discover';
  let resolving = false;
  let resolveTimer;
  let activeResolveUrl = null;
  let toastTimer;
  let deleteTarget;
  let priorFocus;
  let lastState = '';
  let searchSequence = 0;
  let searchTimer;
  let search = { query: '', requestId: '', status: 'idle', items: [], hasMore: false, error: '' };
  const statusNames = { queued: 'Na fila', running: 'Baixando', paused: 'Aguardando', converting: 'Convertendo MP3', merging: 'Unindo áudio e vídeo', exporting: 'Salvando arquivo', completed: 'Concluído', failed: 'Não concluído', canceled: 'Cancelado' };
  const active = d => ['queued', 'running', 'paused', 'converting', 'merging', 'exporting'].includes(d.status);
  const activeCount = () => Number.isFinite(Number(state.activeDownloadsTotal)) ? Math.max(0,Number(state.activeDownloadsTotal)) : state.downloads.filter(active).length;
  const plural = (n, noun, many = noun + 's') => `${n.toLocaleString('pt-BR')} ${n === 1 ? noun : many}`;
  const mediaExtensions = { 'audio/mpeg': 'mp3', 'video/mp4': 'mp4', 'video/webm': 'webm',
    'video/x-matroska': 'mkv', 'video/quicktime': 'mov', 'video/3gpp': '3gp' };
  const sites = [
    { name: 'YouTube', url: 'https://m.youtube.com', category: 'video', support: 'service', detail: 'Vídeos e músicas públicos', monogram: 'yt' },
    { name: 'SoundCloud', url: 'https://soundcloud.com', category: 'audio', support: 'service', detail: 'Faixas e artistas independentes', monogram: 'sc' },
    { name: 'Bandcamp', url: 'https://bandcamp.com', category: 'audio', support: 'service', detail: 'Música direto de quem cria', monogram: 'bc' },
    { name: 'PeerTube', url: 'https://framatube.org', category: 'video', support: 'service', detail: 'Vídeos de comunidades federadas', monogram: 'pt' },
    { name: 'media.ccc.de', url: 'https://media.ccc.de', category: 'video', support: 'service', detail: 'Palestras, tecnologia e cultura', monogram: 'ccc' },
    { name: 'Internet Archive', url: 'https://archive.org', category: 'video', support: 'page', detail: 'Acervos com mídia pública incorporada', monogram: 'ia' },
    { name: 'Vimeo', url: 'https://vimeo.com', category: 'video', support: 'browser', detail: 'Explore no navegador', monogram: 'v' },
    { name: 'TikTok', url: 'https://www.tiktok.com', category: 'video', support: 'browser', detail: 'Explore no navegador', monogram: 'tt' },
    { name: 'Instagram', url: 'https://www.instagram.com', category: 'video', support: 'browser', detail: 'Explore no navegador', monogram: 'ig' },
    { name: 'Facebook', url: 'https://www.facebook.com', category: 'video', support: 'browser', detail: 'Explore no navegador', monogram: 'fb' }
  ];
  const searchUrls = {
    youtube: query => 'https://www.youtube.com/results?search_query=' + encodeURIComponent(query),
    soundcloud: query => 'https://soundcloud.com/search?q=' + encodeURIComponent(query),
    bandcamp: query => 'https://bandcamp.com/search?q=' + encodeURIComponent(query)
  };
  const icons = {
    yt: '<svg viewBox="0 0 24 24"><rect x="2" y="5" width="20" height="14" rx="5"/><path d="M10 9l5 3-5 3z" fill="currentColor"/></svg>',
    sc: '<svg viewBox="0 0 24 24"><path d="M2 12v3m3-6v9m3-12v12m3 0V6a6 6 0 0 1 7 6h1a3 3 0 1 1 0 6z"/></svg>',
    bc: '<svg viewBox="0 0 24 24"><path d="M2 18 9 6h13l-7 12z"/></svg>',
    pt: '<svg viewBox="0 0 24 24"><path d="M4 2v20l9-5V7zm0 10 9-5 8 5-8 5z"/></svg>',
    ccc: '<svg viewBox="0 0 24 24"><rect x="4" y="5" width="16" height="12" rx="2"/><path d="M10 9l-2 2 2 2m4-4 2 2-2 2M8 21h8"/></svg>',
    ia: '<svg viewBox="0 0 24 24"><path d="M2 8h20L12 3zM5 11v6m5-6v6m4-6v6m5-6v6M3 20h18"/></svg>',
    v: '<svg viewBox="0 0 24 24"><rect x="2" y="5" width="14" height="14" rx="4"/><path d="m16 10 6-3v10l-6-3"/></svg>',
    tt: '<svg viewBox="0 0 24 24"><path d="M14 17V3q2 5 6 5"/><circle cx="9.5" cy="16.5" r="4.5"/></svg>',
    ig: '<svg viewBox="0 0 24 24"><rect x="3" y="3" width="18" height="18" rx="6"/><circle cx="12" cy="12" r="4"/><path d="M17 7h.2"/></svg>',
    fb: '<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="10"/><path d="M16 6h-1q-3 0-3 3v12M9 12h6"/></svg>',
    slate: '<g transform="rotate(-7 72 58)"><rect x="29" y="39" width="86" height="57" rx="9" fill="var(--surface)"/><path d="M30 53h84M48 40l-9 13m30-13-9 13m30-13-9 13m30-13-9 13"/><g transform="rotate(-13 29 39)"><path d="M29 39V28q0-4 5-4h76q5 0 5 4v11z" fill="var(--surface)"/><path d="M40 24l10 15m11-15 10 15m11-15 10 15m11-15 10 15"/></g><path d="M65 64v21l18-10.5z" fill="var(--accent)" stroke="var(--accent)"/></g>',
    tray: '<g transform="rotate(6 72 56)"><path d="M40 60L23 79v12q0 7 8 7h82q8 0 8-7V79l-17-19z" fill="var(--surface)"/><path d="M23 79h32l5 8h24l5-8h32M55 29h34" /><path d="M72 10v58M54 50l18 18 18-18" stroke="var(--accent)" stroke-width="6"/></g>',
    folders: '<g transform="rotate(-7 72 58)"><path d="M27 83V28q0-6 6-6h24l12 11h38q9 0 9 8v42z" fill="var(--surface)"/><path d="M40 66V21h52v46z" fill="var(--ground)" transform="rotate(18 66 45)"/><circle cx="83" cy="43" r="26" stroke="var(--accent)" fill="var(--accent)"/><circle cx="83" cy="43" r="9" fill="var(--surface)" stroke="none"/><rect x="27" y="46" width="90" height="50" rx="8" fill="var(--surface)"/><path d="M39 59h20"/></g>',
    video: '<svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="4" width="18" height="16" rx="2"/><path d="m10 9 5 3-5 3z"/></svg>',
    audio: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 17V5l11-2v12M9 7l11-2"/><ellipse cx="6" cy="18" rx="3" ry="3"/><ellipse cx="17" cy="16" rx="3" ry="3"/></svg>',
    file: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 3h9l5 5v13H5zM14 3v6h5"/></svg>',
    play: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m8 4 12 8-12 8z"/></svg>',
    share: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 15V2m-5 5 5-5 5 5M5 12v9h14v-9"/></svg>',
    remove: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 7h16M9 7V3h6v4M6 7l1 14h10l1-14M10 11v6m4-6v6"/></svg>',
    down: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3v12m-5-5 5 5 5-5M4 17v4h16v-4"/></svg>'
  };

  function node(tag, cls, text) {
    const el = document.createElement(tag);
    if (cls) el.className = cls;
    if (text !== undefined) el.textContent = text;
    return el;
  }
  function icon(name, cls = '') {
    const el = node('span', cls);
    // Only the hard-coded, original icon strings above reach this sink.
    el.innerHTML = icons[name] || icons.file;
    return el;
  }
  function button(label, callback, cls = 'text-button', iconName) {
    const el = node('button', cls, iconName ? undefined : label);
    el.type = 'button';
    if (iconName) {
      el.setAttribute('aria-label', label);
      el.title = label;
      el.append(icon(iconName));
    }
    el.addEventListener('click', callback);
    return el;
  }
  function bytes(value) {
    const n = Math.max(0, Number(value) || 0);
    if (n < 1024) return `${Math.round(n)} B`;
    const units = ['KB', 'MB', 'GB', 'TB'];
    let x = n / 1024, i = 0;
    while (x >= 1024 && i < units.length - 1) { x /= 1024; i++; }
    return `${x.toLocaleString('pt-BR', { maximumFractionDigits: x < 10 ? 1 : 0 })} ${units[i]}`;
  }
  function mediaKind(file) {
    if ((file.mime || '').startsWith('audio/')) return 'audio';
    if ((file.mime || '').startsWith('video/')) return 'video';
    if (/\.(mp3|m4a|aac|wav|ogg|flac|opus)$/i.test(file.title || '')) return 'audio';
    return 'video';
  }
  function validUrl(raw) {
    try {
      const url = new URL(raw.trim());
      return /^(https?:)$/.test(url.protocol) && Boolean(url.hostname) && !url.username && !url.password && !/\s/.test(raw.trim());
    } catch (_) { return false; }
  }
  function toast(message) {
    clearTimeout(toastTimer);
    const toastView = $('#toast');
    if (!toastView.hidden && toastView.getAnimations) {
      toastView.getAnimations().forEach(animation => { animation.currentTime = 0; });
    }
    toastView.textContent = message;
    $('#toast').hidden = false;
    toastTimer = setTimeout(() => { $('#toast').hidden = true; }, 5500);
  }
  function invoke(method, ...args) {
    if (!native || typeof native[method] !== 'function') {
      toast('Esta ação está disponível no aplicativo Android Slasher.');
      return null;
    }
    try { return native[method](...args); }
    catch (_) { toast('Não foi possível concluir a ação. Tente novamente.'); return null; }
  }
  function readState(force = false) {
    try {
      const raw = native ? native.getState() : (localStorage.getItem('slasher-preview-settings') || '{}');
      if (!raw || (!force && raw === lastState)) return;
      const next = JSON.parse(raw);
      if (next.error) throw new Error(next.error);
      lastState = raw;
      const mediaChanged = native && route === 'musica' && next.accountScope === state.accountScope
        && JSON.stringify(next.library) !== JSON.stringify(state.library);
      if (native) {
        state = { ...empty, ...next, downloads: Array.isArray(next.downloads) ? next.downloads : [], library: Array.isArray(next.library) ? next.library : [], recoveryMedia: Array.isArray(next.recoveryMedia) ? next.recoveryMedia : [], settings: { ...empty.settings, ...next.settings }, storage: { ...empty.storage, ...next.storage } };
      } else state = { ...empty, settings: { ...empty.settings, ...next } };
      readerPreferences = native ? (state.lyricsReader || { textScale: 1, expanded: false }) : JSON.parse(localStorage.getItem('slasher-preview-reader') || '{}');
      render();
      if (mediaChanged) window.dispatchEvent(new Event('slasher-media-changed'));
      if (state.pendingUrl && $('#media-url').value !== state.pendingUrl) consumeUrl(state.pendingUrl);
    } catch (_) { if (force) toast('Não foi possível atualizar a biblioteca.'); }
  }
  function applyTheme() {
    const mode = state.settings.theme;
    const systemDark = state.systemDark ?? matchMedia('(prefers-color-scheme: dark)').matches;
    const dark = mode !== 'light' && (mode !== 'system' || systemDark);
    const root = document.documentElement;
    root.dataset.theme = dark ? 'dark' : 'light';
    root.dataset.transparency = state.settings.reducedTransparency ? 'reduced' : 'standard';
    const accent = validAccent(state.settings.accent);
    if (accent) root.style.setProperty('--accent', accessibleAccent(accent, dark));
    else root.style.removeProperty('--accent');
    const tint = validAccent(state.settings.background);
    const base = dark ? 8 : 246;
    const color = (tint || (dark ? '#080808' : '#f6f6f6')).slice(1).match(/../g).map(c => parseInt(c, 16));
    const ground = '#' + color.map(c => Math.round((3 * c + 17 * base) / 20).toString(16).padStart(2, '0')).join('');
    root.style.setProperty('--ground', ground);
    $('meta[name="theme-color"]').content = ground;
  }
  function validAccent(value) {
    return typeof value === 'string' && /^#[0-9a-f]{6}$/i.test(value) ? value.toLowerCase() : '';
  }
  function accessibleAccent(accent, dark) {
    const rgb = accent.slice(1).match(/../g).map(channel => parseInt(channel, 16));
    const limit = dark ? 0.39 : 0.14;
    const target = dark ? 255 : 0;
    let result = rgb;
    for (let step = 0; step <= 20; step++) {
      result = rgb.map(channel => Math.round(channel + (target - channel) * step / 20));
      const lightness = result.map(channel => {
        const value = channel / 255;
        return value <= .04045 ? value / 12.92 : ((value + .055) / 1.055) ** 2.4;
      });
      const luminance = .2126 * lightness[0] + .7152 * lightness[1] + .0722 * lightness[2];
      if (dark ? luminance >= limit : luminance <= limit) break;
    }
    return '#' + result.map(channel => channel.toString(16).padStart(2, '0')).join('');
  }
  function emptyState(title, description, actionText, action, compact = false) {
    const root = node('div', 'empty-state' + (compact ? ' compact' : ''));
    const text = node('div');
    text.append(node('h3', '', title), node('p', '', description));
    root.append(text);
    if (actionText) root.append(button(actionText, action));
    return root;
  }
  function illustrateEmpty(root, kind) {
    const art = node('span', 'empty-art');
    art.setAttribute('aria-hidden', 'true');
    art.innerHTML = '<svg viewBox="0 0 144 112">' + icons[kind] + '</svg>';
    root.prepend(art);
    return root;
  }
  function updateRows(root, items, createRow, createEmpty) {
    if (!items.length) {
      renderedRows.delete(root);
      const empty = createEmpty();
      const kind = { 'downloads-list':'tray', 'library-list':'folders', 'videos-list':'slate' }[root.id];
      if (kind) illustrateEmpty(empty, kind);
      if (root.childElementCount !== 1 || !root.firstElementChild.isEqualNode(empty))
        root.replaceChildren(empty);
      return;
    }
    const previous = renderedRows.get(root) || new Map();
    const next = new Map();
    let cursor = root.firstElementChild;
    for (const item of items) {
      const key = (state.accountScope || 'guest') + ':' + (item.id || item.uri);
      const signature = JSON.stringify(item);
      const saved = previous.get(key);
      const row = saved?.signature === signature && !next.has(key) ? saved.node : createRow(item);
      next.set(key, { signature, node: row });
      if (row !== cursor) root.insertBefore(row, cursor);
      cursor = row.nextElementSibling;
    }
    while (cursor) {
      const row = cursor;
      cursor = row.nextElementSibling;
      row.remove();
    }
    renderedRows.set(root, next);
  }
  function mediaRow(file, allowShare = true) {
    const row = node('article', 'media-row');
    if (typeof file.artworkPath === 'string' && /^https:\/\/slasher\.local\/artwork\/[a-f0-9]{64}$/.test(file.artworkPath)) { const art = node('span', 'file-art'), image = node('img'); image.alt = ''; image.loading = 'lazy'; image.referrerPolicy = 'no-referrer'; image.src = file.artworkPath; image.addEventListener('error', () => art.replaceChildren(icon(mediaKind(file))), { once: true }); art.append(image); row.append(art); }
    else row.append(icon(mediaKind(file), 'file-icon'));
    const body = node('div', 'file-body');
    const title = node('span', 'file-title', file.title || 'Arquivo sem título');
    title.title = file.title || 'Arquivo sem título';
    const meta = node('div', 'file-meta');
    meta.append(node('span', '', mediaKind(file) === 'audio' ? 'Áudio' : 'Vídeo'), node('span', '', '·'),
      node('span', file.missing ? '' : 'num', file.missing ? 'Arquivo fora do aparelho' : bytes(file.size)));
    body.append(title, meta);
    const actions = node('div', 'file-actions');
    if (file.missing) {
      const link = String(file.sourcePage || '');
      actions.append(validUrl(link) ? button('Usar link salvo', () => consumeUrl(link), 'row-action')
        : button('Localizar arquivo', () => invoke('importFile'), 'row-action'));
      row.append(body, actions);
      return row;
    }
    actions.append(button(`Reproduzir ${file.title || 'arquivo'}`, () => invoke('open', file.uri), 'icon-button', 'play'));
    if (allowShare) actions.append(button(`Compartilhar ${file.title || 'arquivo'}`, () => invoke('share', file.uri), 'icon-button', 'share'));
    if (Object.hasOwn(mediaExtensions, file.mime)) actions.append(button(`Salvar cópia de ${file.title || 'arquivo'}`, () => { invoke('exportCopy', file.uri); toast('Salvando uma cópia na pasta escolhida.'); }, 'icon-button', 'down'));
    body.classList.add('play-file');
    const open = node('button','open-file');
    open.type = 'button';
    open.setAttribute('aria-label', 'Abrir ' + title.textContent);
    open.append(title);
    open.addEventListener('click', () => invoke('open', file.uri));
    body.prepend(open);
    row.append(body, node('span', 'file-size num', bytes(file.size)), actions);
    return row;
  }
  function downloadRow(file, compact = false) {
    const row = node('article', 'media-row'); row.dataset.downloadId=String(file.id);
    row.append(icon(mediaKind(file), 'file-icon'));
    const body = node('div', 'file-body');
    body.append(node('span', 'file-title', file.title || 'Download sem título'));
    const meta = node('div', 'file-meta');
    meta.append(node('span', 'download-status ' + (file.status === 'failed' ? 'failed' : ''), statusNames[file.status] || 'Aguardando'));
    const total = Number(file.total) || 0, got = Number(file.downloaded) || 0;
    const preparing = ['converting', 'merging', 'exporting'].includes(file.status);
    const preparationProgress = file.status === 'exporting' ? file.exportProgress : file.status === 'merging' && file.mergeProgress != null ? file.mergeProgress : file.conversionProgress;
    if (preparing) meta.append(node('span', 'num', `${Math.min(100, Math.max(0, Number(preparationProgress) || 0))}%`));
    else if (file.status === 'completed' && Number(file.outputSize) > 0) meta.append(node('span', '', '·'), node('span', 'num', bytes(file.outputSize)));
    else if (total > 0 || got > 0) meta.append(node('span', '', '·'), node('span', 'num', total > 0 ? `${bytes(got)} de ${bytes(total)}` : bytes(got)));
    body.append(meta);
    if ((file.status === 'running' && total > 0) || preparing) {
      const p = preparing ? Math.min(100, Math.max(0, Number(preparationProgress) || 0)) : Math.min(100, Math.max(0, got / total * 100));
      const track = node('div', 'progress-track');
      track.setAttribute('role', 'progressbar'); track.setAttribute('aria-label', file.status === 'exporting' ? 'Progresso do salvamento' : file.status === 'merging' ? 'Progresso da preparação MP4' : file.status === 'converting' ? 'Progresso da conversão MP3' : 'Progresso do download'); track.setAttribute('aria-valuemin', '0'); track.setAttribute('aria-valuemax', '100'); track.setAttribute('aria-valuenow', String(Math.round(p)));
      const fill = node('span'); fill.style.width = `${p}%`; track.append(fill); body.append(track);
    }
    if(file.status==='running'&&Number(file.rateBytesPerSecond)>0){const eta=Number(file.etaSeconds);body.append(node('span','transfer-metrics',bytes(Number(file.rateBytesPerSecond))+'/s'+(file.etaSeconds!=null&&Number.isFinite(eta)?` · ${Math.max(0,Math.ceil(eta))} s restantes`:'')));}
    if (file.reason && file.status !== 'completed') body.append(node('span', 'download-reason', file.reason));
    const actions = node('div', 'file-actions');
    const control=(label,action)=>{const b=button(label,()=>downloadControl(file,action),'row-action');b.dataset.downloadAction=action;return b;};
    if(['queued','running'].includes(file.status)&&file.downloadEngine!=='android')actions.append(control('Pausar','pause'));
    if(file.status==='paused'){if(file.downloadEngine!=='android')actions.append(control('Retomar','resume'));actions.append(control('Reiniciar do início','restart'));}
    if (file.status === 'exporting' && file.exportFailed) { actions.append(button('Escolher pasta', () => invoke('chooseOutputFolder'), 'row-action'), button('Salvar novamente', () => { invoke('retryExport', String(file.id)); readState(true); }, 'row-action')); }
    else if (active(file)) actions.append(button('Cancelar', () => { invoke('cancelDownload', String(file.id)); readState(true); }, 'row-action'));
    else if (['failed', 'canceled'].includes(file.status)) actions.append(button('Tentar de novo', () => { invoke('retryDownload', String(file.id)); readState(true); }, 'row-action'));
    else if (file.status === 'completed' && file.uri) actions.append(button(`Reproduzir ${file.title}`, () => invoke('open', file.uri), 'icon-button', 'play'));
    if (!compact) actions.append(button(`Remover ${file.title || 'download'}`, () => confirmRemove(file), 'icon-button', 'remove'));
    row.append(body, actions);
    return row;
  }
  function renderHome() {
    const recent = [...state.library].sort((a, b) => (Number(b.addedAt) || 0) - (Number(a.addedAt) || 0)).slice(0, 3);
    updateRows($('#recent-list'), recent, mediaRow, () =>
      emptyState('Nenhum arquivo recente', 'Comece com um arquivo do aparelho.', 'Adicionar', () => invoke('importFile')));
    const tasks = (Array.isArray(state.activeDownloads)?state.activeDownloads:state.downloads.filter(active)).slice(0,2);
    updateRows($('#home-queue'), tasks, file => downloadRow(file, true), () =>
      emptyState('Nenhum download em andamento', '', null, null, true));
    $('.home-queue-section').hidden = tasks.length === 0;
    $('#library-total').textContent = plural(state.library.length, 'arquivo');
    $('#active-total').textContent = plural(activeCount(), 'download');
    const total = Number(state.storage.total) || 0, available = Number(state.storage.available) || 0;
    $('#storage-free').textContent = total > 0 ? bytes(available) : '—';
    $('#storage-free').classList.toggle('is-unknown', total <= 0);
    $('#storage-detail').textContent = total > 0 ? `${bytes(total - available)} usados de ${bytes(total)}` : 'Armazenamento disponível no app Android';
    const used = total > 0 ? Math.max(0, Math.min(100, (total - available) / total * 100)) : 0;
    $('#storage-fill').style.width = `${used}%`;
    $('.storage-track').setAttribute('aria-valuenow', String(Math.round(used)));
  }
  function siteButton(site, compact = false) {
    const inAppSearch = compact && site.name === 'YouTube';
    const element = button('', () => {
      if (inAppSearch) { location.hash = 'busca'; setTimeout(() => $('#search-query').focus(), 40); }
      else invoke('openBrowser', site.url);
    }, compact ? 'quick-site' : 'site-row');
    const mark = icon(site.monogram, 'site-monogram');
    mark.setAttribute('aria-hidden', 'true');
    const text = node('span', 'site-copy');
    text.append(node('strong', '', site.name));
    if (!compact) {
      text.append(node('span', 'site-detail', site.detail));
      text.append(node('span', 'site-support', site.support === 'service' ? 'Consultar formatos' : site.support === 'page' ? 'Mídia incorporada, quando disponível' : 'Navegação; formatos não garantidos'));
    }
    const arrow = node('span', 'site-arrow', inAppSearch ? '→' : '↗');
    arrow.setAttribute('aria-hidden', 'true');
    element.append(mark, text, arrow);
    element.setAttribute('aria-label', inAppSearch ? 'Pesquisar no YouTube' : 'Abrir ' + site.name + ' no navegador');
    return element;
  }
  function renderSites() {
    const query = $('#site-search').value.trim().toLocaleLowerCase('pt-BR');
    const filtered = sites.filter(site => (!query || (site.name + ' ' + site.detail).toLocaleLowerCase('pt-BR').includes(query)) && (siteFilter === 'all' || (siteFilter === 'browser' ? site.support === 'browser' : site.category === siteFilter)));
    $('#sites-count').textContent = plural(filtered.length, 'site');
    $('#site-directory').replaceChildren(...(filtered.length ? filtered.map(site => siteButton(site)) : [emptyState('Nenhum site encontrado', 'Tente outro nome ou escolha outra categoria.', 'Limpar busca', () => { $('#site-search').value = ''; siteFilter = 'all'; renderSites(); })]));
    $$('[data-site-filter]').forEach(button => button.setAttribute('aria-pressed', String(button.dataset.siteFilter === siteFilter)));
  }
  function downloadControl(file,action){if(native&&typeof native.downloadCommand==='function'){try{const result=JSON.parse(native.downloadCommand(state.accountScope||'guest',String(file.id),action)||'{}');if(!result.ok)toast(result.error||'Não foi possível atualizar o download.');}catch(_){toast('Não foi possível atualizar o download.');}}else if(action==='restart')invoke('retryDownload',String(file.id));else toast('Atualize o aplicativo para usar este controle.');readState(true);}
  function renderDownloads() {
    const scope=state.accountScope||'guest';if(scope!==downloadScope){downloadScope=scope;downloadOffset=0;}
    let page=null;if(native&&typeof native.getDownloadPage==='function')try{const response=JSON.parse(native.getDownloadPage(scope,downloadFilter,downloadOffset,200)||'{}');if(response.ok!==false&&response.scope===scope){page=response;if(page.total>0&&downloadOffset>=page.total){downloadOffset=Math.floor((page.total-1)/200)*200;page=JSON.parse(native.getDownloadPage(scope,downloadFilter,downloadOffset,200)||'{}');}}else page={items:[],total:0,error:response.error||'A conta mudou. Atualize a lista.'};}catch(_){page={items:[],total:0,error:'Não foi possível carregar os downloads.'};}
    const all = [...(page?Array.isArray(page.items)?page.items:[]:state.downloads)].sort((a, b) => (Number(b.createdAt) || 0) - (Number(a.createdAt) || 0));
    const files = all.filter(f => downloadFilter === 'all' || (downloadFilter === 'active' && active(f)) || (downloadFilter === 'completed' && f.status === 'completed') || (downloadFilter === 'failed' && ['failed', 'canceled'].includes(f.status)));
    $('#downloads-count').textContent = plural(page?Number(page.total)||0:files.length, 'download');
    const total=page?Number(page.total)||0:files.length;$('#downloads-paging').hidden=!page||total<=200;$('#downloads-previous-page').disabled=downloadOffset<=0;$('#downloads-next-page').disabled=downloadOffset+files.length>=total;$('#downloads-page-range').textContent=total?`${(downloadOffset+1).toLocaleString('pt-BR')}–${(downloadOffset+files.length).toLocaleString('pt-BR')} de ${total.toLocaleString('pt-BR')}`:'0 downloads';
    $('#downloads-subtitle').textContent = all.length ? `${plural(activeCount(), 'arquivo')} na fila ou em andamento.` : 'Acompanhe seus arquivos por aqui.';
    updateRows($('#downloads-list'), page?.error ? [] : files, downloadRow, () => page?.error
      ? emptyState('Não foi possível carregar', page.error, 'Tentar novamente', () => readState(true))
      : emptyState(downloadFilter === 'all' ? 'Nenhum download ainda' : 'Nenhum download nesta lista',
        'Cole um link para escolher o formato e salvar o arquivo.', 'Adicionar link', newLink));
  $$('[data-download-filter]').forEach(b => b.setAttribute('aria-pressed', String(b.dataset.downloadFilter === downloadFilter)));
  }
  function renderLibrary() {
    $('#library-audio-total').textContent = state.library.filter(file => mediaKind(file) === 'audio').length.toLocaleString('pt-BR');
    $('#library-video-total').textContent = state.library.filter(file => mediaKind(file) === 'video').length.toLocaleString('pt-BR');
    const query = $('#library-search').value.trim().toLocaleLowerCase('pt-BR');
    const sort = $('#library-sort').value;
    const collection = [...state.library, ...state.recoveryMedia];
    const files = collection.filter(f => (libraryFilter === 'all' || mediaKind(f) === libraryFilter) && (!query || (f.title || '').toLocaleLowerCase('pt-BR').includes(query))).sort((a, b) => sort === 'name' ? (a.title || '').localeCompare(b.title || '', 'pt-BR') : sort === 'size' ? (Number(b.size) || 0) - (Number(a.size) || 0) : (Number(b.addedAt) || 0) - (Number(a.addedAt) || 0));
    $('#library-subtitle').textContent = collection.length ? `${plural(files.length, 'arquivo')} ${query || libraryFilter !== 'all' ? 'nesta seleção' : 'na sua biblioteca'}.` : 'Vídeos e áudios, sempre por perto.';
    updateRows($('#library-list'), files, mediaRow, () => emptyState(
      query ? 'Nenhum arquivo encontrado' : 'Biblioteca vazia',
      query ? 'Tente outro nome ou escolha outra categoria.' : 'Escolha um arquivo do aparelho.',
      query ? 'Limpar busca' : 'Adicionar arquivo',
      query ? () => { $('#library-search').value = ''; renderLibrary(); } : () => invoke('importFile')));
    $$('[data-library-filter]').forEach(b => b.setAttribute('aria-pressed', String(b.dataset.libraryFilter === libraryFilter)));
  }
  function renderVideos() {
    const discovering = videoFilter === 'discover';
    $('#video-discovery').hidden = !discovering;
    $('#saved-videos').hidden = discovering;
    const query = $('#video-search').value.trim().toLocaleLowerCase('pt-BR');
    const files = [...state.library, ...state.recoveryMedia].filter(f => (videoFilter === 'all' || (videoFilter === 'downloaded' ? f.local === true : videoFilter === 'online' ? f.local !== true : true)) && mediaKind(f) === 'video' && (!query || (f.title || '').toLocaleLowerCase('pt-BR').includes(query)));
    $('#videos-count').textContent = plural(files.length, 'vídeo');
    updateRows($('#videos-list'), files, mediaRow, () => emptyState(
      query ? 'Nenhum vídeo encontrado' : 'Nenhum vídeo salvo',
      query ? 'Tente outro nome ou escolha outra categoria.' : 'Importe um arquivo do aparelho.',
      query ? 'Limpar busca' : 'Adicionar vídeo',
      query ? () => { $('#video-search').value = ''; renderVideos(); } : () => invoke('importFile')));
    $$('[data-video-filter]').forEach(b => b.setAttribute('aria-pressed', String(b.dataset.videoFilter === videoFilter)));
  }
  function render() {
    applyTheme();
    const count = activeCount();
    $$('[data-download-count]').forEach(label => {
      label.textContent = count > 99 ? '99+' : String(count);
      label.hidden = count === 0;
    });
    $$('[data-version]').forEach(el => { el.textContent = state.appVersion || '—'; });
    renderRoute();
  }
  function renderRoute() {
    if (route === 'inicio') renderHome();
    else if (route === 'downloads') renderDownloads();
    else if (route === 'biblioteca') renderLibrary();
    else if (route === 'videos') renderVideos();
    else if (route === 'ajustes') renderSettings();
    else if (route === 'sites' && !$('#site-directory').hasChildNodes()) renderSites();
  }
  function renderSettings() {
    $('#theme-select').value = state.settings.theme;
    $('#reduce-transparency').checked = Boolean(state.settings.reducedTransparency);
    renderAccent();
    $('#wifi-only').checked = Boolean(state.settings.wifiOnly);
    $('#notifications').checked = Boolean(state.settings.notifications);
    $('#automatic-lyrics').checked = Boolean(state.settings.automaticLyrics);
    $('#max-downloads').value = String(state.settings.maxDownloads);
    const destination = state.outputDestination || { title: 'Música e vídeo · Slasher', available: true, canUseMediaStore: true };
    $('#output-folder-label').textContent = (destination.title || 'Escolha uma pasta') + (destination.available === false ? ' · Acesso indisponível. Escolha a pasta novamente.' : destination.kind === 'documentTree' && destination.local === false ? ' · A disponibilidade offline depende do provedor.' : '');
    $('#default-output-folder').disabled = destination.canUseMediaStore === false;

    renderReaderPreferences();
  }
  function navigate() {
    route = location.hash.slice(1).split('?')[0] || 'inicio';
    if (!['inicio', 'busca', 'musica', 'videos', 'sites', 'downloads', 'biblioteca', 'ajustes', 'perfil'].includes(route)) route = 'inicio';
    if (route === renderedRoute) return;
    if (renderedRoute) routeScroll.set(renderedRoute, window.scrollY);
    renderedRoute = route;
    document.body.dataset.screen = route;
    const searchPanel = $('#video-search-panel');
    if (route === 'videos') $('#video-discovery').append(searchPanel);
    if (route === 'busca') $('#screen-busca').append(searchPanel);
    if (route !== 'busca' && route !== 'videos' && search.status === 'loading') cancelSearch();
    $$('.screen').forEach(el => {
      const current = el.id === `screen-${route}`;
      el.hidden = !current;
    });
    $$('[data-route]').forEach(el => {
      const activeRoute = route === 'busca' || route === 'sites' && el.closest('.bottom-nav') ? 'inicio' : route;
      if (el.dataset.route === activeRoute) el.setAttribute('aria-current', 'page');
      else el.removeAttribute('aria-current');
    });
    document.title = `Slasher — ${$(`#title-${route}`).textContent}`;
    renderRoute();
    window.dispatchEvent(new CustomEvent('slasher-route', { detail: route }));
    window.scrollTo(0, routeScroll.get(route) || 0);
    cancelAnimationFrame(scrollRestore);
    scrollRestore = requestAnimationFrame(() => window.scrollTo(0, routeScroll.get(route) || 0));
  }
  function newLink() {
    location.hash = 'inicio';
    setTimeout(() => { $('#media-url').focus(); $('#media-url').scrollIntoView({ block: 'center', behavior: 'auto' }); }, 40);
  }
  function consumeUrl(url) {
    $('#media-url').value = String(url || '');
    invoke('clearPendingUrl');
    location.hash = 'inicio';
  }
  function openModal(id) {
    clearTimeout(toastTimer);
    $('#toast').hidden = true;
    priorFocus = document.activeElement;
    $(id).hidden = false;
    document.body.classList.add('modal-open');
    $$('.app-frame,.sidebar,.bottom-nav,#music-now-playing').forEach(el => { el.inert = true; });
    const focus = $('button,input,select', $(id));
    if (focus) focus.focus();
  }
  function closeModal(id) {
    $(id).hidden = true;
    document.body.classList.remove('modal-open');
    $$('.app-frame,.sidebar,.bottom-nav,#music-now-playing').forEach(el => { el.inert = false; });
    if (id === '#format-modal') {
      resolving = false; activeResolveUrl = null;
      clearTimeout(resolveTimer);
      $('#resolve-button').disabled = false;
      $('#resolve-button').firstChild.textContent = 'Buscar';
    }
    if (priorFocus && document.contains(priorFocus)) priorFocus.focus();
  }
  function resolveLink(event) {
    event.preventDefault();
    const input = $('#media-url').value.trim();
    $('#link-error').hidden = true;
    const sharedLink = !validUrl(input) && (!/^[a-z][a-z0-9+.-]*:/i.test(input) || /^https?:\/\//i.test(input))
      && input.match(/https?:\/\/[^\s<>]+/i);
    let url = sharedLink ? sharedLink[0].replace(/[)\],.;]+$/, '') : input;
    if (!/^https?:\/\//i.test(url) && /^[\w.-]+\.[a-z]{2,}(?:[/:?#]|$)/i.test(url)) url = 'https://' + url;
    if (!validUrl(url)) {
      if (!input || /^[a-z][a-z0-9+.-]*:/i.test(input) || /^https?:/i.test(input)) {
        $('#link-error').textContent = input ? 'Informe um link HTTP/HTTPS válido ou pesquise por palavras.' : 'Digite o que quer encontrar ou cole um link.';
        $('#link-error').hidden = false; $('#media-url').focus(); return;
      }
      const service = $('#search-service').value;
      if (service === 'youtube') startSearch(input);
      else invoke('openBrowser', (searchUrls[service] || searchUrls.youtube)(input));
      return;
    }
    $('#media-url').value = url;
    beginResolve(url);
  }
  function beginResolve(url) {
    if (!validUrl(url)) return;
    if (!native) { toast('Abra este link no APK Slasher para buscar os formatos e baixar.'); return; }
    if (resolving) return;
    resolving = true; activeResolveUrl = url;
    $('#resolve-button').disabled = true;
    $('#resolve-button').firstChild.textContent = 'Buscando…';
    $('#format-title').textContent = 'Buscando formatos';
    $('#format-description').textContent = new URL(url).hostname;
    $('#format-quality-note').hidden = true;
    const loading = node('div', 'loading-row'); loading.append(node('span', 'loader'), node('span', '', 'Consultando a origem…'));
    $('#format-list').replaceChildren(loading);
    openModal('#format-modal');
    invoke('resolve', url);
    clearTimeout(resolveTimer);
    resolveTimer = setTimeout(() => showFormats({ sourceUrl: url, error: 'A origem demorou para responder. Tente de novo ou abra o link no navegador.' }), 60000);
  }
  function videoUrl(raw) {
    return typeof raw === 'string' && /^https:\/\/www\.youtube\.com\/watch\?v=[A-Za-z0-9_-]{11}$/.test(raw) ? raw : null;
  }
  function duration(seconds) {
    const n = Math.floor(Number(seconds));
    if (!Number.isFinite(n) || n <= 0) return '';
    const h = Math.floor(n / 3600), m = Math.floor(n % 3600 / 60), s = String(n % 60).padStart(2, '0'); // taste-skill-ignore: real video clock, not index numbering
    return h > 0 ? `${h}:${String(m).padStart(2, '0')}:${s}` : `${m}:${s}`; // taste-skill-ignore: real video clock, not index numbering
  }
  function cancelSearch() {
    if (search.status !== 'loading') return;
    clearTimeout(searchTimer);
    search = { ...search, requestId: '', status: 'canceled', items: [] };
    invoke('cancelSearch');
    renderSearch();
  }
  function startSearch(rawQuery) {
    const query = String(rawQuery || '').trim();
    const error = !query ? 'Digite o que quer encontrar.' : ([...query].length > 200 || /[\x00-\x1f\x7f]/.test(query) ? 'Use uma busca de até 200 caracteres, sem quebras de linha.' : '');
    if (error) {
      const onSearch = route === 'busca' || route === 'videos';
      const field = onSearch ? '#search-query' : '#media-url';
      const message = onSearch ? '#search-error' : '#link-error';
      $(message).textContent = error; $(message).hidden = false; $(field).focus(); return;
    }
    window.dispatchEvent(new Event('slasher-before-video-search'));
    clearTimeout(searchTimer);
    clearTimeout(toastTimer); $('#toast').hidden = true;
    if (search.status === 'loading') invoke('cancelSearch');
    const requestId = `search_${Date.now()}_${++searchSequence}`;
    search = { query, requestId, status: 'loading', items: [], hasMore: false, error: '' };
    $('#search-query').value = query;
    $('#search-error').hidden = true;
    if (route !== 'videos') location.hash = 'busca';
    renderSearch();
    if (!native || typeof native.searchYoutube !== 'function') {
      search = { ...search, requestId: '', status: 'error', error: 'Abra o APK atualizado do Slasher para pesquisar no YouTube.' }; renderSearch(); return;
    }
    invoke('searchYoutube', query, requestId);
    searchTimer = setTimeout(() => {
      if (search.requestId !== requestId || search.status !== 'loading') return;
      invoke('cancelSearch');
      search = { ...search, requestId: '', status: 'error', error: 'O YouTube demorou para responder. Verifique sua conexão e tente de novo.' }; renderSearch();
    }, 75000);
  }
  function showSearchResults(result) {
    if (search.status !== 'loading' || result.requestId !== search.requestId || result.query !== search.query) return;
    clearTimeout(searchTimer);
    const seen = new Set();
    const items = [];
    for (const item of (Array.isArray(result.items) ? result.items : []).slice(0, 100)) {
      if (!item || typeof item !== 'object') continue;
      const url = videoUrl(item.url);
      if (!url || seen.has(url)) continue;
      seen.add(url); items.push({ ...item, url });
      if (items.length === 20) break;
    }
    search = { ...search, requestId: '', status: result.error ? 'error' : 'ready', items: result.error ? [] : items, hasMore: Boolean(result.hasMore || result.limited || (Array.isArray(result.items) && result.items.length > 20)), error: typeof result.error === 'string' ? result.error : '' };
    renderSearch();
  }
  function copySearchLink(item) {
    const raw = invoke('copyLink', item.url);
    if (raw === null) return;
    try {
      const answer = JSON.parse(raw);
      toast(answer.ok ? 'Link copiado.' : (answer.error || 'Não foi possível copiar o link. Tente de novo.'));
    } catch (_) { toast('Não foi possível confirmar a cópia. Tente de novo.'); }
  }
  function playVideo(url, title) {
    if (!validUrl(url)) return;
    if (typeof native?.playVideo !== 'function') { toast('Abra o Slasher atualizado para assistir.'); return; }
    invoke('playVideo', url, String(title || '').slice(0, 300));
  }
  function searchRow(item) {
    const row = node('article', 'search-result');
    row.setAttribute('role', 'listitem'); row.dataset.url = item.url; row.setAttribute('aria-label', String(item.title || 'Vídeo sem título').slice(0, 300));
    const visual = node('div', 'search-thumbnail');
    const thumbnail = typeof item.thumbnailPath === 'string' && /^https:\/\/slasher\.local\/thumbnail\/[A-Za-z0-9_-]{11}$/.test(item.thumbnailPath) && item.thumbnailPath.endsWith(item.url.slice(-11)) ? item.thumbnailPath : '';
    if (thumbnail) {
      const image = node('img'); image.alt = ''; image.loading = 'lazy'; image.decoding = 'async'; image.referrerPolicy = 'no-referrer';
      image.addEventListener('error', () => { image.remove(); visual.classList.add('is-unavailable'); }, { once: true });
      image.src = thumbnail; visual.append(image);
    } else visual.classList.add('is-unavailable');
    const time = duration(item.durationSeconds);
    if (time) visual.append(node('span', 'search-duration num', time));
    const body = node('div', 'search-result-body');
    body.append(node('p', 'search-result-title', String(item.title || 'Vídeo sem título').slice(0, 300)));
    body.append(node('p', 'search-uploader', String(item.uploader || 'Canal não informado').slice(0, 160)));
    const meta = [];
    if (item.viewCount != null && Number.isFinite(Number(item.viewCount)) && Number(item.viewCount) >= 0) meta.push(plural(Number(item.viewCount), 'visualização', 'visualizações'));
    if (item.uploaded) meta.push(String(item.uploaded).slice(0, 100));
    if (meta.length) body.append(node('p', 'search-video-meta', meta.join(' · ')));
    const actions = node('div', 'search-result-actions');
    actions.append(button('Assistir', () => playVideo(item.url, item.title), 'primary-button watch-video'),
      button('Copiar link', () => copySearchLink(item), 'secondary-button copy-video-link'),
      button('Baixar', () => beginResolve(item.url), 'secondary-button download-video'));
    row.append(visual, body, actions); return row;
  }
  function renderSearch() {
    const loading = search.status === 'loading';
    $('#search-cancel').hidden = !loading;
    $('#search-results').setAttribute('aria-busy', String(loading));
    $('#search-results').replaceChildren(...(search.status === 'ready' ? search.items.map(searchRow) : []));
    $('#search-summary').textContent = loading ? 'Pesquisando no YouTube…' : search.status === 'ready' ? plural(search.items.length, 'vídeo') : '';
    $('#search-subtitle').textContent = search.query ? `Resultados para “${search.query}”` : 'Pesquise vídeos para assistir ou baixar.';
    $('#search-limit-note').hidden = search.status !== 'ready' || !search.items.length;
    $('#search-limit-note').textContent = search.hasMore ? 'Mostrando até 20 vídeos. Refine sua busca para encontrar outros resultados.' : 'Assista online ou escolha um formato para baixar.';
    const status = $('#search-status');
    $('#video-search-panel .search-results-toolbar').hidden = !loading && search.status !== 'ready';
    if (loading) {
      const progress = node('div', 'loading-row'); progress.append(node('span', 'loader'), node('span', '', 'Buscando vídeos…')); status.replaceChildren(progress);
    } else if (search.status === 'error') {
      status.replaceChildren(emptyState('A busca não foi concluída', search.error || 'Verifique sua conexão e tente de novo.', 'Tentar novamente', () => startSearch(search.query)),
        button('Buscar no site do YouTube', () => invoke('openBrowser', searchUrls.youtube(search.query)), 'secondary-button'));
    }
    else if (search.status === 'canceled') status.replaceChildren(emptyState('Busca cancelada', 'Você pode tentar novamente ou pesquisar por outro nome.', 'Tentar novamente', () => startSearch(search.query)));
    else if (search.status === 'ready' && !search.items.length) status.replaceChildren(emptyState('Nenhum vídeo encontrado', 'Tente outro nome ou use palavras mais específicas.', 'Editar busca', () => { $('#search-query').focus(); $('#search-query').select(); }));
    else if (search.status === 'idle') status.replaceChildren(illustrateEmpty(
      emptyState('Encontre um vídeo', 'Pesquise no YouTube ou explore outros sites no navegador do Slasher.', 'Explorar sites', () => { location.hash = 'sites'; }), 'slate'));
    else status.replaceChildren();
    status.hidden = !status.childElementCount;
  }
  function formatHeight(format) {
    const match = String(format.resolution || format.label || '').match(/(\d{3,4})p/i);
    return Math.max(0, Number(format.qualityHeight) || Number(format.height) || Number(match ? match[1] : 0) || 0);
  }
  function formatFps(format) {
    const match = String(format.resolution || format.label || '').match(/\d{3,4}p\s*(\d{2,3})(?:\b|$)/i);
    return Math.max(0, Number(format.fps || format.frameRate) || Number(match ? match[1] : 0) || 0);
  }
  function formatLabel(format) {
    if (format.mime === 'audio/mpeg') return format.conversion === 'mp3' ? 'MP3 · 320 kbps' : (Number(format.bitrate) > 0 ? `MP3 · ${Number(format.bitrate)} kbps` : 'MP3 · Original');
    const height = formatHeight(format), fps = formatFps(format);
    return [mediaExtensions[format.mime].toUpperCase(), height > 0 ? `${height}p` : 'Original', fps > 0 ? `${fps} fps` : ''].filter(Boolean).join(' · ');
  }
  function showFormats(result) {
    if (!resolving || $('#format-modal').hidden || (result.sourceUrl && result.sourceUrl !== activeResolveUrl)) return;
    resolving = false; clearTimeout(resolveTimer);
    $('#resolve-button').disabled = false;
    $('#resolve-button').firstChild.textContent = 'Buscar';
    const subscription = result.errorCode === 'SUBSCRIPTION_SERVICE' && validUrl(result.openUrl || '');
    $('#format-title').textContent = subscription ? 'Abra no aplicativo do serviço' : result.error ? 'Não foi possível buscar' : 'Escolha o formato';
    $('#format-description').textContent = [result.title || '', result.serviceName || (result.extraction === 'page' ? 'Mídia encontrada na página' : '')].filter(Boolean).join(' · ');
    const formats = (Array.isArray(result.formats) ? result.formats : []).filter(f => {
      if (!f || typeof f !== 'object') return false;
      if (!validUrl(f.url || '') || !Object.hasOwn(mediaExtensions, f.mime)
          || (f.extension && mediaExtensions[f.mime] !== f.extension)) return false;
      if (f.mime === 'audio/mpeg') return (!f.conversion || f.conversion === 'mp3') && !f.audioUrl;
      if (f.audioUrl) return f.mime === 'video/mp4' && f.conversion === 'mp4' && validUrl(f.audioUrl);
      return !f.conversion;
    }).sort((a, b) => {
      if ((a.mime === 'audio/mpeg') !== (b.mime === 'audio/mpeg')) return a.mime === 'audio/mpeg' ? 1 : -1;
      return formatHeight(b) - formatHeight(a) || formatFps(b) - formatFps(a) || (Number(b.bitrate) || 0) - (Number(a.bitrate) || 0);
    });
    const note = $('#format-quality-note');
    note.hidden = Boolean(result.error || !formats.length);
    note.textContent = formats.some(f => f.conversion === 'mp3') ? 'A qualidade depende da origem. MP3 codificado a 320 kbps.' : 'A qualidade depende do arquivo original.';
    if (result.error || !formats.length) {
      const retryUrl = result.sourceUrl || activeResolveUrl || $('#media-url').value.trim();
      const message = node('div', 'modal-empty');
      message.append(node('p', '', result.error || 'Esta origem não oferece um formato de mídia compatível.'));
      if (subscription) {
        message.append(button('Abrir ' + (result.serviceName || 'serviço'), () => {
          closeModal('#format-modal'); invoke('openStreamingService', result.openUrl);
        }, 'primary-button'));
      } else {
        message.append(button('Tentar novamente', () => { closeModal('#format-modal'); beginResolve(retryUrl); }, 'primary-button'),
          button('Abrir no navegador', () => { closeModal('#format-modal'); invoke('openBrowser', retryUrl); }, 'secondary-button'));
      }
      $('#format-list').replaceChildren(message); return;
    }
    const bestVideo = formats.find(f => f.mime === 'video/mp4');
    const source = result.sourceUrl || activeResolveUrl;
    const watch = formats.some(f => f.mime.startsWith('video/')) && validUrl(source)
      ? [button('Assistir online', () => { closeModal('#format-modal'); playVideo(source, result.title); }, 'primary-button')]
      : [];
    $('#format-list').replaceChildren(...watch, ...formats.map(f => {
      const b = node('button', 'format-option'); b.type = 'button';
      const details = [];
      if (f === bestVideo && formatHeight(f) > 0) details.push('Melhor MP4 disponível');
      if (f.audioUrl) details.push('Inclui áudio');
      details.push(Number(f.size) > 0 ? bytes(f.size) : 'Tamanho informado ao baixar');
      const body = node('span'); body.append(node('strong', '', formatLabel(f)), node('span', 'meta', details.join(' · ')));
      b.append(body, icon('down'));
      b.addEventListener('click', () => {
        let title = result.title || 'Slasher';
        if (f.conversion) title = title.replace(/\.(mp3|m4a|aac|mp4|webm|ogg|oga|wav|flac|opus)$/i, '');
        const extension = mediaExtensions[f.mime];
        if (extension && !title.toLowerCase().endsWith('.' + String(extension).toLowerCase())) title += '.' + extension;
        if (f.conversion && (!native || typeof native.enqueueFormat !== 'function')) {
          toast('Atualize o Slasher para preparar este formato.'); return;
        }
        const raw = native && typeof native.enqueueFormat === 'function' ? invoke('enqueueFormat', JSON.stringify(f), title) : invoke('enqueue', f.url, title);
        if (raw === null) return;
        try {
          const answer = JSON.parse(raw);
          if (!answer.ok) { toast(answer.error || 'Não foi possível adicionar este download.'); return; }
          closeModal('#format-modal'); location.hash = 'downloads'; readState(true); toast('Download adicionado à fila.');
        } catch (_) { toast('Não foi possível confirmar o download. Atualize a fila.'); }
      });
      return b;
    }));
  }
  function confirmRemove(file) {
    deleteTarget = file;
    $('#confirm-description').textContent = `Remover “${file.title || 'este download'}” da lista do Slasher?`;
    $('#delete-file').checked = false;
    $('.check-row', $('#confirm-modal')).hidden = file.status !== 'completed';
    openModal('#confirm-modal');
  }
  function renderReaderPreferences() {
    const control = $('#lyrics-text-scale');
    control.querySelectorAll('[data-custom-scale]').forEach(option => option.remove());
    const value = Math.max(.8, Math.min(2, Number(readerPreferences.textScale) || 1));
    if (![...control.options].some(option => Number(option.value) === value)) {
      const custom = new Option(Math.round(value * 100) + '%', String(value));
      custom.dataset.customScale = 'true'; control.add(custom);
    }
    control.value = String(value);
    $('#lyrics-expanded').checked = Boolean(readerPreferences.expanded);
  }
  function saveReaderPreferences() {
    const next = { scope: state.accountScope || 'guest', textScale: Number($('#lyrics-text-scale').value), expanded: $('#lyrics-expanded').checked };
    if (native) {
      let answer; try { answer = JSON.parse(invoke('setLyricsPreferences', JSON.stringify(next)) || '{}'); } catch (_) { answer = {}; }
      if (!answer.ok) { toast(answer.error || 'Não foi possível salvar a leitura.'); readState(true); return; }
      readState(true); $('#saved-stamp').textContent = 'Preferências de leitura salvas';
    } else {
      readerPreferences = next;
      try { localStorage.setItem('slasher-preview-reader', JSON.stringify(next)); } catch (_) { /* Browser preview only. */ }
      renderReaderPreferences(); $('#saved-stamp').textContent = 'Salvo nesta prévia';
    }
  }
  function renderAccent() {
    const tint = validAccent(state.settings.background);
    $('#theme-tint').value = tint || '#ad6aff';
    $$('[data-tint]').forEach(button => button.setAttribute('aria-pressed', String(button.dataset.tint === tint)));
    $('#theme-tint').classList.toggle('selected', !document.querySelector('[data-tint][aria-pressed="true"]'));
    const accent = validAccent(state.settings.accent);
    $('#theme-accent').value = accent || '#fa8765';
    $$('[data-accent]').forEach(button => button.setAttribute('aria-pressed', String(button.dataset.accent === accent)));
  }
  function saveSettings() {
    state.settings = { ...state.settings, theme: $('#theme-select').value, reducedTransparency: $('#reduce-transparency').checked,
      wifiOnly: $('#wifi-only').checked, notifications: $('#notifications').checked, automaticLyrics: $('#automatic-lyrics').checked,
      maxDownloads: Number($('#max-downloads').value) };
    if (native) invoke('saveSettings', JSON.stringify(state.settings));
    else try { localStorage.setItem('slasher-preview-settings', JSON.stringify(state.settings)); } catch (_) { /* Optional browser preview persistence. */ }
    applyTheme(); $('#saved-stamp').textContent = native ? 'Salvo no aparelho' : 'Salvo nesta prévia';
  }
  function chooseAccent(accent) {
    state.settings = { ...state.settings, accent: validAccent(accent) };
    renderAccent();
    saveSettings();
  }
  $('#link-form').addEventListener('submit', resolveLink);
  $('#search-form').addEventListener('submit', event => { event.preventDefault(); startSearch($('#search-query').value); });
  $('#search-query').addEventListener('input', () => { $('#search-error').hidden = true; });
  $('#search-cancel').addEventListener('click', cancelSearch);
  $('#search-back').addEventListener('click', () => { cancelSearch(); location.hash = 'inicio'; });
  $('#media-url').addEventListener('input', () => { $('#link-error').hidden = true; });
  $('#paste-button').addEventListener('click', async () => {
    let value = '';
    if (native) value = invoke('paste') || '';
    else try { value = await navigator.clipboard.readText(); } catch (_) { toast('Toque no campo e use a opção Colar do aparelho.'); }
    if (value) { $('#media-url').value = value; $('#link-error').hidden = true; $('#media-url').focus(); }
    else if (native) toast('Nenhum texto disponível para colar.');
  });
  $('#quick-sites').replaceChildren(...sites.slice(0, 4).map(site => siteButton(site, true)));
  $('#site-search').addEventListener('input', renderSites);
  $$('[data-site-filter]').forEach(el => el.addEventListener('click', () => { siteFilter = el.dataset.siteFilter; renderSites(); }));
  $$('[data-action]').forEach(el => el.addEventListener('click', () => {
    const action = el.dataset.action;
    if (action === 'browser') invoke('openBrowser', validUrl($('#media-url').value) ? $('#media-url').value.trim() : 'https://www.google.com');
    if (action === 'new') newLink();
    if (action === 'import') invoke('importFile');
    if (action === 'scan') invoke('requestMediaAccess');
    if (action === 'refresh') { readState(true); toast(native ? 'Lista atualizada.' : 'A prévia não contém downloads.'); }
  }));
    $('#downloads-previous-page').addEventListener('click',()=>{downloadOffset=Math.max(0,downloadOffset-200);renderDownloads();});
  $('#downloads-next-page').addEventListener('click',()=>{downloadOffset+=200;renderDownloads();});
  $$('[data-download-filter]').forEach(el => el.addEventListener('click', () => { downloadFilter = el.dataset.downloadFilter; downloadOffset=0; renderDownloads(); }));
  $$('[data-library-filter]').forEach(el => el.addEventListener('click', () => { libraryFilter = el.dataset.libraryFilter; renderLibrary(); }));
  $('#library-search').addEventListener('input', renderLibrary);
  $('#library-sort').addEventListener('change', renderLibrary);
  $$('[data-video-filter]').forEach(el => el.addEventListener('click', () => { videoFilter = el.dataset.videoFilter; if (videoFilter !== 'discover') cancelSearch(); renderVideos(); }));
  $('#video-search').addEventListener('input', renderVideos);
  $('#choose-output-folder').addEventListener('click', () => { if (native) invoke('chooseOutputFolder'); else toast('Escolha a pasta no aplicativo Android.'); });
  $('#default-output-folder').addEventListener('click', () => { if (!native) return; try { const answer = JSON.parse(invoke('useDefaultOutputFolder') || '{}'); if (answer.ok === false) toast(answer.error || 'Escolha uma pasta.'); readState(true); } catch (_) { toast('Não foi possível restaurar a pasta.'); } });
  ['lyrics-text-scale', 'lyrics-expanded'].forEach(id => $(`#${id}`).addEventListener('change', saveReaderPreferences));
  ['theme-select', 'reduce-transparency', 'wifi-only', 'notifications', 'automatic-lyrics', 'max-downloads'].forEach(id => $(`#${id}`).addEventListener('change', saveSettings));
  function chooseBackground(value) {
    state.settings = { ...state.settings, background: validAccent(value) };
    renderAccent();
    saveSettings();
  }
  $$('[data-tint]').forEach(button => {
    if (button.dataset.tint) button.style.setProperty('--swatch', button.dataset.tint);
    button.addEventListener('click', () => chooseBackground(button.dataset.tint));
  });
  $('#theme-tint').addEventListener('change', event => chooseBackground(event.target.value));
  $$('[data-accent]').forEach(button => button.addEventListener('click', () => chooseAccent(button.dataset.accent)));
  $('#theme-accent').addEventListener('change', event => chooseAccent(event.target.value));
  $('#close-formats').addEventListener('click', () => closeModal('#format-modal'));
  $('#confirm-cancel').addEventListener('click', () => closeModal('#confirm-modal'));
  $('#confirm-delete').addEventListener('click', () => { if (deleteTarget) invoke('deleteDownload', String(deleteTarget.id), $('#delete-file').checked && deleteTarget.status === 'completed'); closeModal('#confirm-modal'); readState(true); });
  $$('.modal-backdrop').forEach(el => el.addEventListener('click', event => { if (event.target === el) closeModal('#' + el.id); }));
  document.addEventListener('keydown', event => {
    const modal = $$('.modal-backdrop').find(el => !el.hidden);
    if (!modal) return;
    if (event.key === 'Escape') closeModal('#' + modal.id);
    if (event.key === 'Tab') {
      const focusables = $$('button,input,select,a[href]', modal).filter(el => !el.disabled && el.getClientRects().length);
      if (!focusables.length) return;
      const first = focusables[0], last = focusables[focusables.length - 1];
      if (event.shiftKey && document.activeElement === first) { last.focus(); event.preventDefault(); }
      else if (!event.shiftKey && document.activeElement === last) { first.focus(); event.preventDefault(); }
    }
  });
  window.SlasherUI = Object.freeze({ resolveUrl: beginResolve, toast, openModal, closeModal,
    accountScope: () => state.accountScope, dismissToast: () => { clearTimeout(toastTimer); $('#toast').hidden = true; } });
  window.onNativeEvent = event => {
    if (typeof event === 'string') try { event = JSON.parse(event); } catch (_) { return; }
    if (!event || typeof event !== 'object') return;
    if (event.type === 'state') readState(route === 'downloads');
    if (event.type === 'account') {
      if (event.scopeChanged !== false) routeScroll.clear();
      readState(true);
    }
    if (event.type === 'resolved') showFormats(event);
    if (event.type === 'searchResults') showSearchResults(event);
    if (event.type === 'error') toast(event.message || 'Não foi possível concluir a ação.');
    if (event.type === 'url') {
      consumeUrl(event.url);
      if (event.chooseFormat === true) beginResolve(event.url);
    }
  };
  window.onSlasherBack = () => {
    const modal = $$('.modal-backdrop').find(el => !el.hidden);
    if (modal) { closeModal('#' + modal.id); return true; }
    if (route !== 'inicio') { location.hash = 'inicio'; return true; }
    return false;
  };
  window.addEventListener('hashchange', navigate);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) readState(true); });
  const themeMedia = matchMedia('(prefers-color-scheme: dark)');
  if (themeMedia.addEventListener) themeMedia.addEventListener('change', applyTheme);
  // Section shortcuts keep settings reachable even when the page grows.
  for (const heading of $$('.settings-sections .setting-intro h2')) {
    const jump = button(heading.textContent, () => {
      const section = heading.closest('.setting-section');
      if (!section) return;
      heading.tabIndex = -1;
      heading.focus({preventScroll:true});
      section.scrollIntoView({block:'start', behavior:matchMedia('(prefers-reduced-motion: reduce)').matches?'auto':'smooth'});
    }, 'jump-button');
    $('.settings-jump').append(jump);
  }
  navigate(); renderSearch(); readState();
})();
