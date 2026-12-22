// comando-tv — recebe um comando validado e grava em comandos_tv.
// A TV assina comandos_tv via Realtime e executa na hora (sem polling).
// A chave de serviço fica só no ambiente da função; nunca vai pro cliente.
//
// foto/papel_parede: o launcher v5 espera dados.url (e legenda na foto).
// A URL precisa ser uma URL assinada do bucket privado
// fotos-tv-temporarias — quem gera é a Edge Function upload-tv, que faz
// o upload com service role. URL externa qualquer é recusada, pra TV
// nunca baixar arquivo de origem desconhecida por comando.
const TIPOS = new Set([
  "campainha",
  "recado",
  "nota",
  "radio",
  "abrir_app",
  "foto",
  "papel_parede",
  "chamada_celular",
]);

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type",
};

function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...cors, "Content-Type": "application/json" },
  });
}

// URL de imagem válida: https, no próprio projeto Supabase e assinada
// dentro do bucket privado das fotos da TV.
function urlImagemValida(valor: unknown, supabaseUrl: string): boolean {
  if (typeof valor !== "string" || valor.length === 0 || valor.length > 2048) {
    return false;
  }
  let u: URL;
  try {
    u = new URL(valor);
  } catch {
    return false;
  }
  if (u.protocol !== "https:") return false;
  if (u.host !== new URL(supabaseUrl).host) return false;
  return u.pathname.startsWith(
    "/storage/v1/object/sign/fotos-tv-temporarias/",
  );
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return json(405, { erro: "só POST" });

  const url = Deno.env.get("SUPABASE_URL");
  const key = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!url || !key) return json(500, { erro: "ambiente incompleto" });

  let payload: { tipo?: unknown; dados?: unknown };
  try {
    payload = await req.json();
  } catch {
    return json(400, { erro: "JSON inválido" });
  }

  const tipo = typeof payload.tipo === "string" ? payload.tipo : "";
  if (!TIPOS.has(tipo)) return json(400, { erro: "tipo não permitido" });

  const dados = payload.dados ?? {};
  if (typeof dados !== "object" || Array.isArray(dados)) {
    return json(400, { erro: "dados precisa ser objeto" });
  }
  if (JSON.stringify(dados).length > 4000) {
    return json(400, { erro: "dados grande demais" });
  }
  const d = dados as Record<string, unknown>;
  for (const campo of ["texto", "legenda", "titulo"]) {
    const v = d[campo];
    if (v !== undefined && (typeof v !== "string" || v.length > 500)) {
      return json(400, { erro: `${campo} inválido` });
    }
  }

  if (tipo === "foto" || tipo === "papel_parede") {
    // "Voltar pro papel padrão" ainda não existe no launcher v5 (ele só
    // aceita {url}); recusar aqui evita comando pendente pra sempre na TV.
    if (d.acao === "padrao") {
      return json(400, { erro: "papel padrão ainda não suportado pela TV" });
    }
    if (!urlImagemValida(d.url, url)) {
      return json(400, {
        erro:
          "url inválida: envie a imagem pela função upload-tv (URL assinada do bucket fotos-tv-temporarias)",
      });
    }
  }

  const resp = await fetch(`${url}/rest/v1/comandos_tv`, {
    method: "POST",
    headers: {
      apikey: key,
      Authorization: `Bearer ${key}`,
      "Content-Type": "application/json",
      Prefer: "return=representation",
    },
    body: JSON.stringify({ tipo, dados }),
  });
  if (!resp.ok) return json(502, { erro: "falha ao gravar comando" });
  const rows = await resp.json();
  return json(201, { ok: true, id: rows?.[0]?.id ?? null, tipo });
});
