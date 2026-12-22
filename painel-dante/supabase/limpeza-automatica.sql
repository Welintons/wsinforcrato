-- Limpeza automática Painel do Dante (aprovado 22/12/2026)
-- Escopo: SOMENTE comandos_tv já executados e fotos temporárias da TV.
-- NUNCA toca nas tabelas do Pé-de-Meia (caixas, dívidas, histórico etc.).

-- Estrutura pronta para foto temporária (ainda não usada pelo app).
-- RLS ligado e sem policies públicas: acesso só via service role
-- (Edge Function), até Wellington definir o fluxo de envio amanhã.
create table if not exists public.fotos_temporarias_tv (
  id uuid primary key default gen_random_uuid(),
  storage_bucket text not null default 'fotos-tv-temporarias',
  storage_path text not null,
  comando_id bigint references public.comandos_tv(id) on delete set null,
  criado_em timestamptz not null default now(),
  expira_em timestamptz not null default (now() + interval '1 day'),
  exibida_em timestamptz
);
alter table public.fotos_temporarias_tv enable row level security;

insert into storage.buckets (id, name, public)
values ('fotos-tv-temporarias', 'fotos-tv-temporarias', false)
on conflict (id) do nothing;

-- Prazos: foto já executada some em 1 dia (imagem temporária);
-- demais comandos executados somem em 7 dias. Pendentes nunca são tocados.
-- Metadados de foto expirada/exibida há mais de 1 dia também somem.
-- O arquivo no Storage é removido pela Edge Function limpeza-tv
-- (apagar linha de storage.objects direto deixaria o arquivo órfão).
create or replace function public.limpar_comandos_e_fotos_tv(p_incluir_fotos boolean default true)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  n_fotos_cmd int;
  n_cmd int;
  n_fotos_meta int := 0;
begin
  delete from public.comandos_tv
   where tipo = 'foto'
     and executado_em is not null
     and executado_em < now() - interval '1 day';
  get diagnostics n_fotos_cmd = row_count;

  delete from public.comandos_tv
   where executado_em is not null
     and executado_em < now() - interval '7 days';
  get diagnostics n_cmd = row_count;

  if p_incluir_fotos then
    delete from public.fotos_temporarias_tv
     where expira_em < now()
        or (exibida_em is not null and exibida_em < now() - interval '1 day');
    get diagnostics n_fotos_meta = row_count;
  end if;

  return jsonb_build_object(
    'comandos_foto_apagados', n_fotos_cmd,
    'comandos_apagados', n_cmd,
    'fotos_meta_apagadas', n_fotos_meta
  );
end;
$$;

revoke all on function public.limpar_comandos_e_fotos_tv(boolean) from public, anon, authenticated;

select cron.unschedule('limpeza-painel-dante')
 where exists (select 1 from cron.job where jobname = 'limpeza-painel-dante');

-- 06:17 UTC = 03:17 America/Sao_Paulo, todo dia.
select cron.schedule(
  'limpeza-painel-dante',
  '17 6 * * *',
  $$select public.limpar_comandos_e_fotos_tv(false)$$ -- reserva: só comandos; fotos são da Edge Function limpeza-tv (cron 06:07 UTC via pg_net)
);
