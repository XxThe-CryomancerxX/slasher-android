# Slasher 0.10.0 — validação

## Release e compilação

Pacote `com.slasher.app`, versionName `0.10.0`, versionCode `10`, Android 8/API 26+,
target 34. O release tem 4.217.928 bytes e SHA-256
`4843449cee2d4334462bbde21bb982e7f5a4d42c66f372d180dd93eadebb1393`.
A assinatura v2 mantém o certificado SHA-256
`69c243c05db455a72b3b803833cc3109c1a5318efbb4861d8d5862fe5ea20c40`.

`assembleDebug`, `assembleRelease` e `lintDebug` passaram offline com dois
workers e heap de 1,5 GiB. O lint final tem zero erros e dez avisos.
`build-0.10.0-final.txt` e `lint-0.10.0-final.txt` preservam os resultados.
Uma execução inicial foi interrompida; o log não foi promovido a build aprovado.
Os novos artefatos de lint do Kotlin foram obtidos antes da execução offline final.

O Web OAuth client ID fornecido pelo proprietário está incorporado ao
`BuildConfig` e ao build padrão do fonte. Não é um segredo. Nenhum client secret
ou token Google é empacotado. `production-inputs-0.10.0.json` registra os hashes
dos inputs finais e a configuração ativa.

## Regressões de fontes reais

| Suite | Asserções aprovadas | Evidência |
|---|---:|---|
| Música existente, coleções e persistência | 492 | `music-regression-0.10.0.json` |
| Catálogo online e cápsula mensal | 83 | `online-music-0.10.0.json` |
| Motor de streaming e relógio de escuta | 37 | `stream-playback-0.10.0.json` |
| Assinatura de identidade e escopos de conta | 72 | `auth-regression-0.10.0.json` |
| Letras, cache, HTTP e referências online | 168 | `lyrics-regression-0.10.0.json` |

As suites compilam os fontes de produção relevantes. Doubles Android modelam
arquivos, preferências e callbacks; não substituem teste do decoder nativo.
O catálogo cobre links canônicos, rejeição de hosts parecidos/CDN como identidade,
persistência sem arquivo baixado, filas mistas e respostas de escopo antigo.
A cápsula cobre limites de mês/ano, ano bissexto, DST, escopo, recuperação de
journal sem dupla contagem e limite de detalhes com totais preservados.
O relógio exclui pausa, buffering, stalls e saltos; velocidade não infla minutos.

As chaves/tokens da suite de autenticação são gerados para QA. As verificações
cobrem assinatura, algoritmo, emissor, audiência, expiração, nonce e minimização
do perfil. O teste reproduziu uma falha de commit que alterava o perfil em memória;
`AccountStore` agora restaura o valor anterior quando a gravação falha.
O caso anterior é retido em `auth-regression-0.10.0-before-store-fix.json`.
Esses testes não são login em uma conta real do Google.

## Origem online

`online-music-live-0.10.0.json` registra resolução real de metadados do vídeo
público de teste `jNQXAC9IVRw`, com NewPipe 0.26.5: áudio MP4 progressivo,
130.171 bps e duração de 19 segundos. A suite não baixa o payload e não registra
o endereço assinado. O resultado comprova resolução dessa origem, sem garantia
universal sobre todos os vídeos ou mudanças futuras do serviço.

## Frontend

**119/119 checks de navegador aprovados.** O relatório é
`.taste-skill/tests/streaming-0.10.0/results.json`; hashes, inspeções e escopo estão
em `frontend-0.10.0.json`. Foram verificadas sete telas em 1440/768/390/320 px,
nos temas claro/escuro. As sete inspeções Taste não têm falhas; a única advertência
visual é a área vazia de uma fila de downloads realmente sem tarefas no fixture.

Cobertura: Ouvir sem enfileirar download; salvar música online em playlist;
fila mista; reabertura do catálogo; conta ainda convidada antes da resposta nativa;
erro de provedor visível; respostas antigas após troca de conta; cancelamento de
login preservando a busca; meses anteriores; opt-in explícito de notificações;
totais mantidos quando detalhes excedem o limite; membro online após a posição
500; seleção do 121º mês. Os limites de UI acompanham os limites do backend.

Os dados de browser são fixtures originais e bridge simulada. Não são catálogo,
Google autenticado ou retrospectiva fictícios no APK. `design/FRONTEND_REPORT-0.10.0.md`
contém a revisão Antes/Depois/Por quê e as capturas.

## Android e Google

`android-online-music-0.10.0.json` registra os checks nativos e seus hashes de APK.
O emulador API 26 por software recebeu o release por atualização, preservando o
APK/dados 0.9.0 e MP3s originais como baseline. O primeiro lançamento mostrou
ANR do **System UI**; a Activity retomada era PlayerActivity e não havia fatal do
Slasher. Essa tentativa permanece separada da recuperação no runtime aquecido.

Os 13 checks nativos estão aprovados, incluindo identificação do APK,
capa/controles, tempo real, pausa/seek, rotação, playlist mista e hashes dos MP3s.
A prova de streaming usa uma fila com apenas a origem online: URI canônica,
duração nativa e posição avançando, sem arquivo baixado. Uma observação anterior
que havia avançado para o item local foi invalidada e retida separadamente.
As capturas e os detalhes estão no relatório Android. O WebView antigo da imagem AOSP não reproduz o JavaScript
moderno do app; esse run lança as Android Views diretamente. A interface HTML/JS
foi testada em Chrome; aparelhos precisam de Android System WebView atualizado.
Não há teste de escuta, FPS físico ou benefício fixo de velocidade de Internet.

O emulador AOSP não tem Google Play Services. O client ID está configurado e
a integração/validação foi compilada e testada, mas o picker e o login real
precisam de um aparelho com Google Play e da configuração Android/certificado
no projeto Google. As instruções e o SHA-1 exato estão em
`docs/GOOGLE-SIGNIN-SETUP-0.10.0.md`. Não se afirma que o cadastro do Console ou
um login real foram verificados neste ambiente. A identidade separa dados neste
aparelho; não há sincronização de nuvem.

## Fontes e distribuição

`source-build-0.10.0-final.txt` e `source-bundle-0.10.0-final.json` registram um
build limpo extraído de ZIP de staging, sem outputs/configuração local do projeto,
offline com o SDK/cache global existentes: 46 tarefas executadas em 51 segundos.
Todos os **95 inputs de produção**, incluindo 62 arquivos de `app/src`, conferem.
As **140 entradas descompactadas do APK** e o certificado v2 são idênticos.
O hash do contêiner assinado completo pode diferir na recompilação.

O hash do staging não é o hash do ZIP final; este inclui a evidência concluída.
O empacotador preserva versões anteriores, fontes, XMLs de limites nativos,
licenças e scripts; exclui chaves, caches, APKs de referência e dados do emulador.
Os hashes finais ficam em `dist/release.json` e `dist/SHA256SUMS`.
