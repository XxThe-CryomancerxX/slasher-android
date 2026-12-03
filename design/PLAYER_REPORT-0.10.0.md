# Slasher 0.10.0 — capa nítida

O feedback do usuário apontou que a capa virava apenas uma mancha de cor no
fundo. O problema era concreto: a preparação reduzia a imagem a 96 pixels e
aplicava dois passes de blur antes de ampliá-la para toda a tela.

| Antes | Depois | Por quê |
|---|---|---|
| Imagem de 96 pixels com blur | Imagem original limitada a 1024 pixels, sem blur | Preserva detalhes que já existem na capa |
| Capa legível apenas na miniatura de 52 dp | Capa grande no espaço superior, além da identidade compacta | Permite reconhecer a imagem da música |
| Crop da imagem inteira no fundo | Capa principal usa contain, respeitando a proporção da origem | Evita cortar rostos e capas retangulares |
| Área superior muito vazia em retrato | Capa se ajusta ao espaço acima do transporte | Usa a área para conteúdo real |
| Possível pressão de controles em janelas baixas | Capa principal some quando não cabe, mantendo os controles acessíveis | Preserva os alvos e o comportamento em paisagem |
| Apenas a miniatura liberava sua referência na saída | Miniatura, capa principal e backdrop são liberados pela UI | Mantém o ciclo de vida coerente ao girar/trocar a tela |

`ArtworkBackdrop` mantém o preparo limitado fora da interface, com proteção por
geração e cancelamento. Não decodifica, filtra ou busca imagem em cada frame.
A origem é a mesma imagem do arquivo ou a capa real fornecida pelo resolvedor;
não há imagem de artista fabricada nem promessa de recuperar detalhe ausente.
Os scrims de contraste continuam estáticos sobre o fundo da capa.

A observação nativa API 26 mede a capa principal em **268×268 dp** no retrato
compacto de teste. O botão principal continua em **80 dp**, e as ações verificadas
mantêm alvos de **48 dp**. Retrato, paisagem e rotação com letras passaram.
As capturas ficam em `qa/online-music-0.10.0/portrait-320dp.png`, `landscape.png`
e `online-playing.png`. O fixture geométrico é original e está embutido no MP3;
o teste online usa a imagem real retornada pela origem pública.

O emulador por software teve uma interrupção do System UI e um cache de
acessibilidade temporariamente indisponível. A Activity continuava retomada,
respondia ao toque e sua main thread estava ociosa no Looper. A recuperação do
observador foi registrada separadamente; isso não é uma medição de FPS físico.
`qa/android-online-music-0.10.0.json` preserva os resultados e a procedência do APK.
