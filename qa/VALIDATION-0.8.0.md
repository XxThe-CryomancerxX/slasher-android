# Slasher 0.8.0 — letras e sincronização

Versão testada em 4 de novembro de 2026 no emulador isolado Android 14/API 34
`emulator-5556`. Pacote `com.slasher.app`, versionCode 8, release sem
`DEBUGGABLE`, atualizado sobre a 0.7.0 com o mesmo certificado. SHA-256:
`e8d9c76dcded2e2f986dd55b7be87bc25ef7019438aad92af553e1f67333e1e3`.

## Comportamento

Áudios concluídos entram em uma fila de letras separada do download. O app lê
os metadados do arquivo e consulta o LRCLIB com correspondência conservadora
de título, artista e duração. Erro de letra não invalida o áudio. Uma indicação
persistida com a conclusão permite recuperar o envio pendente na abertura do
app; a confirmação usa o ID/tentativa atuais. A busca pode ser desativada em
Ajustes e respeita a política de rede; a consulta explícita continua disponível.

O botão Letras abre um leitor ligado à sessão de música existente. LRC válido
acompanha a posição real do motor; texto comum é identificado como sem
sincronização. Há destaque da linha atual, seek por linha, ajuste de ±30 s em
passos de meio segundo, seguir/rolar livremente e controles de reprodução.
Editar aceita texto ou LRC. Salvar, remover e ajustar usam arquivos privados,
sem regravar o MP3. Uma resposta antiga não substitui uma edição posterior;
falha em uma busca explícita preserva a letra já salva.

Contrato: [LYRICS-0.8.0.md](../docs/LYRICS-0.8.0.md).
Revisão visual: [LYRICS_REPORT-0.8.0.md](../design/LYRICS_REPORT-0.8.0.md).

## APK Android — 14 verificações concluídas

[android-lyrics-0.8.0.json](android-lyrics-0.8.0.json) registra **14 verificações
PASS de 15 planejadas**, todas no APK identificado acima:

- Atualização preserva configurações, downloads, álbuns e playlists, comparados
  com `android-upgrade-baseline-0.8.0.json`; a nova opção começa ativada.
- Um download real obtém letra sincronizada do LRCLIB antes de abrir o player.
  Desativar a opção impede a busca para um novo download.
- Editor salva LRC manual; pausa mantém a linha estável, seek troca a linha,
  ajuste de meio segundo persiste e o toque em verso busca o tempo ajustado.
- A reprodução real avança o destaque, play/pause operam o serviço e rolar
  manualmente suspende o acompanhamento até tocar em Acompanhar.
- Busca explícita funciona com a opção automática desligada; texto simples é
  identificado corretamente e remover a letra permite uma busca posterior.
- Anterior/próxima mostram o texto próprio de cada URI; sair do leitor mantém
  a música em segundo plano.
- Reiniciar o processo com modo avião mantém as letras manuais disponíveis.
- Leitor a 320 dp em retrato/paisagem mantém os controles de 48 dp dentro da
  janela. A revisão das capturas confirmou uma linha atual legível em paisagem.

A **15ª verificação, de igualdade de bytes do MP3 após as ações, não foi
concluída**. Seu comando inicial de teste separou um nome de arquivo com espaços;
o harness foi corrigido para usar `adb pull` e hash local. Depois disso, o host
do emulador falhou em KVM (`kvm_arch_handle_exit`); a alternativa por software
não manteve o serviço de atividades estável. Não houve alteração do aplicativo
depois dos 14 casos aprovados. O relatório está marcado `PARTIAL`, sem promover
a asserção inacabada a PASS. O checkpoint original e seu diagnóstico ficam em
[android-lyrics-0.8.0-checkpoint.json](android-lyrics-0.8.0-checkpoint.json).

As oito regressões Android da fila não foram repetidas nesta versão após essa
falha de infraestrutura; a evidência da 0.7.0 permanece preservada. A publicação
de áudio e o gancho automático de letras foram exercitados nos downloads reais
do teste novo. [runtime-0.8.0.json](runtime-0.8.0.json) separa contagens concluídas
e a limitação, sem apresentar uma rodada completa inexistente.

## Testes do código real

[lyrics-regression-0.8.0.json](lyrics-regression-0.8.0.json) registra **164
asserções PASS**, com 25 requisições HTTP a um provedor loopback de teste.
O harness compila os arquivos reais `LyricsDocument` e `LyricsRepository` com
stubs Android pequenos; não substitui os algoritmos de produção por cópias.
As letras do fixture foram escritas originalmente para o teste.

- LRC com frações, vários tempos por linha, offsets, tempos duplicados,
  metadados, intervalos sem texto, busca binária e seek para trás.
- Limites de bytes, linhas/marcas, tempos e ajustes; rejeição de valores
  inválidos, controles e respostas grandes.
- Correspondência de título/artista e duração até ±2 s; rejeição de artista,
  duração e versão diferentes; campos nulos, texto comum e instrumental.
- Consulta exata e seleção entre resultados, normalização de rótulos de vídeo
  sem apagar versões live/remix, destino de produção fixo.
- Cache persistente, recuperação de registro corrompido, escrita atômica e
  falha de gravação preservando a versão anterior.
- Corrida entre resposta remota e edição manual; preservação de texto em
  404/erro de substituição; ajuste mais recente mantido durante a consulta.
- Busca automática desligada, consulta explícita, interrupção de job,
  deduplicação, capacidade e tarefas adiadas sem bloquear uma tarefa pronta.
- Resposta 429, Retry-After com jitter/limite, espaçamento e limites HTTP.

O JSON identifica os hashes dos fontes executados. A API do JobScheduler e a
apresentação nativa são verificadas separadamente no APK.

## Interface web e provedor público

Os assets passaram **183 verificações no Chrome**: 63 de base/formatos e
preferências, 75 da área Música e 45 de busca. Os resultados estão em
`../.taste-skill/tests/regression-0.8.0/base-results.json`,
`../.taste-skill/tests/music-0.8.0/results.json` e
`../.taste-skill/tests/search-0.8.0/results.json`. Os novos casos confirmam o
padrão ativado para preferências antigas, persistência da desativação e
preservação das outras opções de download.

Outros **8 casos responsivos** conferiram a opção de letras em temas claro e
escuro a 320, 390, 768 e 1440 px. A revisão visual confirmou texto, alvos e
ausência de overflow. O inspetor Taste de app terminou sem findings em
`../.taste-skill/tests/lyrics-0.8.0/inspect/report.json`. Essa inspeção não mede
Android Views do leitor nativo.

[lyrics-provider-live-0.8.0.json](lyrics-provider-live-0.8.0.json) registra uma
consulta pública somente de leitura ao LRCLIB em 4 de novembro: HTTP 200 e
47 linhas sincronizadas para a assinatura documentada. O relatório guarda
somente metadados, contagens e hash, sem texto da letra. A documentação oficial
do serviço está em [LRCLIB API](https://lrclib.net/docs).

## Build e fontes correspondentes

Debug, release e lint passaram offline, conforme `build-0.8.0-final.txt`.
Lint terminou com zero erros e dez avisos revisados em `lint-0.8.0-final.txt`:
commit síncrono da fila, SDK alvo anterior ao mais recente, JavaScript nos dois
WebViews, dois avisos do observador de toque e quatro de texto pt-BR literal.

O listener de toque das letras apenas observa movimento e retorna `false`;
ListView conserva sua própria implementação de clique/acessibilidade, e seek
usa `setOnItemClickListener`. Não é um detector customizado de clique que
precise sintetizar `performClick`. Os textos refletem o escopo atual pt-BR.
Páginas externas continuam sem a bridge privilegiada; o SDK alvo permanece 34.

Uma extração nova, sem build/cache/local.properties, compilou offline com
**46 tarefas executadas**. Os **84 arquivos de produção/build**, incluindo
51 arquivos de app/src, coincidem com o workspace. O conteúdo de todas as
**46 entradas do APK** reconstruído é idêntico ao APK testado. Os dois APKs
passaram assinatura v2 com certificado
`69c243c05db455a72b3b803833cc3109c1a5318efbb4861d8d5862fe5ea20c40`.
O hash total do APK reconstruído pode mudar pelos metadados do ZIP/assinatura.
Evidência: [source-build-0.8.0-final.txt](source-build-0.8.0-final.txt) e
[source-bundle-0.8.0-final.json](source-bundle-0.8.0-final.json).

O relatório de fontes identifica o ZIP de staging anterior aos últimos
relatórios. O pacote final é gerado depois da validação, com hashes próprios
em dist/release.json e dist/SHA256SUMS.

## Limites

A validação usa Android 14/API 34 em emulador com `-no-audio`, sem aparelho
físico, escuta de alto-falante, Bluetooth ou TalkBack falado. O áudio de consulta
é um tom sintético original de 233 s com metadados de um exemplo público do
provedor: **não é a gravação nomeada**. Ele comprova o fluxo por metadados e o
relógio do player, sem provar reconhecimento acústico ou alinhamento da
performance nomeada. Antes das capturas, o teste substitui o texto remoto por
LRC/texto originais.

A disponibilidade e a precisão da letra dependem do cadastro da gravação.
Nem todo título tem letra sincronizada; texto simples não recebe tempos
inventados. O pareamento não substitui reconhecimento de áudio. Jobs podem
ser adiados pelo Android, e o cache automático tem limites. Letras privadas
não são incorporadas ao MP3 compartilhado.
