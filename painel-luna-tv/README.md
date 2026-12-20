# Painel Luna TV v2.0

Launcher Android TV do Wellington, personalizado no Dante (foto dele na praia de fundo,
visual azul claro/branco): grade de apps instalados (favoritos com segurar OK), relógio,
clima de Crato (Open-Meteo), área inteligente (manhã: agenda+clima; conta vencendo:
alerta discreto sem valor; noite: modo descanso), agenda, atalho da Rádio da Luna,
notícias de anime (Jikan/MyAnimeList) e Pé-de-Meia **escondido por padrão** — nenhum
valor aparece de cara; OK revela, OK de novo esconde. Sem Telegram.
Nenhuma chave secreta no APK, só a publishable pública.

- applicationId: `br.com.painelluna`, versionCode 2, versionName 2.0
- Back pede confirmação antes de sair (e esconde o Pé-de-Meia se estiver aberto);
  declara categoria HOME/LEANBACK_LAUNCHER (pode ser definido como tela inicial).
- Build: GitHub Actions, pasta `painel-luna-tv/` no repo `Welintons/wsinforcrato`,
  release `painel-luna-tv-latest`.

## Agenda

A agenda lê a tabela `agenda_tv` no Supabase do Pé-de-Meia (colunas: `titulo`, `data`,
`hora`, `local`; leitura anônima, escrita só pela Luna/Wellington no banco).
Pra alimentar: pedir pra Luna lançar ("bota na agenda da TV: visita dia tal, tal hora")
ou inserir direto na tabela pelo painel do Supabase. Compromissos passados somem sozinhos.
