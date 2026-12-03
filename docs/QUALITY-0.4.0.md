# Slasher 0.4.0 — MP3 e MP4 com qualidade real da origem

## Formatos visíveis

O resultado de resolução expõe somente `audio/mpeg` com extensão `mp3` e
`video/mp4` com extensão `mp4`. WAV, M4A/AAC, WebM/Opus e outros contêineres
compatíveis continuam podendo servir como origem interna para um MP3, mas não
aparecem como formatos de saída. Não se renomeia um desses arquivos para MP3.

A opção de conversão MP3 usa **320 kbps CBR**. Este é o teto compatível adotado
pelo codificador nesta versão; não existe uma opção fictícia acima de 320 kbps.
Taxas maiores exigiriam modos free-format, que esta versão não oferece; a
referência pública é o [manual do LAME](https://github.com/lameproject/lame/blob/master/USAGE).
O resolvedor escolhe a melhor origem progressiva disponível: áudio sem perdas
quando declarado, depois a maior taxa real informada, incluindo Opus/WebM. Não
há mais preferência fixa por AAC de menor bitrate. `sourceBitrate` descreve a
origem em bits/s; `bitrate: 320` descreve a saída MP3 em kbps. Uma origem de
qualidade inferior não ganha detalhes por ser recodificada a 320 kbps.

Um MP3 original é preservado sem outra compressão com perdas. Seu rótulo diz
“MP3 · Original”, acrescentando a taxa da origem quando informada; não se
rotula um original de 128 kbps como 320 kbps. Em páginas genéricas a taxa da
origem pode ser desconhecida e não é inventada.

## MP4 até 1080p60

Para serviços que retornam metadados de vídeo, as opções MP4 são ordenadas por
resolução, FPS e bitrate reais, com teto de **1080p e 60 fps**. A primeira é
marcada `recommended`. Entre duas representações da mesma qualidade, fica a de
maior bitrate; em empate, prefere-se o MP4 que já contém áudio.

O código considera tanto os MP4 completos quanto os MP4 progressivos de vídeo
separado. Para um vídeo separado, é obrigatória uma faixa AAC em M4A/MP4 também
progressiva. Escolhe-se a de maior taxa disponível. Sem ela, não se anuncia um
MP4 silencioso. A fila baixa os dois componentes e o Android combina as faixas
comprimidas em um novo MP4; não há reencodificação nem upscale do vídeo.
A combinação usa a API [MediaMuxer do Android](https://developer.android.com/reference/android/media/MediaMuxer),
que recebe amostras já codificadas e os respectivos timestamps.
Representações adaptativas com codec conhecido que não seja AVC/H.264 são
omitidas desta rota para manter o contrato de compatibilidade do muxer.

`height` e `width` preservam as dimensões físicas informadas pela origem.
`qualityHeight` usa o lado menor quando ambas as dimensões são conhecidas; por
isso um Shorts de 1080×1920 a 60 fps continua sendo a opção 1080p60. O teto, a
ordem e a deduplicação usam `qualityHeight`. Quando faltam dimensões, usa-se a
resolução declarada pelo serviço, sem inventar FPS. Um vídeo 240p15 continua
240p15; o app não o transforma em 1080p60.

Arquivos MP4 diretos e fontes MP4 de uma página HTML são mantidos como
“MP4 · Original”: os cabeçalhos HTTP não revelam dimensões/FPS, então essa rota
não declara uma resolução que não mediu. Também não redimensiona arquivos
MP4 originais que já tenham uma resolução maior.

## Contrato de integração

Uma opção que requer combinação contém:

```json
{
  "mime": "video/mp4",
  "extension": "mp4",
  "conversion": "mp4",
  "url": "https://example.org/video-only.mp4",
  "sourceMime": "video/mp4",
  "sourceExtension": "mp4",
  "audioUrl": "https://example.org/audio.m4a",
  "audioMime": "audio/mp4",
  "audioExtension": "m4a",
  "width": 1920,
  "height": 1080,
  "qualityHeight": 1080,
  "fps": 60,
  "videoBitrate": 5000000,
  "audioBitrate": 128000
}
```

`audioUrl` não é um formato de saída adicional. É o segundo componente do MP4
escolhido e deve ser preservado no enqueue explícito. MP4 completos não recebem
`conversion: mp4`. A interface não pode filtrar esses pares como se fossem
opções inválidas nem substituir o objeto por um cache apenas de URL.

Isto aceita URLs progressivas de representações separadas; não é uma promessa
de interpretar manifests HLS/DASH, transmissões ao vivo, DRM ou conteúdo que
exija login/cookies. Mudanças do serviço e expiração de URLs continuam podendo
impedir uma transferência.

## Evidência do resolvedor

`scripts/resolver-regression.py` mantém as verificações de URL/canonicalização,
erros, HTML5/Open Graph/JSON-LD, limites e cancelamento. Os testes de qualidade
usam `VideoStream`/`AudioStream` reais da dependência fixada e chamam a mesma
seleção utilizada no aplicativo. Cobrem ordem 1080p60/1080p30/720p60, duplicação
por bitrate, par AAC, preservação de Opus de taxa superior como origem MP3,
ausência de MP4 silencioso, codecs/qualidades excluídos, MP3 original e vídeo
vertical 1080×1920 versus 1440×2560. A execução final passou **101 asserções
determinísticas**; a rodada com dois links públicos passou **117 asserções**,
incluindo os probes de ambos os componentes do MP4 de maior qualidade.

Em 29 de outubro de 2026, o link público oficial
[Big Buck Bunny 60fps](https://www.youtube.com/watch?v=aqz-KE-bpKQ) retornou MP4
1080p60 AVC a 6.933.529 bits/s. Os componentes de vídeo MP4 e áudio M4A
retornaram HTTP 206 e 32 bytes reais cada. O mesmo teste encontrou 720p60 e as
resoluções menores em ordem correta. O áudio para MP3 veio de Opus/WebM a
160 kbps, separado do bitrate de saída de 320 kbps.

O vídeo público [Me at the zoo](https://m.youtube.com/watch?v=jNQXAC9IVRw)
retornou qualidade máxima real 240p15, sem um rótulo 1080p60 artificial.
Relatórios: `qa/resolver-0.4.0-deterministic.json` e
`qa/resolver-0.4.0-live.json`.

Esses probes de 32 bytes comprovam disponibilidade dos componentes, não um
arquivo MP4 completo já combinado. A validação Android do muxer, o arquivo
final e a decodificação independente devem ser registrados separadamente no
relatório de validação da versão. URLs assinadas e bytes de terceiros não são
incluídos na distribuição.
