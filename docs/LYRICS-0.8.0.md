# Letras — Slasher 0.8.0

## Uso

O botão **Letras** do player de música abre a letra da faixa atual. Quando há
marcas LRC válidas, a linha atual acompanha a posição real da reprodução;
pausar, buscar outra posição, mudar velocidade ou trocar de faixa usa o mesmo
relógio de mídia. Tocar em uma linha busca seu tempo. Um gesto de rolagem deixa
de seguir a reprodução; **Acompanhar** volta à linha atual.

**Editar** aceita texto simples ou LRC, por exemplo `[00:12.50] Uma linha`.
Texto sem marcas de tempo aparece como **Sem sincronização**. Salvar é local;
remover a letra não remove nem modifica a música. Os ajustes de meio segundo
atrasam ou adiantam a apresentação; o valor positivo atrasa a letra. **Zerar**
restaura o ajuste da faixa. O limite do ajuste do usuário é ±30 segundos.

**Buscar** permite conferir título e artista antes de uma nova consulta. É uma
ação explícita e pode ser usada com a busca automática desligada. Uma edição
manual protege a letra contra respostas automáticas antigas. Uma busca explícita
pode substituir uma letra existente; se não encontrar outra, a versão salva é
preservada. A remoção é uma escolha persistente e não dispara outra busca
silenciosamente.

## Busca depois do download

**Buscar letras automaticamente**, em Ajustes, começa ativado nesta versão.
Depois da publicação completa de um áudio, o app enfileira uma consulta em
segundo plano, obtém os metadados reais do arquivo e procura no
[LRCLIB](https://lrclib.net/docs). Título, artista, álbum e duração são usados na
consulta; os bytes de áudio não são enviados. A fila de letras é separada da
conversão e da publicação do áudio. Falha de rede ou ausência de letra não faz
um download concluído falhar.

A busca usa os endpoints públicos de leitura do serviço, com intervalo entre
requisições e tratamento de Retry-After. O provedor é fixo no código: preferências
e bridge da interface não podem redirecionar letras para outra origem. A política
de somente Wi-Fi também vale para os jobs de letras. Desativar a opção evita
novas buscas automáticas; letras já salvas continuam disponíveis offline.

O app conserva correspondências de título e artista normalizados com diferença
de duração de até dois segundos, em faixas de 1 a 3.600 segundos. Não usa o primeiro resultado aproximado da
busca. Rótulos como “Official Video” e “- Topic” podem ser normalizados; versões
live/remix não são apagadas para forçar uma correspondência. Isto é identificação
por metadados, não reconhecimento acústico. Metadados incompletos ou nomes de
canal em vez do artista podem exigir correção em **Buscar**.

Estados diferentes indicam consulta pendente, letra sincronizada, texto simples,
instrumental, nenhuma correspondência e erro de rede. Nem toda gravação tem
letra ou marcação de tempo no serviço. O app não inventa tempos para texto simples.

## Armazenamento e limites

As letras ficam em arquivos privados `files/lyrics/<SHA-256 da URI>.json`,
separados do MP3. Escrita atômica, revisão e identificador de requisição impedem
uma resposta antiga de sobrescrever uma edição ou remoção posterior. O texto
manual tem até 128 KiB e 2.000 linhas/marcas. O parser aceita frações de segundo,
vários tempos por linha, tags comuns e offset do LRC; rejeita tempos malformados
ou fora do limite. A sincronização é por linha, sem animação de cada palavra.

A fila tem até 100 consultas. O cache automático conserva até 256 registros e
32 MiB, com remoção dos mais antigos. Até 512 registros editados pelo usuário
são preservados separadamente desse descarte automático; ajustes de tempo também contam como edição protegida. A fila Android é
persistida e trabalha fora da interface; não é promessa de execução imediata
quando o sistema adia jobs por rede, armazenamento ou energia.

## Verificação

O harness Android é `scripts/android-lyrics-smoke.mjs --run`; ele só aceita o
emulador descartável `emulator-5556` e compara o hash do APK instalado com o
release local. O gerador `scripts/lyrics-fixtures.py` cria um tom sintético
original de 233 segundos com os metadados de um exemplo público do LRCLIB.
Esse áudio **não é a gravação nomeada**: permite testar consulta por metadados,
não correspondência acústica nem a qualidade dos tempos de uma performance.

O probe público em `qa/lyrics-provider-live-0.8.0.json` guarda apenas metadados,
contagens e hash da resposta. O teste nativo substitui a letra do provedor por
linhas originais antes das capturas. Nenhuma letra do provedor é copiada para
relatórios ou para o pacote de fontes. A validação em `qa/VALIDATION-0.8.0.md` registra 14 verificações Android concluídas no APK `e8d9c76dcded2e2f986dd55b7be87bc25ef7019438aad92af553e1f67333e1e3`, incluindo busca após download, edição, sincronização, offline e layouts. A 15ª asserção de integridade do arquivo não foi concluída após um problema no harness seguido de falha do emulador; o relatório distingue essa limitação dos casos aprovados.
