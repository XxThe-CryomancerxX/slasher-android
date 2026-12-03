# Cápsula mensal — agregação local

`ListeningHistory` recebe intervalos de tempo **realmente ouvido**, medidos pelo
sampler do serviço com relógio monotônico. O agregador não usa a posição do MP3,
o valor do seek ou a velocidade do player para inventar minutos. Pausa, buffering,
lacunas longas e qualificação de um início de reprodução pertencem ao sampler;
o método `record` recebe somente o delta já qualificado e a indicação de início.

Um delta é distribuído por meses do calendário no fuso local do aparelho. Os
limites usam `YearMonth`/`ZoneId`, incluindo anos bissextos e mudanças de horário
de verão. Uma faixa que atravessa a meia-noite do último dia tem seu tempo
dividido; isso não inventa um segundo início de reprodução. Os totais históricos
já registrados não são redistribuídos se o usuário trocar de fuso depois.

Cada instância captura a conta uma vez. Os namespaces do visitante e de cada
Google são independentes, assim como no catálogo. Não há importação de históricos
do Google ou do Spotify, conversão de contagens antigas em minutos nem meses
fictícios anteriores à coleta. A consulta sempre inclui o mês atual, mesmo vazio,
e os meses anteriores que possuem dados; `closed` passa a verdadeiro quando o
calendário atravessa o fim do mês. Não depende de um alarme exato para concluir
o estado do mês.

## Persistência e contrato

O índice usa `slasher_listening_v1[_<scope>]`; cada mês tem suas preferências
separadas. Um checkpoint regrava apenas o mês atingido, sem reserializar décadas
de histórico. Antes da gravação dos meses, um journal durável guarda os snapshots
exatos atualizados junto ao índice. Recuperá-lo é idempotente: se o primeiro mês
foi salvo e o segundo falhou, reabrir o app não duplica o primeiro. `record=true`
significa que o delta foi aceito duravelmente, em journal ou no mês final.
`record=false` significa que o novo delta não foi aceito. A chamada ocorre no
executor de persistência, fora da interface.

O estado contém `currentMonth` como `YYYY-MM`, `months` em ordem decrescente,
`currentSummary` e o fuso. Cada mês oferece tempo ouvido, minutos derivados desse
tempo, inícios qualificados, progresso do calendário, músicas e artista principal.
O ranking prioriza tempo ouvido e depois inícios. Artistas desconhecidos continuam
desconhecidos: `topArtist=null`, sem nome substituto fingindo ser um artista.

O índice mantém até 1.200 meses e os detalhes de cada mês até 2.000 músicas e
artistas. Se o limite detalhado for excedido, o tempo e os inícios gerais continuam
corretos; `detailTruncated=true` e os rankings incompletos são suprimidos. Nenhum
vencedor é inferido de uma amostra incompleta.

## Regressão

`scripts/online-music-regression.py` compila o agregador real com pequenas
implementações de preferências Android. Os casos incluem persistência após nova
instância, scopes e callbacks atrasados, mês atual vazio, minutos e inícios que
reconciliam, ranking por tempo, artista desconhecido/case normalizado, limite de
detalhes, 29 de fevereiro, dezembro/janeiro, horário de verão com hora repetida e
hora pulada, falha antes da aceitação e recuperação do journal entre dois meses.
O relatório fica em `qa/online-music-0.10.0.json`. Esse teste não é uma medição
de playback audível em hardware: a política do sampler e a execução Android têm
suas próprias verificações.
