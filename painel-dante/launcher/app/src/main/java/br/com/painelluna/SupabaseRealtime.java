package br.com.painelluna;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Cliente WebSocket mínimo (RFC 6455) + protocolo Phoenix do Supabase
 * Realtime, sem biblioteca externa (launcher leve, v5.0).
 *
 * Assina INSERT em public.comandos_tv. Reconecta sozinho com backoff
 * exponencial (2s, 4s, 8s... teto 60s, com jitter) e avisa o serviço a
 * cada (re)conexão pra ele buscar comandos pendentes — nenhum comando se
 * perde com a TV offline. Heartbeat Phoenix a cada 25s.
 *
 * ATENÇÃO (não testado em TV real): handshake TLS, frames fragmentados,
 * ping/pong e payloads grandes foram implementados com cuidado, mas só o
 * teste na TV confirma. Ver relatório de preparo da v5.
 */
final class SupabaseRealtime {
    private static final String TAG = "PainelDanteRT";
    private static final String HOST = "vaskkqtlqpljmbujyoaq.supabase.co";
    private static final String CAMINHO = "/realtime/v1/websocket?apikey="
            + CampainhaService.SUPABASE_KEY + "&vsn=1.0.0";
    private static final String TOPICO = "realtime:public:comandos_tv";
    private static final long BACKOFF_MIN_MS = 2000;
    private static final long BACKOFF_MAX_MS = 60000;

    interface Ouvinte {
        /** INSERT em comandos_tv (linha completa). Chamado fora da thread principal. */
        void aoReceberComando(JSONObject registro);
        /** Canal entrou (phx_reply ok) ou reconectou: buscar pendentes. */
        void aoConectar();
    }

    private final Ouvinte ouvinte;
    private final AtomicBoolean ativo = new AtomicBoolean(false);
    private final AtomicInteger refs = new AtomicInteger(0);
    private final SecureRandom aleatorio = new SecureRandom();
    private volatile Socket socket;
    private volatile OutputStream saida;
    private volatile boolean conectado = false;
    private ScheduledExecutorService agendador;

    SupabaseRealtime(Ouvinte ouvinte) {
        this.ouvinte = ouvinte;
    }

    synchronized void iniciar() {
        if (ativo.get()) return; // guarda de instância: nunca dois clientes
        ativo.set(true);
        agendador = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "realtime-agendador");
            t.setDaemon(true);
            return t;
        });
        agendador.scheduleWithFixedDelay(this::heartbeatPhoenix, 25, 25, TimeUnit.SECONDS);
        Thread t = new Thread(this::lacoConexao, "realtime-websocket");
        t.setDaemon(true);
        t.start();
    }

    synchronized void parar() {
        ativo.set(false);
        conectado = false;
        fecharSocket();
        if (agendador != null) agendador.shutdownNow();
    }

    private void lacoConexao() {
        long backoff = BACKOFF_MIN_MS;
        while (ativo.get()) {
            try {
                conectarEAssinar();
                backoff = BACKOFF_MIN_MS; // conexão boa zera o backoff
                lerFrames(); // bloqueia até cair/fechar
            } catch (Exception e) {
                Log.w(TAG, "Realtime caiu: " + e.getMessage());
            } finally {
                conectado = false;
                fecharSocket();
            }
            if (!ativo.get()) break;
            long espera = backoff + aleatorio.nextInt(1000);
            Log.w(TAG, "Reconectando Realtime em " + espera + "ms");
            try {
                Thread.sleep(espera);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            backoff = Math.min(backoff * 2, BACKOFF_MAX_MS);
        }
    }

    private void conectarEAssinar() throws Exception {
        SSLSocketFactory fabrica = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket s = (SSLSocket) fabrica.createSocket();
        s.connect(new InetSocketAddress(HOST, 443), 10000);
        s.setSoTimeout(70000); // > 2 heartbeats: silêncio total = conexão morta
        s.startHandshake();
        socket = s;
        InputStream entrada = new BufferedInputStream(s.getInputStream());
        saida = s.getOutputStream();

        byte[] chaveBytes = new byte[16];
        aleatorio.nextBytes(chaveBytes);
        String chave = android.util.Base64.encodeToString(
                chaveBytes, android.util.Base64.NO_WRAP);
        String pedido = "GET " + CAMINHO + " HTTP/1.1\r\n"
                + "Host: " + HOST + "\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + chave + "\r\n"
                + "Sec-WebSocket-Version: 13\r\n"
                + "\r\n";
        saida.write(pedido.getBytes(StandardCharsets.UTF_8));
        saida.flush();

        String status = lerLinha(entrada);
        if (status == null || !status.contains(" 101")) {
            throw new IOException("Upgrade recusado: " + status);
        }
        String linha;
        while ((linha = lerLinha(entrada)) != null && !linha.isEmpty()) {
            // consome cabeçalhos da resposta
        }
        // Guarda a entrada pro laço de leitura (mesmo stream bufferizado).
        entradaAtual = entrada;

        JSONObject config = new JSONObject()
                .put("broadcast", new JSONObject().put("ack", false).put("self", false))
                .put("presence", new JSONObject().put("key", ""))
                .put("postgres_changes", new JSONArray().put(new JSONObject()
                        .put("event", "INSERT")
                        .put("schema", "public")
                        .put("table", "comandos_tv")));
        JSONObject payload = new JSONObject()
                .put("config", config)
                .put("access_token", CampainhaService.SUPABASE_KEY);
        enviarTexto(new JSONObject()
                .put("topic", TOPICO)
                .put("event", "phx_join")
                .put("payload", payload)
                .put("ref", String.valueOf(refs.incrementAndGet()))
                .put("join_ref", "1")
                .toString());
        conectado = true;
        Log.i(TAG, "Realtime conectado, join enviado");
        // Busca pendentes já na conexão (dedupe no serviço evita repetir);
        // o phx_reply ok dispara outra busca por segurança.
        ouvinte.aoConectar();
    }

    private volatile InputStream entradaAtual;

    private void lerFrames() throws Exception {
        InputStream entrada = entradaAtual;
        ByteArrayOutputStream fragmento = null;
        while (ativo.get()) {
            int b0 = entrada.read();
            if (b0 < 0) throw new IOException("Servidor fechou a conexão");
            int b1 = lerByte(entrada);
            boolean fin = (b0 & 0x80) != 0;
            int opcode = b0 & 0x0F;
            boolean mascarado = (b1 & 0x80) != 0;
            long tamanho = b1 & 0x7F;
            if (tamanho == 126) {
                tamanho = (lerByte(entrada) << 8) | lerByte(entrada);
            } else if (tamanho == 127) {
                tamanho = 0;
                for (int i = 0; i < 8; i++) tamanho = (tamanho << 8) | lerByte(entrada);
            }
            if (tamanho < 0 || tamanho > 4_000_000) {
                throw new IOException("Frame grande demais: " + tamanho);
            }
            byte[] mascara = mascarado ? lerExato(entrada, 4) : null;
            byte[] dados = lerExato(entrada, (int) tamanho);
            if (mascara != null) {
                for (int i = 0; i < dados.length; i++) dados[i] ^= mascara[i % 4];
            }
            switch (opcode) {
                case 0: // continuação de fragmento
                    if (fragmento != null) {
                        fragmento.write(dados);
                        if (fin) {
                            tratarMensagem(fragmento.toString("UTF-8"));
                            fragmento = null;
                        }
                    }
                    break;
                case 1: // texto
                    if (fin) {
                        tratarMensagem(new String(dados, StandardCharsets.UTF_8));
                    } else {
                        fragmento = new ByteArrayOutputStream();
                        fragmento.write(dados);
                    }
                    break;
                case 8: // close
                    throw new IOException("Servidor mandou close");
                case 9: // ping -> pong com o mesmo payload
                    enviarFrame(0xA, dados);
                    break;
                default: // pong e binário: ignora
                    break;
            }
        }
    }

    private void tratarMensagem(String texto) {
        try {
            JSONObject msg = new JSONObject(texto);
            String evento = msg.optString("event", "");
            JSONObject payload = msg.optJSONObject("payload");
            if (payload == null) return;
            if ("postgres_changes".equals(evento)) {
                JSONObject dados = payload.optJSONObject("data");
                if (dados == null) return;
                if (!"INSERT".equals(dados.optString("type", ""))) return;
                JSONObject registro = dados.optJSONObject("record");
                if (registro != null) ouvinte.aoReceberComando(registro);
            } else if ("phx_reply".equals(evento)) {
                String status = payload.optString("status", "");
                if ("ok".equals(status)) {
                    Log.i(TAG, "Canal comandos_tv assinado");
                    ouvinte.aoConectar();
                } else {
                    Log.w(TAG, "phx_reply não-ok: " + texto);
                }
            } else if ("phx_error".equals(evento) || "phx_close".equals(evento)) {
                Log.w(TAG, "Canal caiu (" + evento + "), forçando reconexão");
                fecharSocket(); // o laço reconecta com backoff
            }
        } catch (Exception e) {
            Log.w(TAG, "Mensagem Realtime ilegível: " + e.getMessage());
        }
    }

    private void heartbeatPhoenix() {
        if (!conectado) return;
        try {
            enviarTexto(new JSONObject()
                    .put("topic", "phoenix")
                    .put("event", "heartbeat")
                    .put("payload", new JSONObject())
                    .put("ref", "hb" + refs.incrementAndGet())
                    .toString());
        } catch (Exception e) {
            Log.w(TAG, "Heartbeat falhou, forçando reconexão: " + e.getMessage());
            fecharSocket();
        }
    }

    private void enviarTexto(String texto) throws Exception {
        enviarFrame(0x1, texto.getBytes(StandardCharsets.UTF_8));
    }

    /** Frame do cliente sempre mascarado (exigência do RFC 6455). */
    private synchronized void enviarFrame(int opcode, byte[] dados) throws Exception {
        OutputStream out = saida;
        if (out == null) throw new IOException("Sem socket");
        ByteArrayOutputStream quadro = new ByteArrayOutputStream();
        quadro.write(0x80 | opcode);
        int n = dados.length;
        if (n < 126) {
            quadro.write(0x80 | n);
        } else if (n <= 0xFFFF) {
            quadro.write(0x80 | 126);
            quadro.write((n >> 8) & 0xFF);
            quadro.write(n & 0xFF);
        } else {
            quadro.write(0x80 | 127);
            for (int i = 7; i >= 0; i--) quadro.write((int) ((n >> (8 * i)) & 0xFF));
        }
        byte[] mascara = new byte[4];
        aleatorio.nextBytes(mascara);
        quadro.write(mascara);
        for (int i = 0; i < n; i++) quadro.write(dados[i] ^ mascara[i % 4]);
        out.write(quadro.toByteArray());
        out.flush();
    }

    private void fecharSocket() {
        try {
            Socket s = socket;
            if (s != null) s.close();
        } catch (Exception e) {
            Log.w(TAG, "Erro fechando socket: " + e.getMessage());
        }
        socket = null;
        saida = null;
        entradaAtual = null;
    }

    private static int lerByte(InputStream entrada) throws IOException {
        int b = entrada.read();
        if (b < 0) throw new IOException("Fim inesperado do stream");
        return b;
    }

    private static byte[] lerExato(InputStream entrada, int n) throws IOException {
        byte[] dados = new byte[n];
        int lidos = 0;
        while (lidos < n) {
            int r = entrada.read(dados, lidos, n - lidos);
            if (r < 0) throw new IOException("Fim inesperado do stream");
            lidos += r;
        }
        return dados;
    }

    private static String lerLinha(InputStream entrada) throws IOException {
        ByteArrayOutputStream linha = new ByteArrayOutputStream();
        int anterior = -1;
        int b;
        while ((b = entrada.read()) >= 0) {
            if (anterior == '\r' && b == '\n') {
                byte[] bytes = linha.toByteArray();
                return new String(bytes, 0, Math.max(0, bytes.length - 1),
                        StandardCharsets.UTF_8);
            }
            linha.write(b);
            anterior = b;
            if (linha.size() > 8192) throw new IOException("Cabeçalho grande demais");
        }
        return linha.size() == 0 ? null : linha.toString("UTF-8");
    }
}
