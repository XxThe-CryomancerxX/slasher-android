# Slasher 0.2.0 — correção YouTube e MP3 real

Validação de 28 de outubro de 2026, com SDK 34 e emulador Android 14 isolado.
O aparelho pessoal do usuário não foi usado. A captura enviada mostra somente
parte do URL: **o vídeo específico da captura ainda não foi reproduzido**.

## Falha identificada e correção

O adaptador antigo usava um User-Agent móvel como padrão. No bootstrap WEB do
NewPipe, o fallback de busca desktop podia ser redirecionado para HTML móvel.
Foi capturada a cadeia `Could not get ytInitialData` /
`extractClientVersionFromHtmlSearchResultsPage`, antes escondida pela mensagem
genérica. O resolvedor agora usa a convenção desktop do aplicativo upstream,
normaliza URLs watch/mobile/music/shorts/youtu.be e preserva a causa categorizada.
Somente essa falha específica de bootstrap, além de falhas transitórias de
conexão/timeout, recebe uma única nova tentativa. Recusas por conteúdo privado,
restrições e verificação continuam sendo erros explícitos.

O relatório `docs/YOUTUBE_FIX.md` descreve a evidência e os limites. Não houve
atualização fictícia de dependência: v0.26.5 era a release upstream verificada.

## Teste ponta a ponta no APK Android

`scripts/android-mp3-smoke.mjs` foi executado no app instalado, usando o bridge
real, DownloadManager e JobScheduler. Para o link móvel
`https://m.youtube.com/watch?v=jNQXAC9IVRw`, o app resolveu os formatos, baixou a
faixa AAC/M4A, converteu localmente e publicou o MP3 na biblioteca:

- Estados observados: `running` → `converting` → `completed`.
- Saída: 381.910 bytes, MIME `audio/mpeg`.
- Decodificador independente **libmpg123**: MPEG Layer III real, **160 kbps**,
  **44.100 Hz**, estéreo, **19,0955 s**, áudio não silencioso.
- Arquivo de evidência: `android-mp3-youtube-0.2.0.json` e
  `mp3-youtube-independent-0.2.0.txt`.

Os bytes do vídeo/áudio público usados nesse teste não são incluídos no APK nem
no pacote de fontes. Apenas seus metadados e resultados são registrados.

Também passaram os mesmos testes de fila/conversão com áudio WAV gerado
localmente e AAC/M4A estéreo gerado pelo MediaCodec Android. As saídas próprias
foram decodificadas por libmpg123 a 160 kbps; a origem foi preservada durante a
conversão e o arquivo final só entrou na biblioteca depois da codificação.
Uma execução com a interface pausada por Home verificou a conclusão lendo
somente as preferências persistidas, sem consultas da UI que pudessem avançar a
fila. Evidências: `android-mp3-{wave,aac,background}-0.2.0.json`.

O helper `scripts/mp3-smoke/AndroidMp3Smoke.java` também gerou AAC/M4A no próprio
Android, chamou o mesmo conversor e confirmou que MediaExtractor reconhece a
saída como `audio/mpeg`, 44.100 Hz, dois canais e 160.000 bits/s.

## Regressões e proteção de dados

- Resolvedor: **50 asserções** passaram no harness, incluindo canonicalização,
  erros HTTP e opção MP3 com MIME de origem separado. Links móveis e de música
  retornaram formatos; GETs reais obtiveram bytes AAC, tanto HTTP 206 com Range
  quanto HTTP 200 sem Range, com o mesmo User-Agent usado na transferência.
- Motor MP3: nove verificações de conversão/erro passaram, mais quatro
  decodificações independentes de fixtures PCM. Cobrem cancelamento, entrada
  preservada e remoção de saída parcial inválida.
- As oito verificações Android anteriores de URL, configurações, fila,
  duplicação, cancelamento, erro HTTP e exclusão passaram novamente.
- APK debug/release compilaram e lint Android passou. Os avisos conhecidos
  sobre JavaScript e gravação durável de preferências permanecem documentados.
- Lint Taste da interface: zero falhas e zero avisos.

O arquivo de origem da conversão fica oculto; o MP3 é escrito em `.part`,
validado e renomeado antes de publicar a URI final. Cada nova tentativa recebe
um token para impedir que callbacks antigos alterem sua sucessora. Uma origem
incompleta ou cancelada não é reutilizada como se fosse um download completo.
A seleção explícita permite distinguir áudio original de MP3 mesmo quando os
dois formatos usam o mesmo URL de origem.

## Comparação com Snaptube

REA confirmou símbolos de conversão local M4A/AAC, callbacks PCM e encoder
Shine no APK de referência. Isso é evidência estática forte da arquitetura,
não uma captura de cada download do aplicativo. Veja
`docs/SNAPTUBE_MP3_METHOD.md` para IDs de Evidence, endereços e UNKNOWN.

Slasher implementa independentemente a mesma sequência arquitetural
origem → decodificação PCM → codificação MP3, com MediaCodec e Java LAME
(jump3r). Nenhum código, biblioteca nativa, chave ou asset do Snaptube foi
copiado. Não se afirma identidade com o algoritmo Shine ou com o resolvedor
proprietário de URLs do aplicativo de referência.

## Limites

Um teste bem-sucedido não garante todos os vídeos, regiões, IPs, redes ou datas.
Não há bypass de DRM, login, conteúdo privado, restrição de idade ou CAPTCHA.
A conversão usa os decodificadores disponíveis no aparelho e pode falhar para
formatos não suportados; a fila mostra o motivo e permite nova tentativa.
Não houve teste no aparelho físico, reboot durante codificação, esgotamento
real de armazenamento ou áudio de longa duração.

## Finalização da versão — 29 de outubro de 2026

A sessão anterior terminou antes do empacotamento: `dist/` ainda continha apenas
0.1.0. A versão 0.2.0 foi recompilada após a revisão final. O APK instalável e
o ZIP de fontes correspondentes são gerados por `scripts/package-release.py`;
`dist/release.json` registra os metadados reais e `dist/SHA256SUMS` registra os
hashes dos pacotes, incluindo a versão anterior preservada.

Verificações finais:

- Debug, release e lint passaram novamente, em modo offline com as dependências
  fixadas. Log: `build-0.2.0-final.txt`.
- Lint: zero erros e três avisos conhecidos (JavaScript nos dois WebViews e
  persistência síncrona da fila). Os dois avisos API 31 do leitor WAV foram
  resolvidos usando identificadores PCM internos; o mapeamento MediaCodec de
  24/32 bits é protegido pela versão do Android. Log: `lint-0.2.0-final.txt`.
- Motor MP3: 11 verificações de conversão/erro e seis decodificações independentes
  passaram, incluindo WAV PCM de 24 e 32 bits. Todas as saídas têm MP3 real a
  160 kbps e áudio não silencioso. Evidência:
  `mp3-0.2.0/host-compatibility/independent-decode-results.json`.
- Resolvedor: 50 asserções e consultas ao vivo para os links móvel e de música
  passaram. Os dois servidores de áudio retornaram HTTP 206 com bytes reais;
  são probes limitados, distintos do download completo. Evidência:
  `resolver-final-0.2.0.json`.
- Interface: 29/29 verificações Chrome passaram. O teste adicional cobre uma
  confirmação antiga que sobrepunha as opções/erros; abrir o modal agora descarta
  esse aviso anterior. Lint Taste e inspeção da home em três larguras: zero falhas
  e zero avisos. Relatório: `../design/TASTE_REPORT.md`.
- Os 19 assets do APK release foram comparados byte a byte com os fontes finais.
  A assinatura usa o mesmo certificado local de 0.1.0; o pacote mantém
  `com.slasher.app`, versionCode 2, minSdk 26 e targetSdk 34, sem `DEBUGGABLE`.

### Execução do APK release final

Um emulador API 34 novo e isolado recebeu o **release**, sem recorrer ao APK
debug. As oito verificações de estado, configurações, fila, duplicação,
cancelamento, download, erro HTTP e exclusão passaram novamente. Evidência:
`android-smoke-final-0.2.0.json`. Capturas reais das quatro telas:
`release-0.2.0-{home,downloads,library,settings}.png`.

As conversões de WAV e AAC/M4A gerados localmente passaram na fila real. A
conversão AAC também terminou com a atividade pausada por Home; a confirmação
leu somente as preferências persistidas, sem consultas de estado da interface.
Como o release não permite `run-as`, essa leitura usou `su` exclusivamente no
emulador descartável. Não é uma permissão ou dependência do aplicativo.
Evidências: `android-mp3-final-{wave,aac,background}-0.2.0.json` e as respectivas
decodificações em `mp3-0.2.0/final-*/independent-decode-results.json`.

O mesmo APK resolveu, baixou e converteu o link móvel público
`https://m.youtube.com/watch?v=jNQXAC9IVRw`. Estados observados: `running` →
`converting` → `completed`. A saída de 381.910 bytes foi decodificada por
libmpg123 como MPEG Layer III, 160 kbps, 44.100 Hz, estéreo, 19,0955 s, não
silencioso. Evidências: `android-mp3-final-youtube-0.2.0.json` e
`mp3-youtube-independent-final-0.2.0.txt`. Os bytes dessa mídia ficaram apenas
no diretório temporário de QA e não entram nos pacotes.

O teste Android MediaCodec independente também passou com o conversor final:
`native-mp3-final-0.2.0.txt`. O harness da fila foi ajustado para encontrar o
WebView após a navegação mudar o hash da rota. O provider WebView do emulador
`ro.debuggable=1` expôs DevTools mesmo com a solicitação `false` do aplicativo,
como já documentado; isso não altera a flag `DEBUGGABLE` do APK release.

Os limites da rodada anterior continuam válidos: este vídeo de teste não
reproduz o URL truncado da captura original nem garante todos os serviços,
vídeos, redes ou codecs. Nenhum aparelho físico foi usado nesta finalização.

### Conferência do pacote de fontes

O ZIP foi extraído em um diretório temporário separado, sem `local.properties`
ou saídas de build. Com `ANDROID_HOME` apontando para o SDK instalado,
`:app:assembleRelease --offline` passou do zero (46 tarefas executadas), usando
somente o cache das dependências declaradas. Log: `source-build-0.2.0-final.txt`.
A integridade CRC do ZIP, a ordem dos nomes, os timestamps normalizados e a
permissão executável do wrapper foram conferidos. O pacote exclui APKs,
fixtures de mídia, chaves privadas e configuração local do SDK. O APK final
tem exatamente o mesmo SHA-256 registrado nos testes release desta rodada.
