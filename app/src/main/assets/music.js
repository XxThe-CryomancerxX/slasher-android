/* Music hub: native online listening, real local tracks and persistent user collections. */
(() => {
  'use strict';
  const $ = (s, root = document) => root.querySelector(s);
  const $$ = (s, root = document) => [...root.querySelectorAll(s)];
  const bridge = window.SlasherNative;
  const ui = window.SlasherUI;
  let data = { tracks: [], onlineTracks: [], suggestions: [], albums: [], playlists: [] };
  let nowPlaying = null;
  const playbackDock = $('#music-now-playing');
  const playbackProgress = $('.playback-progress', playbackDock);
  let rawState = '', nowSignature = '', mutationError = '', tab = 'suggestions', selected = null, shown = 100;
  let sequence = 0, timer, pageTimer;
  let pageScope = ui.accountScope() || 'guest';
  const knownCollections=new Map();
  let dailyMix = { status: 'idle', date: '', requestId: '', items: [], error: '' };
  let genreMixes = { status: 'idle', date: '', requestId: '', groups: [], selected: '', error: '' };
  let genreTimer;
  const genreSaves = new Map();
  const savedGenreMixes = new Map();
  const expandedGenreMixes = new Set();
  let exclusions = { tracks: [], artists: [], error: '' };
  function localDay() {
    const date = new Date();
    return [date.getFullYear(), date.getMonth() + 1, date.getDate()]
      .map(part => String(part).padStart(2, '0')).join('-');
  }
  let paged = {kind:'',query:'',sort:'title',items:[],total:0,nextOffset:-1,offset:0,status:'idle',requestId:'',scope:'guest'};
  let discovery = { status: 'idle', query: '', requestId: '', items: [], error: '' };
  const n = (tag, cls, text) => { const el = document.createElement(tag); if (cls) el.className = cls; if (text !== undefined) el.textContent = text; return el; };
  const count = (value, one, many = one + 's') => `${value.toLocaleString('pt-BR')} ${value === 1 ? one : many}`;
  // Small prints for the genre shortcuts and tracks without a usable cover.
  const pickPrints = [
    'M12 10C4-2 20-2 12 10C24 2 25 17 14 12C25 17 12 26 13 14C11 26-2 17 10 12C-1 17 0 2 12 10Z',
    'M12 0L14 7L20 2L17 9L24 8L18 13L24 17L16 16L17 24L12 18L7 24L8 16L0 17L6 13L0 8L7 9L4 2L10 7Z',
    'M15 -1L2 14H10L7 25L22 9H14L18 -1Z',
    'M16 1A11 11 0 1 0 23 15A10 10 0 0 1 16 1M17 5Q17 9 21 9Q17 9 17 13Q17 9 13 9Q17 9 17 5Z',
    'M0 14L7 1H11L4 14ZM3 21L14 1H18L7 21ZM9 23L20 3H24L13 23ZM16 23L23 10H27L20 23Z'
  ];
  const svg = name => {
    const root = document.createElementNS('http://www.w3.org/2000/svg', 'svg'); root.setAttribute('viewBox', '0 0 24 24'); root.setAttribute('aria-hidden', 'true');
    const shapes = { pause: 'M8 5v14M16 5v14', next: 'M6 5l11 7-11 7zM18 5v14', play: 'M8 4 20 12 8 20z', add: 'M12 4v16M4 12h16', more: 'M12 4h.01M12 12h.01M12 20h.01', up: 'm5 14 7-7 7 7M12 7v13', down: 'm5 10 7 7 7-7M12 17V4', remove: 'M5 7h14M9 7V3h6v4M7 7l1 14h8l1-14', record: 'M8 3h4L6 21H2zM17 3h4l-6 18h-4z' };
    const path = document.createElementNS(root.namespaceURI, 'path'); path.setAttribute('d', typeof name === 'number' ? pickPrints[name] : shapes[name] || shapes.record); if (name === 'play' || name === 'record') { path.setAttribute('fill', 'currentColor'); path.setAttribute('stroke', 'none'); } root.append(path); return root;
  };
  function button(text, action, cls = 'text-button', iconName) { const b = n('button', cls, iconName ? undefined : text); b.type = 'button'; if (iconName) { b.append(svg(iconName)); b.setAttribute('aria-label', text); b.title = text; } b.addEventListener('click', action); return b; }
  function call(method, ...args) { try { if (!bridge || typeof bridge[method] !== 'function') { ui.toast('Abra o APK atualizado do Slasher para usar sua música.'); return null; } return bridge[method](...args); } catch (_) { ui.toast('Não foi possível concluir a ação. Tente de novo.'); return null; } }
  function mutate(method, ...args) { mutationError = ''; const raw = call(method, ...args); if (raw === null) { mutationError = 'Não foi possível concluir a ação.'; return null; } try { const answer = JSON.parse(raw); if (!answer.ok) { mutationError = answer.error || 'Não foi possível salvar a alteração.'; ui.toast(mutationError); return null; }
    // Playback state is small. Native "music" events refresh the library when it changes.
    if (method === 'playOnlineTrack') return answer;
    read(true);
    if (['addToCollection','removeFromCollection','moveCollectionTrack','createCollection','renameCollection','customizePlaylist','deleteCollection'].includes(method)
        && ['playlist','album'].includes(tab) && paged.status === 'ready'
        && (paged.kind.startsWith('collection:') || ['playlists','albums'].includes(paged.kind))) requestPage(paged.kind);
    if (method === 'libraryAction' && JSON.parse(args[0]).action === 'favorite') {
    dailyMix.status = 'idle';
    genreMixes.status = 'idle';
    if (tab === 'suggestions' && location.hash.startsWith('#musica')) {
      loadDailyMix();
      loadGenreMixes();
    }
  } return answer; } catch (_) { mutationError = 'Não foi possível confirmar a alteração. Atualize a lista.'; ui.toast(mutationError); return null; } }
  function empty(title, description, actionText, action) { const box = n('div', 'empty-state music-empty'); const copy = n('div'); copy.append(n('h3', '', title), n('p', '', description)); box.append(copy); if (actionText) box.append(button(actionText, action)); return box; }
  const text = (value, fallback = '') => String(value == null ? fallback : value).slice(0, 500);
  const isLocalTrack = track => track && typeof track === 'object' && typeof track.uri === 'string' && track.uri.length <= 4096 && /^content:\/\//.test(track.uri) && !/[\x00-\x20\x7f]/.test(track.uri) && (!track.mime || String(track.mime).startsWith('audio/'));
  const isOnlineTrack = track => track && typeof track === 'object' && typeof track.uri === 'string' && /^https:\/\/www\.youtube\.com\/watch\?v=[A-Za-z0-9_-]{11}$/.test(track.uri) && (!track.mime || String(track.mime).startsWith('audio/'));
  const isTrack = track => isLocalTrack(track) || isOnlineTrack(track);
  const availability = track => track.downloaded ? 'No aparelho' : track.requiresNetwork && !isOnlineTrack(track) ? 'Requer conexão' : isOnlineTrack(track) ? 'Online' : 'No aparelho';
  const tracks = () => new Map([...data.onlineTracks, ...data.tracks].map(track => [track.uri, track]));
  const collection = () => [...data.albums, ...data.playlists].find(item => item.id === selected) || knownCollections.get(selected);
  const collectionUris = item => Array.isArray(item.trackUris) ? item.trackUris.filter(uri => typeof uri === 'string') : [];
  function clock(ms) { const s = Math.floor(Math.max(0, Number(ms) || 0) / 1000); return s >= 3600 ? `${Math.floor(s / 3600)}:${String(Math.floor(s % 3600 / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}` : `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`; } // taste-skill-ignore: real playback clocks
  function cover(track, cls = '', print = 'record') {
    const box = n('span', 'music-art ' + cls); box.setAttribute('aria-hidden', 'true');
    // Native artwork and search thumbnails are the only image routes accepted here.
    const image = track && typeof track.artworkPath === 'string' && /^https:\/\/slasher\.local\/artwork\/[a-f0-9]{64}$/.test(track.artworkPath) ? track.artworkPath : '';
    const thumbnail = track && typeof track.thumbnailPath === 'string' && /^https:\/\/slasher\.local\/thumbnail\/[A-Za-z0-9_-]{11}$/.test(track.thumbnailPath) && isOnlineTrack(track) && track.thumbnailPath.endsWith(track.uri.slice(-11)) ? track.thumbnailPath : '';
    const playlistCover = track?.type === 'playlist' && typeof track.coverPath === 'string' &&
      /^https:\/\/slasher\.local\/playlist-cover\/[a-f0-9]{64}\/[a-f0-9]{64}\/\d{1,19}$/.test(track.coverPath) ? track.coverPath : '';
    const path = playlistCover || image || thumbnail;
    const fallback = () => { box.replaceChildren(svg(print)); box.classList.add('is-fallback'); };
    if (path) {
      const art = n('img');
      art.alt = ''; art.loading = 'lazy'; art.decoding = 'async'; art.referrerPolicy = 'no-referrer';
      if (path === image && thumbnail) art.addEventListener('error', () => {
        art.addEventListener('error', fallback, { once: true });
        art.src = thumbnail;
      }, { once: true });
      else art.addEventListener('error', fallback, { once: true });
      art.src = path; box.append(art);
    } else fallback();
    return box;
  }
  function read(force = false) {
    if (!bridge || typeof bridge.getMusicState !== 'function') { $('#music-native-notice').hidden = false; $('#music-native-notice').textContent = 'Sua biblioteca de música está disponível no APK atualizado do Slasher.'; render(); return; }
    try { const raw = bridge.getMusicState(); if (!raw) return; const next = JSON.parse(raw); pageScope = next.accountScope || pageScope; if (next.error) throw new Error('Music state unavailable'); if (!readPlayback()) renderNowPlaying(next.nowPlaying); renderContinue(next.continueListening); $('#music-native-notice').hidden = true; const normalized = JSON.stringify({tracks:next.tracks,onlineTracks:next.onlineTracks,suggestions:next.suggestions,albums:next.albums,playlists:next.playlists}); if (!force && normalized === rawState) { renderOffline(); return; } rawState = normalized; data = { tracks: Array.isArray(next.tracks) ? next.tracks.filter(isLocalTrack).slice(0, 500) : [], onlineTracks: Array.isArray(next.onlineTracks) ? next.onlineTracks.filter(isOnlineTrack).slice(0, 1000) : [], suggestions: Array.isArray(next.suggestions) ? next.suggestions.filter(isTrack).slice(0, 12) : [], albums: Array.isArray(next.albums) ? next.albums.filter(c => c && typeof c.id === 'string').slice(0, 100) : [], playlists: Array.isArray(next.playlists) ? next.playlists.filter(c => c && typeof c.id === 'string').slice(0, 100) : [] }; $('#music-native-notice').hidden = true; render(); } catch (_) { $('#music-native-notice').hidden = false; $('#music-native-notice').textContent = 'Não foi possível atualizar suas músicas. Toque em Atualizar para tentar de novo.'; }
  }
  function renderContinue(value) {
    const root=$('#music-continue');if(!root)return;
    root.hidden=Boolean(nowPlaying)||!value||value.scope!==pageScope||(!value.queueId&&!value.recovered)||Number(value.total)<=0;
    if(root.hidden){root.replaceChildren();return;}
    const open=button('',()=>call('resumeQueue',false),'music-continue-open');open.dataset.continue='open';open.setAttribute('aria-label',(value.recovered ? 'Abrir música salva: ' : 'Abrir fila salva: ')+text(value.title,'Música'));
    const copy=n('span','music-now-copy');copy.append(n('span','music-now-label','Continuar ouvindo'),n('strong','',text(value.title,'Música')),n('span','meta',`${clock(value.positionMs)} · ${text(value.artist,'Sua fila')} · ${count(Number(value.total)||0,'música')}`));open.append(cover(value),copy);
    const play=button('Continuar reprodução',()=>call('resumeQueue',true),'icon-button','play');play.dataset.continue='play';play.disabled=Boolean(value.missing);root.replaceChildren(open,play);
  }
  function readPlayback() {
    if (typeof bridge?.getPlaybackState !== 'function') return false;
    try { renderNowPlaying(JSON.parse(bridge.getPlaybackState())); } catch (_) { renderNowPlaying(null); }
    return true;
  }
  function playbackCommand(action) {
    const raw = call('musicCommand', action);
    try {
      if (raw && !JSON.parse(raw).ok) ui.toast('Não foi possível alterar a reprodução.');
    } catch (_) { ui.toast('Não foi possível confirmar a reprodução.'); }
    setTimeout(() => {
      if (!readPlayback()) read();
    }, 120);
  }
  function renderNowPlaying(value) {
    const scope = ui.accountScope() || pageScope;
    const current = value?.active && isTrack(value) && (!value.scope || value.scope === scope) ? value : null;
    nowPlaying = current;
    // Position reports don't need to touch the dock layout or restart its animations.
    const duration = Number(current?.duration || current?.durationMs) || 0;
    if (playbackProgress.hidden !== (duration <= 0)) playbackProgress.hidden = duration <= 0;
    if (duration > 0) {
      const position = Math.max(0, Math.min(duration, Number(current.positionMs) || 0));
      if (playbackProgress.max !== duration) playbackProgress.max = duration;
      if (playbackProgress.value !== position) playbackProgress.value = position;
    }
    const canSkip = Boolean(current && (current.canSkipNext || Number(current.queueTotal) > 1 &&
      (Number(current.globalIndex) + 1 < Number(current.queueTotal) || current.repeatMode === 'all')));
    const signature = JSON.stringify(current ? {uri:current.uri,title:current.title,artist:current.artist,
      playing:current.playing,status:current.status,error:current.error,
      artworkPath:current.artworkPath,thumbnailPath:current.thumbnailPath,canSkip} : null);
    if (signature === nowSignature) return;
    nowSignature = signature;
    const strip = playbackDock;
    const controls = $('.playback-dock-controls', strip);
    const dockArt = $('.playback-dock-art', strip);
    strip.hidden = !current;
    document.body.classList.toggle('has-playback-dock', Boolean(current));
    const focused = strip.contains(document.activeElement) ? document.activeElement.dataset.nowAction : '';
    if (!current) {
      controls.replaceChildren();
      dockArt.replaceChildren();
      updateListeningRows();
      return;
    }
    const open = button('', () => call('resumeMusic'), 'music-now-open');
    open.dataset.nowAction = 'open';
    open.setAttribute('aria-label', 'Reabrir reprodutor: ' + text(current.title, 'Música'));
    const status = String(current.status || '').toLowerCase();
    const preparing = ['loading', 'preparing', 'resolving', 'buffering'].includes(status);
    const failed = Boolean(current.error || status === 'error');
    const copy = n('span', 'music-now-copy');
    copy.append(n('strong', '', text(current.title, 'Música sem título')),
      n('span', 'meta', failed ? 'Falha na reprodução' : preparing ? 'Carregando áudio…' : text(current.artist || 'Áudio')));
    const albumArt = cover(current);
    const meter = n('span', 'music-meter');
    meter.setAttribute('aria-hidden', 'true');
    meter.hidden = !current.playing || failed || preparing;
    meter.append(n('i'), n('i'), n('i'));
    open.append(albumArt, copy, meter);
    const image = albumArt.querySelector('img');
    if (!image) dockArt.replaceChildren();
    else if (dockArt.firstElementChild?.src !== image.src) {
      const ambient = n('img');
      ambient.alt = '';
      ambient.decoding = 'async';
      ambient.src = image.src;
      ambient.addEventListener('error', () => ambient.remove(), { once: true });
      dockArt.replaceChildren(ambient);
    }
    const toggle = button(current.playing ? 'Pausar música' : 'Reproduzir música',
      () => playbackCommand('toggle'), 'icon-button music-now-toggle', current.playing ? 'pause' : 'play');
    toggle.dataset.nowAction = 'toggle';
    toggle.disabled = failed || preparing && !current.playing;
    const next = button('Próxima música', () => playbackCommand('next'), 'icon-button', 'next');
    next.dataset.nowAction = 'next';
    next.disabled = !canSkip;
    controls.replaceChildren(open, toggle, next);
    if (focused) controls.querySelector(`[data-now-action="${focused}"]`)?.focus({ preventScroll: true });
    updateListeningRows();
  }
  function playTrack(track) { call(isOnlineTrack(track) ? 'playMusic' : 'open', track.uri); setTimeout(() => read(), 120); }
  function trackRow(track, options = {}) {
    const row = n('article', 'music-track' + (options.collection ? ' collection-track' : '')); row.dataset.uri = track.uri || '';row.dataset.trackKey=track.trackKey||track.id||'';
    const missing = Boolean(options.missing); row.append(cover(missing ? null : track));
    const body = n('div', 'music-track-body'); body.append(n('p', 'music-track-title', text(track.title, missing ? 'Música indisponível' : 'Música sem título')));
    const info = missing ? 'Arquivo indisponível neste aparelho.' : [text(track.artist, 'Artista não informado'), Number(track.durationMs) > 0 ? clock(track.durationMs) : '', availability(track)].filter(Boolean).join(' · '); body.append(n('p', 'music-track-meta', info));
    if(track.offlineState){const labels={offline:'Salva no aparelho',queued:'Na fila para baixar',running:'Baixando',paused:'Download pausado',converting:'Preparando MP3',merging:'Preparando arquivo',exporting:'Salvando no aparelho',exportFailed:'Escolha uma pasta no aparelho',failed:'Download não concluído',canceled:'Download cancelado'};body.append(n('p','music-track-meta music-track-offline',text(track.offlineReason)||labels[track.offlineState]||'Download pendente'));}
    row.append(body);
    const actions = n('div', 'music-track-actions');
    if (!missing) actions.append(button(`Reproduzir ${text(track.title, 'música')}`, () => options.collection ? call('playCollection', options.collection.id, track.uri) : playTrack(track), 'icon-button music-play', 'play'));
    if (options.collection) {
      const item = options.collection, uris = collectionUris(item), index = Number.isInteger(track.memberIndex)?track.memberIndex:uris.indexOf(track.uri);
      const reference = track.trackKey || track.uri;
      if (item.type === 'playlist') { const up = button('Mover para cima', () => mutate('moveCollectionTrack', item.id, reference, -1), 'icon-button', 'up'); up.disabled = index <= 0; const down = button('Mover para baixo', () => mutate('moveCollectionTrack', item.id, reference, 1), 'icon-button', 'down'); down.disabled = index < 0 || index === Number(item.trackCount||uris.length) - 1; actions.append(up, down); }
      actions.append(button('Remover da coleção', () => { if (mutate('removeFromCollection', item.id, reference)) ui.toast('Música removida da coleção.'); }, 'icon-button', 'remove'));
    } else actions.append(button('Opções de ' + text(track.title, 'música'), () => savedOptions(track), 'icon-button music-add', 'more'));
    row.append(actions); return row;
  }
  function renderLocal() {
    const suggestions = (data.suggestions.length ? data.suggestions : data.tracks).slice(0, 4);
    $('#music-local-cards').classList.toggle('is-empty', !suggestions.length);
    $('#music-local-cards').replaceChildren(...(suggestions.length ? suggestions.map(track => {
      const card = button('', () => playTrack(track), 'music-cover-card'); card.setAttribute('aria-label', 'Reproduzir ' + text(track.title, 'música')); card.append(cover(track), n('strong', '', text(track.title, 'Música sem título')), n('span', 'meta', text(track.artist, 'Artista não informado'))); return card;
    }) : [empty('Sua música no aparelho', 'Suas faixas baixadas ficam disponíveis aqui.', 'Adicionar arquivo', () => call('importFile'))]));
    const online = data.onlineTracks.slice(0, 4); $('#music-saved-online').hidden = !online.length;
    $('#music-online-cards').replaceChildren(...online.map(track => { const card = button('', () => playTrack(track), 'music-cover-card'); card.setAttribute('aria-label', 'Ouvir ' + text(track.title, 'música')); card.append(cover(track), n('strong', '', text(track.title, 'Música sem título')), n('span', 'meta', text(track.artist, 'Artista não informado') + ' · ' + availability(track))); return card; }));

    if (bridge && typeof bridge.requestMusicPage === 'function') { renderMusicPage(); return; }
    $('#music-track-list').replaceChildren(empty('Sua biblioteca', 'Atualize o APK para abrir suas músicas.', 'Adicionar arquivo', () => call('importFile')));
  }
  function libraryKind() { return $('#music-library-kind')?.value || 'tracks'; }
  function requestPage(kind = libraryKind(), offset = 0, append = false) {
    clearTimeout(pageTimer);
    const query = kind.startsWith('collection:') || ['playlists','albums'].includes(kind) ? '' : $('#music-filter').value.trim();
    const sort = $('#music-library-sort')?.value || 'title';
    const requestId = `library_${Date.now()}_${++sequence}`;
    paged = {kind,query,sort,items:append?paged.items:[],total:append?paged.total:0,nextOffset:-1,offset,status:'loading',requestId,scope:pageScope,append};
    renderMusicPage();
    call('requestMusicPage', JSON.stringify({kind,query,sort,offset,limit:50}), requestId);
  }
  function pageReply(result) {
    if (result.requestId !== paged.requestId || result.scope !== paged.scope || paged.scope !== pageScope) return;
    if (result.error) { paged={...paged,status:'error',requestId:'',error:text(result.error)}; renderMusicPage(); return; }
    const fresh=Array.isArray(result.items)?result.items:[];
    let items=paged.append?[...paged.items,...fresh]:fresh;
    // Keep at most four pages in the DOM; older pages remain in the indexed native library.
    if(items.length>200)items=items.slice(-200);
    paged={...paged,status:'ready',items,total:Math.max(0,Number(result.total)||0),nextOffset:Number.isInteger(result.nextOffset)?result.nextOffset:-1,revision:result.revision,requestId:''};
    if(['playlists','albums'].includes(paged.kind)){const field=paged.kind;const map=new Map(data[field].map(c=>[c.id,c]));for(const c of items){map.set(c.id,c);knownCollections.set(c.id,c);}data[field]=[...map.values()];}
    if (result.collection?.id === selected && paged.kind === 'collection:' + selected) {
      const item = result.collection;
      knownCollections.set(item.id, item);
      const group = item.type === 'playlist' ? 'playlists' : 'albums';
      data[group] = data[group].map(row => row.id === item.id ? item : row);
      $('#music-collection-cover').replaceChildren(collectionArt(item, tracks()));
    }
    renderMusicPage();
  }
  function savedOptions(track) {
    const content=n('div','music-song-options');const key=track.trackKey||track.id;
    content.append(button(track.favorite?'Remover dos favoritos':'Adicionar aos favoritos',()=>{if(mutate('libraryAction',JSON.stringify({action:'favorite',trackKey:key,enabled:!track.favorite}))){ui.closeModal('#music-dialog');requestPage(paged.kind||libraryKind());}},'music-dialog-row'),button('Adicionar à playlist ou álbum',()=>chooseCollection(track),'music-dialog-row'));
    if(track.artist)content.append(button('Ver artista · '+text(track.artist),()=>{ui.closeModal('#music-dialog');showTab('downloaded');requestPage('artist:'+(track.artistId||'name:'+String(track.artist).normalize('NFD').replace(/\p{M}+/gu,'').toLowerCase()));},'music-dialog-row'));
    if (key && !track.missing) content.prepend(button('Tocar músicas parecidas', () => {
      ui.closeModal('#music-dialog');
      playMix(key);
    }, 'music-dialog-row'));
    if (key) addPreferenceActions(content, track);
    dialog('Sua música',text(track.title),content);
  }
  function renderMusicPage() {
    if(!paged.kind)return;
    const isCollection=paged.kind.startsWith('collection:'),isGroups=['playlists','albums'].includes(paged.kind);
    const root=$(isCollection?'#music-collection-tracks':isGroups?'#music-collection-grid':'#music-track-list');
    const rows=[];
    const trackMap = isGroups ? tracks() : null;
    for(const item of paged.items){
      if(paged.kind==='artists'){
        const row=button('',()=>requestPage('artist:'+item.id),'music-artist-row');row.append(n('strong','',text(item.name,'Artista')),n('span','meta',count(Number(item.trackCount)||0,'música')));rows.push(row);
      }else if(paged.kind==='duplicates'){
        const copies=Array.isArray(item.copies)?item.copies:[];const row=n('article','music-duplicate-row');row.append(n('strong','',count(copies.length,'cópia')),n('p','meta','Arquivos com o mesmo conteúdo. Os arquivos são mantidos no aparelho.'));
        const target=copies[0]?.trackKey;if(target)row.append(button('Agrupar referências',()=>{if(mutate('libraryAction',JSON.stringify({action:'consolidate',sha256:item.sha256,trackKey:target})))ui.toast('Referências agrupadas. Seus arquivos foram mantidos.');},'text-button'));rows.push(row);
      }else if(isGroups){
        rows.push(collectionCard(item, trackMap));
      }else rows.push(trackRow(item,{collection:isCollection?collection():null,missing:Boolean(item.missing)}));
    }
    if(paged.status==='loading'){const status=n('p','music-page-status meta','Carregando músicas…');status.setAttribute('role','status');rows.push(status);}
    else if(paged.status==='error')rows.push(empty('Não foi possível carregar',paged.error,'Tentar novamente',()=>requestPage(paged.kind,paged.offset)));
    else if (!rows.length) {
      if (isGroups) {
        rows.push(empty(paged.kind === 'albums' ? 'Seu primeiro álbum' : 'Sua primeira playlist',
          'Crie uma coleção para reunir suas músicas.'));
      } else if (isCollection) {
        rows.push(empty('Adicione a primeira música', 'Escolha faixas da biblioteca ou salve uma música pela busca.'));
      } else if (paged.query) {
        rows.push(empty('Nenhuma música por aqui', 'Tente outro título ou artista.', 'Limpar filtro', () => {
          $('#music-filter').value = '';
          requestPage();
        }));
      } else if (paged.kind === 'duplicates') {
        rows.push(empty('Nenhuma cópia encontrada', 'Arquivos com o mesmo conteúdo aparecem aqui.'));
      } else {
        rows.push(empty(paged.kind === 'favorites' ? 'Suas favoritas ficam aqui' : 'Nenhuma música por aqui',
          paged.kind === 'favorites' ? 'Marque uma música como favorita no menu de opções.' : 'Salve uma música pela busca ou adicione um arquivo.',
          'Buscar música', () => { showTab('suggestions'); $('#music-query').focus(); }));
      }
    }
    if(paged.status==='ready'&&paged.nextOffset>=0)rows.push(button('Mostrar mais músicas',()=>requestPage(paged.kind,paged.nextOffset,true),'text-button music-show-more'));
    root.setAttribute('aria-busy',String(paged.status==='loading'));root.replaceChildren(...rows);
    const loadedEnd=paged.status==='ready'?(paged.nextOffset<0?paged.total:paged.nextOffset):paged.offset;
    if(!isCollection&&!isGroups)$('#music-track-count').textContent=paged.total?`${Math.max(1,loadedEnd-paged.items.length+1).toLocaleString('pt-BR')}–${loadedEnd.toLocaleString('pt-BR')} de ${count(paged.total,'música')}`:'0 músicas';
    if(isCollection){if(paged.status==='ready')$('#music-collection-meta').textContent=count(paged.total,'música');$('#music-collection-play').disabled=paged.total===0;renderOffline();}
  }
  const offlineLabels={offline:'Salva no aparelho',queued:'Na fila para baixar',running:'Baixando',paused:'Download pausado',converting:'Preparando MP3',merging:'Preparando arquivo',exporting:'Salvando no aparelho',exportFailed:'Escolha uma pasta no aparelho',failed:'Download não concluído',canceled:'Download cancelado'};
  function refreshOfflineMembers(pinned){
    const root=$('#music-collection-tracks');if(!pinned){$$('.music-track-offline',root).forEach(el=>el.remove());return;}
    if(!bridge||typeof bridge.getOfflineMemberStates!=='function'||paged.kind!=='collection:'+selected||paged.status!=='ready')return;
    const scope=pageScope,id=selected,keys=paged.items.map(item=>item.trackKey||item.id).filter(Boolean).slice(0,200);
    try{const result=JSON.parse(bridge.getOfflineMemberStates(scope,id,JSON.stringify(keys))||'{}');if(result.ok===false||result.scope!==pageScope||result.collectionId!==selected)return;const byKey=new Map((result.items||[]).map(item=>[item.trackKey,item]));for(const row of $$('.music-track',root)){const item=byKey.get(row.dataset.trackKey);if(!item)continue;let label=$('.music-track-offline',row);if(!item.offlineState){label?.remove();continue;}if(!label){label=n('p','music-track-meta music-track-offline');$('.music-track-body',row).append(label);}const value=text(item.offlineReason)||offlineLabels[item.offlineState]||'Download pendente';if(label.textContent!==value)label.textContent=value;}}catch(_){/* Keep the last valid display until the next scoped refresh. */}
  }
  function renderOffline() {
    const root=$('#music-offline'), item=collection(), toggle=$('#music-offline-toggle');
    root.hidden=!item||!['playlist','album'].includes(tab)||!bridge||typeof bridge.getOfflinePlaylist!=='function';
    if(root.hidden){toggle.checked=false;return;}
    const scope=pageScope,id=item.id;
    try{const result=JSON.parse(bridge.getOfflinePlaylist(scope,id)||'{}');if(scope!==pageScope||id!==selected||result.scope!==scope||result.collectionId!==id){toggle.checked=false;toggle.disabled=true;return;}
      toggle.disabled=false;toggle.checked=Boolean(result.pinned);
      $('#music-offline-status').textContent=`${Number(result.savedCount)||0} de ${Number(result.totalCount)||0} músicas no aparelho`+(Number(result.failedCount)>0?` · ${Number(result.failedCount)} não concluída(s)`:'');
      const size=Number(result.estimatedAdditionalBytes),unknown=result.estimatedAdditionalBytes==null||Number(result.unknownSizeCount)>0;
      $('#music-offline-estimate').textContent=unknown?'Tamanho total ainda desconhecido. A estimativa inclui preparo e cópia.':`Estimativa: ${(size/1048576).toLocaleString('pt-BR',{maximumFractionDigits:1})} MB adicionais, incluindo preparo e cópia.`;
      $('#music-offline-retry').hidden=!result.pinned||!(Number(result.failedCount)>0);refreshOfflineMembers(Boolean(result.pinned));
    }catch(_){toggle.disabled=true;$('#music-offline-status').textContent='Não foi possível atualizar os downloads desta playlist.';}
  }
  function collectionArt(item, trackMap) {
    if (item.type === 'playlist') return cover(item.coverPath ? item : item.firstTrack);
    return cover(item.coverPath ? item : collectionUris(item).map(uri => trackMap.get(uri)).find(Boolean) || item);
  }
  function collectionCard(item, map) {
    const card = button('', () => { selected = item.id; renderCollections(); }, 'music-collection-card');
    card.dataset.collection = item.id;
    card.append(collectionArt(item, map), n('strong', '', text(item.name, 'Sem nome')),
      n('span', 'meta', count(Number(item.trackCount ?? collectionUris(item).length) || 0, 'música')));
    return card;
  }
  function renderCollections() {
    const type = tab === 'playlist' ? 'playlist' : 'album', list = type === 'album' ? data.albums : data.playlists;
    const item = collection(); const detail = item && item.type === type;
    renderOffline();
    $('#music-collection-overview').hidden = Boolean(detail); $('#music-collection-detail').hidden = !detail;
    $('#music-create').textContent = type === 'album' ? 'Criar álbum' : 'Criar playlist';
    $('#music-collection-count').textContent = count(list.length, type === 'album' ? 'álbum' : 'playlist', type === 'album' ? 'álbuns' : 'playlists');
    $('#music-collection-help').textContent = type === 'album' ? 'Álbuns são grupos de músicas que você organiza aqui.' : 'Monte uma sequência e ajuste a ordem das músicas.';
    $('#music-collection-help').hidden = !list.length;
    const map = tracks();
    if (detail) {
      $('#music-collection-name').textContent = text(item.name);
      const description = $('#music-collection-description');
      description.textContent = text(item.description);
      description.hidden = !description.textContent;
      $('#music-collection-meta').textContent = count(Number(item.trackCount ?? collectionUris(item).length) || 0, 'música');
      $('#music-collection-cover').replaceChildren(collectionArt(item, map));
      $('#music-collection-rename').textContent = type === 'playlist' ? 'Editar playlist' : 'Renomear';
    }
    if (bridge && typeof bridge.requestMusicPage === 'function') {
      const kind = detail ? 'collection:' + item.id : type === 'album' ? 'albums' : 'playlists';
      if (detail) $('#music-collection-limit').hidden = true;
      if (['album','playlist'].includes(tab) && paged.kind !== kind) requestPage(kind);
      else if (paged.kind === kind) renderMusicPage();
      return;
    }
    $('#music-collection-grid').replaceChildren(...(list.length ? list.map(item => collectionCard(item, map)) :
      [empty(type === 'album' ? 'Seu primeiro álbum' : 'Sua primeira playlist', 'Escolha músicas da biblioteca e organize a ordem.', type === 'album' ? 'Criar álbum' : 'Criar playlist', () => collectionName(type))]));
    if (!detail) return;
    const uris = collectionUris(item), found = uris.filter(uri => map.has(uri)).length;
    const online = uris.filter(uri => isOnlineTrack(map.get(uri)) && !map.get(uri).downloaded).length;
    $('#music-collection-name').textContent = text(item.name); $('#music-collection-meta').textContent = count(uris.length, 'música') + (online ? ` · ${online.toLocaleString('pt-BR')} online` : '') + (uris.length > found ? ` · ${count(uris.length - found, 'indisponível', 'indisponíveis')}` : ''); $('#music-collection-play').disabled = found === 0; $('#music-collection-limit').hidden = found <= 50;
    $('#music-collection-tracks').replaceChildren(...(uris.length ? uris.map(uri => trackRow(map.get(uri) || { uri }, { collection: item, missing: !map.has(uri) })) : [empty('Escolha as músicas deste ' + (type === 'album' ? 'álbum' : 'playlist'), 'Pesquise para adicionar uma música online ou escolha da sua biblioteca.', 'Adicionar músicas', () => addTracks(item))]));
  }
  function render() { renderLocal(); renderCollections(); }
  function revealSelection(control) {
    const strip = control.parentElement;
    if (strip.scrollWidth <= strip.clientWidth) return;
    const item = control.getBoundingClientRect();
    const viewport = strip.getBoundingClientRect();
    if (item.left >= viewport.left && item.right <= viewport.right) return;
    strip.scrollBy({
      left: item.left + item.width / 2 - viewport.left - viewport.width / 2,
      behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth'
    });
  }
  function showTab(value) {
    tab = ['suggestions', 'downloaded', 'album', 'playlist', 'capsule'].includes(value) ? value : 'suggestions'; selected = null;
    $$('[data-music-tab]').forEach(b => b.setAttribute('aria-pressed', String(b.dataset.musicTab === tab)));
    revealSelection($('[data-music-tab][aria-pressed="true"]'));
    $('#music-suggestions').hidden = tab !== 'suggestions'; $('#music-downloaded').hidden = tab !== 'downloaded'; $('#music-collections').hidden = !['album', 'playlist'].includes(tab); $('#music-capsule').hidden = tab !== 'capsule'; render();
    if (tab === 'downloaded') requestPage();
    if (tab === 'suggestions' && location.hash.startsWith('#musica')) {
      if (dailyMix.status === 'idle') loadDailyMix();
      loadGenreMixes();
    }
    if (tab === 'capsule') {
      window.dispatchEvent(new CustomEvent('slasher-capsule-open'));
      // journey.js owns these controls on devices with the unified capsule API.
      if (typeof bridge?.getTimeCapsuleState !== 'function') {
        loadAvailableMonths();
      }
    }
    if (tab !== 'suggestions') cancelDiscovery();
  }
  function dialog(title, description, content) { const alreadyOpen = !$('#music-dialog').hidden; $('#music-dialog-title').textContent = title; $('#music-dialog-description').textContent = description; $('#music-dialog-content').replaceChildren(content); if (!alreadyOpen) ui.openModal('#music-dialog'); else { const focus = content.querySelector('input,button'); if (focus) focus.focus(); } }
  function editPlaylist(item) {
    const scope = pageScope;
    const form = n('form', 'music-name-form playlist-editor');
    const coverRow = n('div', 'playlist-cover-editor');
    const coverActions = n('div');
    const choose = button(item.coverPath ? 'Trocar capa' : 'Adicionar capa',
      () => call('choosePlaylistCover', scope, item.id), 'secondary-button');
    const remove = button('Remover capa', () => call('removePlaylistCover', scope, item.id));
    coverActions.append(choose, remove);
    const updateCover = value => {
      coverRow.replaceChildren(collectionArt(value, tracks()), coverActions);
      choose.textContent = value.coverPath ? 'Trocar capa' : 'Adicionar capa';
      remove.hidden = !value.coverPath;
    };
    updateCover(item);
    const nameLabel = n('label', '', 'Nome da playlist');
    const name = n('input');
    name.id = 'playlist-name'; nameLabel.htmlFor = name.id; name.required = true; name.maxLength = 80; name.value = text(item.name);
    const descriptionLabel = n('label', '', 'Descrição');
    const description = n('textarea');
    description.id = 'playlist-description'; descriptionLabel.htmlFor = description.id;
    description.maxLength = 500; description.rows = 3; description.value = text(item.description);
    const error = n('p', 'field-error');
    error.setAttribute('role', 'alert'); error.hidden = true;
    const submit = button('Salvar', () => {}, 'primary-button');
    submit.type = 'submit';
    form.append(coverRow, nameLabel, name, descriptionLabel, description, error, submit);
    form.dataset.playlistId = item.id;
    form.addEventListener('playlist-cover', event => updateCover(event.detail));
    form.addEventListener('submit', event => {
      event.preventDefault();
      const nextName = name.value.trim(), nextDescription = description.value.trim();
      if (!nextName) { name.focus(); return; }
      if (!mutate('customizePlaylist', scope, item.id, nextName, nextDescription)) {
        error.textContent = mutationError; error.hidden = false; return;
      }
      updatePlaylist(item.id, {name: nextName, description: nextDescription});
      ui.closeModal('#music-dialog');
      ui.toast('Playlist atualizada.');
    });
    dialog('Editar playlist', '', form);
  }
  function updatePlaylist(id, fields) {
    const item = data.playlists.find(row => row.id === id) || knownCollections.get(id);
    if (!item) return null;
    const next = {...item, ...fields};
    data.playlists = data.playlists.map(row => row.id === id ? next : row);
    knownCollections.set(id, next);
    if (paged.kind === 'playlists') paged.items = paged.items.map(row => row.id === id ? next : row);
    renderCollections();
    return next;
  }
  function collectionName(type, item, after) {
    const form = n('form', 'music-name-form'); const label = n('label', '', type === 'album' ? 'Nome do álbum' : 'Nome da playlist'); const input = n('input'); input.id = 'music-name'; input.type = 'text'; input.maxLength = 160; input.value = item ? text(item.name) : ''; input.autocomplete = 'off'; label.htmlFor = input.id;
    const error = n('p', 'field-error'); error.setAttribute('role', 'alert'); error.hidden = true; const submit = button(item ? 'Salvar nome' : type === 'album' ? 'Criar álbum' : 'Criar playlist', () => {}, 'primary-button'); submit.type = 'submit'; form.append(label, input, error, submit);
    form.addEventListener('submit', event => { event.preventDefault(); const value = input.value.trim(); if (!value || [...value].length > 80 || /[\x00-\x1f\x7f]/.test(value)) { error.textContent = 'Use um nome de 1 a 80 caracteres.'; error.hidden = false; input.focus(); return; } const answer = item ? mutate('renameCollection', item.id, value) : mutate('createCollection', type, value); if (!answer) { error.textContent = mutationError; error.hidden = false; input.setAttribute('aria-invalid', 'true'); input.focus(); return; } ui.closeModal('#music-dialog'); ui.toast(item ? 'Nome atualizado.' : type === 'album' ? 'Álbum criado.' : 'Playlist criada.'); if (after) after(answer.id); });
    dialog(item ? 'Renomear ' + (type === 'album' ? 'álbum' : 'playlist') : type === 'album' ? 'Criar álbum' : 'Criar playlist', '', form); setTimeout(() => input.focus(), 0);
  }
  function chooseCollection(track, playlistsOnly = false) {
    const content = n('div', 'music-choose-collection');
    for (const [type, label, list] of [['album', 'Álbuns', data.albums], ['playlist', 'Playlists', data.playlists]]) {
      if (playlistsOnly && type !== 'playlist') continue;
      content.append(n('h3', '', label));
      list.forEach(item => { const added = collectionUris(item).includes(track.uri); const b = button(text(item.name) + (added ? ' · Adicionada' : ''), () => { if (mutate('addToCollection', item.id, track.uri)) { ui.closeModal('#music-dialog'); ui.toast('Música adicionada.'); } }, 'music-dialog-row'); b.disabled = added; content.append(b); });
      content.append(button(type === 'album' ? 'Criar álbum' : 'Criar playlist', () => collectionName(type, null, id => { if (mutate('addToCollection', id, track.uri)) ui.toast('Música adicionada.'); }), 'text-button'));
    }
    dialog(playlistsOnly ? 'Adicionar à playlist' : 'Adicionar música', text(track.title, 'Escolha um álbum ou playlist.'), content);
  }
  function addTracks(item) {
    const content = n('div', 'music-add-tracks');
    content.append(button('Buscar uma música online', () => { ui.closeModal('#music-dialog'); showTab('suggestions'); $('#music-query').focus(); }, 'music-dialog-row music-search-online'));
    const available = [...tracks().values()];
    if (!available.length) content.append(empty('Sua próxima música começa na busca', 'Encontre uma faixa online ou adicione um arquivo do aparelho.', 'Adicionar arquivo', () => { ui.closeModal('#music-dialog'); call('importFile'); }));
    available.forEach(track => { const added = collectionUris(item).includes(track.uri); const b = button('', () => { if (mutate('addToCollection', item.id, track.uri)) { b.disabled = true; label.textContent = 'Adicionada'; ui.toast('Música adicionada.'); } }, 'music-dialog-track'); const body = n('span'); body.append(n('strong', '', text(track.title, 'Música sem título')), n('span', 'meta', text(track.artist, 'Artista não informado') + ' · ' + (availability(track)))); const label = n('span', 'music-add-label', added ? 'Adicionada' : 'Adicionar'); b.append(cover(track), body, label); b.disabled = added; content.append(b); });
    dialog('Adicionar músicas', text(item.name), content);
  }
  function deleteCollection() { const item = collection(); if (!item) return; const content = n('div', 'dialog-actions'); content.append(button('Cancelar', () => ui.closeModal('#music-dialog'), 'secondary-button'), button('Excluir ' + (item.type === 'album' ? 'álbum' : 'playlist'), () => { if (mutate('deleteCollection', item.id)) { selected = null; ui.closeModal('#music-dialog'); render(); ui.toast('Coleção excluída. Seus arquivos continuam na biblioteca.'); } }, 'primary-button')); dialog('Excluir “' + text(item.name) + '”?', 'As músicas continuam na sua biblioteca.', content); }
  function cancelDiscovery() { if (discovery.status !== 'loading') return; clearTimeout(timer); call('cancelSearch'); discovery = { ...discovery, status: 'canceled', requestId: '', items: [] }; renderDiscovery(); }
  function search(raw) {
    const query = String(raw || '').trim(); if (!query || [...query].length > 200 || /[\x00-\x1f\x7f]/.test(query)) { $('#music-search-error').textContent = 'Digite uma busca de até 200 caracteres.'; $('#music-search-error').hidden = false; $('#music-query').focus(); return; }
    cancelDiscovery(); clearTimeout(timer); if (ui.dismissToast) ui.dismissToast(); $('#music-search-error').hidden = true; $('#music-query').value = query; const requestId = `music_${Date.now()}_${++sequence}`; discovery = { status: 'loading', query, requestId, items: [], error: '' }; renderDiscovery();
    if (!bridge || typeof bridge.searchYoutube !== 'function') { discovery = { ...discovery, status: 'error', requestId: '', error: 'Abra o APK atualizado do Slasher para pesquisar no YouTube.' }; renderDiscovery(); return; }
    call('searchYoutube', query, requestId); timer = setTimeout(() => { if (discovery.requestId !== requestId || discovery.status !== 'loading') return; call('cancelSearch'); discovery = { ...discovery, status: 'error', requestId: '', error: 'O YouTube demorou para responder. Verifique sua conexão e tente de novo.' }; renderDiscovery(); }, 75000);
  }
  function discoveryReply(result) {
    if (discovery.status !== 'loading' || result.requestId !== discovery.requestId || result.query !== discovery.query) return; clearTimeout(timer); const seen = new Set(); const items = [];
    for (const item of (Array.isArray(result.items) ? result.items : []).slice(0, 100)) { if (!item || typeof item.url !== 'string' || !/^https:\/\/www\.youtube\.com\/watch\?v=[A-Za-z0-9_-]{11}$/.test(item.url) || seen.has(item.url)) continue; seen.add(item.url); items.push(item); if (items.length === 20) break; }
    discovery = { ...discovery, status: result.error ? 'error' : 'ready', requestId: '', items: result.error ? [] : items, error: typeof result.error === 'string' ? result.error : '' }; renderDiscovery();
  }
  function resultTrack(item) { return { uri: item.url, title: text(item.title, 'Música sem título'), artist: text(item.uploader, 'Artista não informado'), uploaderUrl: text(item.uploaderUrl), durationMs: Math.max(0, Number(item.durationSeconds) || 0) * 1000, mime: 'audio/mp4', thumbnailPath: item.thumbnailPath }; }
  function resultPayload(item) { return JSON.stringify({ url: item.url, title: text(item.title), uploader: text(item.uploader), uploaderUrl: text(item.uploaderUrl), durationSeconds: Math.max(0, Number(item.durationSeconds) || 0), thumbnailPath: item.thumbnailPath }); }
  function playResult(item, queue) {
    if (nowPlaying && nowPlaying.uri === item.url && !nowPlaying.error && !['error', 'loading', 'preparing', 'resolving'].includes(String(nowPlaying.status).toLowerCase())) { playbackCommand('toggle'); return; }
    const payload = JSON.parse(resultPayload(item));
    if (Array.isArray(queue) && queue.some(candidate => candidate.url === item.url)) payload.radioCandidates = queue.map(resultTrack);
    if (mutate('playOnlineTrack', JSON.stringify(payload))) {
      ui.toast('Preparando música…');
      setTimeout(() => { if (!readPlayback()) read(); }, 120);
    }
  }
  function saveResult(item) {
    const answer = mutate('registerOnlineTrack', resultPayload(item)); if (!answer) return;
    if (answer.uri !== item.url) { ui.toast('Não foi possível confirmar a música. Pesquise novamente.'); return; }
    const track = answer.track && isOnlineTrack(answer.track) ? answer.track : resultTrack(item); chooseCollection(track, true);
  }
  function listeningButton(item) {
    const control = button('', () => playResult(item, discovery.items), 'music-listen'); control.dataset.listen = item.url; control.dataset.songTitle = text(item.title, 'música'); setListeningButton(control); return control;
  }
  function setListeningButton(control) {
    const current = nowPlaying && nowPlaying.uri === control.dataset.listen ? nowPlaying : null;
    const pending = current && ['loading', 'preparing', 'resolving'].includes(String(current.status).toLowerCase());
    const playing = current && current.playing && !current.error;
    control.dataset.playing = String(Boolean(playing));
    const label = pending ? 'Preparando…' : playing ? 'Pausar' : 'Ouvir';
    control.disabled = Boolean(pending); control.setAttribute('aria-label', label + ' ' + control.dataset.songTitle); control.setAttribute('aria-busy', String(Boolean(pending)));
    control.replaceChildren(svg(playing ? 'pause' : 'play'), n('span', '', label));
  }
  function updateListeningRows() { $$('#music-discovery-results [data-listen]').forEach(setListeningButton); }
  function copyResult(item) { const raw = call('copyLink', item.url); if (raw === null) return; try { const answer = JSON.parse(raw); ui.toast(answer.ok ? 'Link copiado.' : answer.error || 'Não foi possível copiar o link.'); } catch (_) { ui.toast('Não foi possível confirmar a cópia.'); } }
  function resultOptions(item) {
    const content = n('div', 'music-song-options');
    content.append(button('Ouvir agora', () => { ui.closeModal('#music-dialog'); playResult(item, discovery.items); }, 'music-dialog-row'), button('Adicionar à playlist', () => saveResult(item), 'music-dialog-row'), button('Copiar link', () => copyResult(item), 'music-dialog-row'), button('Baixar MP3 ou MP4', () => { ui.closeModal('#music-dialog'); ui.resolveUrl(item.url); }, 'music-dialog-row'));
    content.append(button('Tocar músicas parecidas', () => {
      const answer = mutate('registerOnlineTrack', resultPayload(item));
      const seed = answer?.track?.trackKey;
      if (!seed) return;
      ui.closeModal('#music-dialog');
      playMix(seed);
    }, 'music-dialog-row'));
    dialog('Opções da música', text(item.title, 'Música'), content);
  }
  function resetDiscovery() {
    cancelDiscovery();
    discovery = { status: 'idle', query: '', requestId: '', items: [], error: '' };
    $('#music-query').value = '';
    $('#music-search-error').hidden = true;
    renderDiscovery();
    $('#music-query').focus();
  }
  const clearSearch = button('Limpar', resetDiscovery);
  clearSearch.id = 'music-search-clear';
  clearSearch.setAttribute('aria-label', 'Limpar busca de músicas');
  $('#music-search-cancel').after(clearSearch);
  function renderDiscovery() {
    const idle = discovery.status === 'idle';
    clearSearch.parentElement.hidden = idle;
    clearSearch.hidden = idle || discovery.status === 'loading';
    $('.music-connection-note').hidden = !discovery.items.length;
    $$('[data-music-query]').forEach(b => {
      b.classList.toggle('is-selected', b.dataset.musicQuery === discovery.query);
    });
    const loading = discovery.status === 'loading'; $('#music-search-cancel').hidden = !loading; $('#music-discovery-results').setAttribute('aria-busy', String(loading)); $('#music-discovery-summary').textContent = loading ? 'Pesquisando no YouTube…' : discovery.status === 'ready' ? count(discovery.items.length, 'resultado') : ''; $('#music-discovery-limit').hidden = discovery.status !== 'ready' || discovery.items.length < 20;
    const status = $('#music-discovery-status');
    if (loading) { const box = n('div', 'loading-row'); box.append(n('span', 'loader'), n('span', '', 'Buscando músicas…')); status.replaceChildren(box); }
    else if (discovery.status === 'error') status.replaceChildren(empty('A busca não foi concluída', discovery.error, 'Tentar novamente', () => search(discovery.query)));
    else if (discovery.status === 'canceled') status.replaceChildren(empty('Busca cancelada', 'Pesquise por outro nome ou tente de novo.', 'Tentar novamente', () => search(discovery.query)));
    else if (discovery.status === 'ready' && !discovery.items.length) status.replaceChildren(empty('Nenhum resultado encontrado', 'Tente outro título ou artista.', 'Editar busca', () => $('#music-query').focus()));
    else status.replaceChildren(); status.hidden = !status.childElementCount;
    $('#music-discovery-results').replaceChildren(...(discovery.status === 'ready' ? discovery.items.map(item => {
      const row = n('article', 'music-search-song'); row.dataset.url = item.url; row.setAttribute('role', 'listitem'); row.setAttribute('aria-label', text(item.title, 'Música sem título'));
      const body = n('div', 'music-song-copy'); body.append(n('p', 'music-song-title', text(item.title, 'Música sem título')), n('p', 'music-song-artist', text(item.uploader, 'Canal não informado')));
      const duration = Number(item.durationSeconds) > 0 ? clock(Number(item.durationSeconds) * 1000) + ' · ' : '';
      const meta = n('p', 'music-song-meta num', duration + 'YouTube');
      meta.append(n('span', 'music-source-mode', ' · Online'));
      body.append(meta);
      const actions = n('div', 'music-song-actions'), save = button('', () => saveResult(item), 'music-save'); save.append(svg('add'), n('span', '', 'Playlist')); save.setAttribute('aria-label', 'Adicionar ' + text(item.title, 'música') + ' a uma playlist'); actions.append(listeningButton(item), save);
      row.append(cover(resultTrack(item)), body, actions, button('Mais opções de ' + text(item.title, 'música'), () => resultOptions(item), 'icon-button music-song-more', 'more')); return row;
    }) : []));
  }
  $$('[data-music-tab]').forEach(b => b.addEventListener('click', () => showTab(b.dataset.musicTab)));
  $$('[data-music-go]').forEach(b => b.addEventListener('click', () => showTab(b.dataset.musicGo)));
  $('#music-filter').addEventListener('input', () => { clearTimeout(pageTimer); pageTimer=setTimeout(()=>requestPage(),160); });
  $('#music-library-kind')?.addEventListener('change',()=>requestPage());
  $('#music-library-sort')?.addEventListener('change',()=>requestPage());
  $('#music-refresh').addEventListener('click', () => { read(true); if(tab==='downloaded')requestPage(); if (tab === 'suggestions') { loadDailyMix(); loadGenreMixes(); if (discovery.query) search(discovery.query); } });
  $('#music-search-form').addEventListener('submit', event => { event.preventDefault(); search($('#music-query').value); });
  $('#music-query').addEventListener('input', event => {
    $('#music-search-error').hidden = true;
    if (!event.target.value && discovery.status !== 'idle') resetDiscovery();
  });
  $('#music-search-cancel').addEventListener('click', cancelDiscovery);
  $$('[data-music-query]').forEach(b => b.addEventListener('click', () => search(b.dataset.musicQuery)));
  $('#music-create').addEventListener('click', () => collectionName(tab === 'playlist' ? 'playlist' : 'album'));
  $('#music-offline-toggle').addEventListener('change',()=>{const item=collection();if(!item)return;const toggle=$('#music-offline-toggle');toggle.disabled=true;call('setOfflinePlaylist',pageScope,item.id,toggle.checked);});
  $('#music-offline-retry').addEventListener('click',()=>{const item=collection();if(item)call('setOfflinePlaylist',pageScope,item.id,true);});
  $('#music-collection-back').addEventListener('click', () => { selected = null; renderCollections(); });
  $('#music-collection-play').addEventListener('click', () => { const item = collection(); if (item) call('playCollection', item.id, ''); });
  $('#music-collection-add').addEventListener('click', () => { const item = collection(); if (item) addTracks(item); });
  $('#music-collection-rename').addEventListener('click', () => { const item = collection(); if (item) item.type === 'playlist' ? editPlaylist(item) : collectionName(item.type, item); });
  $('#music-collection-delete').addEventListener('click', deleteCollection); $('#music-dialog-close').addEventListener('click', () => ui.closeModal('#music-dialog'));
  // Both surfaces share a ranked, account-scoped result from the native worker.
  // Playing or reordering the library must not cause reads on every progress tick.
  let mixTimeout, mixRefresh, mixDirty = false;
  // MainActivity drops events until onPageFinished sends the first state.
  let waitingForPage = typeof bridge?.requestMusicMix === 'function';
  const onHome = () => document.body.dataset.screen === 'inicio';

  function markMixChanged() {
    mixDirty = true;
    clearTimeout(mixRefresh);
    if (onHome() && !document.hidden) {
      mixRefresh = setTimeout(() => {
        if (onHome() && mixDirty && !document.hidden) loadDailyMix();
      }, 350);
    }
  }

  function loadDailyMix() {
    const date = localDay();
    if (dailyMix.status === 'loading' && date === dailyMix.date && dailyMix.scope === pageScope && !mixDirty) return;
    clearTimeout(mixTimeout);
    clearTimeout(mixRefresh);
    mixDirty = false;
    const retain = dailyMix.scope === pageScope && dailyMix.date === date && onHome();
    dailyMix = { status: 'loading', date, scope: pageScope, requestId: 'mix_' + (++sequence),
      items: retain ? dailyMix.items : [], error: '' };
    if (typeof bridge?.requestMusicMix !== 'function') dailyMix.status = 'unsupported';
    renderDailyMix();
    if (dailyMix.status !== 'loading') return;
    const pending = dailyMix.requestId;
    mixTimeout = setTimeout(() => {
      if (dailyMix.status === 'loading' && dailyMix.requestId === pending) {
        dailyMix = { ...dailyMix, status: 'timeout', error: 'O mix demorou para carregar.' };
        renderDailyMix();
      }
    }, 10000);
    call('requestMusicMix', pageScope, pending, date);
  }

  function dailyMixReply(result) {
    if (!['loading', 'timeout'].includes(dailyMix.status) || result.requestId !== dailyMix.requestId ||
        result.scope !== pageScope || dailyMix.scope !== result.scope ||
        (result.date && result.date !== dailyMix.date)) return;
    clearTimeout(mixTimeout);
    if (dailyMix.date !== localDay()) {
      dailyMix.status = 'idle';
      loadDailyMix();
      return;
    }
    if (!result.error && typeof bridge?.setDailyMixMode === 'function') {
      $('#daily-mix-preferences').hidden = false;
      $('#daily-mix-mode').value = result.mixMode === 'discovery' ? 'discovery' : 'familiar';
      $('#daily-mix-reset').hidden = !result.hasSkipFeedback;
    }
    dailyMix = { ...dailyMix, status: result.error ? 'error' : 'ready',
      items: Array.isArray(result.items) ? result.items.filter(isTrack) : [], error: result.error || '' };
    renderDailyMix();
  }

  function homeTracks() {
    const keys = new Set(), recordings = new Set(), artists = new Set();
    const picks = [], repeats = [];
    for (const track of dailyMix.items) {
      const key = track.trackKey;
      if (typeof key !== 'string' || !key || track.missing || keys.has(key)) continue;
      const artist = text(track.artist).replace(/\s*-\s*Topic$/i, '').trim().toLowerCase();
      const title = text(track.title).trim().toLowerCase();
      const recording = artist && title ? artist + '\n' + title : track.uri;
      if (recordings.has(recording)) continue;
      keys.add(key);
      recordings.add(recording);
      // Keep the native ranking within each group, bringing different artists forward.
      if (artist && artists.has(artist)) repeats.push(track);
      else picks.push(track);
      artists.add(artist);
    }
    return picks.concat(repeats).slice(0, 10);
  }

  function homePick(track, genre, scope, day, index) {
    const title = track ? text(track.title) || 'Música sem título' : genre.textContent;
    const artist = track ? text(track.artist).replace(/\s*-\s*Topic$/i, '') || 'Artista desconhecido' : 'Explorar';
    const pick = button('', () => {
      if (!onHome() || scope !== pageScope || scope !== (ui.accountScope() || 'guest')) return;
      if (track) {
        if (day !== localDay()) { loadDailyMix(); return; }
        playMix('', track.trackKey);
      } else {
        location.hash = 'musica?tab=suggestions';
        search(genre.dataset.musicQuery);
        requestAnimationFrame(() => $('#music-search-form').scrollIntoView({block:'center'}));
      }
    }, 'home-pick');
    if (track) pick.dataset.trackKey = track.trackKey;
    else pick.dataset.genre = title;
    const reason = text(track?.mixReason);
    pick.setAttribute('aria-label', track ? ['Tocar ' + title + ' de ' + artist, reason].filter(Boolean).join('. ') : 'Buscar músicas de ' + title);
    if (reason) pick.title = reason;
    const frame = n('span', 'pick-frame');
    frame.setAttribute('aria-hidden', 'true');
    const art = cover(track, 'pick-cover', index % pickPrints.length);
    const badge = n('span', 'pick-icon');
    badge.append(svg(track ? 'play' : 'up'));
    frame.append(art, badge);
    pick.append(frame, n('strong', '', title), n('span', 'pick-artist', artist));
    return pick;
  }

  function renderHomePicks() {
    const root = $('#home-recommendations-list');
    const action = $('#home-picks-action');
    const waiting = ['loading', 'idle'].includes(dailyMix.status);
    root.setAttribute('aria-busy', String(waiting));
    if (waiting && dailyMix.items.length && root.querySelector('[data-track-key]')) return;
    const tracks = homeTracks();
    const failed = dailyMix.status === 'error' || dailyMix.status === 'timeout';
    $('#home-picks-title').textContent = tracks.length || waiting ? 'Para você' : 'Explore por estilo';
    action.hidden = !failed && !tracks.length;
    action.textContent = failed ? 'Tentar de novo' : 'Tocar mix';
    action.onclick = failed ? () => loadDailyMix() : () => {
      if (dailyMix.scope === (ui.accountScope() || 'guest')) playMix();
    };
    if (waiting && !tracks.length) {
      root.replaceChildren(...Array.from({length: 5}, () => n('span', 'pick-placeholder')));
      return;
    }
    const items = tracks.map((track, i) => homePick(track, null, pageScope, dailyMix.date, i));
    if (items.length < 3) {
      for (const genre of $$('#music-genres [data-music-query]')) {
        items.push(homePick(null, genre, pageScope, dailyMix.date, items.length));
      }
    }
    root.replaceChildren(...items);
    root.scrollLeft = 0;
  }

  function showHomePicks() {
    if (waitingForPage) { renderHomePicks(); return; }
    const scope = ui.accountScope() || 'guest';
    pageScope = scope;
    if (mixDirty || dailyMix.scope !== scope || dailyMix.status === 'idle' || dailyMix.date !== localDay()) {
      loadDailyMix();
    }
  }

  function playMix(seed = '', start = '') {
    call('playMusicMix', pageScope, localDay(), seed, start);
  }

  function loadExclusions() {
    if (typeof bridge?.getExclusions !== 'function') return;
    try {
      const answer = JSON.parse(call('getExclusions'));
      exclusions = { tracks: answer?.tracks || [], artists: answer?.artists || [], error: answer?.error || '' };
    } catch (_) {
      exclusions = { tracks: [], artists: [], error: 'Não foi possível carregar suas preferências.' };
    }
    renderExclusions();
  }

  function updatePreference(method, id, hide) {
    if (!mutate(method, id, hide)) return;
    loadExclusions();
    dailyMix.status = 'idle';
    genreMixes.status = 'idle';
    if (tab === 'suggestions') { loadDailyMix(); loadGenreMixes(); }
  }

  function addPreferenceActions(content, track) {
    loadExclusions();
    const key = track.trackKey || track.id;
    const artist = track.artistId || (track.artist
      ? 'name:' + track.artist.normalize('NFD').replace(/\p{M}+/gu, '').trim().toLowerCase() : '');
    function option(label, show, method, id) {
      return button(label, () => {
        updatePreference(method, id, !show);
        ui.closeModal('#music-dialog');
      }, 'music-dialog-row');
    }
    const hidden = exclusions.tracks.includes(key);
    content.append(option(hidden ? 'Mostrar nas recomendações' : 'Ocultar das recomendações', hidden, 'hideTrack', key));
    if (artist) {
      const hiddenArtist = exclusions.artists.includes(artist);
      content.append(option(hiddenArtist ? 'Mostrar artista nas recomendações' : 'Ocultar artista das recomendações',
        hiddenArtist, 'hideArtist', artist));
    }
  }

  function updateMixPreference(clearSkips) {
    if (pageScope !== (ui.accountScope() || 'guest')) return;
    if (call('setDailyMixMode', pageScope, $('#daily-mix-mode').value, clearSkips) === true) {
      mixDirty = true;
      loadDailyMix();
    } else ui.toast('Não foi possível ajustar o mix.');
  }
  $('#daily-mix-mode').addEventListener('change', () => updateMixPreference(false));
  $('#daily-mix-reset').addEventListener('click', () => updateMixPreference(true));

  function renderDailyMix() {
    renderHomePicks();
    const container = $('#music-daily-mix');
    const play = $('#music-mix-play');
    const artwork = $('#music-mix-art');
    const subtitle = $('.mix-heading-copy p');
    const artist = dailyMix.items.find(track => track.artist)?.artist;
    subtitle.hidden = !dailyMix.items.length;
    subtitle.textContent = [count(dailyMix.items.length, 'faixa'), text(artist)].filter(Boolean).join(' · ');
    artwork.hidden = !dailyMix.items.length;
    artwork.replaceChildren(...dailyMix.items.slice(0, 3).map(track => cover(track)));
    play.disabled = !dailyMix.items.length;
    if (dailyMix.status === 'unsupported') {
      container.replaceChildren(n('p', 'mix-status', 'Atualize o app para tocar seu mix.'));
    } else if (dailyMix.status === 'loading' || dailyMix.status === 'idle') {
      container.replaceChildren(n('p', 'mix-status', 'Preparando seu mix…'));
    } else if (dailyMix.status === 'error' || dailyMix.status === 'timeout') {
      container.replaceChildren(n('p', 'mix-status', dailyMix.error), button('Tentar novamente', loadDailyMix));
    } else if (!dailyMix.items.length) {
      container.replaceChildren(n('p', 'mix-status', 'Ouça ou salve músicas para começar seu mix.'),
        button('Buscar música', () => $('#music-query').focus()));
    } else {
      const rows = n('ol', 'mix-rows');
      rows.id = 'music-mix-tracks';
      const preview = 4;
      const addTrack = track => rows.append(mixTrackRow(track, () => playMix('', track.trackKey)));
      dailyMix.items.slice(0, preview).forEach(addTrack);
      container.replaceChildren(rows);
      if (dailyMix.items.length > preview) {
        const label = 'Ver todas as faixas';
        const toggle = button(label, () => {
          const expand = toggle.getAttribute('aria-expanded') === 'false';
          if (expand) dailyMix.items.slice(preview).forEach(addTrack);
          else while (rows.childElementCount > preview) rows.lastElementChild.remove();
          toggle.setAttribute('aria-expanded', String(expand));
          toggle.textContent = expand ? 'Mostrar menos' : label;
          if (!expand) requestAnimationFrame(() => {
            if (toggle.isConnected && toggle.getAttribute('aria-expanded') === 'false') {
              toggle.scrollIntoView({ block: 'nearest',
                behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' });
            }
          });
        }, 'text-button music-show-more');
        toggle.setAttribute('aria-controls', rows.id);
        toggle.setAttribute('aria-expanded', 'false');
        container.append(toggle);
      }
    }
  }

  function mixTrackRow(track, play) {
    const row = n('li');
    const start = button('', play, 'mix-track');
    start.setAttribute('aria-label', 'Tocar mix a partir de ' + text(track.title, 'música'));
    const copy = n('span', 'mix-track-copy');
    copy.append(n('strong', '', text(track.title, 'Música sem título')),
      n('span', 'meta', text(track.artist, 'Artista não informado')));
    if (track.mixReason) copy.append(n('span', 'meta', text(track.mixReason)));
    start.append(cover(track), copy, n('span', 'meta', track.durationMs ? clock(track.durationMs) : ''));
    row.append(start, button('Opções de ' + text(track.title, 'música'), () => savedOptions(track),
      'icon-button', 'more'));
    return row;
  }

  function initializeGenreMixes() {
    const style = n('link');
    style.rel = 'stylesheet';
    style.href = 'genre-mixes.css';
    document.head.append(style);
    const section = n('section', 'genre-mixes');
    section.setAttribute('aria-labelledby', 'genre-mixes-title');
    const heading = n('h3', '', 'Mixes por estilo');
    heading.id = 'genre-mixes-title';
    const content = n('div');
    content.id = 'genre-mixes-content';
    const status = n('p', 'mix-status');
    status.id = 'genre-mixes-status';
    status.setAttribute('role', 'status');
    section.append(heading, status, content);
    $('#music-daily-mix').after(section);
  }

  function loadGenreMixes() {
    const date = localDay();
    if (genreMixes.status === 'loading' && date === genreMixes.date) return;
    clearTimeout(genreTimer);
    const requestId = 'genres_' + ++sequence;
    genreMixes = { ...genreMixes, status: 'loading', date, requestId, groups: [], error: '' };
    if (typeof bridge?.requestGenreMixes !== 'function') genreMixes.status = 'unsupported';
    savedGenreMixes.clear();
    expandedGenreMixes.clear();
    renderGenreMixes();
    if (genreMixes.status !== 'loading') return;
    call('requestGenreMixes', pageScope, requestId, date);
    genreTimer = setTimeout(() => {
      if (genreMixes.status !== 'loading' || genreMixes.requestId !== requestId) return;
      genreMixes = { ...genreMixes, status: 'error', error: 'Os mixes demoraram para carregar.' };
      renderGenreMixes();
    }, 25000);
  }

  function genreMixesReply(result) {
    if (genreMixes.status !== 'loading' || result.requestId !== genreMixes.requestId || result.scope !== pageScope) return;
    clearTimeout(genreTimer);
    const groups = [];
    for (const group of (Array.isArray(result.groups) ? result.groups : []).slice(0, 8)) {
      if (!group || !/^[a-z-]{1,40}$/.test(group.id) || !Array.isArray(group.mixes)) continue;
      const mixes = [];
      for (const mix of group.mixes.slice(0, 2)) {
        if (!mix || !/^[a-z-]{1,70}$/.test(mix.id) || !Array.isArray(mix.items)) continue;
        const items = mix.items.slice(0, 12).filter(track => isTrack(track) && typeof track.trackKey === 'string');
        if (items.length === mix.items.length && items.length >= 3) mixes.push({ ...mix, items });
      }
      if (mixes.length) groups.push({ id: group.id, label: text(group.label), mixes });
    }
    const selected = groups.find(group => group.id === genreMixes.selected)?.id || groups[0]?.id || '';
    genreMixes = { ...genreMixes, status: result.error ? 'error' : 'ready',
      groups, selected, error: text(result.error) };
    renderGenreMixes();
  }

  function saveGenrePlaylist(mix, previewId, control) {
    const key = previewId + ':' + mix.id;
    const id = savedGenreMixes.get(key);
    if (id) {
      if (!knownCollections.has(id)) knownCollections.set(id, {
        id, type: 'playlist', name: mix.name, trackCount: mix.items.length, firstTrack: mix.items[0], paged: true
      });
      showTab('playlist');
      selected = id;
      renderCollections();
      return;
    }
    if (genreSaves.has(key)) return;
    const timeout = setTimeout(() => {
      genreSaves.delete(key);
      renderGenreMixes();
      ui.toast('A confirmação demorou. Confira suas playlists antes de tentar novamente.');
    }, 20000);
    genreSaves.set(key, timeout);
    control.disabled = true;
    control.textContent = 'Salvando…';
    call('saveGenreMix', pageScope, previewId, mix.id);
  }

  function genreMixSaved(result) {
    if (result.scope !== pageScope) return;
    const key = result.previewId + ':' + result.mixId;
    if (!genreSaves.has(key)) return;
    clearTimeout(genreSaves.get(key));
    genreSaves.delete(key);
    if (result.ok && typeof result.id === 'string') {
      if (result.previewId === genreMixes.requestId) savedGenreMixes.set(key, result.id);
      ui.toast('Playlist salva.');
    } else {
      ui.toast(text(result.error, 'Não foi possível salvar a playlist.'));
    }
    renderGenreMixes();
  }

  function genrePlaylist(mix, previewId) {
    const card = n('article', 'genre-playlist');
    const lead = n('div', 'genre-playlist-lead');
    const heading = n('div');
    heading.append(n('h4', '', text(mix.variant || mix.name)),
      n('p', 'meta', count(mix.items.length, 'faixa') + ' · ' +
        (mix.basis === 'history' ? 'Do seu histórico recente' : 'Da sua biblioteca')));
    lead.append(cover(mix.items[0]), heading);

    const play = start => call('playGenreMix', pageScope, previewId, mix.id, start || '');
    const actions = n('div', 'genre-playlist-actions');
    const key = previewId + ':' + mix.id;
    const save = button(savedGenreMixes.has(key) ? 'Ver playlist' : genreSaves.has(key) ? 'Salvando…' : 'Salvar playlist',
      () => saveGenrePlaylist(mix, previewId, save));
    save.disabled = genreSaves.has(key);
    const rows = n('ol', 'mix-rows');
    rows.id = 'genre-tracks-' + mix.id;
    rows.hidden = !expandedGenreMixes.has(key);
    for (const track of mix.items) rows.append(mixTrackRow(track, () => play(track.trackKey)));
    const toggle = button(rows.hidden ? 'Ver faixas' : 'Ocultar faixas', () => {
      rows.hidden = !rows.hidden;
      if (rows.hidden) expandedGenreMixes.delete(key);
      else expandedGenreMixes.add(key);
      toggle.textContent = rows.hidden ? 'Ver faixas' : 'Ocultar faixas';
      toggle.setAttribute('aria-expanded', String(!rows.hidden));
    });
    toggle.setAttribute('aria-controls', rows.id);
    toggle.setAttribute('aria-expanded', String(!rows.hidden));
    actions.append(button('Tocar', () => play(''), 'text-button genre-playlist-play'), save, toggle);

    card.append(lead);
    if (mix.approximate) card.append(n('p', 'meta genre-evidence', 'Algumas faixas têm estilo estimado.'));
    card.append(actions, rows);
    return card;
  }

  function renderGenreMixes(refocus = false) {
    const content = $('#genre-mixes-content');
    const status = $('#genre-mixes-status');
    content.replaceChildren();
    status.textContent = '';
    content.setAttribute('aria-busy', String(genreMixes.status === 'loading'));
    if (genreMixes.status === 'unsupported') {
      status.textContent = 'Atualize o app para carregar seus mixes por estilo.';
    } else if (genreMixes.status === 'loading' || genreMixes.status === 'idle') {
      status.textContent = 'Preparando seus mixes…';
    } else if (genreMixes.status === 'error') {
      status.textContent = genreMixes.error;
      content.append(button('Tentar novamente', loadGenreMixes));
    } else if (!genreMixes.groups.length) {
      status.textContent = 'Ouça ou salve mais músicas para montar playlists por estilo.';
    } else {
      const group = genreMixes.groups.find(item => item.id === genreMixes.selected);
      const previewId = genreMixes.requestId;
      if (group.id === 'library') {
        status.textContent = 'Sua biblioteca ainda tem poucas faixas com estilo identificado.';
      } else {
        const buttons = n('div', 'genre-mix-styles');
        buttons.setAttribute('role', 'group');
        buttons.setAttribute('aria-label', 'Escolher um estilo musical');
        let active;
        for (const style of genreMixes.groups) {
          const control = button(style.label, () => {
            if (genreMixes.selected === style.id) return;
            genreMixes.selected = style.id;
            renderGenreMixes(true);
          });
          const pressed = style.id === group.id;
          control.setAttribute('aria-pressed', String(pressed));
          if (pressed) active = control;
          buttons.append(control);
        }
        content.append(buttons);
        if (active) revealSelection(active);
        if (refocus) active?.focus({ preventScroll: true });
      }
      const rows = n('div', 'genre-playlists');
      rows.setAttribute('role', 'group');
      rows.setAttribute('aria-label', group.label);
      for (const mix of group.mixes) rows.append(genrePlaylist(mix, previewId));
      content.append(rows);
    }
    status.hidden = !status.textContent;
  }

  function resetGenreMixes() {
    clearTimeout(genreTimer);
    for (const timeout of genreSaves.values()) clearTimeout(timeout);
    genreSaves.clear();
    savedGenreMixes.clear();
    expandedGenreMixes.clear();
    genreMixes = { status: 'idle', date: '', requestId: '', groups: [], selected: '', error: '' };
    renderGenreMixes();
  }

  function renderExclusions() {
    const status = $('#exclusions-status');
    status.textContent = exclusions.error;
    status.hidden = !exclusions.error;
    const known = [...tracks().values(), ...dailyMix.items, ...genreMixes.groups.flatMap(group => group.mixes.flatMap(mix => mix.items))];
    for (const [kind, ids, method] of [
      ['tracks', exclusions.tracks, 'hideTrack'], ['artists', exclusions.artists, 'hideArtist']
    ]) {
      const content = $('#exclusions-' + kind);
      content.replaceChildren(...ids.map(id => {
        const row = n('div', 'exclusion-row');
        const info = known.find(track => kind === 'tracks' ? (track.trackKey || track.id) === id : track.artistId === id);
        row.append(n('span', '', kind === 'tracks' ? (info?.title || id) : (info?.artist || id.replace(/^name:/, ''))),
          button('Mostrar', () => updatePreference(method, id, false)));
        return row;
      }));
      if (!ids.length && !exclusions.error) content.append(n('p', 'meta', 'Nenhum item oculto.'));
    }
  }

  $('#music-mix-play').addEventListener('click', () => playMix());
  $('#music-exclusions').addEventListener('toggle', event => { if (event.target.open) loadExclusions(); });

  // Capsule state
  let capsules = { availableMonths: [], currentMonth: null, detail: null, status: 'idle', error: '' };

  // Legacy bridges either return JSON immediately or emit a later native event.
  function legacyCapsuleRequest(method, reply, month) {
    const raw = month ? call(method, month) : call(method);
    if (raw === undefined) return;
    let value;
    try { value = JSON.parse(raw); } catch (_) { value = null; }
    reply(value || { month, error: 'Não foi possível carregar a cápsula.' });
  }

  if (typeof bridge?.getTimeCapsuleState !== 'function' && typeof bridge?.getAvailableMonths === 'function') {
    $('#capsule-refresh').addEventListener('click', loadAvailableMonths);
  }
  function loadAvailableMonths() {
    if (capsules.status === 'loading') return;
    capsules = { ...capsules, status: 'loading', currentMonth: null, detail: null, availableMonths: [], error: '' };
    renderCapsuleMonths();
    if (bridge && typeof bridge.getAvailableMonths === 'function') {
      legacyCapsuleRequest('getAvailableMonths', availableMonthsReply);
    } else {
      capsules = { ...capsules, status: 'error', error: 'Abra o APK atualizado do Slasher para ver suas cápsulas.' };
      renderCapsuleMonths();
    }
  }

  function availableMonthsReply(result) {
    if (capsules.status !== 'loading') return;
    capsules = {
      ...capsules,
      status: result.error ? 'error' : 'ready',
      availableMonths: Array.isArray(result.months) ? result.months.filter(month => /^\d{4}-(0[1-9]|1[0-2])$/.test(month)) : [],
      error: typeof result.error === 'string' ? result.error : ''
    };
    renderCapsuleMonths();
    // Auto-load current month if available
    if (capsules.status === 'ready' && capsules.availableMonths.length > 0) {
      const currentMonth = new Date().toISOString().split('T')[0].substring(0, 7);
      if (capsules.availableMonths.includes(currentMonth)) {
        loadCapsule(currentMonth);
      } else {
        loadCapsule(capsules.availableMonths[0]);
      }
    }
  }

  function loadCapsule(yearMonth) {
    if (capsules.detail && capsules.currentMonth === yearMonth && capsules.status === 'ready') return;
    capsules = { ...capsules, status: 'loading', currentMonth: yearMonth, detail: null, error: '' };
    renderCapsuleDetail();
    if (bridge && typeof bridge.getCapsule === 'function') {
      legacyCapsuleRequest('getCapsule', capsuleReply, yearMonth);
    } else {
      capsules = { ...capsules, status: 'error', error: 'Não foi possível carregar a cápsula.' };
      renderCapsuleDetail();
    }
  }

  function capsuleReply(result) {
    if (typeof bridge?.getTimeCapsuleState === 'function') return;
    if (capsules.status === 'ready' && capsules.availableMonths.includes(result.month)) {
      capsuleComparisonReply(result);
      return;
    }
    if (capsules.status !== 'loading' || result.month !== capsules.currentMonth) return;
    capsules = {
      ...capsules,
      status: result.error ? 'error' : 'ready',
      currentMonth: result.month,
      detail: result.error ? null : result,
      error: typeof result.error === 'string' ? result.error : ''
    };
    renderCapsuleMonths();
    renderCapsuleDetail();
    if (!result.error) renderCapsuleComparison();
  }

  function currentCapsuleReply(result) {
    if (typeof bridge?.getTimeCapsuleState === 'function') return;
    if (!capsules.currentMonth) {
      capsules.currentMonth = result.month;
    }
    capsuleReply(result);
  }

  function generateMonthlyPlaylist(yearMonth, limit = 50, btn) {
    if (btn) btn.disabled = true;
    if (bridge && typeof bridge.generateMonthlyPlaylist === 'function') {
      const result = call('generateMonthlyPlaylist', yearMonth, limit);
      if (result) {
        try {
          const answer = JSON.parse(result);
          if (answer.ok) {
            ui.toast('Playlist criada: ' + answer.name);
            if (answer.playlistId) {
              selected = { id: answer.playlistId, type: 'playlist' };
              showTab('playlist');
            }
          } else {
            ui.toast(answer.error || 'Não foi possível criar a playlist.');
          }
        } catch (_) {
          ui.toast('Não foi possível confirmar a criação da playlist.');
        }
      }
    } else {
      ui.toast('Abra o APK atualizado do Slasher para gerar playlist.');
    }
    if (btn) btn.disabled = false;
  }

  function generateRecap(yearMonth) {
    if (bridge && typeof bridge.generateRecap === 'function') {
      const result = call('generateRecap', yearMonth);
      if (result) {
        try {
          const answer = JSON.parse(result);
          if (answer.ok && answer.text) {
            // Copy to clipboard or show share dialog
            if (navigator.clipboard && navigator.clipboard.writeText) {
              navigator.clipboard.writeText(answer.text).then(() => {
                ui.toast('Recap copiado para a área de transferência!');
              }).catch(() => {
                showRecapDialog(answer.text, yearMonth);
              });
            } else {
              showRecapDialog(answer.text, yearMonth);
            }
          } else {
            ui.toast(answer.error || 'Não foi possível gerar o recap.');
          }
        } catch (_) {
          ui.toast('Não foi possível confirmar o recap.');
        }
      }
    } else {
      ui.toast('Abra o APK atualizado do Slasher para gerar recap.');
    }
  }

  function showRecapDialog(text, yearMonth) {
    const content = n('div', 'music-song-options');
    const textarea = n('textarea');
    textarea.value = text;
    textarea.rows = 12;
    textarea.readOnly = true;
    textarea.style.width = '100%';
    textarea.style.fontFamily = 'monospace';
    textarea.style.fontSize = '14px';
    content.append(textarea);
    content.append(button('Copiar', () => {
      navigator.clipboard.writeText(text).then(() => ui.toast('Copiado!'));
    }, 'primary-button'));
    dialog('Recap ' + yearMonth, 'Compartilhe seu mês em músicas', content);
  }

  function saveCapsuleCard(yearMonth, btn) {
    if (btn) btn.disabled = true;
    if (bridge && typeof bridge.saveCapsuleCard === 'function') {
      const fileName = 'capsula-' + yearMonth.replace('-', '');
      const result = call('saveCapsuleCard', yearMonth, fileName);
      if (result) {
        try {
          const answer = JSON.parse(result);
          if (answer.ok && answer.path) {
            ui.toast('Cápsula salva em: ' + answer.path);
          } else {
            ui.toast(answer.error || 'Não foi possível salvar a cápsula.');
          }
        } catch (_) {
          ui.toast('Não foi possível confirmar o salvamento.');
        }
      }
    } else {
      ui.toast('Abra o APK atualizado do Slasher para salvar a cápsula.');
    }
    if (btn) btn.disabled = false;
  }

  function generatePdfReport(yearMonth, btn) {
    if (btn) btn.disabled = true;
    if (bridge && typeof bridge.generatePdfReport === 'function') {
      const fileName = 'capsula-' + yearMonth.replace('-', '');
      const result = call('generatePdfReport', yearMonth, fileName);
      if (result) {
        try {
          const answer = JSON.parse(result);
          if (answer.ok && answer.path) {
            ui.toast('PDF gerado em: ' + answer.path);
          } else {
            ui.toast(answer.error || 'Não foi possível gerar o PDF.');
          }
        } catch (_) {
          ui.toast('Não foi possível confirmar a geração do PDF.');
        }
      }
    } else {
      ui.toast('Abra o APK atualizado do Slasher para gerar PDF.');
    }
    if (btn) btn.disabled = false;
  }

  function renderCapsuleMonths() {
    const container = $('#capsule-months');
    if (!container) return;
    $('#capsule-content').hidden = false;
    $('#capsule-status').hidden = true;

    if (capsules.status === 'loading') {
      container.replaceChildren(n('div', 'loading-row', 'Carregando meses…'));
      $('#capsule-detail').hidden = true;
      return;
    }

    if (capsules.status === 'error') {
      container.replaceChildren(empty('Erro ao carregar cápsulas', capsules.error, 'Tentar novamente', loadAvailableMonths));
      $('#capsule-detail').hidden = true;
      return;
    }

    if (!capsules.availableMonths.length) {
      container.replaceChildren(empty('Nenhuma cápsula ainda', 'Ouça músicas para gerar sua primeira cápsula do tempo.', 'Ir para música', () => showTab('suggestions')));
      $('#capsule-detail').hidden = true;
      return;
    }

    const currentMonth = new Date().toISOString().split('T')[0].substring(0, 7);
    $('#capsule-detail').hidden = false;
    const monthsHtml = capsules.availableMonths.map(month => {
      const isCurrent = month === currentMonth;
      const isSelected = month === capsules.currentMonth;
      const btn = button(formatMonth(month) + (isCurrent ? ' (atual)' : ''), () => loadCapsule(month),
        'capsule-month-btn' + (isSelected ? ' selected' : ''));
      btn.dataset.month = month;
      if (isCurrent) btn.classList.add('current');
      return btn;
    });

    container.replaceChildren(...monthsHtml);
    $('#capsule-content').hidden = false;
  }

  function renderCapsuleDetail() {
    const container = $('#capsule-detail');
    if (!container) return;

    if (capsules.status === 'loading') {
      container.replaceChildren(n('div', 'loading-row', 'Carregando cápsula…'));
      return;
    }

    if (capsules.status === 'error' || !capsules.detail) {
      container.replaceChildren(empty('Cápsula indisponível', capsules.error || 'Nenhuma cápsula selecionada.', 'Tentar novamente', () => loadCapsule(capsules.currentMonth)));
      return;
    }

    // Older native bridges deliver one month at a time. Treat titles as text.
    const detail = capsules.detail;
    const header = n('div', 'capsule-header');
    const stats = n('div', 'capsule-stats');
    for (const [label, value] of [['Tempo ouvido', formatDuration(detail.totalMs)],
        ['Faixas', detail.trackCount], ['Artistas', detail.artistCount], ['Reproduções', detail.totalPlays]]) {
      const stat = n('div', 'stat');
      stat.append(n('strong', '', value || 0), n('span', '', label));
      stats.append(stat);
    }
    header.append(n('h3', '', formatMonth(detail.month)), stats);
    container.replaceChildren(header);
    function section(title, className, rows) {
      if (!rows.length) return;
      const group = n('section', 'capsule-section');
      const list = n('div', className);
      list.append(...rows);
      group.append(n('h4', '', title), list);
      container.append(group);
    }
    const tracks = Array.isArray(detail.topTracks) ? detail.topTracks.slice(0, 10) : [];
    section('Faixas mais ouvidas', 'capsule-tracks', tracks.map((track, i) => {
      const row = n('div', 'capsule-track' + (i < 3 ? ' top-3' : ''));
      row.dataset.trackKey = track.trackKey || '';
      const info = n('div', 'track-info');
      info.append(n('strong', '', text(track.title, 'Sem título')), n('span', '', text(track.artist, 'Artista desconhecido')));
      row.append(n('span', 'rank', track.rank || i + 1), info, n('span', 'duration', formatDuration(track.ms)));
      return row;
    }));
    const artists = Array.isArray(detail.topArtists) ? detail.topArtists.slice(0, 5) : [];
    section('Artistas mais ouvidos', 'capsule-artists', artists.map((artist, i) => {
      const row = n('div', 'capsule-artist');
      row.dataset.artistId = artist.artistId || '';
      const info = n('div', 'artist-info');
      info.append(n('strong', '', text(artist.artist, 'Artista desconhecido')),
        n('span', '', formatDuration(artist.ms) + ' · ' + count(Number(artist.plays) || 0, 'reprodução', 'reproduções')));
      row.append(n('span', 'rank', artist.rank || i + 1), info);
      return row;
    }));
    const trends = Array.isArray(detail.trends) ? detail.trends.slice(0, 5) : [];
    section('Tendências', 'capsule-trends', trends.map(trend => {
      const change = Number(trend.changePct) || 0;
      const description = {
        new_track: 'Nova faixa · ' + text(trend.title) + ' · ' + text(trend.artist),
        rising_track: text(trend.title) + ' subiu ' + change + '%',
        new_artist: 'Novo artista · ' + text(trend.artist),
        rising_artist: text(trend.artist) + ' subiu ' + change + '%',
        listening_volume: 'O tempo de escuta ' + (change >= 0 ? 'aumentou' : 'diminuiu') + ' ' + Math.abs(change) + '%'
      }[trend.type];
      return description ? n('div', 'trend-item', description) : null;
    }).filter(Boolean));
    const actions = n('div', 'capsule-actions');
    actions.append(button('Gerar playlist do mês', event => generateMonthlyPlaylist(detail.month, 50, event.currentTarget), 'secondary-button'),
      button('Compartilhar resumo', () => generateRecap(detail.month), 'secondary-button'),
      button('Salvar imagem', event => saveCapsuleCard(detail.month, event.currentTarget)),
      button('Gerar PDF', event => generatePdfReport(detail.month, event.currentTarget)));
    container.append(actions);
    $('#capsule-content').hidden = false;
  }

  function formatDuration(value) {
    const minutes = Math.round(Math.max(0, Number(value) || 0) / 60000);
    return minutes < 60 ? minutes + ' min' : Math.floor(minutes / 60) + ' h ' + minutes % 60 + ' min';
  }

  function renderCapsuleComparison() {
    const container = $('#capsule-bars');
    if (!container) return;

    if (!capsules.availableMonths.length) {
      container.replaceChildren(n('p', 'meta', 'Ouça músicas em meses diferentes para ver a comparação.'));
      return;
    }

    const months = capsules.availableMonths.slice().reverse().slice(0, 12);
    const bars = n('div', 'capsule-bars');
    for (const month of months) {
      const row = n('div', 'bar-row');
      row.dataset.month = month;
      const bar = n('div', 'bar-container');
      bar.append(n('div', 'bar-fill'));
      row.append(n('span', 'bar-month', formatMonth(month)), bar, n('span', 'bar-value', '—'));
      bars.append(row);
    }
    container.replaceChildren(bars);
    for (const month of months) {
      if (month === capsules.currentMonth && capsules.detail) capsuleComparisonReply(capsules.detail);
      else if (typeof bridge?.getCapsule === 'function') legacyCapsuleRequest('getCapsule', capsuleComparisonReply, month);
    }
  }

  function capsuleComparisonReply(result) {
    if (result.error || result.exists === false) return;
    const rows = $$('#capsule-bars .bar-row');
    const row = rows.find(item => item.dataset.month === result.month);
    if (!row) return;
    row.dataset.ms = Math.max(0, Number(result.totalMs) || 0);
    $('.bar-value', row).textContent = formatDuration(row.dataset.ms);
    const max = Math.max(1, ...rows.map(item => Number(item.dataset.ms) || 0));
    for (const item of rows) {
      $('.bar-fill', item).style.transform = 'scaleX(' + (Number(item.dataset.ms) || 0) / max + ')';
    }
  }

  function formatMonth(yearMonth) {
    if (!yearMonth || yearMonth.length !== 7) return yearMonth;
    const months = ['Janeiro', 'Fevereiro', 'Março', 'Abril', 'Maio', 'Junho',
      'Julho', 'Agosto', 'Setembro', 'Outubro', 'Novembro', 'Dezembro'];
    const year = yearMonth.substring(0, 4);
    const month = parseInt(yearMonth.substring(5, 7), 10);
    return months[month - 1] + ' ' + year;
  }

  // Retain the public actions used by older native builds.
  window.slasherLoadCapsule = loadCapsule;
  window.slasherGeneratePlaylist = generateMonthlyPlaylist;
  window.slasherGenerateRecap = generateRecap;
  window.slasherSaveCapsuleCard = saveCapsuleCard;
  window.slasherGeneratePdf = generatePdfReport;

  window.addEventListener('slasher-before-video-search', cancelDiscovery);
  const priorBack = window.onSlasherBack; window.onSlasherBack = () => { if (document.querySelector('.modal-backdrop:not([hidden])')) return priorBack(); if (location.hash.split('?')[0] === '#musica' && selected) { selected = null; renderCollections(); return true; } return priorBack(); };
  const priorEvent = window.onNativeEvent; window.onNativeEvent = event => { let value = event; if (typeof value === 'string') try { value = JSON.parse(value); } catch (_) { return; } priorEvent(event); if (!value || typeof value !== 'object') return; if (value.type === 'searchResults') discoveryReply(value); if(value.type==='musicPage')pageReply(value);if (value.type === 'playlistCover' && value.scope === pageScope) {
    const item = updatePlaylist(value.id, {coverPath: value.coverPath});
    const editor = $('.playlist-editor');
    if (item && editor?.dataset.playlistId === item.id) editor.dispatchEvent(new CustomEvent('playlist-cover', {detail: item}));
    if (value.message) ui.toast(value.message);
  }
  if (value.type === 'state' && waitingForPage) {
    waitingForPage = false;
    if (onHome()) showHomePicks();
  }
  if(value.type==='offline'&&value.scope===pageScope&&value.collectionId===selected)renderOffline(); if (value.type === 'playback' || value.type === 'state') readPlayback(); if (value.type === 'musicMix') dailyMixReply(value); if (value.type === 'genreMixes') genreMixesReply(value); if (value.type === 'genreMixSaved') genreMixSaved(value); if (value.type === 'availableMonths') availableMonthsReply(value); if (value.type === 'capsule') capsuleReply(value); if (value.type === 'currentCapsule') currentCapsuleReply(value); if (value.type === 'account') { if (value.scopeChanged !== false) { $('#daily-mix-preferences').hidden = true; if ($(".playlist-editor") && !$("#music-dialog").hidden) ui.closeModal("#music-dialog"); clearTimeout(pageTimer);knownCollections.clear();paged={kind:'',items:[],status:'idle',requestId:'',scope:value.scope||''};pageScope=value.scope||'';$('#music-track-list').replaceChildren();cancelDiscovery(); clearTimeout(timer); discovery = { status: 'idle', query: '', requestId: '', items: [], error: '' }; $('#music-query').value = ''; renderDiscovery(); dailyMix = { status: 'idle', date: '', requestId: '', items: [], error: '' }; renderDailyMix(); resetGenreMixes(); $('#music-exclusions').open = false; exclusions = { tracks: [], artists: [], error: '' }; capsules = { availableMonths: [], currentMonth: null, detail: null, status: 'idle', error: '' }; selected = null; rawState = ''; renderNowPlaying(null); }
    if (onHome()) showHomePicks();
    else read(true);
    if (location.hash.startsWith('#musica') && tab === 'suggestions') {
    if (dailyMix.status === 'idle') loadDailyMix();
    if (genreMixes.status === 'idle') loadGenreMixes();
  } } else if (value.type === 'music') {
    markMixChanged();
    if (location.hash.split('?')[0] === '#musica') read();
    else readPlayback();
  } };
  window.addEventListener('slasher-open-music-tab', event => showTab(event.detail));
  window.addEventListener('slasher-media-changed', () => {
    markMixChanged();
    if (document.body.dataset.screen !== 'musica') return;
    read();
    if (tab === 'downloaded') requestPage();
  });
  window.addEventListener('slasher-play-capsule-track', event => { const track = event.detail; if (!isTrack(track)) return; if (isOnlineTrack(track)) playResult({ url: track.uri, title: track.title, uploader: track.artist, durationSeconds: (Number(track.durationMs) || 0) / 1000, thumbnailPath: track.thumbnailPath }); else playTrack(track); });
  function routeChanged() { if (location.hash.split('?')[0] === '#musica') { const requested = new URLSearchParams(location.hash.split('?')[1] || '').get('tab'); if (requested && requested !== tab) showTab(requested); read(); if (tab === 'suggestions') {
    if (mixDirty || dailyMix.status === 'idle' || dailyMix.date !== localDay()) loadDailyMix();
    if (genreMixes.status === 'idle' || genreMixes.date !== localDay()) loadGenreMixes();
  } } else {
    cancelDiscovery();
    if (onHome()) showHomePicks();
  } }
  window.addEventListener('hashchange', routeChanged);
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden && onHome() && (mixDirty || dailyMix.date !== localDay())) showHomePicks();
    if (!document.hidden && location.hash.split('?')[0] === '#musica') {
    read();
    if (tab === 'suggestions') {
      if (typeof bridge?.requestMusicMix === 'function') loadDailyMix();
      if (typeof bridge?.requestGenreMixes === 'function') loadGenreMixes();
    }
  } });
  initializeGenreMixes();
  render(); renderDiscovery(); routeChanged(); readPlayback();
})();
