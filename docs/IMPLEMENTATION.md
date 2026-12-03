# Escopo implementado: Slasher 0.10.0

O relatório `CLONE_SPEC.md` descreve um APK diferente. Não há afirmação de
paridade completa com Snaptube. O Slasher usa código novo e bibliotecas públicas
identificadas nos avisos de licença.

| Grupo da especificação | Slasher |
|---|---|
| F01/F48 idioma e tema | Interface pt-BR; tema escuro, claro ou do sistema. Não há seletor de idioma. |
| F02–F04 home, sites, favoritos | Home centrada em busca/link, fontes, mídia local e fila; diretório de sites com categorias e busca. Sem feed remoto, speed dial editável ou favoritos. |
| F05–F07 pesquisa e histórico | Busca na biblioteca e no diretório; YouTube retorna até 20 vídeos nativos com copiar/baixar; outras fontes mantêm busca no navegador. Sem agregação, continuação de páginas ou histórico de pesquisa. |
| F08–F12 navegador e links | Navegador isolado, anterior/próximo/atualizar, endereço ou busca, captura de arquivos e fontes HTML5 dinâmicas, clipboard e share de texto. Sem abas ou modo anônimo. |
| F13–F22 formatos e downloads | Saídas MP3/MP4, MP3 local a 320 kbps e MP4 de serviços até 1080p60. Pares progressivos AVC/AAC são baixados e unidos localmente sem recodificar vídeo. Fila, cancelamento, retry e progresso; até quatro conexões HTTP validadas com fallback Android; sem manifests HLS/DASH ou lote. |
| F23–F26 arquivos | Biblioteca local, importação via seletor, filtros/ordenação e remoção explícita de download. Sem lixeira ou promessa de recuperação. |
| F27–F33 player | Player Android com telas de música/vídeo próprias, capas reais, seek/saltos, velocidade, repetição, shuffle, fila e tela cheia/fit. Música com sugestões, álbuns/playlists persistentes e serviço com controles de mídia e tela bloqueada. Sem editor manual de tags, CC ou player flutuante. |
| F34–F38 contas e status | Não implementado. |
| F39–F47 cofre e cleaner | Não implementado. |
| F49–F55 atualização, suporte, ads/VIP, transferência/torrent | Não implementado. Não há anúncios ou cobrança. |
| F56 permissões | Notificações e leitura de mídia solicitadas no contexto da ação; downloads próprios dispensam acesso a todos os arquivos. |

## Correção YouTube e MP3 em 0.2.0

O resolvedor agora normaliza links YouTube móveis/curtos e usa o agente de
usuário desktop esperado pelo bootstrap WEB do NewPipe. Uma falha intermitente
específica de leitura do bootstrap recebe uma única nova tentativa; recusas de
conteúdo privado/restrito/verificação não recebem essa tentativa. Veja
`YOUTUBE_FIX.md` para evidência, diagnósticos e limites.

MP3 é um formato de saída explícito, com metadados de origem separados. O áudio
é baixado para um arquivo temporário oculto; o JobScheduler executa
`Mp3Converter` fora da interface, decodifica para PCM e codifica MP3 de verdade.
Só depois de validar o arquivo e renomeá-lo atomicamente a tarefa termina e o
MP3 entra na biblioteca. Falhas mantêm a origem completa para nova tentativa;
cancelamento não pode publicar uma conversão de uma tentativa anterior.

A evidência estática sobre o Snaptube está em `SNAPTUBE_MP3_METHOD.md`: a
arquitetura local é equivalente, mas o Slasher usa um codificador público LAME,
não a implementação Shine empacotada no aplicativo analisado.

## Arquitetura

### Escuta online, perfis e cápsula em 0.10.0

`OnlineTrack` normaliza a identidade pública da música, sem guardar URLs assinadas
do áudio. `OnlineAudioResolver` consulta o NewPipe somente ao reproduzir, escolhe
uma faixa progressiva compatível e entrega endereço/cabeçalhos em memória ao
`PlaybackService`. DownloadManager, conversor e fila de downloads não participam
desse caminho. Preparação e metadados/capas usam executores independentes; gerações
e escopo de conta impedem respostas antigas de modificar uma faixa/perfil novo.

`MusicRepository` mantém referências online separadas dos arquivos locais e
monta filas mistas. `AccountStore` identifica o convidado ou um perfil Google
verificado; cada repositório captura o escopo na construção, inclusive trabalhos
assíncronos. A troca de conta para o serviço anterior e remove avisos antigos.
`GoogleSignInController` usa o picker nativo do Credential Manager com nonce;
`GoogleTokenVerifier` confere assinatura RS256, emissor, audiência, expiração e
nonce usando as chaves públicas oficiais. O token não é persistido nem exposto
à bridge. Essa identidade particiona dados locais; não autoriza uma API própria
remota e não representa sincronização de nuvem. Ativar o login exige os clientes
OAuth reais do proprietário do projeto.

`AudibleListeningClock` usa tempo monotônico e reprodução efetiva, sem converter
seek ou velocidade em minutos. `ListeningHistory` distribui esses intervalos pelos
meses do calendário local e persiste checkpoints com journal idempotente.
Os totais e rankings são calculados a partir das escutas registradas.
`CapsuleJobService` verifica meses concluídos diariamente e na abertura do app,
com aviso privado por perfil e acesso direto à cápsula. O Android controla a
entrega em segundo plano; a consulta aos meses não depende de notificação.

O frontend reorganiza navegação, busca, música, arquivos e ajustes em torno de
escuta e biblioteca. `journey.js` apresenta conta e cápsula usando estados reais
da bridge. O player nativo remove o blur da capa e mostra uma imagem grande;
o processamento continua limitado e fora da atualização de reprodução.

O APK usa versionCode 10 e conserva pacote/certificado para atualização.
Detalhes: `STREAM-PLAYBACK-0.10.0.md`, `ONLINE-CATALOG-0.10.0.md`,
`LISTENING-HISTORY-0.10.0.md` e `GOOGLE-SIGNIN-SETUP-0.10.0.md`.

### Player, movimento e transferência em 0.9.0

`PlayerUi` reorganiza a música conforme a imagem enviada: campo de capa
suavizada, identidade compacta, timeline e transporte junto à base. O botão de
reprodução mede 80 dp; ações menores preservam alvos de 48 dp. `ArtworkBackdrop`
prepara a imagem fora da interface, limitada a 96 pixels no lado maior, com
proteção por geração e descarte na saída. O desenho reutiliza esse resultado
estático, sem blur ou decodificação a cada frame. Vídeo conserva seu layout.

O rótulo de saída usa a rota real do MediaPlayer somente em API 28+ durante a
reprodução, consultada no máximo uma vez por segundo enquanto a tela está
visível. Android 8/8.1, pausa e rota desconhecida mostram “Reprodução local”.
Coleções, letras, velocidade, compartilhamento e fila mantêm ações reais;
nenhum estado de recomendação, curtida ou dispositivo da referência é simulado.

`LyricsFollowMotion` decide quando uma mudança adjacente do relógio real pode
receber uma rolagem nativa de 220 ms. `LyricsPanel` cancela o movimento ao tocar,
buscar, trocar faixa ou fechar; arrastar desativa o acompanhamento até a ação
explícita de retorno. Seek, retorno distante e movimento reduzido alinham
imediatamente. Apenas os versos visíveis anterior/atual mudam de destaque.

`RangeDownloader` mantém quatro intervalos HTTP validados, mas grava cada um em
região exclusiva de um único temporário privado. Depois da conferência de todas
as faixas e bytes, faz um sync e publica por rename. Isso elimina a cópia integral
de montagem, reduz as gravações do payload pela metade e diminui a reserva de
espaço dessa etapa. Validação, cancelamento, fila, conversão, muxer e fallback
Android preservam seus contratos. Os tempos medidos em host local não prometem
um multiplicador na Internet.

O APK usa versionCode 9 e mantém pacote, certificado e dados anteriores.
Detalhes: `DOWNLOAD-SPEED-0.9.0.md`, `../design/PLAYER_REPORT-0.9.0.md`,
`../design/LYRICS_MOTION-0.9.0.md` e `../qa/VALIDATION-0.9.0.md`.

### Letras em 0.8.0

Os três caminhos de conclusão de áudio — DownloadManager, conexões paralelas e
conversão — persistem uma indicação de busca pendente junto ao arquivo concluído.
Um executor separado transfere essa indicação para `LyricsRepository` e confirma
o recebimento. A abertura do app recupera somente indicações pendentes, sem
consultar novamente todos os downloads antigos. Falha de letra não invalida o
arquivo de música nem ocupa a etapa de transferência/conversão.

`LyricsJobService` mantém uma fila persistente com a política de rede escolhida.
O provedor de produção é o LRCLIB, somente por endpoints de leitura HTTPS;
consultas enviam título, artista, álbum quando disponível e duração, sem áudio.
O pareamento exige título/artista normalizados e duração compatível. Erros de
rede e limitação do provedor têm novas tentativas limitadas e espera global.

`LyricsDocument` interpreta texto e LRC com limites de bytes, linhas e tempos.
`LyricsPanel` acompanha a posição real do motor, destaca o verso atual, permite
seek por verso e ajuste de tempo por música. Texto comum não recebe tempos
inventados. Edição, remoção e consultas usam identificadores para proteger
alterações manuais contra respostas antigas. As letras são arquivos privados
atômicos e continuam disponíveis offline, sem alterar o MP3.

O APK usa versionCode 8 e mantém pacote, certificado e dados anteriores.
Detalhes: `LYRICS-0.8.0.md` e `../qa/VALIDATION-0.8.0.md`.

### Música, coleções e segundo plano em 0.7.0

`MusicRepository` projeta até 500 arquivos de áudio reais da biblioteca,
persiste histórico e até 100 coleções locais com 200 membros cada. As operações
de gravação confirmam `commit` e restauram o estado anterior em memória se houver
falha. Coleções mantêm ordem e membros indisponíveis; a fila validada inclui
até 50 músicas disponíveis e sempre inclui a selecionada. Álbuns e playlists
são grupos do usuário, sem exclusão de arquivos nem alteração de tags de álbum.

`music.js` apresenta sugestões, baixadas, álbuns e playlists. Descoberta remota
reutiliza a busca pública e o seletor MP3/MP4. As sugestões locais usam histórico
real e arquivos disponíveis, sem contagens fictícias. `MainActivity` valida as
ações da bridge e publica o estado resumido da reprodução.

`PlaybackService` passa a possuir o motor de música, a fila, foco, wake lock,
MediaSession e notificação MediaStyle. Sair da atividade ou apagar a tela mantém
a música. Reabrir pela notificação preserva pausa/posição; Parar libera o motor,
sessão e serviço. O serviço não reinicia automaticamente após morte do processo.
Vídeo conserva seu motor na Activity, pausa a música e assume os controles de
mídia enquanto está visível.

`ArtworkStore` oferece metadados/capas compartilhados para biblioteca, player
e sessão. Imagens embutidas têm preferência; downloads podem associar imagem
da origem. A busca/indexação ocorre fora da interface, com limites de bytes,
dimensões, tempo, tentativas e cache. Somente a rota virtual registrada
`https://slasher.local/artwork/<sha256>` fornece capas ao WebView local.
`Mp3Tags` grava ID3v2.3 com título/artista/APIC em um temporário de conversão;
preserva os frames MPEG e verifica cancelamento antes da publicação. MP3 original
não é regravado. Falha de capa não invalida áudio convertido.

O APK usa versionCode 7 e mantém pacote, certificado e dados anteriores.
Detalhes: `MUSIC-0.7.0.md` e `../qa/VALIDATION-0.7.0.md`.

### Player nativo em 0.6.0

`PlayerUi` substitui a apresentação genérica por layouts próprios de música
e vídeo, usando Android Views, Inter e a direção Taste já usada pelo app.
`PlayerActivity` coordena metadados, fila real limitada, ações, orientação e
retorno da atividade; `PlaybackEngine` coordena MediaPlayer, foco de áudio,
preparação e seek assíncronos. A Activity continua não exportada e recebe
somente URIs de conteúdo da biblioteca autorizada.

A fila mantém no máximo 50 arquivos do mesmo tipo, incluindo o selecionado,
com tamanho limitado para o Intent. Metadados/capas são lidos em executor
separado com cancelamento e proteção contra respostas antigas. Rotação mantém
o motor e recria apenas a apresentação; sair da atividade pausa a reprodução.
Vídeo conserva posições recentes; repetir atua no arquivo atual. Não há novo
serviço de reprodução em segundo plano ou dependência de player externa.

O APK usa versionCode 6 e mantém pacote, certificado e dados anteriores.
Detalhes: `PLAYER-0.6.0.md` e `../qa/VALIDATION-0.6.0.md`.

### Busca e transferência em 0.5.0

`MediaSearch` consulta metadados do YouTube sem abrir página de vídeo, resolver
streams ou iniciar player. A interface mostra até 20 resultados reais; copiar
usa o clipboard nativo e baixar usa o resolvedor MP3/MP4 existente. Identificadores
de busca e cancelamento impedem que respostas antigas substituam a consulta atual.
`SearchThumbnails` fornece imagens registradas e limitadas por uma origem virtual
local; o WebView principal continua bloqueando tráfego geral de rede.

`RangeDownloader` valida suporte HTTP 206, identidade da origem, intervalo e
quantidade de bytes antes de publicar arquivos de pelo menos 2 MiB. O job de
rede executa quatro partes de um arquivo por vez fora da interface e do lock
da fila; origens incompatíveis usam o DownloadManager. Pares MP4 só usam essa
via quando os dois componentes são elegíveis. As duas origens são preservadas
para o muxer existente, sem recodificação. Reinício/interrupção pode reiniciar
a transferência pelo Android; não há promessa de retomada de partes.

O APK usa versionCode 5 e mantém pacote, assinatura local e `slasher_v1`.
Detalhes e evidência: `SEARCH-0.5.0.md` e `../qa/VALIDATION-0.5.0.md`.

### Qualidade e duas saídas em 0.4.0

O resolvedor mantém somente MP3 e MP4 nas saídas. Origens WAV, AAC/M4A e
WebM/Opus são internas à conversão. MP3 usa LAME a 320 kbps CBR/quality 0;
um MP3 original é preservado. As escolhas de MP4 de serviços são ordenadas por
qualidade real até 1080p60; fontes com FPS/resolução menores mantêm seus valores.
Vídeo vertical usa o lado menor para o rótulo de qualidade, preservando dimensões.

`conversion: mp4` guarda o URL do vídeo e o `audioUrl` AAC. Cada tarefa ocupa
uma vaga da fila e guarda dois IDs do DownloadManager. Só com as duas origens
completas entra em `merging`. `Mp4Muxer` copia as amostras comprimidas para MP4,
confere vídeo e áudio e a fila publica o arquivo por rename atômico. O serviço
de processamento existente atende MP3 e MP4; não requer um servidor de conversão.

Cancelamento e exclusão tratam os dois componentes. Retry de falha no muxer
reutiliza origens completas; arquivos parciais são específicos de cada tentativa
para impedir publicação ou limpeza incorreta por um worker antigo. Versão 0.4.0
usa versionCode 4, mantendo o pacote, certificado local e preferências anteriores.
Veja `docs/QUALITY-0.4.0.md` e `qa/VALIDATION-0.4.0.md`.

### Redesign e compatibilidade em 0.3.0

A estrutura principal segue o fluxo explorar → escolher formato → baixar →
biblioteca, com quatro destinos persistentes e Ajustes no cabeçalho. O Taste
Skill define a direção visual; os princípios de Emil Kowalski orientam resposta
ao toque, foco, modais e ausência de animações em navegação frequente. Não há
feed fictício ou conteúdo de sites carregado dentro do WebView privilegiado.

Além dos serviços registrados pelo NewPipe, `MediaResolver` consulta declarações
públicas de mídia HTML5, Open Graph e JSON-LD com limites de tamanho, tempo,
redirecionamento e candidatos. Cada URL é validada e inspecionada; não se assume
que uma tag de metadados seja um arquivo válido. Os resultados distinguem
`extraction: service`, `direct` e `page`. A documentação de compatibilidade
separa integrações disponíveis, testes ao vivo e atalhos apenas para navegação.

No navegador, um toque explícito em usar/salvar consulta `currentSrc`/`src` de
elementos de mídia do documento. Uma única URL HTTP/HTTPS retorna ao Slasher;
várias abrem um seletor. Páginas externas não recebem `JavascriptInterface`,
cookies da página não são copiados para o resolvedor, e `blob:`/DRM/HLS/DASH
não são convertidos em promessa de download.

O APK usa versionCode 3 e preserva o identificador, o certificado de teste e o
armazenamento `slasher_v1` da versão anterior. As barras do Android acompanham
o tema escolhido. A evidência de atualização e execução fica em
`qa/VALIDATION-0.3.0.md`.

`MainActivity` hospeda somente HTML/CSS/JS local com bridge nativa. Páginas
remotas são abertas em outro WebView, sem essa bridge. A interface local bloqueia
tráfego geral de rede; a fonte e os recursos da interface são empacotados offline.
Somente miniaturas registradas da busca e capas locais passam pelas rotas
nativas limitadas.

`MediaResolver` consulta links em executor separado. Arquivos diretos passam por
inspeção de cabeçalhos e redirecionamentos com limites. NewPipe oferece descoberta
de streams de serviços públicos. URLs de streams podem expirar. A resolução não
é prova de conclusão de um download.

`DownloadRepository` persiste registros e opções em SharedPreferences do próprio
Slasher (`slasher_v1`). O motor paralelo persiste progresso e publica arquivos completos; o
DownloadManager fornece IDs, progresso, erros e execução no caminho alternativo.
Um receiver valida o ID do download antes de avançar a fila.

`SlasherFileProvider` expõe somente leitura dos arquivos dentro da pasta de
downloads do app, por concessões de URI. Importações usam permissão persistente
de leitura do Storage Access Framework; o app não copia nem edita esses arquivos.
Mídia do aparelho é consultada pelo MediaStore após permissão explícita.

## Estados e semântica

- `queued`: aguardando vaga ou ainda pendente no DownloadManager.
- `running`: o motor paralelo ou DownloadManager está transferindo bytes.
- `paused`: espera automática do Android por rede/retry. Não implica pausa
  manual implementada pelo app.
- `converting`: a transferência da origem terminou e o job cria o MP3;
  `conversionProgress` representa a etapa de codificação.
- `merging`: vídeo e áudio foram baixados e o job prepara o MP4; `mergeProgress`
  representa a cópia das amostras, sem recodificação do vídeo.
- `completed`: o arquivo final está disponível; para MP3, a codificação e a
  publicação atômica também terminaram.
- `failed`: falha do Android/HTTP/inicialização; a mensagem explica o que foi
  possível identificar. Nova tentativa cria uma transferência nova.
- `canceled`: usuário cancelou; o motor da transferência remove os arquivos parciais.

O limite de concorrência afeta novas tarefas. Remover um registro e excluir seu
arquivo são ações distintas na bridge; a interface pede confirmação antes de
excluir o arquivo de um download concluído. Arquivos importados não são apagados
pelo controle de exclusão da fila.

## Segurança e privacidade implementadas

- URLs limitadas a HTTP/HTTPS, sem credenciais embutidas, espaços ou controles.
- Conteúdo externo não recebe acesso à bridge JavaScript.
- Strings de mídia são renderizadas como texto, sem HTML de títulos remotos.
- Provider local não permite escrita e valida caminho canônico.
- Sem login próprio, telemetria ou backend Slasher; sites visitados e serviços de
  extração continuam sujeitos às próprias conexões e políticas.
- O código solicita WebView DevTools somente no build debug. Release não tem a
  flag Android `DEBUGGABLE`. No emulador de desenvolvimento usado em QA, o
  provider WebView ainda expôs um socket DevTools apesar da solicitação `false`;
  a disponibilidade desse socket em aparelhos de varejo não foi testada.
- Dados e downloads privados são removidos ao desinstalar. Nenhuma promessa de
  criptografia de mídia ou modo anônimo é feita.


## 0.11.0 — download como fonte preferida e controles do sistema

`DownloadedAudio` associa `sourcePage` canônico do YouTube a arquivos de áudio
concluídos, existentes e não vazios. Não associa por título. `DownloadRepository`
consulta apenas os registros e o arquivo, sem varrer MediaStore nem acessar rede.
`PlaybackService` mantém o URI canônico na fila e usa um URI local apenas no decoder.
Um listener dos registros de downloads agenda a troca no serviço existente, com
checagem de geração e conta. O agendamento tem prazo fixo de 250 ms: atualizações de
progresso concorrentes não reiniciam esse prazo nem adiam a conclusão já detectada.
A troca mantém o relógio da escuta e a qualificação de
uma reprodução; não começa uma segunda escuta. A posição, intenção de pausa,
velocidade, repetição e ordem são preservadas. A preparação do novo decoder pode
causar uma breve interrupção; esta versão não promete crossfade ou áudio gapless.

A disponibilidade local é uma projeção do catálogo, não uma substituição destrutiva
dos membros de playlists. As sugestões evitam repetir a referência online e o
arquivo correspondente. A remoção do download restaura a preferência online na
próxima carga. Arquivos importados sem `sourcePage` não são associados por suposição.
Arquivos e configurações continuam compartilhados no aparelho, enquanto os
catálogos, playlists e estatísticas continuam separados por conta.

O `MediaSession` publica identificador estável, título, artista, álbum, duração,
capa de até 512 px, posição e ações. Reservas dos slots anterior/próxima evitam que
aleatório/repetir ocupem esses lugares em Android 13+. A ação anterior reinicia a
faixa após três segundos ou na primeira música. `MediaStyle` mantém compatibilidade
com versões anteriores e a nova notificação tem cinco ações, ícone próprio e
atualizações silenciosas. A One UI decide o desenho final.

O usuário confirmou que a autenticação Google funciona no seu S26 Ultra em
6/11/2026. Essa é uma confirmação do usuário em aparelho real, distinta dos testes
automatizados desta versão. O client ID e a assinatura foram preservados.
