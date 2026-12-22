# Painel do Dante v4.4

## v4.4 — volume independente da campainha (22/12/2026)

- Wellington decidiu: o mini app da campainha tem **controle de volume
  independente** na página dele (barra + botões −/+, D-pad ◀ ▶ ajusta,
  foco dourado), salvo nesta TV e valendo só pra campainha.
- **Canal de NOTIFICAÇÃO**: o motor não força mais canal de alarme no
  máximo nem mexe no volume geral da TV ou no de mídia (nada de
  `setStreamVolume`). O nível é o volume independente sobre o canal de
  notificação do jeito que a TV já estiver.
- Pacote da campainha **v2.2** (página com o controle; `volume` do
  `config.json` = padrão 0.7 quando ainda não há ajuste salvo na TV).
  Ajuste fino futuro continua pelo pacote no GitHub, sem compilar.
- Versão visível na tela: v4.4 (versionCode 12). APK v4.3 guardado
  localmente até o Wellington confirmar a v4.4 na TV.

## v4.3 — campainha vira mini app do GitHub (22/12/2026)

- Wellington corrigiu: mini app — **incluindo a campainha** — vem
  instalado/atualizável do GitHub, igual pacote da loja. Som baixo se
  corrige atualizando o pacote, **sem compilar APK novo**.
- **Campainha é pacote** em `mini-apps/pacotes/campainha/` (v2.0): página,
  `config.json` (card, duração, som padrão) e os áudios já normalizados
  altos (voz da Luna e ding-dong, `.b64`). No APK fica só o motor nativo
  mínimo: segundo plano, pop-up sobre outros apps e tocar o som que o
  pacote mandar (canal de alarme no volume máximo durante o toque).
  Os `.b64` antigos continuam no repo, mas fora do APK.
- **Atualização de verdade:** subir a versão no `mini-apps/loja/catalogo.json`
  faz a loja mostrar **⬆ Atualizar**; além disso, mini apps já instalados
  (campainha inclusa) atualizam sozinhos do GitHub ao abrir o launcher e de
  hora em hora pelo serviço. Instalado roda offline; excluir apaga a cópia
  e não reinstala sozinho. Atualização baixa tudo numa pasta temporária e
  só troca se completar.
- Migração: TV com a campainha antiga (v4.1) aparece como v1.0 legada e
  baixa o pacote v2.0 sozinha na primeira abertura com internet.
- Versão visível na tela: v4.3 (versionCode 11). Este é o último APK dessa
  ponte; daqui pra frente campainha/mini apps atualizam pelo GitHub.

# Painel do Dante v4.1

Launcher Android TV do Wellington (antes Painel Luna TV; nome trocado em
21/12/2026). Ícone do app: a Luna fofinha aprovada por ele em 21/12
(arte gerada, PNG em todas as densidades + banner de TV; no repo os PNGs
moram como texto base64 em `android/app/src/main/icones-b64/` e o build
decodifica — o vetor antigo não é mais usado).

## v4.1 — redesign fofo, loja de verdade, sem modais (21/12/2026)

- **Design refeito com calma, estilo fofo pra tudo:** tela inicial com a
  Luna de avatar, relógio em cartão de vidro, módulos com ícones 3D
  desenhados (Apps, Agenda, Pé-de-Meia, Rádio, IPTV, Mini Apps), foco
  dourado bem visível de longe. Painel adm do celular no mesmo estilo.
- **Nada de modal:** Apps, Agenda, Pé-de-Meia, Rádio, IPTV, Mini Apps,
  loja, mini app aberto e até a tela de sair são páginas em tela cheia
  dentro do launcher.
- **Rádio animado:** disco girando, equalizador dançando e notinhas
  flutuando enquanto toca.
- **Loja de verdade, não simulação:** catálogo real em
  `mini-apps/loja/catalogo.json` (4 mini apps reais: Campainha nativa,
  Clima do Crato, Agenda da Família, Rádio do Cariri — pacotes em
  `mini-apps/pacotes/`). Instalar baixa o pacote do GitHub e copia pra
  dentro do launcher (armazenamento interno); instalado roda offline em
  página cheia. Excluir apaga a cópia (campainha nativa desativa de
  verdade). Sem internet: Luna triste "Tô sem internet…" com tentar de
  novo; instalados seguem offline.
- Versão visível na tela: v4.1 (versionCode 9). APK anterior v4.0
  guardado localmente até o Wellington confirmar a v4.1 na TV.

## v4.0 — IPTV, Mini Apps, campainha (21/12/2026)

- **Bug do clique duplo corrigido:** o OK que abre um módulo não vale mais
  dentro dele (trava de 900ms + foco inicial com atraso). Apertar OK em
  Apps abre a grade e não abre mais o primeiro app sozinho.
- **Barra de módulos:** Apps, Agenda, Pé-de-Meia, Rádio, **IPTV**,
  **Mini Apps**. Fora: Anime, Câmera (inteira, com mini player), emergência.
- **IPTV completo dentro do launcher:** canais ao vivo, filmes e séries
  (Xtream), categorias com a adulta oculta, busca, favoritos (segurar OK),
  continuar assistindo, episódios de série. Player nativo ExoPlayer em mini
  player com **Recarregar**, **Parar de verdade** (solta o player, nada
  rodando escondido) e tela cheia. Servidor caiu = tela bonita de reconexão.
  Servidor embutido; usuário/senha digitados uma vez na TV e salvos só nela
  (nada de credencial no APK nem no repositório público).
- **Mini Apps locais/offline + loja em tela cheia** dentro do launcher.
  Catálogo em `mini-apps/loja/catalogo.json` (por enquanto vazio); sem
  internet a loja mostra a Luna triste dizendo que tá sem internet.
  Instalar/excluir na loja, sem reinstalar o launcher.
- **Campainha** (mini app já instalado): comando do painel adm no celular
  (`mini-apps/adm/`) chega pelo Supabase (`comandos_tv`); serviço em segundo
  plano toca o som (ding-dong/voz da Luna, dentro do APK) e mostra o card
  "Wellington tá lá fora!" por cima de qualquer app. Manual, um toque por
  aperto. Painel adm mostra TV ligada/desligada com a hora do último sinal
  (`status_tv`). Permissões (notificação, sobreposição) pedidas na primeira
  abertura.
- **Pé-de-Meia tempo real só com o card aberto** (atualiza a cada 10s
  aberto; fechado, nenhuma consulta).
- **Interruptor de wakelock** e **apagar só a tela** pelo launcher (em Mini
  Apps). O botão Power do controle pode derrubar o wakelock — testar na TV.
- Versão visível na tela: v4.0 (versionCode 8). Build GitHub Actions,
  release `painel-luna-tv-latest`. APK anterior (v3.3) guardado localmente
  até o Wellington confirmar a v4.0 na TV.

# Painel Luna TV v3.3

Launcher Android TV do Wellington, personalizado no Dante (foto dele na praia de fundo,
visual azul claro/branco). Uso exclusivo na TV dele.

## Feedback pendente (2026-12-20 21:33, teste real na TV)

Wellington pausou o desenvolvimento: a v3.3 é a última por agora ("Não vamos
fazer apps agora"), retomar só quando ele pedir. Feedback guardado pra próxima
versão, sem corrigir ainda:

- **Bug da barra de Apps (duplo clique):** ao apertar OK em Apps, o modal de
  aplicativos abre e em seguida o primeiro app da lista abre sozinho, como se
  fosse um duplo clique — o mesmo OK que abre o modal continua valendo dentro
  dele. Correção planejada: travar/ignorar o clique por um instante ao abrir
  o modal (debounce de foco/clique), igual ao bug já corrigido no Pé-de-Meia.
- **Câmera v3.3 em teste:** ele foi testar a escolha de qualidade/stream leve
  logo depois desse feedback; resultado ainda não confirmado.

## v3.3 — escolha de qualidade da câmera + troca automática pro leve

Na TV do Wellington a câmera autenticou, mas o vídeo principal (HEVC
2304x2592) estourou o decodificador da TV (`ERROR_CODE_DECODER_INIT_FAILED`,
código 4001). Agora ele escolhe a qualidade:

- **Escolha de stream/resolução** depois do login: no modal da busca, após
  usuário/senha aparece o passo "Qual qualidade você quer?" — **Principal
  (stream 0)**, imagem maior, pode não abrir em TV fraca; **Secundário
  (stream 1)**, leve e recomendado pro mini player; **Extra leve (stream 2)**,
  se a câmera tiver. A mesma escolha existe na configuração manual.
- **Troca automática:** se o stream escolhido falhar por decodificador/
  capacidade (códigos 4001–4004, `EXCEEDS_CAPABILITIES`), o app tenta sozinho
  o próximo mais leve, avisa na tela que trocou por limitação da TV e salva a
  escolha que funcionou na configuração da TV.
- **Mini player prefere o leve** (stream 1); **tela cheia tenta o escolhido**
  e Voltar pro mini volta pro leve. Diagnóstico com motivo e URL mascarada
  continua, agora mostrando também qual stream foi tentado.
- Continua só o padrão XMEye/XM, config salva só na TV, nenhuma credencial
  real no código/APK. Config antiga sem escolha começa pelo stream leve.

## v3.2 — câmera simplificada: só o RTSP padrão dele

- Removidos os presets Intelbras/Dahua, Hikvision, Reolink e genéricos, e o
  seletor de modelo. Ficou **só o padrão XMEye/XM**:
  `rtsp://<IP>:554/user=<USUARIO>_password=<SENHA>_channel=0_stream=0&onvif=0.sdp?real_stream`,
  montado dos campos IP/porta/usuário/senha digitados na TV.
- Busca automática agora varre **só a porta 554** na sub-rede da TV (sem ONVIF
  nem outras portas). Ao apertar OK numa câmera encontrada, abre um **modal
  pedindo usuário e senha** (IP já preenchido da busca); confirmar salva só na
  TV, fecha o módulo e conecta no mini player. Voltar cancela o modal.
- Diagnóstico na tela: botão **🧪 Testar conexão** (só salva se conectar) e, ao
  falhar, a tela mostra o **motivo claro** — IP não responde/tempo esgotado,
  porta 554 fechada, usuário/senha recusados (401), stream não encontrado (404)
  ou erro do player com código — além da **URL tentada com a senha mascarada**
  e do detalhe técnico (senha sempre mascarada). Uma pré-checagem TCP no IP:554
  separa problema de rede de problema de login. Timeout RTSP de 10s.

## v3.1 — câmera XMEye/XM + tela sem estourar

- Novo preset de câmera **XMEye / XM** (`user=..._password=..._channel=0_stream=0&onvif=0.sdp?real_stream`),
  montado a partir de IP/porta/usuário/senha digitados na TV. A busca automática já
  seleciona esse preset quando encontra a porta 554 aberta.
- Correção de responsividade: margens seguras de overscan (~4%), filhos flex que
  encolhem sem empurrar os módulos pra fora, painéis com altura máxima e rolagem
  interna — a UI cabe em 1280x720 e 1920x1080 sem corte.

## v3.0 — módulos + câmera local

- **Tela inicial limpa:** foto do Dante, relógio/clima discretos no topo, área
  inteligente, favoritos (se houver) e **módulos em botões grandes arredondados**
  na parte inferior: 📺 Apps, 📅 Agenda, 🌱 Pé-de-Meia, 📻 Rádio, 📹 Câmera, 🎌 Anime.
  Os apps saíram da tela inicial e moram dentro do botão **Apps** (grade completa,
  favoritos com segurar OK).
- Cada módulo abre um painel navegável pelo controle (D-pad); **Voltar fecha** e
  devolve o foco pro botão do módulo.
- **Câmera local em mini player** no canto superior direito; OK abre tela cheia,
  Voltar volta pro mini. Vídeo RTSP nativo (ExoPlayer/Media3) sobre o WebView.
  Configuração no módulo Câmera: **busca automática na rede local** (ONVIF
  WS-Discovery + varredura das portas 554/8554/37777/8000/80 na sub-rede da TV)
  ou manual (IP, porta, usuário, senha, caminho RTSP por modelo:
  Intelbras/Dahua, Hikvision, Reolink, genéricas ou caminho digitado).
  A configuração fica **salva só na TV** (localStorage) — nenhuma credencial
  vai no APK nem pro repositório. Sem câmera configurada, o mini player mostra
  "Câmera — configurar". Erro de conexão é tratado com aviso e nova tentativa.
- **Relógio travado em America/Sao_Paulo (UTC-3)**, independente do fuso da TV
  (vale também pra data, agenda do dia e modo descanso).
- Pé-de-Meia **escondido por padrão**: nenhum valor na tela inicial; OK no módulo
  revela caixinhas/contas/despensa (Supabase), Voltar fecha e apaga os valores
  da tela. Sem PIN. Atualiza a cada 30s enquanto aberto.
- Agenda lê a tabela `agenda_tv` no Supabase (polling 30s). Rádio da Luna com
  player interno lendo só os JSONs do repo `Welintons/Radio`. Anime via
  Jikan/MyAnimeList. Clima de Crato via Open-Meteo. Área inteligente: manhã
  agenda+clima, alerta discreto de conta vencendo (sem valor), noite (após 22h)
  modo descanso. Sem Telegram. Nenhuma chave secreta no APK, só a publishable pública.
- applicationId: `br.com.painelluna`, versionCode 7, versionName 3.3 (versão
  visível no canto da tela inicial).
- Back nunca fecha direto: tela cheia da câmera → módulo aberto → confirmação
  de sair. Declara HOME/LEANBACK_LAUNCHER (pode ser a tela inicial).
- Build: GitHub Actions, pasta `painel-luna-tv/` no repo `Welintons/wsinforcrato`,
  release `painel-luna-tv-latest`.

## Agenda

A agenda lê a tabela `agenda_tv` no Supabase do Pé-de-Meia (colunas: `titulo`, `data`,
`hora`, `local`; leitura anônima, escrita só pela Luna/Wellington no banco).
Pra alimentar: pedir pra Luna lançar ("bota na agenda da TV: visita dia tal, tal hora")
ou inserir direto na tabela pelo painel do Supabase. Compromissos passados somem sozinhos.

## Câmera

A câmera precisa estar na mesma rede da TV e falar RTSP no padrão XMEye/XM
(`user=..._password=..._channel=0_stream=0&onvif=0.sdp?real_stream`, porta 554).
Se a busca não achar, confira se a câmera está ligada, no mesmo Wi-Fi/cabo da TV e
se o RTSP está habilitado nas configurações dela. Se achar mas não conectar, use
o botão Testar conexão e fotografe o diagnóstico (URL mascarada + erro do player).
