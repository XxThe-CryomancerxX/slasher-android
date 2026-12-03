# Preferência por downloads e controles de mídia — 0.11.0

Um resultado da busca, uma música salva numa playlist e seu MP3 baixado representam
a mesma origem quando o download contém o `sourcePage` do YouTube. O serviço procura
esse arquivo antes de resolver qualquer endereço de streaming. A fila e as playlists
mantêm seu link original, e a interface indica **No aparelho** quando o MP3 está disponível.

Ao terminar um download durante a reprodução, o serviço muda o decoder para o MP3
na posição atual. Pausa continua pausada, reprodução continua tocando, e velocidade,
aleatório e repetição são preservados. O relógio de escuta continua sendo o mesmo.
O serviço verifica a conclusão sem reiniciar o prazo quando outros downloads
publicam progresso. Assim, uma transferência concorrente não adia a troca.
O decoder prepara e busca a posição no novo arquivo, portanto pode haver uma breve
interrupção. A troca não é um crossfade.

São aceitos somente registros concluídos com MIME de áudio e arquivo não vazio no
diretório de downloads. MP4, conversões incompletas, cancelamentos, arquivos
inexistentes, nomes parciais e caminhos fora do diretório não substituem o streaming.
Títulos iguais não bastam. Links importados sem origem conhecida permanecem separados.
A exclusão do arquivo mantém o membro da playlist e permite streaming na próxima carga.

A notificação usa `MediaSession` e `MediaStyle`, com capa de até 512 px, artista,
duração e posição reais. Scrubbing, pausa/reprodução, anterior/reinício, próxima,
aleatório e repetir usam os mesmos comandos do player. No Android 13+, os slots de
navegação são reservados para impedir deslocamentos de botões no fim da fila.

Referências oficiais: [controles de mídia](https://developer.android.com/media/implement/surfaces/mobile)
e [ações derivadas de PlaybackState](https://developer.android.com/about/versions/13/behavior-changes-13#playback-controls).
O desenho final é controlado pelo Android/One UI. A equivalência visual exata com
Spotify no S26 Ultra não foi testada; os testes desta versão usam Android 14/API 34.
