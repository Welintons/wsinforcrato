// upload-tv — envio seguro de foto temporária / papel de parede pra TV.
//
// O bucket fotos-tv-temporarias é PRIVADO e sem policy pública: o painel
// adm (chave pública) não escreve nele direto. Esta função recebe os
// bytes da imagem, valida tipo/tamanho, sobe com service role (só aqui
// dentro), gera URL assinada e grava o comando que o launcher v5 aceita:
//   foto         -> dados {url, legenda?}  (URL assinada de 1 dia;
//                    arquivo + metadado expiram em 1 dia, limpeza-tv)
//   papel_parede -> dados {url}            (URL assinada de 30 dias pra
//                    TV baixar e salvar local; NÃO entra na expiração de
//                    1 dia; ao trocar, o papel anterior é apagado aqui)
//
// Uso: POST /functions/v1/upload-tv?tipo=foto|papel_parede[&legenda=...]
//      corpo = bytes da imagem, Content-Type: image/jpeg|png|webp|gif
const BUCKET = "fotos-tv-temporarias";
const MAX_BYTES = 10 * 1024 * 1024; // launcher baixa no máximo 12 MB
const ASSINATURA_FOTO_S = 24 * 3600;
const ASSINATURA_PAPEL_S = 30 * 24 * 3600;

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

// Tipo real pelos primeiros bytes (não confia só no Content-Type).
function farejarImagem(b: Uint8Array): { mime: string; ext: string } | null {
  if (b.length >= 3 && b[0] === 0xff && b[1] === 0xd8 && b[2] === 0xff) {
    return { mime: "image/jpeg", ext: "jpg" };
  }
  if (
    b.length >= 8 && b[0] === 0x89 && b[1] === 0x50 && b[2] === 0x4e &&
    b[3] === 0x47
  ) return { mime: "image/png", ext: "png" };
  if (b.length >= 6 && b[0] === 0x47 && b[1] === 0x49 && b[2] === 0x46) {
    return { mime: "image/gif", ext: "gif" };
  }
  if (
    b.length >= 12 && b[0] === 0x52 && b[1] === 0x49 && b[2] === 0x46 &&
    b[3] === 0x46 && b[8] === 0x57 && b[9] === 0x45 && b[10] === 0x42 &&
    b[11] === 0x50
  ) return { mime: "image/webp", ext: "webp" };
  return null;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return json(405, { erro: "só POST" });

  const params = new URL(req.url).searchParams;
  const tipo = params.get("tipo") ?? "";
  if (tipo !== "foto" && tipo !== "papel_parede") {
    return json(400, { erro: "tipo precisa ser foto ou papel_parede" });
  }
  const legenda = (params.get("legenda") ?? "").slice(0, 200);

  const declarado = Number(req.headers.get("content-length") ?? 0);
  if (declarado > MAX_BYTES) {
    return json(413, { erro: "imagem grande demais (máximo 10 MB)" });
  }
  const bytes = new Uint8Array(await req.arrayBuffer());
  if (bytes.length === 0) return json(400, { erro: "imagem vazia" });
  if (bytes.length > MAX_BYTES) {
    return json(413, { erro: "imagem grande demais (máximo 10 MB)" });
  }
  const imagem = farejarImagem(bytes);
  if (!imagem) {
    return json(415, { erro: "arquivo não é imagem JPEG/PNG/WebP/GIF" });
  }

  const url = Deno.env.get("SUPABASE_URL");
  const key = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!url || !key) return json(500, { erro: "ambiente incompleto" });
  const auth = { apikey: key, Authorization: `Bearer ${key}` };
  const jsonAuth = { ...auth, "Content-Type": "application/json" };

  const prefixo = tipo === "foto" ? "foto" : "papel";
  const caminho = `${prefixo}/${crypto.randomUUID()}.${imagem.ext}`;

  // 1) Upload no bucket privado (service role; sem policy pública).
  const up = await fetch(`${url}/storage/v1/object/${BUCKET}/${caminho}`, {
    method: "POST",
    headers: { ...auth, "Content-Type": imagem.mime, "x-upsert": "false" },
    body: bytes,
  });
  if (!up.ok) return json(502, { erro: "falha no upload da imagem" });

  const apagarArquivo = async (paths: string[]) => {
    await fetch(`${url}/storage/v1/object/${BUCKET}`, {
      method: "DELETE",
      headers: jsonAuth,
      body: JSON.stringify({ prefixes: paths }),
    }).catch(() => {});
  };

  // 2) URL assinada que a TV usa pra baixar.
  const expiraS = tipo === "foto" ? ASSINATURA_FOTO_S : ASSINATURA_PAPEL_S;
  const sign = await fetch(
    `${url}/storage/v1/object/sign/${BUCKET}/${caminho}`,
    {
      method: "POST",
      headers: jsonAuth,
      body: JSON.stringify({ expiresIn: expiraS }),
    },
  );
  if (!sign.ok) {
    await apagarArquivo([caminho]);
    return json(502, { erro: "falha ao assinar a URL da imagem" });
  }
  const { signedURL } = await sign.json();
  const urlAssinada = `${url}/storage/v1${signedURL}`;

  // 3) Foto temporária: metadado com expiração de 1 dia (limpeza-tv apaga
  //    arquivo + metadado). Papel de parede NÃO entra aqui: não expira.
  let fotoMetaId: string | null = null;
  if (tipo === "foto") {
    const meta = await fetch(`${url}/rest/v1/fotos_temporarias_tv`, {
      method: "POST",
      headers: { ...jsonAuth, Prefer: "return=representation" },
      body: JSON.stringify({
        storage_bucket: BUCKET,
        storage_path: caminho,
        expira_em: new Date(Date.now() + 24 * 3600 * 1000).toISOString(),
      }),
    });
    if (!meta.ok) {
      await apagarArquivo([caminho]);
      return json(502, { erro: "falha ao registrar a foto temporária" });
    }
    fotoMetaId = (await meta.json())?.[0]?.id ?? null;
  }

  // 4) Comando no formato do launcher v5.
  const dados = tipo === "foto"
    ? { url: urlAssinada, ...(legenda ? { legenda } : {}) }
    : { url: urlAssinada };
  const cmd = await fetch(`${url}/rest/v1/comandos_tv`, {
    method: "POST",
    headers: { ...jsonAuth, Prefer: "return=representation" },
    body: JSON.stringify({ tipo, dados }),
  });
  if (!cmd.ok) {
    if (fotoMetaId) {
      await fetch(`${url}/rest/v1/fotos_temporarias_tv?id=eq.${fotoMetaId}`, {
        method: "DELETE",
        headers: auth,
      }).catch(() => {});
    }
    await apagarArquivo([caminho]);
    return json(502, { erro: "falha ao gravar o comando" });
  }
  const comandoId = (await cmd.json())?.[0]?.id ?? null;

  if (fotoMetaId && comandoId) {
    await fetch(`${url}/rest/v1/fotos_temporarias_tv?id=eq.${fotoMetaId}`, {
      method: "PATCH",
      headers: jsonAuth,
      body: JSON.stringify({ comando_id: comandoId }),
    }).catch(() => {});
  }

  // 5) Papel novo no ar: apaga os papéis anteriores (a TV já baixou o
  //    dela e guarda local; comando antigo pendente perde a URL e o
  //    mais novo vence). Melhor esforço: falha aqui não desfaz o envio.
  let aviso: string | undefined;
  if (tipo === "papel_parede") {
    try {
      const lista = await fetch(`${url}/storage/v1/object/list/${BUCKET}`, {
        method: "POST",
        headers: jsonAuth,
        body: JSON.stringify({ prefix: "papel/", limit: 100 }),
      });
      if (lista.ok) {
        const itens = await lista.json();
        const antigos = itens
          .map((i: { name: string }) => `papel/${i.name}`)
          .filter((p: string) => p !== caminho);
        if (antigos.length) await apagarArquivo(antigos);
      } else {
        aviso = "papel anterior não foi limpo agora";
      }
    } catch {
      aviso = "papel anterior não foi limpo agora";
    }
  }

  return json(201, { ok: true, id: comandoId, tipo, ...(aviso ? { aviso } : {}) });
});
