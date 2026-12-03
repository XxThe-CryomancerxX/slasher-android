# Slasher 0.7.0 — música, coleções e segundo plano

Validado em 3 de novembro de 2026 no emulador isolado Android 14/API 34,
`emulator-5556`. Pacote `com.slasher.app`, versionCode 7, release sem
`DEBUGGABLE`, mesmo certificado local das versões anteriores. SHA-256 do APK
instalado e testado:
`2a88935270245053ad7bfe9f06a8a28991ed61545b89dfe90ac0bc4d753269f3`.

## Resultado e contratos

A área Música reúne sugestões locais reais, descoberta no YouTube, baixadas,
álbuns e playlists. As coleções persistem nome e ordem; remover um membro ou
excluir uma coleção preserva os arquivos. Álbuns são grupos locais do usuário,
sem reescrever a tag de álbum. Limites: 500 músicas da lista atual, 100 coleções,
200 membros por coleção e até 50 membros disponíveis por reprodução, incluindo
a música selecionada. Membros indisponíveis permanecem removíveis.

O player maior compartilha metadados e capas com a biblioteca e a sessão Android.
Música continua depois de Home, Voltar e tela apagada. Reabrir a sessão preserva
pausa e posição; Parar libera a reprodução. Vídeo conserva o comportamento de
primeiro plano e pausa a música. Não há início automático depois de reiniciar
o processo ou aparelho. Contratos completos: [MUSIC-0.7.0.md](../docs/MUSIC-0.7.0.md).

## APK instalado

[runtime-0.7.0.json](runtime-0.7.0.json) agrega **28 verificações Android PASS**:
16 de música, 4 de layout e 8 regressões da fila. Os três relatórios identificam
o mesmo SHA-256 do APK acima. A prova visual complementar não é somada como um
conjunto extra de asserções.

[android-music-0.7.0.json](android-music-0.7.0.json) registra **16 verificações
PASS** no APK identificado acima:

- Atualização da 0.6.0 preserva configurações, arquivos concluídos e URIs da
  biblioteca, comparados com `android-upgrade-baseline-0.7.0.json`.
- Estado com músicas reais, sugestões limitadas, criação/renomeação/exclusão de
  álbuns e playlists, nomes inválidos, membros duplicados e reordenação.
- Um arquivo realmente retirado da pasta continua como membro indisponível e
  removível; restaurá-lo permite adicioná-lo novamente.
- Capa embutida do MP3 original, metadados e adição da música atual a uma nova
  playlist pelos controles nativos.
- Home mantém serviço de mídia em foreground; tela apagada mantém progressão
  real. Pausa, play e próxima faixa pela sessão Android funcionam.
- Desconexão de fones simulada pausa; reabrir preserva pausa e posição. Uma nova
  ação explícita para a mesma seleção retoma sem reiniciar a faixa.
- Fim natural de uma música em background avança para a próxima, mantém o
  serviço em foreground e continua avançando o tempo real de mídia.
- Vídeo recebe as teclas de mídia enquanto a música permanece pausada; voltar
  à música não retoma sem ação explícita. Parar remove a sessão e o foco ativo.
- Conversão cria MP3 com APIC real, imagem compartilhada e áudio a 320 kbps
  confirmado por decodificador independente.
- Coleções sobrevivem ao reinício do processo; excluir grupos deixa os hashes
  dos arquivos originais inalterados.

[android-player-layout-0.7.0.json](android-player-layout-0.7.0.json) registra
**4 verificações PASS** a 320 dp: música clara em retrato/paisagem, título longo
com capa ausente e vídeo nas duas orientações. Bounds e nomes acessíveis foram
medidos no Android; o botão principal de música mede 80 dp e os demais alvos
medidos têm pelo menos 48 dp. As capturas correspondentes começam com
`release-0.7.0-player-`.

[android-smoke-0.7.0.json](android-smoke-0.7.0.json) registra **8 verificações
PASS** da bridge, URLs/opções, formato real, limite/duplicação, cancelamento,
conclusão, erro HTTP e exclusão. O servidor local de fixture estava READY.
O relatório histórico não versionado foi preservado.

O tempo de música observado após Home foi de 0 para 4696 ms; com tela apagada,
de 11722 para 14727 ms. Na passagem natural para a segunda faixa, o tempo
avançou de 0 para 2577 ms. São amostras funcionais, sem promessa de desempenho
ou autonomia em aparelhos físicos.

A tela de bloqueio real foi habilitada temporariamente no emulador e restaurada
depois do teste. O cartão Android exibiu título, artista, capa e controles com
`POST_NOTIFICATIONS: granted=false`. A captura final
`release-0.7.0-music-lockscreen-controls.png` mostra relógio, data e keyguard;
`music-system-media-0.7.0-lockscreen.json` conserva seus nós acessíveis.
A apresentação depende da política do Android/aparelho. O teste de fones enviou
o broadcast protegido `AUDIO_BECOMING_NOISY` como root no emulador próprio;
não houve headset físico ou Bluetooth.

## Capa do arquivo, player e interface

A origem local forneceu um PNG geométrico original de 400×400. O download de
áudio WAV foi convertido em MP3 e recebeu uma capa JPEG de 5160 bytes na tag
ID3v2.3/APIC. O JPEG embutido e o cache usado pelo player têm o mesmo SHA-256:
`768c19b1982e55d13e6dd1454c694bf7fef1c23ca72e28a7546dbc018bbf8684`.
O caminho virtual local carregou uma imagem de 400×400. O arquivo tem 86768 bytes;
[mp3-cover-independent-0.7.0.txt](mp3-cover-independent-0.7.0.txt) registra a
decodificação independente a 320 kbps, sem substituir essa verificação por uma
extensão de arquivo ou rótulo da interface.

Uma captura complementar usa toque e digitação reais no Android, filtra
“Cover Fixture” e mostra uma música com a mesma capa na linha e na reprodução
atual. [android-music-hub-visual-0.7.0.json](android-music-hub-visual-0.7.0.json)
registra APK, estado DOM, dimensões, método de entrada e hash da captura. A
primeira captura do harness precedeu a pintura da WebView; o teste de carregamento
da imagem e a comparação de bytes foram mantidos separados da prova visual.

MP3 original mantém seus bytes; capas associadas ficam no armazenamento do app.
MP3 convertido recebe metadados/capa quando disponíveis, antes da publicação.
Não há promessa de recuperar qualidade ausente na origem. Arquivos sem imagem
válida usam o fallback Slasher. O cache é limitado a 256 capas/64 MiB e permite
reconstrução de capa embutida e novas tentativas espaçadas para capas de origem.

## Interface e testes de dados

Os assets reais passaram **180 verificações no Chrome**: 75 de Música em
`../.taste-skill/tests/music-0.7.0/results.json`, 60 da base/formatos em
`../.taste-skill/tests/regression-0.7.0/base-results.json` e 45 de busca em
`../.taste-skill/tests/search-0.7.0/results.json`. Cobrem coleções, membros
indisponíveis, nomes hostis, retorno de foco, estados de busca, respostas antigas,
cancelamento, now-playing e o estado nativo minúsculo `loading`.

Taste source lint e inspetor de app terminaram com **0 FAIL/0 WARN**.
Capturas claras/escuras abrangem 320, 390, 768 e 1440 px. O browser usa uma bridge
de teste declarada e não comprova reprodução Android ou fidelidade da capa.
Relatório visual: [MUSIC_REPORT-0.7.0.md](../design/MUSIC_REPORT-0.7.0.md).

[music-regression-0.7.0.json](music-regression-0.7.0.json) registra **492 asserções
PASS** sobre `MusicRepository.java` real: persistência, concorrência, Unicode,
limites, sugestões/histórico, fila, membros indisponíveis e falha de gravação,
incluindo restauração do estado anterior em memória.
[tags-regression-0.7.0.json](tags-regression-0.7.0.json) registra **19 asserções
PASS** sobre `Mp3Tags.java` real: título Unicode, APIC exato, substituição de tags,
frames MPEG preservados, cancelamento/interrupção, guarda de tarefa durante cópia
e antes da publicação, arquivo inválido e limpeza de temporários. libmpg123
decodificou o resultado de 60,0294 s, 44,1 kHz, estéreo e 320 kbps.

[search-0.7.0-live.json](search-0.7.0-live.json) registra **95 asserções PASS**,
incluindo busca pública real do YouTube nesta data. Isso comprova busca e
metadados nessa amostra, sem garantir todo link, download ou disponibilidade
futura de serviço. As evidências anteriores de qualidade até 1080p60 e aceleração
ficam nas validações 0.4.0/0.5.0; não são apresentadas como novos benchmarks.

## Build e correspondência dos fontes

Debug, release e lint passaram offline: `build-0.7.0-final.txt` e
`lint-0.7.0-final.txt`. Lint terminou com zero erros e três avisos revisados:
JavaScript nos dois WebViews e commit síncrono da fila. Conteúdo remoto permanece
sem a bridge privilegiada; transições críticas confirmam persistência. O anúncio
da ação pública de velocidade da sessão é limitado a API 31 ou superior.

Uma extração nova do ZIP temporário, sem `.gradle`, build ou `local.properties`,
compilou offline com **46 tarefas executadas**. Os **80 arquivos de aplicação e
build**, incluindo 48 arquivos de `app/src`, conferem com os fontes atuais;
todas as **46 entradas do APK** reconstruído têm conteúdo idêntico ao APK testado.
Os dois APKs passaram apksigner v2 com certificado
`69c243c05db455a72b3b803833cc3109c1a5318efbb4861d8d5862fe5ea20c40`.
Metadados do ZIP/assinatura podem mudar o hash total do APK reconstruído.
Evidência: [source-build-0.7.0-final.txt](source-build-0.7.0-final.txt) e
[source-bundle-0.7.0-final.json](source-bundle-0.7.0-final.json).

O JSON de fontes identifica expressamente o ZIP de staging usado no teste,
anterior à inclusão dos últimos relatórios. O pacote final é gerado novamente
com a evidência concluída; seu hash fica nos metadados de distribuição.

## Limites da validação

Foi usado Android 14/API 34 em emulador com `-no-audio`: houve leitura,
decodificação e progressão real de MediaPlayer, sem escuta física de áudio.
Os fixtures locais incluem dois MP3 de 60 s com capa e vídeo AVC 320×180/24 fps
com áudio AAC. Esta rodada não comprova reprodução 1080p60 em aparelho físico.
Não foram exercitados aparelhos físicos, chamadas reais, Bluetooth, todos os
codecs/taxas, TalkBack falado, reprodução longa ou revogação real de permissão SAF.
Uma desconexão do transporte UiAutomation e ajustes de timing de diálogo/captura
foram corrigidos no harness; não exigiram alteração do aplicativo. A rodada final
de 16 verificações não precisou repetir a captura nativa por essa desconexão.
