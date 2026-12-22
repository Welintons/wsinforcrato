# Preparo Supabase — Painel do Dante (Realtime + Edge Functions)
22/12/2026, autorizado pelo Wellington. Sem compilar APK, sem alterar dados do Pé-de-Meia.

## Feito e verificado
- Realtime habilitado (publicação `supabase_realtime`) em: `comandos_tv`, `status_tv`, `agenda_tv`, `caixas_financeiras`, `dividas_pendentes`.
- `replica identity full` nessas 5 tabelas (UPDATE/DELETE chegam com a linha antiga; ajuda filtros).
- Edge Function `comando-tv` publicada e ACTIVE (verify_jwt ligado): valida `tipo` numa lista permitida (campainha, recado, nota, radio, abrir_app, foto), limita tamanho de `dados`/texto e grava em `comandos_tv`. Código em `functions/comando-tv/index.ts`. A chave de serviço fica só no ambiente da função.
- Não testei enviando comando de verdade (acordaria a TV de madrugada); teste é com ele acordado.

## Já estava pronto
- Tabelas `comandos_tv` (id, tipo, dados jsonb, criado_em, executado_em), `status_tv` (id, ultimo_sinal, versao), `agenda_tv` (id, titulo, data, hora, local).
- RLS ligado em todas as tabelas públicas.

## Atenção (decisão dele, não mexi)
- As policies atuais são permissivas (ex.: `comandos_tv`/`status_tv` liberadas pro papel anon; caixas/dívidas têm policies de acesso total públicas além da "acesso da casa"). O Realtime respeita essas policies, então funciona já — mas apertar a segurança é decisão dele, porque pode quebrar TV/app se feito sem definir junto.

## O que a TV/painel adm precisam na compilação de amanhã
- TV: assinar Realtime (websocket) em `comandos_tv` (INSERT) em vez de polling; Pé-de-Meia/agenda assinam `caixas_financeiras`/`dividas_pendentes`/`agenda_tv` e atualizam a tela ao receber evento; `status_tv` continua como batimento (pode espaçar bem mais).
- Painel adm/Luna: mandar comando via Edge Function `comando-tv` (POST {tipo, dados}) em vez de inserir direto na tabela.
- Reconexão do websocket com backoff e busca dos comandos pendentes (`executado_em is null`) ao reconectar, pra nenhum comando se perder com a TV offline.

## Melhorias 1 e 2 (aprovadas 22/12, feitas sem compilar)
- **Limpeza automática** (só comandos executados + fotos temporárias; nunca tabelas do Pé-de-Meia):
  - Comando `foto` já executado some em **1 dia**; demais comandos executados em **7 dias**; pendentes nunca são tocados.
  - Estrutura de foto pronta: tabela `fotos_temporarias_tv` (RLS ligado, sem policies públicas — acesso via service role/Edge Function) + bucket privado `fotos-tv-temporarias`. Foto expira em 1 dia ou 1 dia após exibida.
  - Edge Function `limpeza-tv` ACTIVE: remove o arquivo do Storage pela API e depois roda `limpar_comandos_e_fotos_tv()` (SQL em `limpeza-automatica.sql`). Testada: apagou 0 (tudo recente).
  - pg_cron diário: `limpeza-fotos-tv` 06:07 UTC (03:07 -03) chama a função via pg_net; `limpeza-painel-dante` 06:17 UTC roda o SQL só de comandos como reserva.
- **Status da TV em tempo real no painel adm**: `mini-apps/adm/index.html` publicado (commit `1f3be82`), assina `status_tv` via Realtime (leitura inicial única, sem polling de 30s); redesenha a idade do sinal localmente a cada 15s sem rede. Verificado no GitHub Pages, hash idêntico ao local.
- Falta pra amanhã: TV assinar Realtime em `comandos_tv`, mandar foto pelo fluxo novo (upload pro bucket + registro em `fotos_temporarias_tv` + comando `foto`), e definir com ele se foto/painel ganham policies próprias ou seguem só via Edge Function.

## Backend foto/papel liberado (22/12 manhã, autorização de compilar/publicar)
- `comando-tv` v2 ACTIVE (verify_jwt): aceita `papel_parede`; foto/papel exigem `dados.url` https assinada do bucket privado `fotos-tv-temporarias` (URL externa recusada); `acao:padrao` recusado (launcher v5 só aceita {url}).
- Nova Edge Function `upload-tv` v1 ACTIVE (verify_jwt): POST `?tipo=foto|papel_parede[&legenda=]`, corpo = bytes da imagem (JPEG/PNG/WebP/GIF farejados, máx. 10 MB). Sobe com service role no bucket privado (sem policy pública), gera URL assinada e grava comando {url[,legenda]}. Foto: assinatura 24h + metadado em `fotos_temporarias_tv` expira em 1 dia (limpeza-tv). Papel: assinatura 30 dias, NÃO expira em 1 dia, papel anterior apagado ao trocar.
- Painel adm web e cópia APK: foto/papel via `upload-tv` (sem upload direto no bucket, sem insert direto); web ganhou a seção de papel de parede (paridade). Botão "voltar pro padrão" só avisa que a TV ainda não suporta.
- Verificado sem acordar a TV: só recusas de validação testadas (400/415), nenhum comando gravado.
