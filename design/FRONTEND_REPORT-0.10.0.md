# Slasher 0.10.0 — ouvir, organizar e revisitar

## Direção e composição

Taste e Emil orientam esta atualização do app existente. A direção permanece
**True-black flat**, com Inter, o símbolo de duas barras do Slasher, superfícies
opacas e contraste por luminosidade. A folha da revisão está em
`.taste-skill/music-0.10.0/direction.json`, seed **792430708**. A moldura T do
projeto foi preservada: a sugestão de shell sem sidebar dessa nova folha não
substitui a navegação global já compartilhada pelas telas. Não houve migração
de framework ou biblioteca de UI.

O elemento próprio do produto é a ligação entre a música que se encontra,
a sequência que se guarda e o mês que ela passa a representar. Capas reais,
fontes locais/online identificadas e a cápsula mensal levam essa identidade;
não se acrescentam dados, capas de estoque ou recomendações fictícias ao APK.

| Tela | Pergunta principal | Resposta visual |
|---|---|---|
| Início | O que quero abrir agora? | Entrada para ouvir, cápsula atual e consulta de mídia, seguidas dos arquivos/fila reais |
| Música | O que quero ouvir? | Busca primeiro, capa quadrada, ação Ouvir e adição à playlist na própria linha |
| Playlists/álbuns | Qual sequência quero manter? | Membros locais e online no mesmo contexto, com origem, ordem e indisponibilidade explícitas |
| Cápsula | Como a música ocupou meu mês? | Tempo ouvido, artista, músicas e comparação de meses registrados |
| Biblioteca | Quais arquivos estão no aparelho? | Lista com capas disponíveis, busca/ordenação e contagens reais por tipo |
| Downloads | O que está acontecendo com meus arquivos? | Filtros e estados do motor existente; zero continua sendo zero |
| Sites | Onde explorar mídia? | Diretório legível com distinção entre extração e navegação |
| Ajustes | Como quero usar o Slasher? | Grupos com contexto e controles persistentes, sem nova hierarquia de navegação |
| Conta | Qual espaço estou usando? | Convidado ou identidade recebida do nativo; ações reais para entrar/sair |

## Revisão de design engineering

| Before | After | Why |
|---|---|---|
| Sugestões locais grandes empurravam a busca para baixo da primeira tela | Busca e resultados vêm primeiro; desktop mostra músicas salvas em uma coluna própria | A tarefa frequente, ouvir algo encontrado, fica imediatamente acessível |
| Resultado musical expunha somente copiar/baixar | Ouvir e Playlist ficam na linha; copiar/baixar permanecem no menu nomeado | Streaming e organização passam a ser ações diretas, sem iniciar download |
| Coleções conheciam apenas o mapa de arquivos locais | O mapa combina catálogo online e arquivos, mantendo Baixadas somente local | Um link salvo não é apresentado como um arquivo no aparelho |
| Aceitação de uma ação podia ser confundida com áudio tocando | Preparando, carregando, reproduzindo, pausado e erro vêm do estado nativo | O feedback não inventa sucesso nem esconde falhas de conexão |
| Não havia retrospectiva mensal | Cápsula mostra dados reais, meses passados e mês atual identificado como incompleto | A comparação tem períodos claros, sem objetivo ou porcentagem de crescimento inventados |
| Um mês com detalhes truncados podia parecer sem reproduções | O total é preservado e o limite de detalhes é explicado; ranking/artista ficam indisponíveis | Ausência de detalhes não vira uma falsa ausência de escuta |
| Troca de conta podia manter a consulta e respostas antigas | Mudança real de escopo cancela/invalida descoberta e limpa seleção; login cancelado no mesmo escopo preserva a tarefa | Separa os espaços sem descartar trabalho quando a identidade não mudou |
| Biblioteca espalhava poucos arquivos pela largura toda | Coluna de arquivos e painel de tipos reais no desktop; uma coluna no telefone | Aproxima título, tamanho e ações sem acrescentar estatísticas artificiais |
| Controles compactos podiam ficar estreitos | Ações de ouvir/salvar, perfil e reprodução da cápsula mantêm alvo de 44 px | Preserva uso com o polegar em 320 px |
| Entrada por conta não existia | Modal usa configuração e identidade nativas, com convidado sempre acessível | Não simula autenticação nem promete sincronização entre aparelhos |

## Contratos e estados

- `registerOnlineTrack(payload)` registra metadados. `playOnlineTrack(payload)`
  aceita uma solicitação e deixa preparação/erro/reprodução para o nativo.
  `playMusic(uri)` abre uma referência online conhecida; arquivos locais
  preservam `open(uri)`. O JavaScript não recebe nem persiste a URL assinada
  de áudio e não cria um player de navegador.
- As referências online são URLs canônicas do YouTube. Capas aceitam apenas
  as rotas virtuais registradas de artwork/thumbnail; o ID da thumbnail deve
  corresponder à música. Títulos/artistas entram como texto, nunca markup.
- Playlists podem misturar fontes e continuar reordenáveis/removíveis. Contagens
  indisponíveis são calculadas pelos membros realmente ausentes. Adicionar não
  baixa mídia; Baixadas não inclui o catálogo online. Os limites da interface
  acompanham o nativo: 500 arquivos locais, 1.000 referências online e 1.200
  meses registrados.
- `getAccountState` controla identidade e disponibilidade do Google.
  `signInGoogle`/`signOutGoogle` são ações nativas. Nome e e-mail só aparecem
  depois da resposta autenticada. Erros transitórios recebidos no evento da
  conta são mostrados mesmo quando não fazem parte do snapshot de identidade.
  Avatares externos não são buscados pela
  página privilegiada; a inicial real do nome é o fallback.
- `scopeChanged:false` preserva a consulta e seleção em uma entrada cancelada
  ou falha. Mudança real limpa os estados e rejeita respostas do escopo anterior.
- `getTimeCapsuleState` fornece os meses e tempos. O progresso em dias é
  identificado como calendário; as barras comparam o tempo de escuta real,
  com zero sem traço artificial. O mês atual ainda aberto é explicitamente
  descrito. `detailTruncated` preserva totais e suprime os rankings incompletos.
- Avisos mensais só são solicitados por **Ativar avisos**. Abrir a home, a
  cápsula ou atualizar os dados não pede permissão. O link de abertura é
  `#musica?tab=capsule`.
- A animação continua sendo feedback curto de pressão e estados do app,
  sem entradas decorativas, blur em painéis ou imagens animadas. Movimento
  reduzido mantém controles imediatos.

## Verificação

O relatório agregado é `qa/frontend-0.10.0.json`. A suite
`.taste-skill/tests/streaming-ui.mjs` passou **119/119** verificações, incluindo
escuta sem download, preparação/erro real, salvar referência sem arquivo,
coleção mista, reordenação, nova leitura dos dados, conta/convidado separados,
cancelamento no mesmo escopo, erro real do provedor Google sem autenticação
inventada, resposta antiga rejeitada após troca, catálogo online além da
posição 500, seleção do mês 121, totais
mensais, limite de detalhes, permissão explícita e zero honesto.

As sete superfícies foram verificadas em **1440, 768, 390 e 320 px**, nos temas
escuro e claro, com capturas em
`.taste-skill/tests/streaming-0.10.0/`. A suite também cobre títulos longos,
texto que parece HTML, origem de imagem inválida, falhas de busca, membros
ausentes e movimento reduzido. Não houve exceção de runtime do navegador.

Taste inspector rodou em todas as sete superfícies a 1440/768/390:
**zero FAIL**. Seis não têm WARN; Downloads tem um aviso de área vazia na
fila de teste com zero tarefas. O estado vazio é compacto e acionável; não
se inventam downloads para preencher o viewport. As **42 imagens** produzidas
pelo inspector foram abertas, inclusive as folhas de página inteira. Seis
superfícies adicionais em claro/320 px também foram revisadas visualmente.

O lint de fonte registra zero FAIL e dois WARN justificados: zero-padding
forma a chave real de calendário `YYYY-MM`; os travessões representam dados
ausentes ou pontuação de título, em vez de ornamentação repetida.

## Crítica final das telas

1. A busca e as ações de ouvir/salvar respondem primeiro à tarefa de Música;
   os atalhos da home e a cápsula têm controles reais.
2. As margens se alinham. A segunda revisão corrigiu o vão da biblioteca e
   colocou o conteúdo pessoal da música no primeiro viewport do desktop.
3. A cor permanece nos dados; capa, marca e meses identificam o Slasher.
   Não há gradientes, brilho, vidro ou nova paleta de navegação.
4. Números repetidos partem do mesmo estado. A fixture de novembro tem
   21 minutos, repartidos em 12 e 9; os 21 minutos aparecem no mês e na comparação.
5. Conta nova tem zero e nenhum mês passado fabricado. Metadados ausentes
   permanecem ausentes; detalhes truncados mantêm seu total.
6. Cada barra tem seu mês e valor explícitos. Não há legenda com cor diferente
   do dado nem crescimento percentual de período parcial.
7. No telefone, a navegação tem cinco destinos, abas/gêneros rolam dentro da
   própria faixa e as páginas não rolam horizontalmente. A lista de escuta
   continua acionável em 320 px.

## Evidência e limites

Os testes de navegador usam bridge, identidade e histórico simulados; não são
prova de decoder Android, login Google real, armazenamento nativo, entrega de
notificação ou fluidez em aparelho físico. Essas validações pertencem à rodada
nativa do release. A tela nativa do player e sua clareza de fundo são tratadas
separadamente pelo responsável Android.

As fixtures usam títulos originais de QA, conta `Slasher QA`, domínio reservado
`example.test`, meses/setores calculáveis e a capa original gerada por
`scripts/player-fixtures.py`. Ficam somente em `.taste-skill/tests/`, fora dos
assets do aplicativo. O preview do inspector reproduz essa capa em localhost
porque as rotas virtuais nativas não existem no Chrome desktop. As capturas
anteriores não tinham esse replay; sua ausência de imagens não é atribuída a
um defeito do APK anterior. Nenhuma foto de estoque ou imagem externa foi adicionada.

O antes foi preservado em `.taste-skill/tests/music-0.10.0-before/`, com os 75
checks antigos e as capturas do arranjo anterior. O relatório não promove
essas fixtures a dados instalados nem a uma sessão autenticada real.
