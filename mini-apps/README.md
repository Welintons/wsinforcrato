# Mini Apps — Painel do Dante

Pasta dos mini apps do launcher de TV do Wellington (Painel do Dante).

- `loja/catalogo.json` — catálogo da loja interna do launcher (tela cheia,
  local/offline; por enquanto vazio). O app lê este arquivo em
  https://welintons.github.io/wsinforcrato/mini-apps/loja/catalogo.json
  quando tem internet; sem internet, mostra a Luna triste.
- `adm/` — painel adm só no celular: tocar a campainha, escolher o som,
  mandar recado pra TV e ver se a TV está ligada (último sinal).
  https://welintons.github.io/wsinforcrato/mini-apps/adm/
- `campainha/` — descrição do mini app Campainha (já vem instalado no APK,
  roda offline; o comando chega pelo Supabase, tabela `comandos_tv`).

Cada mini app tem ícone e nome próprios, pode ser instalado/excluído na loja
sem reinstalar o launcher, e declara sua permissão (ex.: campainha usa
pop-up sobre outros apps). Mini app instalado não depende de internet.
