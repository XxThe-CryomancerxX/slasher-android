(() => {
  'use strict';
  const native = window.SlasherNative, $ = id => document.getElementById(id);
  let scope = 'guest', preview = null;
  const parse = raw => { try { return JSON.parse(raw || '{}'); } catch (_) { return {}; } };
  const bytes = n => new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 1 }).format(Math.max(0, Number(n) || 0) / 1048576) + ' MB';
  function account() { return parse(native?.getAccountState?.()).scope || 'guest'; }
  function reset() {
    $('archive-other-owner').checked = false;
    $('archive-include-media').checked = false;
    draw({ scope, phase: 'idle' });
  }
  function draw(state) {
    if (!state || state.scope !== scope) return;
    const busy = ['exporting', 'inspecting', 'restoring', 'picker'].includes(state.phase);
    $('archive-verify').disabled = busy || typeof native?.chooseArchiveVerify !== 'function';
    $('archive-export').disabled = busy; $('archive-import').disabled = busy; $('archive-include-media').disabled = busy;
    if (state.phase !== 'preview') { preview = null; $('archive-preview').hidden = true; }
    if (state.phase === 'preview' && state.preview?.ok) {
      preview = state.preview; $('archive-preview').hidden = false; $('archive-owner').textContent = preview.owner === scope ? 'Backup deste espaço' : 'Backup de outro espaço';
      const counts = state.preview.counts || {}; $('archive-counts').textContent = `${Number(counts.tracks) || 0} músicas · ${Number(counts.collections) || 0} coleções · ${Number(counts.members) || 0} itens nas coleções`;
      $('archive-space').textContent = bytes(state.preview.requiredBytes) + ' livres para preparar e restaurar';
      $('archive-conflicts').textContent = (state.preview.conflicts || []).filter(v => typeof v === 'string').join(' ');
      $('archive-other-choice').hidden = state.preview.owner === scope; $('archive-other-owner').checked = false;
      $('archive-confirm').disabled = state.preview.owner !== scope; $('archive-status').textContent = 'Revise os dados antes de mesclar. A reprodução será pausada.';
    } else if (busy) {
      const label = { exporting: 'Preparando backup', inspecting: 'Verificando backup', restoring: 'Restaurando', picker: 'Escolha o arquivo no seletor do Android' }[state.phase];
      $('archive-status').textContent = state.phase === 'picker' ? label : `${label} · ${bytes(state.bytes)} processados · ${Number(state.items) || 0} registros`;
    } else if (state.phase === 'done') {
      const result = state.result || {};
      if (result.verified) {
        $('archive-status').textContent = 'Backup verificado. Os registros e os arquivos incluídos no ZIP estão íntegros.';
        return;
      }
      $('archive-status').textContent = result.ok ? `Concluído.${result.missingFiles?.length ? ' ' + result.missingFiles.length + ' arquivos precisam ser localizados ou baixados.' : ''}${result.error ? ' ' + result.error : ''}` : result.error || 'Não foi possível concluir. Sua biblioteca foi preservada.';
    } else $('archive-status').textContent = '';
  }
  $('archive-export').addEventListener('click', () => native?.chooseArchiveExport?.(scope, $('archive-include-media').checked));
  $('archive-import').addEventListener('click', () => native?.chooseArchiveImport?.(scope));
  $('archive-verify').addEventListener('click', () => native?.chooseArchiveVerify?.(scope));
  $('archive-other-owner').addEventListener('change', () => { if (preview) $('archive-confirm').disabled = preview.owner !== scope && !$('archive-other-owner').checked; });
  $('archive-confirm').addEventListener('click', () => {
    if (!preview || $('archive-confirm').disabled) return;
    const result = parse(native?.confirmArchiveImport?.(scope, preview.token, $('archive-other-owner').checked));
    draw(result.ok ? { scope, phase: 'restoring' } : { scope, phase: 'done', result });
  });
  const previous = window.onNativeEvent;
  window.onNativeEvent = event => {
    previous?.(event); const value = typeof event === 'string' ? parse(event) : event;
    if (value?.type === 'account' && value.scopeChanged !== false) { scope = value.scope || account(); reset(); draw(parse(native?.getArchiveState?.(scope))); }
    else if (value?.type === 'archive') draw(value);
  };
  scope = account(); draw(parse(native?.getArchiveState?.(scope)));
})();
