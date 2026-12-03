# Player local — Slasher 0.6.0

O player tem apresentações próprias para música e vídeo. Usa MediaPlayer e os
codecs do Android; não carrega uma página remota nem precisa de servidor de
reprodução. MP3/MP4 baixados continuam com seus bytes e qualidade originais.

## Música e vídeo

Música mostra título, artista e álbum/metadados presentes no arquivo. Capas
embutidas são decodificadas com tamanho limitado; sem capa, aparece a arte
padrão identificável do Slasher. Não há onda de áudio simulada ou imagem de
álbum inventada. Temas claro, escuro e do sistema acompanham a opção do app.

Os dois modos oferecem play/pause, seek com tempo atual/duração, saltos de
10 segundos, velocidade de 0,5×, 0,75×, 1×, 1,25×, 1,5× e 2×, repetição do
arquivo atual, fila local e compartilhamento. Música também oferece
anterior/próximo e ordem aleatória. Uma velocidade incompatível com o codec
recebe um diagnóstico; alterar velocidade enquanto pausado não inicia áudio.

Vídeo usa uma superfície nativa centralizada com proporção preservada. Preencher
é uma opção explícita que pode cortar bordas. Tela cheia usa orientação horizontal;
Back sai dessa condição antes de fechar o player. Os controles se ocultam após
3,5 segundos durante reprodução, permanecem disponíveis ao pausar e não se
ocultam automaticamente com exploração por toque de acessibilidade ativa.
Ícones sobre o vídeo têm fundos que preservam contraste em quadros claros.

## Fila e posições

Abrir um arquivo cria um retrato da biblioteca real: até 50 arquivos do mesmo
tipo e o selecionado sempre incluído. O tamanho do JSON também é limitado para
o Intent. MIME desconhecido recebe somente o arquivo selecionado, evitando uma
mistura de áudio e vídeo no mesmo layout. Não é uma playlist salva, um catálogo
remoto ou um download em lote.

Avançar/anterior e a lista de reprodução escolhem arquivos desse retrato. Ordem
aleatória reorganiza os próximos arquivos mantendo o atual; desligá-la retorna
à ordem da biblioteca. Ao terminar, o próximo arquivo real é iniciado se houver
um e a atividade estiver em primeiro plano. Repetir atua somente no arquivo
atual. A última faixa para ao terminar quando repetição está desativada.

Vídeo lembra posições recentes no armazenamento privado do app, com limpeza periódica após cerca de 40 entradas.
Posições muito próximas ao início ou ao fim são removidas. Música conserva a
posição durante pausa/retorno/rotação da atividade; uma nova abertura começa
do início. Fechar o player libera o motor e o foco de áudio.

## Ciclo de vida e falhas

`PlaybackEngine` mantém estados IDLE, LOADING, PLAYING, PAUSED, ENDED e ERROR.
Preparação e seek usam callbacks assíncronos. Cada origem e pedido de foco tem
uma geração; callbacks antigos não podem iniciar a faixa seguinte, restaurar
áudio depois de pausa ou substituir uma origem mais recente.

Perda temporária do foco pausa e pode retomar quando ele retorna, conservando a
intenção de reprodução. Perda permanente, pausa explícita e desconexão de fones
interrompem essa intenção. A desconexão também limpa a intenção de retomar
guardada pela atividade enquanto ela está fora de primeiro plano. O player
reduz volume quando o Android solicita duck.
A tela permanece ligada somente enquanto um vídeo está realmente reproduzindo.
Home/saída da atividade pausa; retornar conserva a intenção anterior, incluindo
uma pausa escolhida pelo usuário. Não há serviço de música em segundo plano,
controles de tela bloqueada ou Picture-in-Picture nesta versão.

Rotação recria as Views e mantém o motor. Um erro permanece visível com tentar
novamente/fechar, inclusive depois da rotação. Arquivos removidos ou permissões
revogadas recebem diagnóstico. Restaurar a origem permite tentar novamente.

## Metadados, controles e limites

Leitura de metadados ocorre fora da interface. Pedidos anteriores são cancelados
e verificam geração antes da leitura/decodificação/publicação. Capas aceitas têm
até 8 MiB de dados codificados e são amostradas para cerca de 640 pixels por
lado; não são buscadas na Internet. Textos têm limites e controles removidos.

Controles têm pelo menos 48 dp, nomes acessíveis, foco de teclado e feedback
nativo ao toque. Seek funciona por arraste, teclado e acessibilidade. Arte e
informações ausentes têm alternativas claras. O layout adapta música para
retrato/paisagem e permite rolagem em telas curtas. Vídeo mantém um palco preto
com controles claros independentemente do tema da biblioteca.

Codecs, velocidade, canais de áudio e formatos dependem do aparelho. Não há
equalizador, edição de tags, legendas externas, cast, crossfade, normalização,
upscale ou melhoria artificial do áudio/vídeo. A evidência de execução real e
os limites dos aparelhos testados estão em `../qa/VALIDATION-0.6.0.md`.
