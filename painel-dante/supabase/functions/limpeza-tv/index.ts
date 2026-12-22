// limpeza-tv — remove fotos temporárias expiradas do Storage e roda a
// limpeza de comandos já executados (função SQL limpar_comandos_e_fotos_tv).
// Escopo: só comandos_tv executados e fotos temporárias. Nunca Pé-de-Meia.
// Acionada pelo pg_cron (pg_net) 1x/dia; disparar manualmente só acelera
// a limpeza do que já expirou, por isso não exige segredo além da apikey.
const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type",
};

function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...cors, "Content-Type": "application/json" },
  });
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return json(405, { erro: "só POST" });
  if (!req.headers.get("apikey")) return json(401, { erro: "sem apikey" });

  const url = Deno.env.get("SUPABASE_URL");
  const key = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!url || !key) return json(500, { erro: "ambiente incompleto" });
  const headers = {
    apikey: key,
    Authorization: `Bearer ${key}`,
    "Content-Type": "application/json",
  };

  // Fotos expiradas ou exibidas há mais de 1 dia.
  const limite = new Date(Date.now() - 24 * 3600 * 1000).toISOString();
  const filtro =
    `or=(expira_em.lt.${new Date().toISOString()},exibida_em.lt.${limite})`;
  const respFotos = await fetch(
    `${url}/rest/v1/fotos_temporarias_tv?select=id,storage_bucket,storage_path&${filtro}`,
    { headers },
  );
  if (!respFotos.ok) return json(502, { erro: "falha ao listar fotos" });
  const fotos = await respFotos.json();

  // Remove os arquivos do Storage (API própria; nunca direto na tabela).
  const porBucket = new Map<string, string[]>();
  for (const f of fotos) {
    const lista = porBucket.get(f.storage_bucket) ?? [];
    lista.push(f.storage_path);
    porBucket.set(f.storage_bucket, lista);
  }
  for (const [bucket, paths] of porBucket) {
    const resp = await fetch(`${url}/storage/v1/object/${bucket}`, {
      method: "DELETE",
      headers,
      body: JSON.stringify({ prefixes: paths }),
    });
    if (!resp.ok) {
      // Não apaga metadado se o arquivo não saiu: tenta de novo amanhã.
      return json(502, { erro: "falha ao remover arquivo do storage" });
    }
  }

  // Apaga metadados das fotos + comandos executados antigos (SQL).
  const respRpc = await fetch(
    `${url}/rest/v1/rpc/limpar_comandos_e_fotos_tv`,
    { method: "POST", headers, body: "{}" },
  );
  if (!respRpc.ok) return json(502, { erro: "falha na limpeza SQL" });
  const resultado = await respRpc.json();

  return json(200, { ok: true, arquivos_removidos: fotos.length, ...resultado });
});
