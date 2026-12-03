# Validação — Slasher 0.11.0

APK: `c4e037014bd0a196916025844e58499a3466183b8f5314337742754d82cd9659`.
Versão 0.11.0/código 11, pacote com.slasher.app, minSdk 26, targetSdk 34,
release sem flag debuggable. A assinatura SHA-256 continua
`69c243c05db455a72b3b803833cc3109c1a5318efbb4861d8d5862fe5ea20c40`.

## Resultados

| Verificação | Resultado | Evidência |
| --- | --- | --- |
| Build debug/release + lint offline com JDK 17 | PASS; zero erros, dez avisos existentes de lint | build-0.11.0-final.txt |
| Associação de arquivo concluído, caminhos e catálogo real | 36 checks PASS | download-preference-0.11.0.json |
| Repositório de música real | 492 checks PASS | music-regression-0.11.0.json |
| Catálogo online, seleção e agregação mensal reais | 83 checks PASS | online-music-0.11.0.json |
| Interface Chrome com bridge simulada | 122 checks PASS | frontend-0.11.0.json |
| Instrumentação separada, Android API 34 real | 21 checks PASS | android-download-preference-0.11.0.json |
| Build de extração limpa do ZIP, sem cache local do projeto | PASS; 145 entradas descompactadas idênticas às do APK | source-bundle-0.11.0-final.json |

A instrumentação substitui somente a resolução do provedor por um stream HTTP
loopback de áudio sintetizado original. O serviço, decoder, foco de áudio,
listener de conclusão, repositório, sessão e notificação são código de produção.
Ela não é embutida no APK Slasher. Esse teste não afirma disponibilidade de um
provedor público nem reprodução em um Samsung físico.

A troca pausada preservou **12.000 ms**. A troca tocando passou de **18.164 ms**
para **18.639 ms**, dentro da margem de preparação. Velocidade 1,5x, pausa,
repetição e aleatório foram preservados. A cápsula contabilizou **7.995 ms** reais
e **uma** reprodução na escuta que atravessou streaming e arquivo local. Os MP3
foram comparados por SHA-256 no aparelho depois de tocar e permaneceram idênticos.

O painel real do Android recebeu capa incorporada no MP3, título, artista,
duração, posição, sessão ativa e cinco ações. Reservas de slots e os comandos de
aleatório/repetir foram verificados pelo MediaController. A captura
`playback-preference-0.11.0/quick-settings.png` mostra o painel do Android; a captura
`native-player.png` mostra o player Slasher. `media-session.txt` e `notification.txt`
foram capturados enquanto o serviço ainda estava ativo, antes de a instrumentação
terminar o processo.

A verificação de arquivo exclui download incompleto, conversão, falha, cancelamento,
MP4, arquivo ausente/vazio, caminho parcial e symlink para fora do diretório. Usa o
ID original do vídeo, sem associar por título. Ao remover os bytes, a referência
online e a playlist continuam válidas. Disponibilidade local não persiste um
ponteiro obsoleto no catálogo. As contas continuam isoladas.

## Proveniência e limites

O usuário confirmou diretamente em 6/11/2026 que o login Google funciona no S26
Ultra. Essa confirmação de uso real é separada dos testes automatizados; não foi
simulada nem realizada pelo agente. O client ID e o certificado são os mesmos da
versão 0.10.0. A One UI controla o desenho final da notificação; esta validação não
promete aparência pixel a pixel igual ao Spotify.

A preparação do decoder pode produzir uma breve interrupção na troca de fonte;
não há crossfade ou promessa de áudio gapless. Arquivos importados ou registros
sem sourcePage conhecido não são associados automaticamente. O sistema continua
com dados de conta locais, sem sincronização em nuvem.

A revisão final encontrou um agendamento que reiniciava seu prazo a cada progresso
de outro download. Isso podia adiar a troca até a transferência concorrente parar.
O serviço agora agenda uma única verificação pendente com prazo fixo de 250 ms.
A regressão nativa mantém o download concluído e publica progresso de uma
transferência independente a cada 100 ms durante quatro segundos, verificando que
a troca acontece antes do fim dessas atualizações. No APK final, a troca ocorreu
em **300 ms**, após três atualizações, enquanto o burst continuava ativo.

O primeiro teste de navegador tinha uma expectativa incorreta sobre uma terceira
música já adicionada à playlist; o fixture foi corrigido e as 122 verificações
passaram. A repetição do teste nativo inicialmente encontrou dados da própria
rodada anterior; o runner agora limpa somente as preferências de música no AVD
exclusivo, antes de criar seus fixtures. Não foram necessários ajustes de produção
para esses problemas do harness.

O ZIP de staging prova os inputs de produção congelados e antecede relatórios
finais. O APK reconstruído tem o mesmo conteúdo de todas as entradas; o contêiner
APK completo não é byte a byte idêntico. O pacote final é verificado separadamente
em `dist/verification-0.11.0.json`, com CRC, checksums, igualdade de todos os arquivos
selecionados e preservação de releases anteriores.
