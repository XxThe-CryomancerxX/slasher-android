# Música, álbuns e playlists — Slasher 0.7.0

A área Música reúne sugestões do YouTube e arquivos locais. A descoberta usa
resultados reais da busca pública; as sugestões locais usam somente músicas
disponíveis na lista atual. Não há contagens de popularidade simuladas.

## Coleções locais

Álbuns e playlists criados pelo usuário são coleções persistidas no aparelho.
Cada uma tem nome, tipo, identificador e uma lista ordenada de URIs de músicas.
Criar um álbum não altera a tag de álbum dos arquivos, e apagar uma coleção
não exclui os arquivos. Uma música pode participar de mais de uma coleção.

Os controles permitem criar, renomear e excluir coleções; adicionar e remover
músicas; mudar a ordem das playlists; e reproduzir o grupo a partir de um membro
disponível.
Nomes têm de 1 a 80 caracteres Unicode depois de normalização e remoção de
espaços nas extremidades. Controles e nomes repetidos na mesma categoria são
rejeitados; um álbum e uma playlist podem ter o mesmo nome.

Há limites de 100 coleções no total e 200 músicas por coleção. A área Música
trabalha com até 500 arquivos de áudio da lista atual da biblioteca, preservando
suas URIs e tipos reais. Identificadores, títulos e MIME são limitados antes de
serem enviados à interface. Conteúdo de rede ou URIs arbitrárias não entram
em uma coleção local pela API de adição.

Um membro sem acesso na lista atual permanece na coleção e pode ser removido.
`missingCount` significa indisponível nessa lista: também pode indicar limite
de 500 músicas, perda de permissão ou mudança do arquivo; não demonstra que o
arquivo físico foi excluído. Esses membros não são enviados ao player. Para
reprodução, a fila tem até 50 músicas disponíveis, preserva a ordem e inclui
sempre a música selecionada. O tamanho serializado também é limitado para o
Intent Android.

Quando há mais de 50 membros disponíveis, o detalhe da coleção informa:
“Até 50 músicas por reprodução; escolha uma faixa para mudar o início.” O
limite é da fila enviada ao player, não do tamanho salvo da coleção. Escolher
outra faixa mantém essa música na nova fila limitada. Membros indisponíveis
não contam para esse aviso.

## Sugestões locais

O histórico registra uma execução real iniciada pelo serviço de música, uma
vez por nova origem. Retornar à mesma atividade, pausar ou retomar não deve
contar como uma nova execução. O histórico conserva as 200 músicas distintas
mais recentes. Até 12 sugestões locais são ordenadas por contagem de execução,
data da última execução e data de inclusão. Sem histórico, aparecem os arquivos
mais recentes disponíveis; uma biblioteca vazia continua vazia.

## Persistência e permissões

`MusicRepository` mantém coleções e histórico em `slasher_music_v1`, dentro dos
dados privados do Slasher. As operações de coleção usam confirmação de gravação
e retornam `{ok:false,error}` se não puderem salvar. Uma falha de gravação
restaura também o valor anterior em memória para não apresentar uma alteração
como se estivesse salva. Leituras e alterações de
instâncias concorrentes usam o mesmo lock do repositório de música. Arquivos
continuam pertencendo à biblioteca ou ao provedor que concedeu acesso.

## Reprodução em segundo plano e tela bloqueada

As músicas locais são reproduzidas por `PlaybackService`, separado da tela do
player. Home, Voltar e o botão de minimizar fecham ou escondem a interface sem
parar a música. Bloquear a tela também preserva a reprodução. O serviço mantém
a fila, a faixa, a posição, a velocidade e as opções de reprodução enquanto
está ativo; uma música pausada permanece pausada ao voltar ao aplicativo.

A notificação de mídia e a sessão Android fornecem os controles de reprodução,
pausa, faixa anterior/próxima quando disponíveis, posição e Parar. A sessão
entrega título, artista, duração e capa ao Android, que apresenta os controles
na central de mídia e na tela bloqueada conforme a política do aparelho.
Tocar na notificação ou reabrir o player pela área Música conecta a tela à
sessão existente: não inicia a faixa novamente nem transforma pausa em play.

**Parar** encerra a sessão, libera a reprodução e remove seus controles ativos;
não apaga músicas, álbuns ou playlists. O serviço usa `START_NOT_STICKY` e não
inicia música automaticamente depois de reiniciar o aparelho ou o processo.
O último contexto pode ser restaurado pausado quando há uma ação explícita de
mídia; reprodução exige a ação do usuário. Posição e contexto são salvos
periodicamente, sem prometer sobrevivência do processo Android.

Pausa explícita e desconexão de fones cancelam a intenção de tocar. O motor
respeita o foco de áudio do Android; uma interrupção temporária pode pausar ou
reduzir o volume. Vídeos continuam com o comportamento de primeiro plano e
pausam a sessão de música existente ao abrir, evitando duas reproduções ao
mesmo tempo.

## Capas e arquivos MP3

`ArtworkStore` é a fonte comum de capa para a área Música, o player e a sessão
de mídia. A capa incorporada ao arquivo tem prioridade. Sem imagem válida,
aparece a marca neutra do Slasher, sem uma capa de álbum inventada. Metadados
e decodificação são lidos fora da thread principal; a interface recebe somente
valores armazenados e caminhos locais registrados.

Um **MP3 original baixado diretamente** conserva seus bytes e tags. A associação
com a imagem fornecida pela origem fica no armazenamento privado do aplicativo;
ela pode completar a capa exibida sem reescrever esse MP3. Um **MP3 novo criado
pela conversão** recebe título, artista e, quando disponível, uma imagem JPEG
em ID3v2.3/APIC antes de ser publicado. A escrita das tags copia os quadros MPEG
existentes, sem uma segunda conversão de áudio. JPEG válido já dentro dos
limites é preservado; imagens maiores ou em outro formato aceito são reduzidas
e convertidas para o JPEG usado tanto na tag quanto no cache.

A conversão publica o arquivo final somente depois de confirmar a tentativa
atual. Busca da capa e escrita das tags consultam a mesma guarda de cancelamento;
cancelar não pode publicar a saída antiga. Falha de obtenção ou escrita da capa
não descarta áudio válido. Assim, uma origem sem imagem ou uma capa indisponível
pode resultar em MP3 sem APIC e no fallback da interface.

O cache privado de imagens é limitado a **256 capas e 64 MiB**, com até **2 MiB
por JPEG** e decodificação reduzida a até 1024 pixels por dimensão. Imagens
antigas são removidas para respeitar esses limites; remover cache não remove
o arquivo de música. Uma capa incorporada pode ser reconstruída sob demanda a
partir do arquivo. Capas de origem ausentes são novamente elegíveis para busca
quando a área Música atualiza o índice e o intervalo de espera expira.

Falhas de capa usam espera progressiva de 1, 2, 4, 8, 16 e até 32 minutos entre
novas tentativas. Um arquivo ainda não indexado que falha na leitura de metadados
espera pelo menos um minuto antes de outra indexação. Isso permite recuperação
após falha temporária sem um ciclo contínuo de busca. A obtenção da imagem limita tamanho, redirecionamentos
e tempo, além de verificar cancelamento. Os caminhos servidos à WebView seguem
`https://slasher.local/artwork/<SHA-256 da URI>`; a WebView não carrega a URL remota
da capa diretamente.

## Verificação do repositório

Execute `rtk proxy python3 scripts/music-regression.py --output
qa/music-regression-0.7.0.json` na raiz do projeto. O harness compila o
`MusicRepository.java` real com stubs pequenos de Context, preferências e lista
de arquivos. A biblioteca desktop `org.json` é temporária e não vai para o APK.
Nenhuma mídia ou preferência do aplicativo Android é alterada por esse teste.

Em 3 de novembro de 2026, **492 asserções passaram**, cobrindo:

- Lista real de áudio, sugestões vazias/limitadas e metadados importados grandes.
- Nomes Unicode, normalização, limites e duplicação por categoria.
- Persistência após nova instância, adição idempotente e limites de membros.
- Reordenação, deltas extremos, membros indisponíveis e fila ordenada limitada.
- Histórico local, concorrência, falhas de gravação, exclusão sem apagar mídia.
- Recuperação de preferências malformadas e sanitização de dados persistidos.

O JSON registra hashes dos fontes testados. Os testes do APK, capas, interface e
reprodução em segundo plano ficam no relatório de validação Android da versão;
o harness de dados não é apresentado como teste do serviço ou do player.

## Verificação Android da versão

O APK release 0.7.0, sem `DEBUGGABLE`, foi instalado sobre os dados da versão
anterior no emulador Android 34 isolado. O SHA-256 validado no aparelho e nos
relatórios é
`2a88935270245053ad7bfe9f06a8a28991ed61545b89dfe90ac0bc4d753269f3`.

`qa/android-music-0.7.0.json` registra **16 verificações aprovadas** na integração
real: preservação da atualização, CRUD pela bridge e pelo diálogo nativo,
arquivo temporariamente indisponível, capas incorporadas, reprodução com Home
e tela apagada, pausa ao desconectar áudio, retorno ao player pausado, avanço
natural da fila em segundo plano, controles Android e convivência com vídeo.
A tela de bloqueio real exibiu capa e controles com `POST_NOTIFICATIONS`
efetivamente negada; a permissão e a preferência de notificações são verificadas
separadamente. A ação Parar encerrou a sessão e liberou o foco de áudio.

O teste de download converteu um WAV original para MP3 a 320 kbps, confirmou a
capa JPEG no frame ID3 APIC e a igualdade dos seus bytes com a imagem do cache
usada pelo player. A decodificação independente consta em
`qa/mp3-cover-independent-0.7.0.txt`. A confirmação visual da biblioteca e da
faixa atual fica em `qa/android-music-hub-visual-0.7.0.json`, com busca digitada
por entrada Android real, dimensões das imagens e hash da captura completa.

`qa/android-player-layout-0.7.0.json` acrescenta **4 verificações aprovadas** de
geometria em 320 dp, incluindo música clara, paisagem, título longo sem capa e
vídeo nas duas orientações. Os controles medidos mantiveram alvos de pelo menos
48 dp, sem sobreposição. `qa/android-smoke-0.7.0.json` registra outras **8
verificações aprovadas** de download, fila, cancelamento, erros e exclusão.

Esses testes usam mídia gerada para QA, sem dispositivo pessoal. Os arquivos,
coleções e ajustes temporários foram removidos ou restaurados ao final. A
validação descrita é do emulador Android 34; políticas de energia específicas
de outros aparelhos não foram medidas nessa execução.
