# Slasher 0.9.0 — validação

## Versão e build

- Pacote `com.slasher.app`, versionName `0.9.0`, versionCode `9`.
- Release: SHA-256 `ce3d628c5794e0bacec8aec2a2562268343cc6e400858ee0c1c7e5cef0c527e7`,
  2.250.330 bytes, Android 8/API 26+, target 34, sem `debuggable`.
- `assembleDebug`, `assembleRelease` e `lintDebug` offline aprovados.
  `build-0.9.0-final.txt` contém a execução; `lint-0.9.0-final.txt` registra
  zero erros e dez avisos. A primeira execução detectou uma chamada de rota
  disponível apenas em API 28; a guarda foi corrigida antes do build final.
- Certificado v2 SHA-256:
  `69c243c05db455a72b3b803833cc3109c1a5318efbb4861d8d5862fe5ea20c40`.
  A assinatura local de teste continua sendo usada, sem chave no ZIP de fontes.

## Transferência e letras

`range-regression-0.9.0.json`: **67 asserções aprovadas** sobre o motor real.
Inclui validadores e Content-Range, compressão, resposta vazia/truncada/excessiva,
falha rápida, cancelamento inclusive no último callback, temporários pré-existentes
e preservação de destinos não pertencentes à chamada. O hash das saídas válidas
corresponde aos bytes originais. A via paralela mantém quatro conexões.

`download-speed-0.9.0.json`: três rodadas alternadas por condição, payload
original de 64 MiB, motor anterior extraído do ZIP 0.8.0 e motor atual.
As doze saídas conferem por hash; 48/48 pedidos de dados validam If-Range.
As gravações do payload caem de 128 para 64 MiB. A mediana do tempo cai 8,3%
no servidor local limitado por conexão e 49,4% no caso local sem limitação.
As amostras lentas permanecem nos dados brutos. Isso mede Linux/localhost,
sem promessa de ganho fixo em um telefone ou na Internet.

`lyrics-motion-0.9.0.json`: **38 asserções aprovadas** compilando a política de
movimento e o parser LRC reais. Cobertura: progressão adjacente normal/2×,
pausa, seek para trás, versos pulados, amostras antigas, distâncias grandes,
retorno explícito, movimento desativado e janela curta. O painel usa uma
rolagem nativa nominal de 220 ms, curva `(0.23, 1, 0.32, 1)`, mantendo o
destaque no relógio real do player. O teste de host não mede frames do Android.

`production-inputs-0.9.0.json` registra os hashes finais. O provedor e o
armazenamento de letras da 0.8.0 não mudaram; a evidência histórica de busca,
edição, cache e sincronização permanece em `VALIDATION-0.8.0.md`, sem ser
apresentada como nova execução da 0.9.0.

## Interface web

**183/183 verificações aprovadas** em Chrome, com capturas versionadas:

| Suite | Aprovadas | Relatório |
|---|---:|---|
| Base/formatos/fila/ajustes | 63 | `.taste-skill/tests/regression-0.9.0/base-results.json` |
| Música/coleções | 75 | `.taste-skill/tests/music-0.9.0/results.json` |
| Busca | 45 | `.taste-skill/tests/search-0.9.0/results.json` |

As suites usam fixtures e bridge simulada para testar o HTML/JS; não provam a
renderização do player nativo, o codec nem a rede de um serviço externo.
Os servidores e navegadores temporários foram encerrados pelos runners.

## Player Android e referência

O relatório `android-player-0.9.0.json` contém **18 checks aprovados** e
as capturas em `player-0.9.0/`
registram a execução nativa separadamente. O APK instalado é conferido por
pull e SHA-256; áudio e LRC de QA são originais, sem resposta de provedor.
Os checks identificam o APK efetivamente testado. Layout e controles foram
verificados no primeiro candidato; o código desses componentes não mudou.
A rotação durante a leitura revelou um crash no cálculo de distância, quando
ambos os versos estavam fora das views realizadas. A expressão numérica
condicional podia desempacotar um `Integer` nulo antes do fallback. O release
final preserva o valor nulo com branches explícitos e então alinha sem animação.
O fluxo de letras afetado foi repetido no APK corrigido: movimento adjacente,
interrupção por arrasto, retorno explícito, seek para trás e animator scale zero
aprovados. O reproducer de rotação também passou, mantendo o leitor utilizável.
A observação final contém 129 amostras e movimento parcial de 292 para 287 pixels
em um verso de 81 pixels; não mede todos os frames nem a duração física exata.
O candidato anterior,
o crash e os resultados históricos ficam em `player-0.9.0/attempt-98dea59d/`
e `baseline-98dea59d730d3d63.json`; não são resultados do binário final.
O emulador é API 26 por software. A primeira observação foi interrompida
por lentidão/ANR do System UI e permanece em
`player-0.9.0/initial-observer-attempt.json`; os resultados finais descrevem
somente os checks efetivamente concluídos após a recuperação.

A captura inicial mostra capa real, fundo suavizado, identificação próxima à
base, timeline e botão branco de 80 dp, com contraste legível. O álbum de teste
se chama “Reprodução local”; esse metadado coincide legitimamente com o rótulo
de rota usado no Android 8. O app não inventa o aparelho da imagem de referência.
Os limites nativos em retrato, 320 dp e paisagem confirmam o botão de 80 dp e
alvos de pelo menos 48 dp nas ações verificadas. `portrait.png`, `320dp.png`
e `landscape.png`, com seus XMLs, preservam a observação. O ajuste de resolução
usado para reduzir o custo do emulador pode acrescentar barras à captura física;
as medidas em dp vêm dos limites reais da janela, não de uma imagem redimensionada.
O tema claro também foi conferido no APK final: a superfície de música mantém
contraste escuro sobre a capa e ícones brancos. Os MP3s puxados depois do fluxo
de letras têm os mesmos hashes dos originais anteriores à atualização.
Não há medição de FPS em aparelho físico nem teste de escuta neste ambiente.
A API 26 usa o fallback de rota; rotas reais por `getRoutedDevice` exigem API 28+
e reprodução ativa. O WebView antigo incluído nessa imagem de emulador e uma
nova consulta pública ao LRCLIB não fazem parte da execução nativa desta rodada.

`design/PLAYER_REFERENCE-0.9.0.md` distingue observação visual, implementação
própria e evidência REA. A imagem enviada não fornece o binário original.
REA inspecionou o inventário do APK anterior e do release atual; seu decompilador
Android não estava configurado. Não se atribui à referência o código do Slasher.
REA capturou a tela final em `rea-player-0.9.0/screen.png`; o bundle completo fica
em `rea-release-0.9.0-evidence.json`. A captura isolada não identifica o APK;
o pull/hash instalado e a Activity retomada a vinculam ao contexto desta execução.

## Fontes correspondentes

`source-bundle-0.9.0-final.json` e `source-build-0.9.0-final.txt` provam um build
limpo a partir de um ZIP de staging, extraído sem `.gradle`, `build` ou
`local.properties` do projeto. O build reutilizou somente o cache global de
dependências e o SDK instalado, offline; 46 tarefas foram executadas.

Todos os **86 inputs de produção**, incluindo 53 arquivos de `app/src`,
conferem com o projeto congelado. As **46 entradas descompactadas do APK** são
idênticas ao release e o certificado v2 confere. O hash do APK inteiro reconstruído
difere; não há afirmação de reprodutibilidade byte a byte do contêiner assinado.
O staging antecede os relatórios e capturas finais, portanto seu hash não é o
hash do ZIP final de distribuição. O empacotamento final preserva os releases
anteriores e inclui os relatórios concluídos.
