# Catálogo online e playlists — 0.10.0

`OnlineTrack` valida uma identidade estável de vídeo público do YouTube. Links
HTTPS conhecidos são convertidos para `https://www.youtube.com/watch?v=<id>`;
domínios parecidos, credenciais, portas diferentes, playlists e IDs inválidos
são recusados. Uma referência salva nunca contém o endereço assinado do stream.

`MusicRepository` mantém `tracks` para arquivos locais e `onlineTracks` para
referências online. Playlists e álbuns podem misturar os dois tipos. Salvar uma
música online grava somente título, artista, duração e referências validadas de
capa; não cria arquivo de áudio. A reprodução de uma referência online exige
rede e disponibilidade na origem. Remover uma coleção não remove arquivos.

O catálogo guarda até 1.000 referências. Ao atingir esse limite, remove apenas
metadados antigos que não pertencem a nenhuma coleção. Uma referência usada em
playlist/álbum é protegida; se todas estiverem protegidas, uma nova inclusão
retorna erro. Os limites existentes continuam: 500 arquivos locais consultados,
100 coleções, 200 membros por coleção e fila de até 50 músicas dentro do orçamento
de serialização. A faixa selecionada sempre é incluída na fila.

Cada instância do repositório captura a conta na construção. Visitante usa o
nome histórico `slasher_music_v1`, preservando seus dados anteriores. Uma conta
Google verificada usa `slasher_music_v1_google_<hash-do-sub>`. Não há cópia
implícita da biblioteca do visitante. Um callback antigo mantém seu namespace
original mesmo que o login mude durante a consulta.

## Resolver de reprodução

`OnlineAudioResolver` reutiliza o NewPipe e o cliente HTTP existentes, em worker.
Resolve o vídeo novamente a cada reprodução, seleciona áudio HTTP progressivo
compatível e retorna o endereço somente em memória ao motor. Não converte nem
grava mídia. URLs de mídia exigem HTTPS, porta padrão, domínio GoogleVideo e
ausência de credenciais. Manifestos e faixas incompatíveis não são anunciados
como áudio reproduzível.

A seleção prefere a maior taxa real entre MP3, AAC/M4A, FLAC e WAV compatíveis;
na mesma taxa, M4A tem preferência. Não troca a taxa real por um rótulo de
320 kbps: o formato de transporte é independente da opção de download MP3.
Restrições de idade, ao vivo e falhas da origem têm erros explícitos. A interrupção
da thread cancela o trabalho; o serviço também protege callbacks por geração.

## Evidência

- `qa/music-regression-0.10.0.json`: 492 asserções anteriores aprovadas no
  repositório real após a ampliação.
- `qa/online-music-0.10.0.json`: validação de URLs/metadados, catálogo persistente,
  playlist mista, isolamento por conta, callbacks antigos, proteção/limites e
  seleção de streams, além da agregação mensal.
- `qa/online-music-live-0.10.0.json`: resolução pública real com NewPipe 0.26.5,
  usando o vídeo de teste `jNQXAC9IVRw`. Retornou áudio MP4 progressivo, duração
  de 19 segundos e taxa de origem de 130.171 bps. O ensaio não baixou o payload
  de mídia nem provou decodificação no Android; o endereço assinado foi omitido.

Esses testes não significam compatibilidade permanente com todos os resultados
do YouTube. A verificação Android do player e a integração da interface são
registradas separadamente pela rodada de release.
