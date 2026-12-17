# WS Soluções — Site institucional

Site estático da **WS Soluções** (Wellington), empresa de serviços residenciais em **Crato e região**: câmeras e interfones, elétrica residencial, eletrodomésticos, Smart TV/Wi-Fi/informática e instalações residenciais.

HTML, CSS e JavaScript puros, sem framework e sem etapa de build. Responsivo, em português, nas cores da logo: azul-marinho `#123056` e azul vivo `#009ddc`.

## Estrutura

```
.
├── index.html    # Página única: hero, serviços, como funciona, orçamento, FAQ
├── styles.css    # Estilos e responsividade (menu mobile incluso)
├── script.js     # Menu mobile, pré-seleção de serviço e formulário -> WhatsApp
├── favicon.svg   # Símbolo WS em SVG
├── .gitignore
└── README.md
```

## Como rodar localmente

Não precisa instalar nada. Duas opções:

**Opção 1 — abrir o arquivo direto**

Abra o `index.html` no navegador (duplo clique). Funciona, mas alguns navegadores tratam melhor com servidor local.

**Opção 2 — servidor local (recomendado)**

Na pasta do projeto:

```bash
# Python 3
python3 -m http.server 8000
```

Depois abra <http://localhost:8000> no navegador.

No Termux (Android), o mesmo comando funciona dentro da pasta do projeto.

## Como publicar no GitHub Pages

Este site vive na subpasta `ws-solucoes/` do repositório
[`Welintons/wsinforcrato`](https://github.com/Welintons/wsinforcrato).

1. No repositório, vá em **Settings → Pages**.
2. Em **Build and deployment**, escolha **Deploy from a branch**.
3. Selecione a branch `main` e a pasta `/ (root)`. Salve.
4. Aguarde alguns minutos. O site fica em
   `https://welintons.github.io/wsinforcrato/ws-solucoes/`.

Para usar domínio próprio depois: em **Settings → Pages → Custom domain**, informe o domínio e configure o DNS conforme a documentação do GitHub Pages.

## Conteúdo e regras

O conteúdo segue o catálogo oficial de serviços da WS Soluções:

- **Anuncia:** câmeras Wi-Fi, sistemas DVR/NVR, configuração de câmeras, interfones; elétrica residencial; instalações (forro de PVC, suporte de TV, montagem de móveis, pequenos reparos com escopo definido); eletrodomésticos (micro-ondas, lavadora/tanquinho, air fryer, ventilador, fogão); Smart TV, Wi-Fi e informática.
- **Não anuncia:** energia solar, coifa/depurador, bebedouro/freezer/geladeira, caixa d'água, intervenções em 380V ou do lado da concessionária, atendimento 24h e cerca elétrica.
- **Regras comerciais no texto:** orçamento fechado antes de começar, materiais e peças discriminados, diagnóstico antes de qualquer promessa de conserto.
- Sem preços, prazos, horários ou avaliações inventados.

## Contato

- WhatsApp: botão e formulário abrem conversa com mensagem pré-preenchida.
- Instagram: [@ws.solucoes.crato](https://instagram.com/ws.solucoes.crato)

## Acessibilidade e SEO

- Labels em todos os campos do formulário, foco visível, link "pular para o conteúdo", textos alternativos/aria onde necessário.
- Meta description, Open Graph e `theme-color` configurados no `index.html`.
