package br.com.painelluna;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Motor de mini apps do Painel do Dante (v4.3).
 *
 * Mini app é PACOTE vindo do GitHub (mini-apps/ no repo wsinforcrato):
 * a loja (ou a atualização automática dos já instalados) baixa o pacote,
 * copia pra dentro do launcher (files/miniapps/<id>/) e ele roda offline.
 * Atualizar o pacote no GitHub + subir a versão no catálogo = a TV baixa
 * sozinha, sem compilar APK novo. Vale pra campainha também: som, card e
 * comportamento moram no pacote; o nativo é só o motor (segundo plano,
 * pop-up, tocar o som que o pacote mandar).
 */
final class MiniApps {
    static final String BASE_GITHUB =
            "https://welintons.github.io/wsinforcrato/mini-apps/";
    static final String CATALOGO_URL = BASE_GITHUB + "loja/catalogo.json";
    private static final int MAX_ARQUIVO = 2_000_000;

    private MiniApps() {}

    static File pasta(Context ctx) {
        File d = new File(ctx.getFilesDir(), "miniapps");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static File pastaApp(Context ctx, String id) {
        return new File(pasta(ctx), id);
    }

    static boolean idValido(String id) {
        return id != null && id.matches("[a-z0-9][a-z0-9-]{0,40}");
    }

    private static boolean caminhoValido(String caminho) {
        return caminho != null
                && caminho.matches("[a-z0-9][a-z0-9/_.-]{0,80}")
                && !caminho.contains("..");
    }

    static boolean campainhaAtiva(Context ctx) {
        return ctx.getSharedPreferences("painel", Context.MODE_PRIVATE)
                .getBoolean("campainhaAtiva", true);
    }

    static String lerArquivo(File f) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new FileInputStream(f), StandardCharsets.UTF_8))) {
            String linha;
            while ((linha = r.readLine()) != null) sb.append(linha).append('\n');
        }
        return sb.toString();
    }

    private static void gravarArquivo(File f, String conteudo) throws Exception {
        File pai = f.getParentFile();
        if (pai != null && !pai.exists()) pai.mkdirs();
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(conteudo.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void apagarRecursivo(File f) {
        if (f == null || !f.exists()) return;
        File[] filhos = f.listFiles();
        if (filhos != null) for (File filho : filhos) apagarRecursivo(filho);
        f.delete();
    }

    private static String baixarTexto(String url) throws Exception {
        if (url == null || !url.startsWith(BASE_GITHUB)) {
            throw new IllegalArgumentException("url fora do GitHub dos mini apps");
        }
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setUseCaches(false);
        if (c.getResponseCode() != 200) throw new IllegalStateException("http");
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                c.getInputStream(), StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) > 0) {
                sb.append(buf, 0, n);
                if (sb.length() > MAX_ARQUIVO) throw new IllegalStateException("grande");
            }
        }
        return sb.toString();
    }

    /** Instalados de verdade (pacotes copiados) + campainha legada pré-v4.3. */
    static JSONArray listar(Context ctx) {
        JSONArray arr = new JSONArray();
        try {
            File[] pastas = pasta(ctx).listFiles();
            boolean campainhaPacote = false;
            if (pastas != null) {
                Arrays.sort(pastas);
                for (File pasta : pastas) {
                    File meta = new File(pasta, "app.json");
                    File html = new File(pasta, "index.html");
                    if (!pasta.isDirectory() || !meta.exists() || !html.exists()) continue;
                    try {
                        JSONObject o = new JSONObject(lerArquivo(meta));
                        o.put("id", pasta.getName());
                        if ("campainha".equals(pasta.getName())) campainhaPacote = true;
                        arr.put(o);
                    } catch (Exception ignored) {}
                }
            }
            // Migração: TV com a campainha antiga (nativa, v4.1) e sem pacote
            // ainda aparece como v1.0 legada, pra loja mostrar a atualização.
            if (!campainhaPacote && campainhaAtiva(ctx)) {
                JSONObject c = new JSONObject();
                c.put("id", "campainha");
                c.put("nome", "Campainha");
                c.put("versao", "1.0");
                c.put("tipo", "legado");
                arr.put(c);
            }
        } catch (Exception ignored) {}
        return arr;
    }

    static JSONObject metaInstalado(Context ctx, String id) {
        try {
            File meta = new File(pastaApp(ctx, id), "app.json");
            if (!meta.exists()) return null;
            return new JSONObject(lerArquivo(meta));
        } catch (Exception e) {
            return null;
        }
    }

    /** Compara versões "2.0" x "1.9": >0 se a é mais nova. */
    static int compararVersao(String a, String b) {
        String[] pa = (a == null ? "0" : a).split("\\.");
        String[] pb = (b == null ? "0" : b).split("\\.");
        for (int i = 0; i < Math.max(pa.length, pb.length); i++) {
            int va = i < pa.length ? numero(pa[i]) : 0;
            int vb = i < pb.length ? numero(pb[i]) : 0;
            if (va != vb) return va - vb;
        }
        return 0;
    }

    private static int numero(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); }
        catch (Exception e) { return 0; }
    }

    /**
     * Instala/atualiza de verdade: baixa index.html + arquivos do pacote do
     * GitHub numa pasta temporária e só troca a cópia interna se baixar tudo
     * (atualização que falha no meio não quebra o que já estava instalado).
     */
    static String instalar(Context ctx, String id, String pacoteUrl, String metaJson) {
        File temporaria = null;
        try {
            if (!idValido(id)) return "erro";
            JSONObject meta = new JSONObject(metaJson == null ? "{}" : metaJson);
            String html = baixarTexto(pacoteUrl);
            if (!html.toLowerCase().contains("<html")) return "erro";

            temporaria = new File(pasta(ctx), ".tmp-" + id);
            apagarRecursivo(temporaria);
            if (!temporaria.mkdirs()) return "erro";
            gravarArquivo(new File(temporaria, "index.html"), html);

            JSONArray arquivos = meta.optJSONArray("arquivos");
            if (arquivos != null) {
                for (int i = 0; i < arquivos.length(); i++) {
                    JSONObject arq = arquivos.getJSONObject(i);
                    String caminho = arq.optString("caminho", "");
                    if (!caminhoValido(caminho)) return "erro";
                    gravarArquivo(new File(temporaria, caminho),
                            baixarTexto(arq.optString("url", "")));
                }
            }
            meta.put("id", id);
            gravarArquivo(new File(temporaria, "app.json"), meta.toString());

            File destino = pastaApp(ctx, id);
            File antiga = new File(pasta(ctx), ".old-" + id);
            apagarRecursivo(antiga);
            if (destino.exists() && !destino.renameTo(antiga)) return "erro";
            if (!temporaria.renameTo(destino)) {
                if (antiga.exists()) antiga.renameTo(destino);
                return "erro";
            }
            apagarRecursivo(antiga);
            if ("campainha".equals(id)) {
                ctx.getSharedPreferences("painel", Context.MODE_PRIVATE).edit()
                        .putBoolean("campainhaAtiva", true).apply();
            }
            return "ok";
        } catch (Exception e) {
            apagarRecursivo(temporaria);
            return "erro";
        }
    }

    /** Exclui de verdade: apaga a cópia interna. Campainha excluída não volta sozinha. */
    static String excluir(Context ctx, String id) {
        try {
            if (!idValido(id)) return "erro";
            File pasta = pastaApp(ctx, id);
            apagarRecursivo(pasta);
            if ("campainha".equals(id)) {
                ctx.getSharedPreferences("painel", Context.MODE_PRIVATE).edit()
                        .putBoolean("campainhaAtiva", false).apply();
            }
            return pasta.exists() ? "erro" : "ok";
        } catch (Exception e) {
            return "erro";
        }
    }

    /** Abre o mini app instalado a partir da cópia interna (offline). */
    static String abrir(Context ctx, String id) {
        try {
            if (!idValido(id)) return "";
            File html = new File(pastaApp(ctx, id), "index.html");
            if (!html.exists()) return "";
            return lerArquivo(html);
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Atualização automática: busca o catálogo no GitHub e atualiza os mini
     * apps JÁ instalados com versão mais nova (inclui migrar a campainha
     * legada pro pacote). Mini app excluído não é reinstalado. Roda em
     * segundo plano; sem internet, não faz nada e o instalado segue offline.
     */
    static void atualizarInstalados(Context ctx) {
        try {
            JSONObject catalogo = new JSONObject(baixarTexto(CATALOGO_URL));
            JSONArray apps = catalogo.optJSONArray("apps");
            if (apps == null) return;
            for (int i = 0; i < apps.length(); i++) {
                JSONObject app = apps.getJSONObject(i);
                String id = app.optString("id", "");
                if (!idValido(id) || !"pacote".equals(app.optString("tipo", ""))) continue;
                JSONObject instalado = metaInstalado(ctx, id);
                boolean migrarCampainha = instalado == null
                        && "campainha".equals(id) && campainhaAtiva(ctx);
                if (instalado == null && !migrarCampainha) continue;
                String versaoInstalada = migrarCampainha
                        ? "1.0" : instalado.optString("versao", "0");
                if (compararVersao(app.optString("versao", "0"), versaoInstalada) > 0) {
                    instalar(ctx, id, app.optString("pacoteUrl", ""), app.toString());
                }
            }
        } catch (Exception ignored) {}
    }
}
