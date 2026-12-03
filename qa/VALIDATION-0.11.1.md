# Validação — Slasher 0.11.1

Correção solicitada: ícone Próxima ausente na notificação da One UI.
APK final: `fd12a3757b12f422af87e94c683f50669b2fb582fd5867ec620be076a0756a87`.

## Reprodução do defeito antes da alteração

- `notification-next-0.11.1/red/report.json`: no APK 0.11.0, a asserção que exige
  ACTION_SKIP_TO_NEXT na sessão de uma música falhou. A execução alcançou a
  reprodução real de um MP3 e a falha foi a ausência do comando, sem erro de setup.
- `.taste-skill/tests/notification-next-0.11.1-red/results.json`: a interface real
  não enviava os resultados da busca para a ponte de playback; a asserção de fila
  falhou antes da implementação.
- Uma verificação adicional reproduziu o risco de uma música da cápsula herdar
  a busca aberta. O contexto da busca agora é passado explicitamente somente
  por seus controles Ouvir e Ouvir agora.

## Resultados finais

| Verificação | Resultado |
| --- | --- |
| Instrumentação Android API34 real | 10 checks PASS |
| Chrome/interface real com bridge simulada | 124 checks PASS |
| Repositório de música real com doubles Android | 492 checks PASS |
| Catálogo online e estatísticas mensais reais | 83 checks PASS |
| Build debug/release offline | PASS |
| Lint debug | zero erros, dez avisos existentes |
| Gradle testDebugUnitTest | NO-SOURCE, sem testes JUnit no módulo |

A instrumentação usa dois MP3 sintetizados originais já baixados e associados a
URIs canônicos. Não substitui resolvedores ou controles por mocks. Ela verifica
MediaController, MediaSession, notificação clássica, a ponte MainActivity real,
ordem dos resultados, avanço para o segundo MP3, disponibilidade da faixa para
playlists, retorno à primeira música e proteção de pausa/posição no fim da fila.
Os hashes dos MP3 no aparelho permaneceram idênticos depois da reprodução.

`notification-next-0.11.1/quick-settings.png` mostra o painel Android com Próxima
visível ao lado da barra de progresso. `media-session.txt` foi capturado enquanto
a sessão estava ativa. A captura foi inspecionada visualmente. O aparelho de teste
é um AVD API34; não é um Samsung físico. A imagem enviada pelo usuário foi
preservada em `design/notification-next-reference-0.11.1.jpg`.

O callback Próxima mantém a faixa quando a fila termina. O botão continua visível,
mas não baixa ou inventa outra música. Ouvir pela busca passa sua sequência real;
reprodução por cápsula mantém seu contexto próprio. A fila nativa valida origem,
elimina duplicados, reserva o selecionado e respeita limites de tamanho.

A revisão independente não encontrou problemas críticos, importantes ou menores.
O build limpo de extração de fontes é registrado em `source-bundle-0.11.1-final.json`.
A verificação final de APK, assinatura, CRC, igualdade de todos os arquivos de fontes,
checksums e preservação das versões antigas fica em `dist/verification-0.11.1.json`.
