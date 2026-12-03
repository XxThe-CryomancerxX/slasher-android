# Slasher 0.6.0 — players nativos de música e vídeo

Validado em 30 de outubro de 2026 no emulador Android 14/API 34 isolado
`emulator-5556`. Pacote `com.slasher.app`, versionCode 6, release sem
`DEBUGGABLE`, mesmo certificado local das versões anteriores. SHA-256 do APK
instalado e testado:
`88a80c08ada40f05f0e2c75ab62f31b5f4de7db4f9e45bd4158bee3c172f3574`.

## Resultado e escopo

Música tem apresentação própria com capa/metadados embutidos ou arte padrão
identificável do Slasher. Vídeo usa SurfaceView, palco preto e controles próprios.
Os modos oferecem seek, saltos de 10 segundos, seis velocidades de 0,5× a 2×,
repetição do arquivo atual, fila local e compartilhamento por URI de leitura.
Música oferece anterior/próximo e ordem aleatória; vídeo oferece ajuste,
preenchimento e tela cheia. São recursos de primeiro plano: Home pausa e não
há serviço de música em segundo plano, controles de tela bloqueada ou PiP.
Contrato e limites: [PLAYER-0.6.0.md](../docs/PLAYER-0.6.0.md).

A fila usa até 50 arquivos reais do mesmo tipo, preservando o selecionado.
MIME desconhecido recebe somente o selecionado. Vídeo guarda posições recentes;
música conserva posição na atividade, mas uma nova abertura começa do início.
O player não reescreve os arquivos nem melhora artificialmente seus detalhes.

## APK real — 25 verificações e um cenário dedicado

[runtime-0.6.0.json](runtime-0.6.0.json) agrega **25 verificações estruturadas**:
13 funcionais do player, 4 de layout e 8 regressões da fila/downloads.
Todos os relatórios finais abaixo identificam o mesmo SHA-256 acima.
O relatório do cenário de fones usa `result: PASS`, sem uma lista ou contagem
própria de asserções; ele não é contado como um conjunto extra de verificações.

| Relatório | Resultado | Evidência principal |
|---|---:|---|
| [android-player-0.6.0.json](android-player-0.6.0.json) | 13 verificações PASS | Atualização, MP3/metadados/capa, play/pause, seek/saltos, 2×, Home, rotação, fila/repetição, erro/retry, vídeo/tela cheia/Back e liberação de foco |
| [android-player-layout-0.6.0.json](android-player-layout-0.6.0.json) | 4 verificações PASS | Música clara a 320 dp, paisagem, título longo/sem capa e vídeo nas duas orientações; bounds e nomes acessíveis |
| [android-smoke-0.6.0.json](android-smoke-0.6.0.json) | 8 verificações PASS | Contrato nativo, URLs/opções, formato real, limite/duplicação, cancelamento, conclusão, erro HTTP e exclusão |
| [android-player-noisy-0.6.0.json](android-player-noisy-0.6.0.json) | Cenário PASS | Retorno normal de Home retoma a intenção; NOISY em background cancela a retomada; observação adicional de velocidade |

O smoke da fila foi repetido com o servidor local de fixture em estado READY.
Uma tentativa inicial sem esse servidor falhou na preparação; a rodada pronta
passou as oito verificações e não indicou falha do aplicativo.

A atualização da 0.5.0 preservou opções salvas, registros concluídos, arquivos
e biblioteca, conferidos com `android-upgrade-baseline-0.6.0.json`.
Play avançou tempo real de mídia e Pause o manteve estável. O seek pausado
chegou a 20 s; os saltos levaram a 30 s e de volta a 20 s. Anterior/próximo
navegaram entre os arquivos reais “Maré de teste” e “Segunda faixa”. Repetir
voltou à mesma faixa depois do fim. O arquivo seguinte removido antes de abrir
mostrou erro com retry, manteve a mensagem após rotação e reproduziu depois da
restauração. Fechar os dois modos voltou à MainActivity, sem reiniciar o processo
e sem entradas ativas do player na pilha de foco de áudio.

Os fixtures são originais e gerados localmente: dois MP3 de 60 s a 320 kbps,
com tags de título/artista/álbum e PNG geométrico embutido de 400×400; vídeo
MP4 de 60 s, AVC **320×180 a 24 fps** e áudio AAC estéreo a 128 kbps.
Hashes e tamanhos ficam no JSON funcional; os bytes de teste ficam em `/tmp`,
fora do pacote. Esta rodada comprova esse vídeo, não reprodução 1080p60 em
aparelhos físicos. A evidência anterior de seleção/muxing até 1080p60 continua
em [VALIDATION-0.4.0.md](VALIDATION-0.4.0.md) e
[VALIDATION-0.5.0.md](VALIDATION-0.5.0.md).

A opção 2× foi selecionada nos controles nativos. Na observação adicional, o
tempo de mídia avançou 6 s em 3,410 s de relógio, razão observada de 1,76.
Os rótulos têm resolução de um segundo e a inspeção Android acrescenta latência;
essa amostra não é uma medição precisa da taxa de decodificação.

## Regressão de fones: antes e depois

[android-player-noisy-before-0.6.0.json](android-player-noisy-before-0.6.0.json)
registra `BUG_REPRODUCED` no APK anterior
`0af0c0ae1fe0aaeb39a68bf7eeab91e0c6d797017436031a8e2ba716b5a6800d`.
Depois de Home e NOISY, esse APK voltava com ação “Pausar”, indicando retomada.
Esse resultado esperado do defeito não entra nos PASS do release final.

No APK final, retorno normal mostrou “Pausar”; depois de Home e NOISY, mostrou
“Reproduzir”, mantendo a pausa. O evento agora limpa também a intenção de
retomada guardada pela Activity. O teste enviou o broadcast protegido Android
`AUDIO_BECOMING_NOISY` como root somente no emulador próprio. Não houve
conexão/desconexão física de fones, Bluetooth ou avaliação auditiva de alto-falante.

## Revisão visual e regressões da interface

O player é Android View UI. O inspetor de CSS/browser da Taste não mede essa
superfície; foram usados screenshots, bounds e nós de acessibilidade nativos.
A revisão visual conferiu música escura/clara, retrato/paisagem, vídeo e erro
preservado na rotação. A rodada a 320 dp incluiu título longo e capa ausente,
sem controles sobrepostos ou fora da área de conteúdo nos estados medidos.
Os alvos são nominalmente de pelo menos 48 dp; a menor largura medida foi
47,70 dp a 540 dpi, diferença de aproximadamente um pixel físico por
arredondamento. O JSON de layout conserva todas as medidas.

Capturas principais: `release-0.6.0-player-music-portrait.png`,
`release-0.6.0-player-music-landscape.png`,
`release-0.6.0-player-video-portrait.png`,
`release-0.6.0-player-video-landscape.png`,
`release-0.6.0-player-missing-file.png` e
`release-0.6.0-player-missing-file-landscape.png`.
As cinco capturas suplementares terminam em `music-light-320`,
`music-light-landscape-320`, `music-long-title-fallback-320`, `video-320`
e `video-landscape-320`. Relatório: [PLAYER_REPORT-0.6.0.md](../design/PLAYER_REPORT-0.6.0.md).

Passaram também **105 verificações da interface WebView existente**:
60 em `../.taste-skill/ui-smoke-results.json` e 45 em
`../.taste-skill/tests/search-0.5.0/results.json`. Esse total cobre a biblioteca,
fila, formatos MP3/MP4 e busca; não é uma contagem de testes do player nativo.
Probes públicos de extração e benchmarks de download desta rodada anterior
continuam documentados na 0.5.0; não foram repetidos como testes novos da 0.6.0.

## Build, assinatura e fontes

Debug, release e lint passaram offline: `build-0.6.0-final.txt` e
`lint-0.6.0-final.txt`. Lint terminou com zero erros e três avisos antigos
revisados: JavaScript nos dois WebViews e commit síncrono da fila. O conteúdo
externo não recebe a bridge privilegiada; o commit mantém transições críticas
persistidas antes da publicação. aapt/apksigner conferiram versão, release sem
DEBUGGABLE e assinatura v2 com certificado
`69c243c05db455a72b3b803833cc3109c1a5318efbb4861d8d5862fe5ea20c40`.

Uma extração nova do ZIP temporário, sem `.gradle`, build ou `local.properties`,
compilou offline com **46 tarefas executadas**. Os 43 arquivos de aplicação/build
conferidos coincidiram com os fontes atuais; os conteúdos de todas as **45
entradas do APK** reconstruído são idênticos aos do APK testado, com assinatura
verificada. Metadados do ZIP/assinatura podem mudar o hash do APK reconstruído.
Logs: [source-build-0.6.0-final.txt](source-build-0.6.0-final.txt) e
[source-bundle-0.6.0-final.json](source-bundle-0.6.0-final.json).

O JSON de fontes identifica expressamente o ZIP de staging usado no teste,
anterior à inclusão dos últimos relatórios. O pacote final é gerado novamente
com os relatórios concluídos; seu hash é registrado nos metadados de distribuição.
CRC, wrapper executável 0755 e exclusão de caches, configuração local, chaves,
APK de referência e bytes de mídia foram conferidos. O teste pós-correção dos
fones substitui a compilação de fontes anterior do APK ainda defeituoso.

## Limites da validação

Foi usado apenas Android 14/API 34 em emulador com `-no-audio`: houve leitura,
decodificação, superfície de vídeo e progressão real de MediaPlayer, sem escuta
física de áudio. Não foram exercitados aparelho físico, chamadas reais,
interrupções de foco entre apps, todos os codecs/taxas, Bluetooth, headset físico,
fontes ampliadas/TalkBack falado, reprodução longa ou revogação real de permissões
SAF. Tratamento de foco, duck, noisy e permissões está implementado; a pilha de
foco foi conferida após fechar, e noisy foi exercitado por broadcast conforme
acima. Desempenho, áudio e gestos ainda precisam de confirmação em aparelhos reais.
