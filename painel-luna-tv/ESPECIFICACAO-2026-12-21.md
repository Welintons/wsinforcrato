# Painel do Dante — especificação combinada em 21/12/2026

Estado: **v4.0 construída em 21/12/2026 à noite; v4.1 na mesma noite com redesign fofo completo (launcher, loja, painel adm, ícones desenhados, ícone Luna fofinha aprovada), loja de verdade buscando catálogo/pacotes do GitHub, nada de modal (tudo página em tela cheia), rádio animado. Pendente teste na TV real.**
Ícone do app: a Luna (cabelo prateado, orelhinhas e rabinho azuis, olhos azuis).
Nome: **Painel do Dante** (21/12: tirar "Luna" do nome do painel).
Base: manter o que já funciona no painel atual (**agenda com próximo compromisso na tela**, clima do Crato, Rádio da Luna, modo descanso etc.) e corrigir o clique duplo do botão Apps.

## Entra
- **IPTV completo dentro do launcher** (canais ao vivo, filmes e séries), player nativo, com botão de parar que fecha de verdade (nada rodando em segundo plano à toa) e recarregar. Base de referência é o painel que ele já usa; refazer nosso sistema por cima da lista. Ocultar categoria adulta/PIN (Dante na sala). Credenciais nunca registradas em arquivo.
- **Campainha manual**: Wellington manda o comando no chat de fora de casa, a TV toca uma vez por aperto (nada automático) e mostra card grande "Wellington tá lá fora". Motivo: às vezes a Mila não ouve ele lá fora. Sons: ding-dong e voz da Luna já feitos (`workspace/your_files/campainha-luna.wav`, `campainha-voz-luna.mp3`); outros sons ele vai pegar da internet (latido sintetizado saiu robô).
- **Permissões na primeira abertura**: aparecer sobre outros apps, rodar em segundo plano e notificação pop-up, pra campainha tocar mesmo com outro app aberto.
- **Painel adm só no celular** (HTML, mesmo hospedeiro do miolo web): trocar som da campainha, recado pra TV, foto de fundo, recarregar/parar IPTV. A TV atualiza sozinha.
- **Status da TV no painel adm**: o launcher manda um sinal periódico; o painel mostra "TV ligada/desligada" com a hora do último sinal.
- **Pé-de-Meia na TV em tempo real só com o card aberto**: opção de deixar aberto/visível ou escondido revelando no OK. A consulta ao banco (atualização ~10s) só acontece enquanto o card estiver aberto na tela; fechou, para tudo — otimização pra não travar a TV.

## Sai
- Módulo **Anime** — fora.
- Módulo **Câmera** — fora por inteiro (não só o mini player).
- Botão de **emergência** — fora; a campainha fica.

## Tela apagada com Wi-Fi vivo (decidido 21/12 à noite)
- **Interruptor de wakelock no launcher**: Wellington liga quando quer a campainha ativa com a tela apagada. Wakelock parcial segura processador e Wi-Fi acordados; gasta um pouco mais que standby normal (ele disse que não tem problema). Testar na TV dele se o sistema não mata o app em segundo plano.
- **Botão Power do controle pode não respeitar**: Power manda pra standby de verdade e o wakelock pode cair, depende da TV. Jeito garantido: apagar só a tela pelo próprio launcher (botão "apagar tela" no launcher), sem apertar o Power.
- ADB serve pra testar manter tela acordada (modo desenvolvedor), mas o wakelock com tela apagada quem segura é o app.
- Alternativas citadas e não escolhidas: Wake on LAN / "ligar pela rede" se a TV tiver; TV Box separada sempre ligada acordando a TV pelo HDMI.

## Rede de fora de casa
- **Tailscale não embute no nosso APK** (é app separado, com VPN própria). Caminho: instalar o Tailscale na TV uma vez, deixar logado, e o launcher usa essa rede pra campainha e painel adm funcionarem de fora de casa.
