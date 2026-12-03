# Controles de mídia — 0.11.0

Aplicação da skill Emil Kowalski (`.agents/skills/emil-design-eng/SKILL.md`).
O objetivo é estabilidade dos comandos frequentes, estado legível e a mesma capa
que o arquivo reproduzido. O sistema desenha a superfície, sem animações próprias.

| Before | After | Why |
| --- | --- | --- |
| Ação parar podia ocupar o slot da próxima faixa ausente | Slots reservados para anterior/próxima; aleatório e repetir em ações extras | Os botões mantêm sua posição ao chegar ao fim da fila |
| Ícone de play genérico na notificação | Ícone musical próprio, capa até 512 px e metadados de exibição completos | Identificação clara e imagem mais nítida no painel do sistema |
| Anterior desativado na primeira música | Reinicia a faixa; volta na fila quando disponível e a posição está abaixo de três segundos | Comando útil também para uma faixa isolada |
| Música salva continuava identificada como online | Indicação No aparelho e decoder local associado ao mesmo URI canônico | A interface descreve a fonte que o player realmente prefere |
| Trocar fonte poderia reiniciar uma sessão de escuta | O mesmo relógio e a mesma qualificação de reprodução continuam | A operação não infla estatísticas nem contagem de reproduções |

Capturas reais de Android API 34 ficam em `qa/playback-preference-0.11.0/`.
São evidências do painel Android padrão, não capturas de um Samsung ou do Spotify.
