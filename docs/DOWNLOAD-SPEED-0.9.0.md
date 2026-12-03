# Download acelerado — Slasher 0.9.0

O motor continua usando até quatro conexões HTTP para um arquivo elegível por
vez. A melhoria desta versão elimina a segunda cópia integral do arquivo no
armazenamento: cada faixa validada grava diretamente em uma região diferente
de um único arquivo temporário privado. Cada worker tem sua própria posição de
escrita; nenhum deles abre o destino publicado.

Depois que as quatro faixas terminam, o motor confere a soma de bytes e o tamanho
do temporário, sincroniza o arquivo uma vez e publica por rename. Antes eram
quatro arquivos de partes, quatro syncs, uma leitura/cópia sequencial integral
para a montagem e um quinto sync. Não foi acrescentada recodificação de mídia.
A reserva inicial de espaço para essa etapa passa de duas vezes o payload para
um payload mais 8 MiB. As reservas posteriores da conversão MP3 e do muxer MP4
continuam próprias e não foram reduzidas.

## Contratos preservados

- Só usa a via paralela para arquivos a partir de 2 MiB, com resposta 206 real,
  Content-Range exato e total conhecido, identidade sem compressão de transporte
  e ETag forte ou Last-Modified qualificado.
- Cada faixa envia If-Range, confirma novamente seu validador e exige exatamente
  os bytes solicitados. Uma faixa vazia, truncada, maior, alterada ou ignorada
  invalida a transferência; não é publicada como arquivo completo.
- O temporário é reivindicado sem sobrescrever uma montagem existente. Falha e
  cancelamento encerram workers/conexões e removem somente a montagem criada
  por essa chamada. O método não apaga um destino que ele não abriu.
- Cancelamento é verificado antes da escrita, durante a leitura e depois do
  callback final, evitando publicação quando o cancelamento chega no fim.
- A primeira falha concluída é observada sem esperar uma faixa anterior lenta.
- DownloadManager permanece como fallback. O limite da fila, tentativas, guarda
  de publicação, metadados e envio pendente de letras não foram alterados.

O arquivo privado é pré-dimensionado, mas seu comprimento não é usado como
prova de conclusão: todos os quatro intervalos e o contador agregado também
precisam terminar com os tamanhos esperados. Assim, regiões esparsas não podem
ser publicadas como se tivessem sido recebidas.

## Medição controlada

`qa/download-speed-0.9.0.json` compara o RangeDownloader real da 0.8.0, extraído
do ZIP de fontes anterior, com o fonte atual. São três rodadas alternando a
ordem antes/depois em um host Linux, com 64 MiB originais e duas condições de
servidor local. Cada saída foi conferida por SHA-256. O pico observado permaneceu
em quatro conexões de dados; 48/48 pedidos de dados levaram If-Range válido.

| Caso local | Mediana 0.8.0 | Mediana 0.9.0 | Redução da mediana do tempo |
| --- | ---: | ---: | ---: |
| Sem limitação artificial | 232,75 ms | 117,73 ms | 49,4% |
| 64 KiB por conexão a cada 5 ms | 1529,00 ms | 1401,69 ms | 8,3% |

O contador Linux de bytes escritos caiu de 134.217.728 para 67.108.864 por
transferência, exatamente metade do volume gravado. Os caracteres lidos
caíram aproximadamente de 128 para 64 MiB, retirando a leitura da montagem.
Esses contadores incluem o trabalho do processo no intervalo medido; os bytes
extras de cabeçalhos/medição são mantidos nos dados brutos.

As doze amostras brutas estão no JSON, inclusive uma amostra lenta de 1353,94 ms
na nova via sem throttle e uma de 2677,23 ms na via antiga limitada. As amplitudes completas permanecem nos dados brutos para avaliar essa variabilidade. Este ensaio de host e servidor local não mede telefone,
servidor externo, Wi-Fi real ou rede móvel, nem promete um multiplicador fixo.
Quando a conexão/origem é o gargalo, remover a cópia de disco pode afetar pouco
o tempo total. A redução de I/O, espaço temporário e passes de disco é o ganho
estrutural; os tempos acima são apenas as observações desse fixture.

Para repetir, com o pacote anterior em dist/:

```sh
rtk proxy python3 scripts/download-speed-benchmark.py
rtk proxy python3 scripts/range-regression.py --out qa/range-regression-0.9.0.json
```

## Regressão

`qa/range-regression-0.9.0.json` registra 67 asserções aprovadas no motor atual,
com servidor hostil e throttled. Além dos casos anteriores de URL/probe,
validador, compressão, truncamento, excesso, cancelamento e callback com erro,
a rodada cobre resposta vazia, cancelamento no progresso final, destino que
aparece durante a transferência e arquivos de destino/montagem pré-existentes.
O SHA-256 de todas as saídas válidas corresponde ao fixture original, e as
saídas que falham permanecem não publicadas. Os hashes dos fontes estão nos
relatórios; a validação Android integrada é registrada separadamente.
