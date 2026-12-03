# Reprodução online e tempo ouvido — 0.10.0

`PlaybackService` recebe a mesma fila limitada a 50 itens, agora com referências
locais `content://` e referências públicas canônicas do YouTube. As referências
online guardam título, artista, duração, capa e identidade do vídeo. Um endereço
CDN assinado nunca entra na fila, preferências, histórico ou notificações.

Cada seleção, próxima/anterior ou nova tentativa resolve a referência atual
fora da interface. O resultado progressivo vai diretamente ao MediaPlayer com
headers validados, usando a API pública `setDataSource(Context, Uri, Map)` e
preparação assíncrona. Não há arquivo de áudio temporário nem download completo
antes de começar. A pausa e o aviso de fones desconectados durante a resolução
continuam valendo quando a resposta chega. Uma nova faixa ou Parar cancela a
tarefa e invalida respostas atrasadas por geração.

O leitor mostra `LOADING` enquanto resolve/prepara ou recebe o aviso nativo de
buffering. Falhas chegam ao estado de erro do motor; tentar novamente resolve
um endereço novo. Pausar/retomar um decoder saudável reutiliza a sessão atual;
Reproduzir depois de erro online também atualiza o endereço. Capas são obtidas
em worker separado, sem atrasar o começo do áudio, e são reutilizadas no player,
notificação e MediaSession. Conteúdo local e vídeo mantêm sua via anterior.

O serviço conserva a reprodução em segundo plano e a sessão de mídia. Uma
partial wake lock de no máximo 90 segundos cobre apenas a preparação online com
intenção de reproduzir; pausa, conclusão da preparação, erro e saída a liberam.
O wake lock já existente do MediaPlayer mantém o áudio iniciado. Não foi pedida
nova permissão nem criada transferência paralela para essa reprodução.

## Conta e cápsulas

A fila captura `AccountStore.scope` ao ser aberta. Preferências da última fila,
catálogo e histórico usam essa identidade capturada. A conta de convidado mantém
o nome anterior das preferências, preservando sua fila. Trocar de conta encerra
o serviço por `stopExisting`; callbacks atrasados não escrevem na conta nova.
`nowPlaying.scope` permite também filtrar um snapshot antigo durante a transição.

`AudibleListeningClock` recebe tempo monotônico, relógio civil, posição e o estado
audível real do MediaPlayer. A posição serve apenas para reconhecer ausência de
progresso; sua diferença nunca é convertida em minutos. Ouvir 10 segundos em 2×
conta 10 segundos, e saltar dois minutos não conta dois minutos de escuta.
Buffering, pausa e buscas não contam. Intervalos de amostragem maiores que cinco
segundos são descartados, evitando que um processo parado invente tempo ouvido.

O serviço descarrega os deltas ao pausar, buscar, trocar de faixa ou encerrar,
e periodicamente em lotes de dez segundos. Um executor serial separado persiste
o histórico e termina as gravações já enfileiradas ao destruir o serviço.
Cinco segundos efetivamente ouvidos qualificam uma reprodução por faixa aberta;
seek e pausa/retomada não acrescentam outra reprodução. O ranking usa tempo
ouvido. `ListeningHistory` divide deltas nas fronteiras reais do mês local e
mantém a identidade da conta capturada. Encerrar o processo à força pode perder
o pequeno lote ainda não descarregado; isso não é apresentado como sincronização
em nuvem nem medição de áudio fisicamente emitido pelos alto-falantes.

## Verificação

`scripts/stream-playback-regression.py` executa os fontes reais de PlaybackEngine
e AudibleListeningClock com doubles das APIs Android. Suas 37 asserções cobrem
entrada local, resolução sem decoder, pausa/unplug durante carregamento, headers,
seek, buffering, erro, descarte de callback antigo, URLs inválidas e liberação.
O relógio cobre 2×, pausa/retomada, qualificação única, seek, stalls, lacunas longas,
repetição nativa e mudança do relógio civil. Os hashes estão em
`qa/stream-playback-0.10.0.json`.

Os fontes também foram tipados isoladamente contra o SDK Android 34, com um
BuildConfig temporário para esse javac. Esse ensaio não executa codecs, rede ou
frames de um aparelho. O build AGP e a validação nativa final são registrados
separadamente pela rodada integrada.

API pública: [MediaPlayer](https://developer.android.com/reference/android/media/MediaPlayer).
