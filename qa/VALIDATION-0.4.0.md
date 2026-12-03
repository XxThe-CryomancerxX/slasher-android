# Slasher 0.4.0 — somente MP3/MP4 e maior qualidade disponível

Validação em 29 de outubro de 2026, em emulador Android 14/API 34 isolado.
Nenhum aparelho físico foi usado. O release mantém `com.slasher.app`, o
certificado local e as preferências anteriores; versionCode 4.

## Comportamento

- Somente saídas MP3 e MP4 aparecem no resolvedor e no seletor.
- MP3 novo é codificado localmente a **320 kbps CBR**, LAME quality 0. A origem
  é a melhor faixa progressiva declarada, incluindo Opus de taxa superior à AAC.
- MP3 original é preservado sem outra compressão e sem inventar bitrate.
- MP4 de serviços é ordenado por resolução, FPS e bitrate, até **1080p60**.
  Vídeo separado AVC e áudio AAC são baixados como uma tarefa e unidos no
  aparelho sem recodificação. Só o arquivo final entra na biblioteca.
- Vídeo vertical usa `qualityHeight` para a classificação, preservando largura
  e altura físicas. Fontes de menor qualidade mantêm seus valores reais.
- MP4 direto sem metadados de resolução é identificado como original, sem
  declarar um FPS/resolução que os cabeçalhos HTTP não demonstram.

Contrato e limites: `../docs/QUALITY-0.4.0.md`.

## Compilação e interface

Debug, release e lint passaram offline; `build-0.4.0-final.txt` e
`lint-0.4.0-final.txt`. Os assets do APK foram comparados byte a byte com os
fontes congelados. O release não tem `DEBUGGABLE` e a assinatura foi verificada.

O harness Chrome passou **60/60 verificações**, incluindo MP3/MP4 apenas,
ordenação de qualidade/FPS, par de áudio preservado no enqueue, rejeição de
pares inseguros, progresso/cancelamento de merge, origem MP3 de taxa desconhecida
e vídeo vertical. Lint Taste: zero falhas e zero avisos. Os seis estados de
seletor claro/escuro em 390/768/1440 px foram revisados visualmente.
Relatório: `../design/FORMAT_REPORT-0.4.0.md`.

## Seleção de qualidade e serviço ao vivo

**101 asserções determinísticas** passaram no resolvedor. Com os probes públicos,
o relatório final registra **117 asserções**, sem falha. Cobrem a seleção real
1080p60/1080p30/720p60, melhor bitrate por qualidade, AAC para MP4, Opus para
MP3, limites de codec/qualidade, URLs, páginas HTML e erros anteriores.

O vídeo oficial Big Buck Bunny (`aqz-KE-bpKQ`) ofereceu AVC 1920×1080 a 60 fps,
6.933.529 bits/s e áudio AAC separado. Ambos os componentes retornaram HTTP 206
com 32 bytes reais. Foram probes limitados, não o download completo desse vídeo.
O vídeo Me at the zoo (`jNQXAC9IVRw`) ofereceu máximo real 320×240 a 15 fps,
sem um rótulo 1080p60 artificial.
Evidências: `resolver-0.4.0-{deterministic,live}.json`.

## MP3 verificado independentemente

O conversor passou **11 verificações de conversão/erro** e seis decodificações
independentes de fixtures PCM, todas a 320 kbps e não silenciosas. Cobrem PCM
mono/estéreo, 16/24/32 bits/float, cancelamento, saída incompleta e preservação
de dados. Resultados: `mp3-0.4.0/host-320/`.

No release instalado, WAV e AAC/M4A gerados localmente produziram MP3 de
81.502 bytes, 44.100 Hz e 2,0376 s a 320 kbps. O AAC também foi convertido
com a atividade pausada por Home, verificando somente as preferências
persistidas, sem polling da interface. A leitura de QA usa `su 0` explicitamente
apenas no emulador; o aplicativo não precisa de root.

O download real de Me at the zoo selecionou Opus/WebM de 160 kbps, decodificou
com MediaCodec e codificou MP3 de **762.240 bytes, 320 kbps, 48.000 Hz, estéreo,
19,056 s e áudio não silencioso**, confirmado por libmpg123. Os bytes de mídia
de terceiros ficaram em `/tmp`, fora dos pacotes.

## MP4 1080p60 com áudio e sem recodificação

`scripts/mp4-smoke/AndroidMp4Smoke.java` gerou AVC 1920×1080 com 60 quadros em
um segundo e áudio AAC no próprio Android. O muxer passou **114 verificações**,
incluindo cancelamento antes/durante o trabalho e preservação das origens.
O arquivo unido tem 60 amostras de vídeo, FPS medido de 60,00002 e 43 amostras
AAC. O hash das amostras comprimidas **e de cada timestamp** é idêntico entre
origens e saída. Isso demonstra preservação dos dados, não apenas um rótulo
de resolução/FPS. Evidência: `native-mp4-0.4.0.txt`.

O mesmo par passou pela fila real do release, com dois downloads Android,
estado `merging` e publicação atômica do MP4 de **135.464 bytes**. Uma inspeção
posterior confirmou as mesmas amostras/timestamps de vídeo e áudio:
`mp4-queue-independent-0.4.0.txt`.

As **9/9 verificações** de `android-quality-0.4.0.json` também passaram:

- Atualização de 0.3.0 preserva arquivos concluídos, URIs, biblioteca e opções.
- Saídas só MP3/MP4 e rejeição de URL insegura no segundo componente.
- Duplicação/cancelamento tratam as duas transferências sem publicar MP4.
- MP4 1080p60 com áudio, bytes/timestamps originais preservados.
- HTTP 404 no áudio interrompe o vídeo pendente, sem saída MP4.
- Falha no muxer mantém as duas origens completas; retry muda o token e
  reutiliza os IDs sem publicar mídia inválida.
- Remover o registro preservando o arquivo mantém o MP4 na biblioteca.
- Um par público real do YouTube, 192×144 a 15 fps e AAC, foi baixado e unido
  até o fim. A saída tem 506.151 bytes. Ela complementa o fixture 1080p60;
  não é apresentada como um vídeo público de 1080p60.

As oito verificações anteriores de fila também passaram no release final.
Todos os relatórios do APK identificam a variante release e seu SHA-256.
Resumo: `runtime-0.4.0.json`. As capturas reais do seletor do Big Buck Bunny
estão em `release-0.4.0-formats-{top,mp3}.png`, mostrando 1080p60 primeiro,
MP4 com áudio e a opção MP3 a 320 kbps.

## Empacotamento

O pacote de fontes foi extraído em diretório temporário sem saídas de build e
sem `local.properties`. Com `ANDROID_HOME` apontando para o SDK instalado,
`:app:assembleRelease --offline` passou do zero (46 tarefas executadas).
Log: `source-build-0.4.0-final.txt`.

O APK e o ZIP final são gerados por `scripts/package-release.py`, com metadados
reais de assinatura em `dist/release.json` e hashes em `dist/SHA256SUMS`.
Os fontes incluem os helpers e os relatórios; excluem chaves, APK de referência,
caches, configuração local e bytes de mídia de teste. As versões anteriores
permanecem em `dist/`.

## Limites

320 kbps não recupera detalhes ausentes da origem; original MP3 não é
recomprimido para inflar um número. Não há upscale ou geração de quadros.
Resolução/FPS de MP4 direto sem metadados não são prometidos. Não houve teste
de download público completo do Big Buck Bunny 1080p60, vídeo longo, reboot
durante merge, armazenamento cheio, hardware físico ou versões Android fora
do emulador API 34. URLs podem expirar e serviços podem mudar.

O merge aceita duas URLs progressivas compatíveis; não interpreta manifests
HLS/DASH, não contorna DRM/login e não importa cookies da conta.
