# Slasher 0.3.0 — navegação, redesign e mais links públicos

Validação em 29 de outubro de 2026. O APK mantém `com.slasher.app`, usa
versionCode 3 e o mesmo certificado local de teste das versões anteriores.
O aparelho físico do usuário não foi utilizado.

## Mudanças verificáveis

- Home centrada em pesquisar/colar link, fontes, mídia recente e fila real.
- Navegação Início / Sites / Downloads / Biblioteca; Ajustes no cabeçalho.
- Diretório de sites pesquisável e categorizado, distinguindo integração de
  extração de atalho apenas para navegação.
- Termos de pesquisa abrem a busca pública da fonte escolhida no navegador
  isolado. Links HTTP/HTTPS consultam formatos; endereços sem esquema e texto
  compartilhado com URL são reconhecidos.
- Descoberta de mídia progressiva em HTML5, Open Graph e JSON-LD públicos;
  redirecionamentos para adaptadores, URLs Unicode e correção de MIME/extensão.
- Navegador com atualizar/anterior/próximo, endereço ou busca e captura explícita
  de fontes HTML5 criadas por JavaScript. Várias fontes abrem um seletor nativo.
- Barras do Android acompanham o tema salvo. Não há animações de entrada em
  navegação frequente; foco, toque e movimento reduzido foram revisados.

## Compilação e resolvedor

`:app:assembleDebug`, `:app:assembleRelease` e `:app:lintDebug` passaram com as
dependências em cache. Log: `build-0.3.0-final.txt`. O lint mantém zero erros e
os três avisos conhecidos: JavaScript nos dois WebViews e persistência síncrona
da fila. O parser jsoup 1.22.2, já presente no runtime, nas licenças e nos fontes
de terceiros, agora está declarado diretamente no classpath de compilação.

O resolvedor passou **77 asserções determinísticas**. O teste ao vivo registra
seis entradas bem-sucedidas: YouTube móvel e music, Bandcamp, PeerTube,
media.ccc.de e uma página HTML5 pública. Os probes obtiveram bytes reais de
mídia; não equivalem a downloads completos. O link SoundCloud testado falhou
com `SOURCE_FAILURE` e permanece registrado como indisponível nesta conexão.
Um redirecionamento público para Bandcamp também passou.

Evidências: `resolver-0.3.0-{deterministic,live,service-redirect}.json`. O escopo,
os exemplos e as referências primárias estão em
`../docs/LINK_COMPATIBILITY-0.3.0.md`.

## Interface

O fluxo Taste para telas de aplicativo e os princípios de Emil Kowalski foram
aplicados mantendo a identidade Slasher. Direção `true-black-flat`, seed
2131370210, sem copiar assets do aplicativo de referência.

- **43/43** verificações Chrome: os 29 casos anteriores e 14 casos de catálogo,
  navegação, busca pública codificada, link sem esquema, texto compartilhado e
  tratamento de entradas inseguras.
- Lint Taste: zero falhas e zero avisos.
- Cinco rotas em 1440, 768 e 390 px: zero falhas. Home, Sites e Ajustes sem
  avisos; Downloads e Biblioteca conservam um aviso cada de espaço vazio em
  desktop quando não há arquivos, justificado no relatório.
- **18/18** verificações adicionais de tema claro nas cinco rotas e três
  larguras, incluindo três verificações de movimento reduzido.

Resultados em `.taste-skill/ui-smoke-results.json` e
`.taste-skill/ui-review-results.json`; capturas antes/depois em
`.taste-skill/{before,after}-0.3.0/`. Relatório de decisões e revisão visual:
`../design/TASTE_REPORT-0.3.0.md`.

## Atualização e execução do release Android

O APK release 0.2.0 recebeu um download WAV gerado localmente e preferências
de teste. A instalação de 0.3.0 com `adb install -r` preservou o registro, ID,
arquivo, URI, entrada da biblioteca e todas as configurações. O teste também
conferiu tema claro na primeira abertura, antes de mudar para o escuro.

O harness `scripts/android-upgrade-smoke.mjs` passou **8/8 verificações**:
preservação de dados, URLs inválidas/controles, descoberta HTML5/OG/JSON-LD e
redirecionamento, erro sem mídia, cinco telas, busca no catálogo, captura DOM e
seletor de múltiplas mídias, e busca pública Bandcamp no navegador isolado.
Nenhum `SlasherNative` estava disponível na página externa.
Evidências: `android-upgrade-{baseline-,}0.3.0.json` e
`release-0.3.0-{inicio,sites,downloads,biblioteca,ajustes,upgrade-light,browser-*}.png`.

As oito verificações de fila anteriores também passaram novamente no release:
`android-smoke-0.3.0.json`. A nova página HTML5 de teste chegou ao MP3 real pela
fila normal: 40.751 bytes, 160 kbps, 44.100 Hz, mono, 2,0376 s, não silencioso,
confirmado por libmpg123. A mídia é um fixture gerado localmente, não um arquivo
de terceiros. Os relatórios Android identificam o build release e o SHA-256 do
APK efetivamente instalado.

A conversão AAC/M4A também terminou com a atividade pausada por Home, sem
polling da interface: `converting` → `completed`, 40.751 bytes, MP3 160 kbps,
44.100 Hz, estéreo e 2,0376 s, decodificado independentemente por libmpg123.
A leitura das preferências persistidas usou a opção explícita de `su 0`
somente no emulador descartável; o aplicativo não exige root. A conversão
HTML5 foi rápida demais para o polling observar o estado intermediário;
o arquivo final foi conferido pelo decodificador independente.

O link público móvel `https://m.youtube.com/watch?v=jNQXAC9IVRw` também passou
no release: `running` → `converting` → `completed`, 381.910 bytes, MP3 real
160 kbps, 44.100 Hz, estéreo, 19,0955 s e áudio não silencioso. Os bytes dessa
mídia ficaram somente em `/tmp`, fora da distribuição. Evidências:
`android-mp3-{html-page,background,youtube}-0.3.0.json`,
`mp3-0.3.0/{html-page,background}/independent-decode-results.json` e
`mp3-youtube-independent-0.3.0.txt`. Resumo: `runtime-0.3.0.json`.

## Fontes e empacotamento

Uma cópia empacotada dos fontes foi extraída em um diretório temporário sem
saídas de build ou `local.properties`. Com o SDK configurado por `ANDROID_HOME`,
`:app:assembleRelease --offline` passou do zero, com 46 tarefas executadas.
Log: `source-build-0.3.0-final.txt`. O pacote final preserva os fontes, licenças,
scripts, relatórios e capturas de redesign; exclui chaves, APK de referência,
cache de build, configuração local e bytes dos fixtures de mídia.

## Limites de compatibilidade

Não há garantia de paridade completa com Snaptube. Facebook, Instagram e TikTok
são atalhos de navegação; não receberam adaptadores garantidos nesta versão.
O resolvedor genérico exige mídia pública progressiva exposta pela página. Não
há HLS/DASH, mesclagem de faixas, DRM, extração autenticada ou cópia de cookies
do navegador. A consulta DOM não transforma `blob:` em arquivo baixável.

Os testes de interface usam fixtures fora dos assets de produção. A aplicação
continua iniciando sem mídia fictícia. Não houve teste em aparelho físico,
Android 8–13/15+, reboot durante conversão, armazenamento cheio ou mídia longa.
