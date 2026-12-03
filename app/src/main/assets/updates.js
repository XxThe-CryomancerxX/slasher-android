(() => {
  'use strict';
  const native = window.SlasherNative;
  const $ = id => document.getElementById(id);
  const check = $('update-check'), action = $('update-action'), progress = $('update-progress');
  const status = $('update-status'), notes = $('update-notes'), input = $('update-feed');
  const form = $('update-feed-form'), settings = document.querySelector('.settings-link');
  if (typeof native?.getAppUpdateState !== 'function') {
    check.disabled = true;
    $('update-source').hidden = true;
    status.textContent = 'Disponível no aplicativo Android Slasher.';
    return;
  }

  const decimal = new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 1 });
  if (typeof native.manageUpdateNotifications === 'function') {
    $('update-notice-row').hidden = false;
    $('update-notices').addEventListener('click', () => native.manageUpdateNotifications());
  }
  const size = bytes => decimal.format(bytes / 1048576) + ' MB';
  let currentFeed, rendered, phase, formError = '';
  function render(raw) {
    const { feed, status: state, release, error, currentVersion, downloaded } = JSON.parse(raw);
    phase = state;
    const working = ['checking', 'downloading', 'verifying'].includes(state);
    const available = ['available', 'ready'].includes(state);
    if (currentFeed !== feed) {
      input.value = feed;
      currentFeed = feed;
    }
    $('update-installed').textContent = currentVersion;
    check.disabled = working;
    for (const control of form.elements) control.disabled = working;
    const messages = {
      idle: 'Verifique se há uma nova versão.',
      checking: 'Verificando atualizações…',
      current: 'Você está usando a versão mais recente.',
      incompatible: 'A nova versão exige um Android mais recente.',
      available: release && `Slasher ${release.versionName} · ${size(release.size)}`,
      downloading: release && `Baixando Slasher ${release.versionName} · ${size(downloaded)} de ${size(release.size)}`,
      verifying: 'Verificando o APK…',
      ready: release && `Slasher ${release.versionName} está pronto. Confirme a instalação no Android.`,
    };
    const message = [messages[state], formError || error].filter(Boolean).join(' ');
    if (status.textContent !== message) status.textContent = message;
    progress.hidden = state !== 'downloading';
    if (!progress.hidden && release) {
      progress.max = release.size;
      progress.value = downloaded;
    }
    notes.hidden = !release?.notes;
    notes.textContent = release?.notes || '';
    action.hidden = !available;
    action.textContent = state === 'ready' ? 'Instalar atualização' : 'Baixar atualização';
    settings.dataset.update = String(Boolean(release));
    settings.setAttribute('aria-label', release ? 'Ajustes, atualização disponível' : 'Ajustes');
  }

  function refresh(force = false) {
    if (document.hidden) return;
    const raw = native.getAppUpdateState();
    if (force || raw !== rendered) {
      render(raw);
      rendered = raw;
    }
  }
  function configure(feed) {
    const result = JSON.parse(native.setAppUpdateFeed(feed));
    formError = result.error || '';
    if (result.ok) {
      currentFeed = undefined;
      native.checkAppUpdate();
    }
    refresh(true);
  }

  check.addEventListener('click', () => {
    formError = '';
    native.checkAppUpdate();
    refresh(true);
  });
  action.addEventListener('click', () => {
    if (phase === 'ready') native.installAppUpdate();
    else native.downloadAppUpdate();
    refresh();
  });
  form.addEventListener('submit', event => {
    event.preventDefault();
    configure(input.value);
  });
  $('update-default').addEventListener('click', () => configure(''));
  document.addEventListener('visibilitychange', () => refresh());
  refresh();
  setInterval(refresh, 1000);
})();
