# Slasher changelog

## 4.5.3

- A faixa atual tem um executor dedicado. O rádio de faixas anteriores é cancelado ao trocar de música ou de fila.
- Se a origem recusar a reprodução com HTTP 403, o player encerra a tentativa e oferece a página de origem quando disponível.
- Atualiza a biblioteca de extração NewPipeExtractor para a v0.27.2.
- A preparação da próxima faixa é agendada perto do fim. O crossfade deixa de consultar a posição em intervalos curtos quando pausado ou desativado.
- O atualizador revalida o APK em cache antes de liberá-lo. O empacotamento do feed exige o certificado aprovado da versão anterior.
- Controles de áudio se adaptam à fonte ampliada e o botão Letras tem alvo de toque de pelo menos 48 dp.
- A Conta Slasher mostra o estado da sincronização e referências sem mídia local. O Backup portátil tem uma opção para verificar o ZIP.
- A sincronização legada com o Google Drive preserva alterações pendentes quando a pasta do backup desaparece ou é substituída.
- O mix diário tem modos Mais conhecidas e Mais descoberta, motivos de seleção e redução temporária de peso para faixas puladas repetidamente.
- O guia de build indica a plataforma Android 36 e os Build Tools separadamente.

## 4.5.2

- Ao deslizar entre abas, a página atual e a próxima acompanham o dedo. A velocidade e a direção no fim do gesto determinam se a troca continua ou volta ao ponto de partida.
- Corrigimos o salto ao soltar o dedo e preservamos a rolagem das páginas e das listas horizontais. A retrospectiva também acompanha o arrasto.
- Otimizamos as animações de listas, capas, miniplayer, perfil e cápsula. A interface evita redesenhar elementos que continuam iguais.
- No Android 12 ou superior, o Slasher solicita até 120 Hz durante a interação nas telas compatíveis, incluindo o player de áudio, a fila e as letras. A preferência é temporária e respeita a economia de bateria e as animações desativadas. A taxa efetiva depende do aparelho e do sistema.

## 4.5.1

- O Início ganhou a seção Para você, com até dez músicas da biblioteca, incluindo faixas online salvas. O mix considera seu histórico e favoritos, dá espaço a artistas diferentes e respeita as músicas e os artistas que você ocultou.
- Toque em uma capa para começar por essa música ou em Tocar mix para ouvir a seleção. Se houver poucas faixas, escolha um estilo para buscar músicas.
- O Início e a aba Música compartilham o mix diário. Removemos o painel de armazenamento disponível do Início.

## 4.5

- O Início reúne a busca, os arquivos recentes e os atalhos para o mix e a cápsula. A navegação flutuante acompanha o gesto de deslizar.
- Música, playlists, álbuns, vídeos, sites, downloads e biblioteca ganharam novas listas, capas, filtros, ilustrações e controles.
- O player de música e vídeo, a fila, as letras, os controles de áudio e o navegador usam o novo visual. O miniplayer mantém as ações de reprodução à mão.
- Renovamos o acesso à conta, o perfil, a comunidade, as retrospectivas e os ajustes. Corrigimos um conflito que escondia os detalhes da cápsula.
- A interface respeita o tema, as cores escolhidas e as preferências de movimento e transparência reduzidos.
- A sequência após a busca reconhece mais versões da mesma faixa para evitar repetições. Tocar e pausar um resultado exige menos leituras da biblioteca.

## 4.4.1

- O player começa a preparar o áudio online enquanto salva a fila. A música pode começar com menos áudio em memória.
- A próxima música é preparada antes do fim da atual, sem esperar a capa. A transição padrão dura dois segundos e preserva a duração já escolhida, inclusive zero.
- Ao tocar em Próxima, o player faz uma transição curta se a faixa já estiver pronta. Caso contrário, suaviza a saída e a entrada do áudio.

## 4.4

- Ao tocar em uma música na busca, o Slasher prepara até 15 próximas faixas em segundo plano. A posição nos resultados não define a sequência.
- A seleção combina sugestões da faixa, gênero, favoritos, histórico de escuta e variedade de artistas. Filtra versões repetidas e respeita músicas e artistas ocultos.
- Escolhas manuais têm prioridade. Se não houver opções compatíveis, a reprodução termina sem acrescentar resultados aleatórios.
- A busca de letras reconhece mais rótulos de vídeos e traduções.

## 4.3.5

- A ilha do player de música agora fica abaixo da barra de status e do recorte da câmera, com uma margem extra de 10 dp.
- Relógio, bateria e notificações continuam visíveis. Os controles respeitam também a área de navegação do Android.

## 4.3.4

- Player de música mais compacto, com a capa próxima dos controles e menos bordas.
- Capas horizontais e verticais mantêm a proporção original sem as faixas extras do quadro quadrado.
- Fundo com desfoque mais leve e cores mais visíveis. Títulos com artista repetido e rótulos de vídeo ficam mais curtos no player.

## 4.3.3

Painéis inferiores mais compactos no player de música, nos vídeos e no miniplayer. A busca de letras reconhece melhor nomes de arquivos, títulos de vídeos e participações. Mantém resultados válidos se a consulta por letras sincronizadas falhar.

## 4.3.2

Transições mais suaves ao tocar ou deslizar entre abas. O indicador acompanha o dedo, e os controles de vídeo, as capas, as letras, as janelas e as cápsulas ganharam movimentos mais suaves. A interface respeita a opção de reduzir movimento.

## 4.3.1

Deslize para a esquerda ou para a direita para mudar de aba. O conteúdo e o indicador da barra inferior acompanham o gesto. Arrastos curtos retornam à aba atual. A navegação respeita a preferência de movimento reduzido.

## 4.3

- Mantém a aba **Vídeos** com Descobrir, Salvos, No aparelho e Links salvos.
- O navegador identifica várias mídias na página, prioriza vídeos ativos e descarta links repetidos e fragmentos comuns. **Assistir no Slasher** abre o player sem fechar a página. **Baixar** abre os formatos disponíveis para arquivos compatíveis.
- Adiciona reprodução de transmissões públicas HLS e DASH no player. O download de playlists segmentadas não está disponível.
- Os mixes musicais valorizam a frequência e o retorno às músicas ao longo de três meses. Uma sessão longa tem peso limitado. O cálculo reúne escutas de vários aparelhos antes de aplicar os pesos e evita consultas repetidas à biblioteca.
- **Ajustes → Aparência → Cor de fundo** permite escolher um tom independente da cor de destaque. O padrão é neutro. Barras, janelas e controles do player ganharam mais transparência e desfoque. A opção **Reduzir transparência** continua disponível.

## 4.2.1

- A aba **Vídeos → Descobrir** pesquisa vídeos públicos do YouTube e mostra os resultados na própria tela.
- **Assistir** reproduz vídeos compatíveis no player sem criar um download. **Baixar** continua disponível como ação separada.
- Links de vídeo compatíveis podem ser assistidos no seletor de formatos. Quando a reprodução não está disponível, o player oferece a opção de abrir a origem.

## 4.2

- Remodela Início, biblioteca, navegação, ajustes e janelas com uma base preta, novas proporções e vidro fosco.
- Usa capas da biblioteca nos mixes e como fundo desfocado do miniplayer quando há capa disponível.
- Reorganiza o player de música com capa em destaque e um painel translúcido para a faixa, a linha do tempo e os comandos.
- Adiciona painéis de vídeo com desfoque do próprio quadro quando o Android disponibiliza a imagem. Os controles ficam transparentes e mostram o vídeo ao redor.
- Respeita a opção de reduzir transparência do Slasher e a preferência de movimento do sistema.

## 4.1.1

- Restaura a capa desfocada como fundo do player, com a capa principal nítida e contraste nos controles.
- Corrige o botão de repetição para alternar entre desligada, faixa atual e fila. O número 1 aparece ao repetir a faixa.
- Traz de volta o tema preto, com barras e janelas translúcidas sobre conteúdo desfocado e opção de reduzir transparência.
- Usa gênero, artista e histórico para recomendar faixas da biblioteca, alternar artistas e reunir cópias da mesma gravação sob títulos de vídeo diferentes.
- Usa a API 4 já implantada para perfil e amizades.

## 4.1

- Mixes por estilo usam o histórico recente e dados de gênero para montar seleções independentes em **Música → Descobrir**. Cada mix pode ser reproduzido a partir de uma faixa e salvo em Playlists.
- O perfil permite editar o nome de exibição, escolher uma imagem, copiar o nome de usuário e controlar convites e compartilhamento.
- Convites exatos por nome de usuário, aprovação entre amigos e controles para remover ou bloquear. Amigos aceitos podem optar por mostrar as faixas mais ouvidas e montar um mix em dupla.
- Interface redesenhada na biblioteca, nas janelas e nos reprodutores. Temas claro e escuro, acentos personalizados e opção de reduzir transparência continuam disponíveis em **Ajustes → Aparência**.
- O painel de perfil e amigos requer a API de contas 4. Login e sincronização da biblioteca continuam compatíveis com a API 3.

## 4.0

- Use Slasher username and password sign-in and a one-time recovery code. The official PythonAnywhere address is configured at installation.
- Restore playlists, favorites, listening history and saved media references on the same account. Slasher can relink local files by fingerprint or reopen compatible saved links.
- Update directly from the public 3.5.0 app. Users can export their previous Google or guest library into the new account using **Backup portátil**.
- Keep the username migration option for accounts created by email in the server previews.

## 4.0.2 (username and library sync preview)

- Create an account and sign in with a username and password. Save a one-time recovery code to reset a forgotten password. A new code replaces the previous one after each reset.
- Migrate an existing verified Slasher email account to a username while keeping its original profile ID and local library.
- Restore playlists, favorites, listening summaries, saved media links and audio or video references when signing in to the same profile and server. Relink accessible device files or use the saved link to download them again.
- Sync in the foreground and from **Conta Slasher → Sincronizar biblioteca**. The PythonAnywhere backend can run without an email provider after existing email accounts migrate.

## 4.0.1 (hosted account preview)

- Connect Android to a PythonAnywhere HTTPS address without Tailscale or a custom certificate.
- Run the existing Slasher account service through PythonAnywhere, with persistent SQLite storage and Resend verification emails for approved inboxes.
- Retain the Windows connection file option for private testing.

## 4.0.0 (private server preview)

- Slasher opens on a full-screen native login when no Slasher account is saved. Registration, email verification, and password recovery are accessible from that screen.
- New accounts can choose an email code for future logins. Email ownership is always verified at signup. Existing accounts keep two-step verification enabled until they change it with their password and an emailed code.
- The private APK can connect using the Windows server's connection file and installs separately from the stable app.
- The server's account database migration preserves existing logins and account IDs.
- Fixed older monthly capsule views that treated recorded months as empty and returned incomplete fields for months with no listening.

## 3.6.0

- The private server build uses Slasher accounts for registration, sign-in, and password recovery. Sign-in requires an email verification code each time a new session is established.
- The previous Android library remains available for portable backup. Import that backup into a verified Slasher account to move playlists and history on this device.
- The Windows account server supports transactional email over SMTP and serves account requests over HTTPS on the private network.

## 3.5.0-account-preview.2

- The separate Android test build brings the private account flow up to the 3.5.0 playback, playlist, and recap code.
- Verified test accounts can restore a session after restarting the app. Refresh credentials rotate and are stored using an Android Keystore key. Reusing an old refresh credential, signing out, or resetting the password revokes the affected sessions.
- The verification dialog shows the resend cooldown. The standard Google account and Drive features are available in the public app.
- Background lyrics requests retain Android's retry delay. If the scheduler reaches its quota, queued requests stay available for a later retry instead of crashing the app.
- On Android 15 and later, the main app header and navigation stay clear of the system bars, keeping the account and settings buttons accessible.

## 3.5.0

- Playlist covers follow the saved first track. Slasher loads previously unseen embedded artwork when needed and keeps a custom cover until the owner removes it.
- The update feed is checked on launch and periodically when connected. Android can show one notification for each new compatible release. Manual checks remain in **Ajustes → Atualizações**.
- Monthly and annual recaps use the period's most-listened-to playable track as a soundtrack. Users can mute it and export a 1080 × 1920 image of any card, including the summary.
- Playlist edits now refresh the open page so the card, track order, and displayed artwork show the saved changes.
- A local account test harness and an API and migration contract are available to developers. The shipped app still uses Google sign-in. Slasher accounts require the production server and official email sender.

[Previous releases](https://github.com/XxThe-CryomancerxX/slasher-updates/releases)
