# Slasher 0.3.0 — descoberta de mídia pública

## O que mudou

Além dos arquivos diretos e dos adaptadores NewPipe existentes, o resolvedor
agora consulta páginas públicas HTML que declaram arquivos progressivos em:

- `video[src]`, `audio[src]` e seus elementos `source[src]`;
- Open Graph `og:video`, `og:audio` e variantes `url`/`secure_url`;
- JSON-LD `VideoObject`, `AudioObject` e `MediaObject`, incluindo objetos aninhados
  em `@graph` e listas, pelo campo `contentUrl`.

As URLs relativas são resolvidas contra a página final; fontes HTML respeitam
`base[href]`. Cada candidato precisa responder como áudio/vídeo por cabeçalhos
HTTP reais, com inferência por extensão apenas para MIME genérico. Uma declaração
HTML `type=video/mp4` não transforma uma página HTML em vídeo. URLs duplicadas
são removidas. A conversão MP3 preserva o MIME e a extensão reais da origem e
continua sendo uma opção distinta de saída.

Links HTTP redirecionados para uma página reconhecida pelo NewPipe passam ao
adaptador correspondente. Links diretos redirecionados também mantêm o input
original em `sourceUrl` e usam o endereço final para a transferência. Caminhos e
queries Unicode são codificados para HTTP sem alterar a correlação do callback.
Uma extensão incompatível com o MIME real é corrigida no formato de saída; por
exemplo, um endereço terminado em `.mp4` com resposta `audio/mpeg` recebe `.mp3`.
Aliases comuns de MIME de áudio são normalizados.

O resultado acrescenta `extraction: service | direct | page`, `canonicalUrl` e,
quando há adaptador, `serviceName`. O contrato de `formats`/`conversion` permanece
compatível com a fila e com a conversão local existente.

## Limites explícitos

A descoberta lê no máximo 1 MiB de HTML, considera até oito URLs candidatas e
consulta até quatro, dentro de um orçamento de 30 segundos para a etapa de
página. As requisições têm timeout e limite de seis redirecionamentos; a
interrupção da thread é respeitada. Respostas grandes são rejeitadas com
`PAGE_TOO_LARGE`; páginas sem recurso compatível usam `NO_PUBLIC_MEDIA`.

Não executa JavaScript remoto, não percorre iframes, não usa cookies da conta ou
do navegador e não interpreta URLs `blob:`, `data:`, `file:` ou com credenciais.
Não baixa HLS/DASH nem resolve DRM, login, conteúdo pago/privado ou restrições de
acesso. A extração genérica é condicional à existência de um arquivo público
progressivo exposto pela página; não representa um adaptador garantido de
Facebook, Instagram, TikTok ou qualquer outra plataforma.

## Adaptadores e evidência

A dependência continua fixada em NewPipeExtractor v0.26.5. O parser jsoup
1.22.2, que já estava no runtime transitivo e no inventário de fontes/licenças,
agora é declarado diretamente para compilar a descoberta HTML. Os adaptadores
registrados do NewPipe abrangem YouTube, SoundCloud, Bandcamp, PeerTube e media.ccc.de.
Esses adaptadores já existiam na dependência; não são cinco integrações novas.
A expansão desta versão é a descoberta de páginas, o tratamento de links
redirecionados, Unicode, MIME e a verificação mais ampla das capacidades reais.
A presença de um adaptador não garante que todos os links desse serviço funcionem.

Referências primárias:

- [Javadoc da versão fixada](https://teamnewpipe.github.io/NewPipeExtractor/javadoc/index.html).
- [Teste upstream Bandcamp](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.26.5/extractor/src/test/java/org/schabi/newpipe/extractor/services/bandcamp/BandcampStreamExtractorTest.java).
- [Teste upstream PeerTube](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.26.5/extractor/src/test/java/org/schabi/newpipe/extractor/services/peertube/PeertubeStreamExtractorTest.java).
- [Teste upstream media.ccc.de](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.26.5/extractor/src/test/java/org/schabi/newpipe/extractor/services/media_ccc/MediaCCCStreamExtractorTest.java).

## Validação em 29 de outubro de 2026

`scripts/resolver-regression.py` passou **77 asserções determinísticas**, mantendo
as 46 verificações anteriores. Os 31 novos casos cobrem fontes HTML, metadados,
resolução relativa/base, deduplicação, fallback após recurso inválido, MIME
falso, extensão incorreta, MIME alternativo, HEAD 405/GET, redirects, Unicode,
URLs proibidas, iframe, streaming segmentado, limite de resposta e cancelamento.
Resultado: `qa/resolver-0.3.0-deterministic.json`.

As consultas ao vivo usam apenas probes de 32 bytes, não downloads completos.
O relatório `qa/resolver-0.3.0-live.json` registra os resultados reais, incluindo
falhas. `qa/resolver-0.3.0-service-redirect.json` também confirma um redirect HTTP
local para o link Bandcamp, seguido pelo adaptador correto e bytes MP3 HTTP 206. A validação ponta a ponta do APK pertence ao relatório Android.

| Entrada pública | Resultado observado |
|---|---|
| YouTube móvel e music, vídeos públicos de teste | Formatos progressivos e MP3; bytes AAC HTTP 206 |
| Bandcamp, Teaganbear / Just for the Halibut | MP3 original, bytes HTTP 206; não inventa recodificação de um MP3 |
| PeerTube, vídeo What is PeerTube? no Framatube | Vídeo progressivo e opção MP3; bytes MP4 HTTP 206 |
| media.ccc.de, What's left for private messaging? | Formatos de áudio/vídeo; bytes MP3 HTTP 206 |
| Página HTML Video do W3Schools | **Nova descoberta HTML**: três opções; bytes MP4 HTTP 206 |
| SoundCloud, episódio público Open Minds de teste | Indisponível nesta conexão; `SOURCE_FAILURE`; não consta como sucesso verificado |

URLs assinadas de transferência e bytes de mídia de terceiros não são gravados
nos relatórios nem incluídos no APK ou no pacote de fontes. Os fixtures
locais deste harness são metadados de teste; a decodificação de áudio é validada
separadamente com áudio gerado localmente.
