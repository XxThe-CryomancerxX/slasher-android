# Validação do Slasher 0.1.0

Executada em 28 de outubro de 2026. O aparelho pessoal anteriormente conectado
não foi usado nem recebeu uma instalação. Os testes Android usaram um emulador
Android 14/API 34 x86_64 criado para esta tarefa.

## Compilação e pacote

- `:app:assembleDebug`, `:app:assembleRelease` e `:app:lintDebug`: passaram.
- Lint Android: zero erros e três avisos revisados: duas habilitações de
  JavaScript necessárias e uma gravação síncrona de preferências executada fora
  da thread de interface, para registrar a fila de forma durável.
- APK release instalado com sucesso no emulador após limpar somente os dados
  desse aplicativo de teste. Abertura a frio passou; as quatro rotas responderam
  aos toques reais. Capturas: `release-{home,downloads,library,settings}.png` e
  `release-screens.jpg`.
- Identidade conferida por `aapt`: `com.slasher.app`, Slasher 0.1.0, versionCode 1,
  minSdk 26 e targetSdk 34. Release sem flag `DEBUGGABLE`.
- Assinatura APK v2 verificada por `apksigner`. Chave de teste Android local, não
  uma identidade de assinatura de produção.
- O código chama `setWebContentsDebuggingEnabled(false)` no release. O provider
  WebView do emulador de desenvolvimento (`ro.debuggable=1`) ainda manteve um
  endpoint DevTools. Não se afirma verificação desse comportamento em aparelhos
  de varejo; a flag Android e o valor de BuildConfig foram conferidos.

## Integração Android real

O servidor `scripts/qa_fixture.py` gera áudio WAV original no momento do teste.
Nenhum arquivo do Snaptube ou mídia pessoal foi usado.

`scripts/android-smoke.mjs`: **8/8 verificações passaram**. Resultado bruto em
`android-smoke.json`:

1. Contrato de estado e versão do aplicativo.
2. Rejeição de URLs fora de HTTP/HTTPS, credenciais embutidas e espaços.
3. Validação de configurações e limites de concorrência.
4. Resolução de um arquivo WAV real com MIME/formatos.
5. Fila limitada e proteção contra duplicação de tarefa ativa.
6. Cancelamento liberando a fila; conclusão de WAV com tamanho esperado de
   64.044 bytes e entrada na biblioteca.
7. HTTP 404 chegando ao estado de falha e à mensagem correspondente.
8. Exclusão explícita removendo registro e arquivo da biblioteca.

`scripts/android-background.mjs`: **5/5 verificações passaram**. Resultado em
`android-background.json`:

1. Com a interface pausada por Home, o receiver avança o próximo download e
   persiste a conclusão sem uma consulta da interface.
2. Configurações e tarefas concluídas sobrevivem ao encerramento e reinício do
   processo.
3. Áudio baixado abre o player nativo.
4. Página externa aberta no navegador não recebe `SlasherNative`.
5. Remover somente o registro mantém o arquivo local na biblioteca.

A primeira execução desse segundo script encontrou uma diferença no nome do
campo de `dumpsys activity`, não uma falha de abertura do player. O seletor de
teste foi corrigido e a execução completa seguinte passou. Os resultados JSON
registram a execução completa bem-sucedida.

## Resolvedor e serviço ao vivo

O `MediaResolver` foi compilado contra o SDK Android e a versão exata do
NewPipe. O relatório `docs/EXTRACTION.md` registra os testes HTTP de borda e os
testes de metadados no JVM.

No próprio APK de teste Android, `scripts/android-service-check.mjs` consultou
`https://www.youtube.com/watch?v=jNQXAC9IVRw` e recebeu um MP4 progressivo 360p e
cinco opções de áudio M4A/WebM, sem erro. Resultado: `android-live-service.json`.
**Foi uma consulta de formatos; não foi um download de bytes desse vídeo.**
Isso não garante a compatibilidade de outros vídeos, sites, regiões ou datas.
Transferência real de bytes foi verificada com as fixtures locais acima.

## Interface e Taste Skill

- JavaScript passou em `node --check`.
- Lint Taste: zero falhas e zero avisos.
- Quatro telas inspecionadas em 1440, 768 e 390 px; zero falhas em todas.
- Dois avisos mantidos e justificados: espaço vazio nas listas de desktop em
  uma instalação nova. Não foram preenchidas com dados fictícios.
- 14/14 verificações funcionais em Chrome com bridge de teste separada passaram:
  contagens, filtros, busca, temas, fila, URLs inválidas, título hostil tratado
  como texto, seleção de formato, extensão e ausência de overflow no celular.
- Fonte Inter local carregada; arquivos de licença incluídos.

O relatório completo e a crítica visual estão em `design/TASTE_REPORT.md`.
Os testes de navegador usam fixtures somente no harness; a aplicação inicia
vazia. Não há dados sintéticos nos assets de produção.

## Limites não verificados

Não houve execução em aparelho físico, Android 8–13 ou Android 15+, auditoria de
segurança independente, teste de bateria prolongado, falta de espaço real,
interrupção brusca do sistema, todas as permissões/fornecedores de documentos,
todos os codecs, modo offline de todos os fluxos ou teste exaustivo do tema claro.
Não se afirma paridade com Snaptube nem cobertura dos UNKNOWN da especificação.

Para repetir as verificações Android, use um emulador descartável, instale o
build debug, inicie `scripts/qa_fixture.py`, faça `adb reverse tcp:8766 tcp:8766`,
abra o app e encaminhe o socket `webview_devtools_remote_<pid>` para a porta
9223. Execute o smoke antes do background. O script de serviço ao vivo é
opcional e depende da rede e do serviço no momento da execução.
