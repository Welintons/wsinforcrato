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
- `campainha/` — Campainha nativa (já vem no APK; instalar na loja
  ativa, excluir desativa o serviço dela).
- `adm/` — painel adm só no celular, estilo fofo com a Luna: tocar a
  campainha, escolher o som, mandar recado pra TV e ver se a TV está
  ligada (último sinal). https://welintons.github.io/wsinforcrato/mini-apps/adm/

Cada mini app tem ícone desenhado e nome próprios, versão, descrição e
permissão declarada no catálogo. Nada de mini app fictício na loja: só
entra o que existe e funciona de verdade.
