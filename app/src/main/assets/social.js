/* Profile, friends, and pair mixes for the active Slasher account. */
(() => {
  'use strict';
  const $ = id => document.getElementById(id);
  const native = window.SlasherNative;
  const ui = window.SlasherUI;
  const presets = { bolt: 'ϟ', wave: '≈', star: '✦', headphones: '♫', moon: '☾' }; // taste-skill-ignore: Existing user-selected avatar glyphs.
  const active = () => location.hash === '#perfil';
  const node = (tag, text = '', cls = '') => {
    const el = document.createElement(tag);
    el.textContent = text;
    el.className = cls;
    return el;
  };
  let account = null, overview = null, target = '', pending = null, sequence = 0, dirty = false;
  const message = text => {
    $('social-status').textContent = text;
    $('social-status').hidden = !text;
  };
  const actualAccount = () => {
    try { return JSON.parse(native.getAccountState()); }
    catch (_) { return {}; }
  };
  const handle = person => '@' + person.username;
  const title = person => person.displayName || handle(person);
  function avatar(el, person) {
    const value = person.avatar || 'preset:default';
    const initial = (person.displayName || person.username || 'S').slice(0, 1).toLocaleUpperCase('pt-BR');
    el.textContent = presets[value.split(':')[1]] || initial;
    if (/^data:image\/jpeg;base64,[A-Za-z0-9+/]{4,32768}={0,2}$/.test(value)) {
      const img = node('img');
      img.alt = '';
      img.src = value;
      img.addEventListener('error', () => { el.textContent = initial; }, { once: true });
      el.replaceChildren(img);
    }
  }
  function button(label, callback) {
    const b = node('button', label, 'text-button');
    b.type = 'button';
    b.addEventListener('click', callback);
    return b;
  }
  // Leave both columns visible together on large screens. On a phone, changing
  // the active section keeps unsaved fields and the selected mix intact.
  const sections = $('social-content');
  const switcher = node('div', '', 'social-switcher');
  switcher.setAttribute('role', 'group');
  switcher.setAttribute('aria-label', 'Seções do perfil');
  const friendTotal = node('span', '0', 'social-total num');
  const friendsButton = button('Amigos', () => selectSection('friends'));
  friendsButton.setAttribute('aria-controls', 'social-friend-panel social-listening');
  $('social-friends-title').closest('section').id = 'social-friend-panel';
  friendsButton.append(friendTotal);
  const editButton = button('Editar perfil', () => selectSection('edit'));
  editButton.setAttribute('aria-controls', 'social-edit-panel');
  $('social-edit-title').closest('section').id = 'social-edit-panel';
  switcher.append(friendsButton, editButton);
  sections.prepend(switcher);
  function selectSection(name) {
    sections.dataset.section = name;
    friendsButton.setAttribute('aria-pressed', String(name === 'friends'));
    editButton.setAttribute('aria-pressed', String(name === 'edit'));
  }
  selectSection('friends');

  function busy(value) {
    $('screen-perfil').setAttribute('aria-busy', String(value));
    for (const el of $('social-content').querySelectorAll('button, select, input')) el.disabled = value;
    $('social-retry').disabled = value;
  }
  function send(action, data = {}, note = '', silent = false) {
    if (pending || !account?.user?.username || typeof native?.requestSocial !== 'function') return;
    const id = 'social-' + ++sequence;
    pending = { id, action, note };
    busy(true);
    if (!silent) message(action === 'overview' ? 'Carregando perfil…' : 'Aguarde…');
    native.requestSocial(account.scope, id, JSON.stringify({ action, ...data }));
    setTimeout(() => {
      if (pending?.id !== id) return;
      pending = null;
      busy(false);
      message('A solicitação demorou. Atualize a página para conferir o resultado.');
      if (!overview) $('social-unavailable').hidden = false;
    }, 35000);
  }
  function resetTaste() {
    target = '';
    $('social-listening').hidden = true;
    $('social-top-tracks').replaceChildren();
    $('social-save-mix').hidden = true;
  }
  function action(actionName, person, note) {
    send(actionName, { username: person.username }, note);
  }
  function friendRows(id, people, rowActions, empty) {
    const rows = people.map(person => {
      const row = node('li', '', 'social-person');
      const mark = node('span', '', 'social-avatar');
      mark.setAttribute('aria-hidden', 'true');
      avatar(mark, person);
      const identity = node('span', '', 'social-person-name');
      identity.append(node('strong', title(person)));
      if (person.displayName && person.displayName !== person.username) identity.append(node('small', handle(person)));
      const controls = node('span', '', 'social-row-actions');
      const [primary, ...secondary] = rowActions(person);
      primary.setAttribute('aria-label', primary.textContent + ' · ' + title(person));
      controls.append(primary);
      row.append(mark, identity, controls);
      if (secondary.length) {
        const more = node('span', '', 'social-person-more');
        more.append(...secondary);
        more.hidden = true;
        const toggle = button('•••', () => {
          more.hidden = !more.hidden;
          toggle.setAttribute('aria-expanded', String(!more.hidden));
        });
        toggle.className = 'social-more';
        toggle.setAttribute('aria-label', 'Outras ações para ' + title(person));
        toggle.setAttribute('aria-expanded', 'false');
        controls.append(toggle);
        row.append(more);
      }
      return row;
    });
    $(id).replaceChildren(...(rows.length ? rows : [node('li', empty, 'meta social-empty')]));
  }
  function openTaste(person) {
    target = person.username;
    $('social-listening-title').textContent = 'Mais ouvidas de ' + title(person);
    $('social-listening-status').textContent = 'Carregando músicas…';
    $('social-top-tracks').replaceChildren();
    $('social-save-mix').hidden = true;
    $('social-listening').hidden = false;
    send('taste', { username: target }, '', true);
    requestAnimationFrame(() => {
      const panel = $('social-listening');
      if (active() && !panel.hidden && target === person.username) {
        panel.scrollIntoView({ block: 'nearest',
          behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' });
      }
    });
  }
  function renderOverview(data) {
    overview = data;
    const person = data.profile;
    $('social-name').textContent = person.displayName || person.username;
    $('social-handle').textContent = handle(person);
    avatar($('social-avatar'), person);
    avatar($('account-face'), person);
    if (!dirty) {
      $('social-display-name').value = person.displayName || '';
      $('social-requests').checked = person.allowRequests === true;
      $('social-sharing').checked = person.shareListening === true;
      $('social-preset').value = '';
    }
    const safe = key => Array.isArray(data[key]) ? data[key] : [];
    const friends = safe('friends');
    friendTotal.textContent = String(friends.length);
    friendRows('social-friends', friends, friend => [
      button('Mais ouvidas', () => openTaste(friend)),
      button('Remover', () => action('remove', friend, 'Amizade removida.')),
      button('Bloquear', () => action('block', friend, 'Perfil bloqueado.'))
    ], 'Convide alguém pelo @ para ver seus amigos aqui.');
    friendRows('social-incoming', safe('incoming'), person => [
      button('Aceitar', () => action('accept', person, 'Amizade aceita.')),
      button('Recusar', () => action('decline', person, 'Convite recusado.')),
      button('Bloquear', () => action('block', person, 'Perfil bloqueado.'))
    ], 'Nenhum convite recebido.');
    friendRows('social-outgoing', safe('outgoing'), person => [
      button('Cancelar', () => action('cancel', person, 'Convite cancelado.')),
      button('Bloquear', () => action('block', person, 'Perfil bloqueado.'))
    ], 'Nenhum convite pendente.');
    friendRows('social-blocked', safe('blocked'), person => [
      button('Desbloquear', () => action('unblock', person, 'Perfil desbloqueado.'))
    ], 'Nenhum perfil bloqueado.');
    $('social-incoming-count').textContent = safe('incoming').length ? '(' + safe('incoming').length + ')' : '';
    if (target && !friends.some(person => person.username === target)) resetTaste();
    $('social-unavailable').hidden = true;
    $('social-content').hidden = false;
  }
  function renderTracks(tracks, mixed) {
    const list = $('social-top-tracks');
    list.replaceChildren();
    for (const track of tracks) {
      if (!/^youtube:[A-Za-z0-9_-]{11}$/.test(track.trackKey)) continue;
      const row = node('li', '', 'social-track');
      const info = node('span', '', 'social-person-name');
      info.append(node('strong', track.title || 'Música'), node('small', track.artist || 'YouTube'));
      row.append(info, button('Ouvir', () => native.playOnlineTrack(JSON.stringify({
        uri: 'https://www.youtube.com/watch?v=' + track.trackKey.slice(8), title: track.title, artist: track.artist
      }))));
      list.append(row);
    }
    $('social-save-mix').hidden = !mixed || !list.children.length;
    $('social-listening-status').textContent = list.children.length
      ? mixed ? 'Faixas em comum seguidas por músicas dos dois perfis.' : ''
      : mixed ? 'Os dois perfis precisam ouvir faixas compatíveis para montar um mix.'
        : 'Seu amigo ainda não tem músicas compatíveis sincronizadas.';
  }
  function enter() {
    const next = actualAccount();
    if (next.scope !== account?.scope) {
      overview = null;
      selectSection('friends');
      pending = null;
      dirty = false;
      resetTaste();
      $('social-content').hidden = true;
      $('social-unavailable').hidden = true;
      $('social-copy').hidden = true;
      $('social-name').textContent = '';
      $('social-handle').textContent = '';
      $('social-invite-user').value = '';
      $('social-avatar').replaceChildren();
      $('social-display-name').value = '';
      $('social-preset').value = '';
      busy(false);
    }
    account = next;
    const person = next.user;
    $('social-avatar').closest('.social-hero').hidden = !person?.username;
    if (!person?.username) {
      message('Entre com a Conta Slasher para abrir seu perfil.');
      return;
    }
    if (!overview) {
      $('social-name').textContent = person.username;
      $('social-handle').textContent = handle(person);
      avatar($('social-avatar'), person);
    }
    $('social-copy').hidden = typeof native?.copyProfileHandle !== 'function';
    if (typeof native?.requestSocial === 'function') {
      if (!pending) resetTaste();
      send('overview');
    }
    else {
      busy(false);
      message('A área de amigos está disponível no aplicativo Android.');
    }
  }
  $('social-profile-form').addEventListener('input', () => { dirty = true; });
  $('social-profile-form').addEventListener('submit', event => {
    event.preventDefault();
    const profile = {
      displayName: $('social-display-name').value.trim(),
      allowRequests: $('social-requests').checked,
      shareListening: $('social-sharing').checked
    };
    if ($('social-preset').value) profile.avatar = $('social-preset').value;
    send('profile', profile, 'Perfil salvo.');
  });
  $('social-invite-form').addEventListener('submit', event => {
    event.preventDefault();
    const username = $('social-invite-user').value.trim().replace(/^@/, '').toLowerCase();
    if (!/^[a-z0-9][a-z0-9_.-]{2,31}$/.test(username)) {
      message('Digite o nome de usuário completo do amigo.');
      return;
    }
    if (username === account?.user?.username) {
      message('Digite o nome de usuário de outra pessoa.');
      return;
    }
    send('invite', { username }, 'Convite enviado.');
  });
  $('social-account').addEventListener('click', () => native?.openSlasherAccount());
  $('social-copy').addEventListener('click', () => {
    if (account?.user?.username) native?.copyProfileHandle(account.scope);
  });
  $('social-photo').addEventListener('click', () => {
    if (!account?.user?.username || !native?.chooseProfileAvatar || pending) return;
    native.chooseProfileAvatar(account.scope);
  });
  $('social-preview-mix').addEventListener('click', () => {
    if (target) send('mix', { username: target }, '', true);
  });
  $('social-save-mix').addEventListener('click', () => {
    if (target) send('saveMix', { username: target }, 'Mix salvo em Playlists.');
  });
  $('social-close-taste').addEventListener('click', resetTaste);
  $('social-refresh').addEventListener('click', enter);
  $('social-retry').addEventListener('click', enter);
  window.addEventListener('slasher-route', event => { if (event.detail === 'perfil') enter(); });
  window.addEventListener('slasher-profile-refresh', enter);
  const previous = window.onNativeEvent;
  window.onNativeEvent = event => {
    previous(event);
    if (event?.type === 'account' && active()) {
      if (actualAccount().scope !== account?.scope) enter();
      return;
    }
    if (event?.type !== 'social' || event.scope !== account?.scope || event.scope !== actualAccount().scope) return;
    const reply = event.payload || {};
    if (event.id === 'photo') {
      if (reply.cancelled) return;
      if (reply.error) message(reply.error);
      else { message('Imagem de perfil atualizada.'); send('overview', {}, '', true); }
      return;
    }
    if (pending?.id !== event.id) return;
    const { action, note } = pending;
    pending = null;
    busy(false);
    if (reply.error) {
      if (action === 'taste' || action === 'mix') {
        $('social-listening-status').textContent = reply.error;
        $('social-top-tracks').replaceChildren();
        $('social-save-mix').hidden = true;
      } else message(reply.error);
      if (!overview) $('social-unavailable').hidden = false;
      return;
    }
    if (action === 'overview' && reply.profile) {
      renderOverview(reply);
      if ($('social-status').textContent === 'Carregando perfil…') message('');
    } else if (action === 'taste' || action === 'mix') {
      if (target && target === reply.username) renderTracks(reply.tracks || [], action === 'mix');
    } else {
      if (action === 'profile') dirty = false;
      if (action === 'invite') $('social-invite-user').value = '';
      if (action === 'saveMix') $('social-save-mix').hidden = true;
      message(note);
      if (note) ui.toast(note);
      if (action === 'remove' || action === 'block') resetTaste();
      if (action !== 'saveMix') send('overview', {}, '', true);
    }
  };
  if (active()) enter();
})();
