# Próxima na notificação — 0.11.1

O relato do usuário mostrou quatro comandos na One UI, sem o ícone Próxima.
O serviço só publicava ACTION_SKIP_TO_NEXT enquanto existia uma música seguinte.
O comando da notificação antiga também recebia PendingIntent nulo no fim da fila.
Além disso, a ponte de reprodução da busca criava uma fila de uma única música.
A reserva de slot sozinha não obrigava a One UI a desenhar esse ícone.

Agora o MediaSession publica Próxima e a notificação MediaStyle sempre recebe seu
comando. O serviço mantém a proteção de fim da fila: sem outra música, pressionar
Próxima não reinicia, não toca uma faixa inventada e não altera a posição.

Ouvir na busca envia os resultados visíveis para o player na mesma ordem. O
contexto nativo normaliza IDs públicos do YouTube, elimina repetidos e inválidos,
reserva a música selecionada e limita a fila a 50 itens/90 Ki caracteres de JSON.
A requisição da ponte é limitada a 128 Ki caracteres. A música selecionada usa os
metadados confirmados pelo registro nativo. Os vizinhos não são baixados nem
salvos no catálogo até serem selecionados para ouvir. Reprodução por cápsula
continua independente de uma busca aberta em outra área da interface.

A próxima faixa passa pelo mesmo resolvedor e pela preferência por MP3 local.
Também registra seus metadados quando a fonte local é encontrada, para continuar
podendo ser adicionada a playlists. URLs assinados não entram na fila persistida.

A validação cobre o comando do sistema, PendingIntent da notificação clássica,
ponte real para duas músicas, avanço para o segundo MP3, retorno à primeira faixa
e proteção de pausa/posição no fim da fila. A captura API34 demonstra o ícone
Próxima com uma música seguinte real. Não é uma captura de um S26 Ultra.

Referência: [controles de mídia Android](https://developer.android.com/media/implement/surfaces/mobile).
