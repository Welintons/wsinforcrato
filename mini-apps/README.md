# Mini Apps — Painel do Dante

Pasta dos mini apps do launcher de TV do Wellington (Painel do Dante).
A loja dentro do launcher é de verdade: busca o catálogo e os pacotes
daqui (GitHub Pages), instala copiando pra dentro do launcher e o mini
app instalado roda offline. Excluir remove a cópia da TV.

- `loja/catalogo.json` — catálogo real da loja (página em tela cheia
  dentro do launcher). O app lê
  https://welintons.github.io/wsinforcrato/mini-apps/loja/catalogo.json
  quando tem internet; sem internet, mostra a Luna triste
  ("Tô sem internet…") e os instalados seguem funcionando offline.
- `pacotes/clima-crato/` — Clima do Crato (Open-Meteo, última leitura
  guardada pra offline).
- `pacotes/agenda-familia/` — Agenda da Família (tabela `agenda_tv`).
- `pacotes/radio-cariri/` — Rádio do Cariri (catálogo da Rádio da Luna).
- `pacotes/campainha/` — Campainha como pacote do GitHub (v2.0): página,
  `config.json` (card/duração/som) e áudios normalizados altos. O APK tem
  só o motor (segundo plano, pop-up, tocar o som do pacote). Atualizar =
  subir a versão no catálogo; a TV baixa sozinha ou pela loja, sem APK novo.
- `pacotes/ws-play/` — WS Play (v1.0): play IPTV estilo Cloud WEB refeito
  por cima da lista Xtream (Início com destaques/Em alta/continuar,
  filmes, séries com temporadas/episódios, ao vivo em três colunas com
  EPG, minha lista e busca; categoria adulta oculta). Vídeo toca no
  player nativo do launcher pela ponte; login salvo só na TV. Atualiza
  pelo GitHub, sem compilar APK.
- `campainha/` — nota antiga da campainha (histórico).
- `adm/` — painel adm só no celular, estilo fofo com a Luna: tocar a
  campainha, escolher o som, mandar recado pra TV e ver se a TV está
  ligada (último sinal). https://welintons.github.io/wsinforcrato/mini-apps/adm/

Cada mini app tem ícone desenhado e nome próprios, versão, descrição e
permissão declarada no catálogo. Pacote pode ter `arquivos` extras no
catálogo (ex.: config e sons da campainha), baixados junto na instalação.
Versão maior no catálogo = loja mostra Atualizar e os já instalados
atualizam sozinhos do GitHub. Nada de mini app fictício na loja: só
entra o que existe e funciona de verdade.
