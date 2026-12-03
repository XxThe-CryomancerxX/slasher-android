# Slasher 0.5.0 — busca nativa e transferência paralela

Validado em 30 de outubro de 2026, em emulador Android 14/API 34 isolado.
Nenhum aparelho físico foi usado. Pacote `com.slasher.app`, versionCode 5,
mesmo certificado local das versões anteriores, release sem `DEBUGGABLE`.
SHA-256 do APK testado:
`9c92a720d26cd2fb3b8d174379d29c5614e9047cc0ba7705676ba3ca30e58052`.

## Resultado entregue

- Busca do YouTube mostra até 20 vídeos reais dentro do Slasher, com miniatura,
  título, canal e metadados disponíveis. Cada resultado oferece **Copiar link**
  e **Baixar**, sem abrir a página de vídeo ou o player do site.
- Copiar grava o link canônico no clipboard Android; baixar consulta os formatos
  e abre o seletor existente. Fechar o seletor mantém os resultados.
- Saídas continuam somente MP3/MP4: MP3 novo a 320 kbps, MP4 até o limite real
  disponível de 1080p60, com áudio e sem aumentar resolução/FPS da origem.
- Arquivos compatíveis de pelo menos 2 MiB podem usar quatro partes HTTP em
  paralelo. Intervalos, quantidade de bytes e identidade da origem são validados
  antes da publicação. Sem suporte confiável, usa-se o DownloadManager.

Contratos: `../docs/SEARCH-0.5.0.md` e `../docs/DOWNLOAD-SPEED-0.5.0.md`.

## Interface e serviços públicos

Passaram **45 verificações novas de busca** e as **60 regressões da interface**.
Cobrem resposta antiga/ID errado, cancelamento, erro/retry, lista vazia, limite,
strings hostis, miniatura inválida, falha de clipboard, ações independentes e
retorno do seletor. Inspeção Taste: zero falhas/avisos em 390/768/1440 px.
Também foram revisados temas claro/escuro a 320 px e capturas Android reais.
Relatório visual: `../design/SEARCH_REPORT-0.5.0.md`.

Busca: **49 asserções determinísticas**, **95 no conjunto com probes ao vivo**.
As duas consultas públicas retornaram 20 vídeos; a auditoria observou bootstrap
e API de busca, sem página `/watch` ou requisição de reprodução. O resolvedor
passou **101 asserções determinísticas**, **117 com probes ao vivo**, incluindo
qualidade real até 1080p60. Os JSON `search-0.5.0-*` e `resolver-0.5.0-*`
registram resultados e limites; disponibilidade de serviços pode mudar.

## Release instalado — 31 verificações

`runtime-0.5.0.json` reúne os cinco relatórios, todos associados ao mesmo APK.

| Relatório | Verificações | Evidência principal |
|---|---:|---|
| `android-search-0.5.0.json` | 8 | Atualização preserva opções/arquivos; busca, miniatura nativa, clipboard, seletor e download real de MP3 |
| `android-speed-0.5.0.json` | 5 | Quatro partes, hash exato, fallback, cancelamento/fila, background e par MP4 acelerado |
| `android-speed-restart-0.5.0.json` | 1 | Morte do processo; job recupera via Android e conclui sem abrir/pollear a atividade |
| `android-quality-0.5.0.json` | 9 | MP4 com áudio, cancelamento dos dois componentes, falha HTTP, retry do muxer e par YouTube real |
| `android-smoke-0.5.0.json` | 8 | Fila, limite, duplicação, URLs, erro HTTP e exclusão explícita |

O MP3 iniciado pelo botão de um resultado YouTube foi decodificado
independentemente por libmpg123: **320 kbps, estéreo, 48 kHz, 19,056 s,
762.240 bytes e áudio não silencioso**. Não houve abertura de BrowserActivity,
player, iframe ou vídeo remoto. `mp3-search-independent-0.5.0.txt` registra a
verificação; bytes de mídia de terceiros ficam em `/tmp`, fora dos pacotes.

As miniaturas foram realmente renderizadas pelo WebView Android através da
origem virtual registrada, mantendo `setBlockNetworkLoads(true)`. O proxy limita
hosts, redirecionamentos, tamanho, dimensões e conexões. O registro considera a
geração da busca para impedir que trabalho antigo apague imagens mais recentes.

## Transferência e qualidade dos bytes

O harness do motor passou **52 asserções**: quatro conexões, SHA-256, intervalos
malformados/truncados, mudança de validador, respostas comprimidas, cancelamento,
erro no callback e limpeza. No servidor local com limite por conexão, o arquivo
de 8 MiB levou 612 ms em paralelo e 2.124 ms sequencialmente. Esse experimento
mede a condição criada pelo fixture, não a velocidade de um serviço externo.

No APK real, o MP4 gerado de 6 MiB levou 2.621 ms pela via paralela e 9.837 ms
pelo fallback. Os valores incluem agendamento Android. Os hashes dos arquivos
completos coincidiram com a origem. O contador de handlers do servidor inclui
uma espera após o envio do último byte e a limpeza de clientes cancelados;
seu pico global não representa o número de workers HTTP ativos do app.

O teste identificou e corrigiu um atraso de fila depois de cancelamento:
interrupção explícita do usuário agora libera a tentativa e continua o worker;
parada pelo Android conserva a semântica de retry. A rodada final comprovou
cancelamento seguido de outra transferência e conclusão com a atividade pausada.
Matar o processo durante um arquivo parcial levou ao fallback esperado
`background-restart`, publicação com hash correto e remoção das partes antigas.

Vídeo e áudio gerados foram acelerados separadamente e unidos. A inspeção
independente confirmou **1920×1080, 60 quadros/segundo, 60 amostras de vídeo,
43 amostras AAC e igualdade dos dados comprimidos e de cada timestamp**.
`mp4-speed-independent-0.5.0.txt` e `mp4-queue-independent-0.5.0.txt` registram
as duas vias. Um par público curto do YouTube também foi baixado e unido.

## Build e fontes

Debug, release e lint passaram offline: `build-0.5.0-final.txt`. Lint tem zero
erros e os três avisos já revisados: JavaScript em dois WebViews e commit
síncrono das mudanças críticas da fila. Conteúdo externo não recebe a bridge;
o commit persiste as transições antes da publicação. Assets do APK foram
comparados byte a byte com os fontes finais; assinatura e versão foram
inspecionadas por aapt/apksigner.

Uma extração limpa do ZIP, sem caches, build ou `local.properties`, compilou o
release offline com **46 tarefas executadas**. Todos os conteúdos das entradas
do APK reconstruído coincidem com o APK testado. Logs: `source-build-0.5.0-final.txt`
e `source-bundle-0.5.0-final.json`; este último identifica o ZIP temporário usado
no teste, anterior à inclusão dos últimos relatórios. O pacote final é gerado
novamente com os relatórios completos. Chaves, configuração local, caches,
APK de referência e bytes de mídia de teste não entram no ZIP.

## Limites

Busca é YouTube, primeira página, até 20 vídeos; não há paginação ou busca
agregada. Outras fontes mantêm pesquisa no navegador. Este fluxo evita abrir
o player com anúncios; não é um bloqueador de anúncios de sites externos.
Erros/restrições do serviço continuam visíveis.

Velocidade depende da conexão, servidor, armazenamento e agendamento Android.
Arquivos pequenos ou sem intervalos/validadores confiáveis usam o caminho Android.
Há um arquivo acelerado por vez; vídeo/áudio de um par são acelerados em sequência.
Reinício pode baixar novamente via Android; retomada de partes não é prometida.
Não foram testados aparelho físico, outras versões Android, vídeo longo completo,
reboot do aparelho, armazenamento cheio ou troca entre redes móveis reais.
Não há upscale, recuperação de detalhes pelo bitrate, DRM, login ou cookies
importados. Os limites de `QUALITY-0.4.0.md` continuam aplicáveis.
