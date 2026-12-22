package br.com.painelluna;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Serviço do Painel do Dante v5.0 — leve, sem polling.
 *
 * - Assina comandos_tv via Supabase Realtime (websocket Phoenix,
 *   SupabaseRealtime.java); ao (re)conectar busca pendentes
 *   (executado_em is null). Nada de consultar a cada 4s.
 * - Campainha INTERNA: sons puros dentro do APK (assets/sons/), canal de
 *   NOTIFICAÇÃO, volume independente (dados.volume do painel adm, com
 *   fallback salvo na TV), sem mexer no volume geral/mídia.
 * - Notinha educada no canto SUPERIOR DIREITO (nota/recado/campainha/foto),
 *   por cima de qualquer app. Sem emergência tela cheia.
 * - Comandos: campainha, recado, nota, radio (stream nativo em segundo
 *   plano), abrir_app, foto (temporária), papel_parede (baixa binário,
 *   salva na TV e a tela inicial aplica; sobrevive a reboot).
 *   NOTA: a Edge Function comando-tv ainda NÃO aceita papel_parede —
 *   o app está pronto, falta liberar o tipo no backend.
 * - Só marca executado depois de executar de verdade. Tipo desconhecido
 *   fica pendente e logado (nunca marcado sem executar).
 * - Batimento status_tv espaçado (5 min) com a versão real.
 * - Sobe sozinho no boot (BootReceiver).
 */
public class CampainhaService extends Service {
    private static final String TAG = "PainelDanteSvc";
    static final String SUPABASE_URL = "https://vaskkqtlqpljmbujyoaq.supabase.co";
    // Chave publishable pública (a mesma do app web). Nenhuma chave secreta aqui.
    static final String SUPABASE_KEY = "sb_publishable_SzRyhnB5McL_HI9wakVxmA_TH6gtlrq";
    static final String VERSAO = "5.1";
    static final String ACAO_PAPEL_PAREDE = "br.com.painelluna.PAPEL_PAREDE";
    private static final long BATIMENTO_MS = 5 * 60 * 1000;
    private static final int MAX_DOWNLOAD_BYTES = 12 * 1024 * 1024;

    private final Handler handler = new Handler(Looper.getMainLooper());
    /** Executor único: comandos em ordem, sem thread nova a cada ciclo. */
    private ScheduledExecutorService executor;
    private SupabaseRealtime realtime;
    private boolean iniciado = false;
    /** IDs já executados/em execução nesta sessão (dedupe Realtime x pendentes). */
    private final Set<Long> idsTratados = ConcurrentHashMap.newKeySet();
    /** IDs desconhecidos já logados (ficam pendentes, sem repetir log). */
    private final Set<Long> idsDesconhecidos = ConcurrentHashMap.newKeySet();

    private View cartaoAtual;
    private MediaPlayer radioPlayer;
    private String radioNomeAtual;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public synchronized int onStartCommand(Intent intent, int flags, int startId) {
        iniciarForeground();
        // Ações locais da tela inicial (botões Chamar Wellington / Rádio).
        if (intent != null && intent.hasExtra("acao_local")) {
            final String acao = intent.getStringExtra("acao_local");
            final String url = intent.getStringExtra("url");
            final String nome = intent.getStringExtra("nome");
            // executor pode ainda não existir na primeira subida; o bloco
            // abaixo cria, então agenda depois dele via handler.
            handler.post(() -> {
                if (executor == null) return;
                if ("chamar_wellington".equals(acao)) {
                    executor.execute(this::chamarWellington);
                } else if ("radio_tocar".equals(acao) && url != null) {
                    handler.post(() -> tocarRadio(url, nome == null ? "Rádio" : nome));
                } else if ("radio_parar".equals(acao)) {
                    handler.post(this::pararRadio);
                }
            });
        }
        if (!iniciado) { // guarda de instância: restart não duplica laços
            iniciado = true;
            executor = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "painel-comandos");
                t.setDaemon(true);
                return t;
            });
            realtime = new SupabaseRealtime(new SupabaseRealtime.Ouvinte() {
                @Override public void aoReceberComando(JSONObject registro) {
                    enfileirarComando(registro);
                }
                @Override public void aoConectar() {
                    executor.execute(CampainhaService.this::buscarPendentes);
                }
            });
            realtime.iniciar();
            executor.execute(this::mandarSinal);
            executor.scheduleWithFixedDelay(this::mandarSinal,
                    BATIMENTO_MS, BATIMENTO_MS, TimeUnit.MILLISECONDS);
        }
        return START_STICKY;
    }

    @Override
    public synchronized void onDestroy() {
        iniciado = false;
        if (realtime != null) realtime.parar();
        if (executor != null) executor.shutdownNow();
        pararRadio();
        removerCartao();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    /**
     * Foreground com tipo declarado (correção do crash da v4.4 em
     * Android 14: startForeground sem tipo com targetSdk 34).
     * Tipo principal mediaPlayback (rádio em segundo plano); se o sistema
     * recusar (ex.: boot em Android novo), tenta specialUse.
     */
    private void iniciarForeground() {
        String canal = "painel";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null && nm.getNotificationChannel(canal) == null) {
                nm.createNotificationChannel(new NotificationChannel(
                        canal, "Painel do Dante", NotificationManager.IMPORTANCE_LOW));
            }
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, canal)
                : new Notification.Builder(this);
        Notification n = b.setContentTitle("Painel do Dante")
                .setContentText("Campainha e recados ativos")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(1, n);
            }
        } catch (Exception e) {
            Log.w(TAG, "startForeground mediaPlayback recusado: " + e.getMessage());
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    // FOREGROUND_SERVICE_TYPE_SPECIAL_USE (constante só no SDK 34)
                    startForeground(1, n, 0x40000000);
                } else {
                    startForeground(1, n);
                }
            } catch (Exception e2) {
                Log.e(TAG, "startForeground falhou de vez: " + e2.getMessage());
            }
        }
    }

    // ---------------- Comandos ----------------

    private void enfileirarComando(JSONObject registro) {
        if (executor == null) return;
        executor.execute(() -> tratarComando(registro));
    }

    private void buscarPendentes() {
        try {
            HttpURLConnection c = conexao(
                    "/rest/v1/comandos_tv?executado_em=is.null&order=id.asc&limit=20", "GET");
            if (c.getResponseCode() != 200) {
                Log.w(TAG, "Buscar pendentes: HTTP " + c.getResponseCode());
                return;
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String linha;
                while ((linha = r.readLine()) != null) sb.append(linha);
            }
            JSONArray comandos = new JSONArray(sb.toString());
            for (int i = 0; i < comandos.length(); i++) {
                tratarComando(comandos.getJSONObject(i));
            }
        } catch (Exception e) {
            Log.w(TAG, "Buscar pendentes falhou: " + e.getMessage());
        }
    }

    /** Executa e SÓ marca executado se executou de verdade. */
    private void tratarComando(JSONObject cmd) {
        long id = cmd.optLong("id", -1);
        if (id < 0 || idsTratados.contains(id) || idsDesconhecidos.contains(id)) return;
        String tipo = cmd.optString("tipo", "");
        // Chamada pra tela toda do celular: quem executa é o painel adm,
        // não a TV. Ignora aqui sem marcar executado (o celular marca).
        if ("chamada_celular".equals(tipo)) { idsTratados.add(id); return; }
        JSONObject dados = cmd.optJSONObject("dados");
        if (dados == null) dados = new JSONObject();
        boolean executou;
        try {
            executou = executar(tipo, dados);
        } catch (Exception e) {
            Log.w(TAG, "Comando " + id + " (" + tipo + ") falhou: " + e.getMessage());
            executou = false;
        }
        if (executou) {
            idsTratados.add(id);
            marcarExecutado(id);
        } else if (tipoConhecido(tipo)) {
            // Conhecido mas falhou (ex.: download): fica pendente pra
            // próxima reconexão tentar de novo. Sem marcar executado.
            Log.w(TAG, "Comando " + id + " (" + tipo + ") não executou; fica pendente");
        } else {
            idsDesconhecidos.add(id);
            Log.w(TAG, "Comando " + id + " tipo desconhecido '" + tipo
                    + "'; fica pendente, NÃO marcado executado");
        }
    }

    private boolean tipoConhecido(String tipo) {
        switch (tipo) {
            case "campainha": case "recado": case "nota": case "radio":
            case "abrir_app": case "foto": case "papel_parede":
                return true;
            default:
                return false;
        }
    }

    /** @return true só se executou de verdade. Roda no executor (fora da UI). */
    private boolean executar(String tipo, JSONObject dados) throws Exception {
        switch (tipo) {
            case "campainha": {
                String som = dados.optString("som", somSalvo(this));
                float volume = volumeDoComando(dados);
                String titulo = dados.optString("titulo", "🔔 Wellington tá lá fora!");
                String texto = dados.optString("texto", "Abre a porta pra ele 💙");
                long duracao = limitarDuracao(dados.optLong("duracaoMs", 9000));
                boolean tocou = tocarSomCampainha(this, som, volume);
                handler.post(() -> mostrarNotinha(titulo, texto, duracao));
                return tocou || podeSobrepor();
            }
            case "nota":
            case "recado": {
                String texto = dados.optString("texto", "").trim();
                if (texto.isEmpty()) return false;
                String titulo = dados.optString("titulo",
                        "nota".equals(tipo) ? "📝 Notinha" : "📝 Recado");
                long duracao = limitarDuracao(dados.optLong("duracaoMs", 12000));
                if (!podeSobrepor()) {
                    Log.w(TAG, "Sem permissão de sobreposição pra notinha");
                    return false;
                }
                handler.post(() -> mostrarNotinha(titulo, texto, duracao));
                return true;
            }
            case "radio": {
                // Aceita o formato do painel adm ({acao, stream}) e o
                // formato direto ({url} / {parar:true}).
                if (dados.optBoolean("parar", false)
                        || "parar".equals(dados.optString("acao", ""))) {
                    handler.post(this::pararRadio);
                    return true;
                }
                String url = dados.optString("url", "").trim();
                if (url.isEmpty()) url = dados.optString("stream", "").trim();
                if (url.isEmpty()) return false;
                String nome = dados.optString("nome", "Rádio");
                final String urlRadio = url;
                handler.post(() -> tocarRadio(urlRadio, nome));
                return true; // erro de stream vira notinha (onError logado)
            }
            case "abrir_app": {
                String pacote = dados.optString("pacote", "").trim();
                if (pacote.isEmpty()) return false;
                Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(pacote);
                if (i == null) i = getPackageManager().getLaunchIntentForPackage(pacote);
                if (i == null) {
                    Log.w(TAG, "abrir_app: pacote não encontrado " + pacote);
                    return false;
                }
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return true;
            }
            case "foto": {
                String url = dados.optString("url", "").trim();
                if (url.isEmpty() || !podeSobrepor()) return false;
                Bitmap foto = baixarBitmap(url);
                if (foto == null) return false;
                String legenda = dados.optString("legenda", dados.optString("texto", ""));
                long duracao = limitarDuracao(dados.optLong("duracaoMs", 15000));
                handler.post(() -> mostrarFoto(foto, legenda, duracao));
                return true; // limpeza do Supabase apaga a foto depois (backend)
            }
            case "papel_parede": {
                String url = dados.optString("url", "").trim();
                if (url.isEmpty()) return false;
                File destino = baixarParaArquivo(url, arquivoPapelParede(this));
                if (destino == null) return false;
                getSharedPreferences("painel", MODE_PRIVATE).edit()
                        .putString("papelParedeUrl", url).apply();
                sendBroadcast(new Intent(ACAO_PAPEL_PAREDE).setPackage(getPackageName()));
                handler.post(() -> mostrarNotinha("🖼 Papel de parede",
                        "Troquei o fundo da tela inicial 💙", 6000));
                return true;
            }
            default:
                return false;
        }
    }

    private long limitarDuracao(long ms) {
        return Math.max(3000, Math.min(ms, 60000));
    }

    private boolean podeSobrepor() {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
    }

    // ---------------- Campainha interna ----------------

    static String somSalvo(Context ctx) {
        return ctx.getSharedPreferences("painel", MODE_PRIVATE)
                .getString("campainhaSom", "dingdong");
    }

    /** Volume independente salvo na TV (0..1). Padrão 0.7. */
    static float volumeCampainha(Context ctx) {
        float v = ctx.getSharedPreferences("painel", MODE_PRIVATE)
                .getFloat("campainhaVolume", 0.7f);
        return Math.max(0f, Math.min(1f, v));
    }

    static void definirVolumeCampainha(Context ctx, float volume) {
        float v = Math.max(0f, Math.min(1f, volume));
        ctx.getSharedPreferences("painel", MODE_PRIVATE).edit()
                .putFloat("campainhaVolume", v).apply();
    }

    /**
     * dados.volume do painel adm manda (aceita 0..1 ou 0..100) e vira o
     * novo fallback salvo; sem volume no comando, vale o salvo na TV.
     */
    private float volumeDoComando(JSONObject dados) {
        if (!dados.has("volume") || dados.isNull("volume")) {
            return volumeCampainha(this);
        }
        double v = dados.optDouble("volume", -1);
        if (v < 0) return volumeCampainha(this);
        if (v > 1) v = v / 100.0; // painel pode mandar porcentagem
        float volume = (float) Math.max(0, Math.min(1, v));
        definirVolumeCampainha(this, volume);
        return volume;
    }

    /**
     * Toca o som puro do APK (assets/sons/) no canal de NOTIFICAÇÃO, no
     * volume independente — SEM mexer no volume geral nem no de mídia
     * (nada de setStreamVolume). Som desconhecido/quebrado cai pro
     * ding-dong interno. Foco transitório só abaixa o resto durante o toque.
     */
    static boolean tocarSomCampainha(Context ctx, String som, float volume) {
        String arquivo = "voz-luna".equals(som) ? "sons/voz-luna.mp3" : "sons/dingdong.wav";
        if (tocarAsset(ctx, arquivo, volume)) return true;
        Log.w(TAG, "Som " + arquivo + " falhou; tentando ding-dong interno");
        return !"sons/dingdong.wav".equals(arquivo)
                && tocarAsset(ctx, "sons/dingdong.wav", volume);
    }

    private static boolean tocarAsset(Context ctx, String caminho, float volume) {
        final AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        final AudioFocusRequest[] foco = new AudioFocusRequest[1];
        MediaPlayer mp = new MediaPlayer();
        try {
            if (am != null) {
                if (Build.VERSION.SDK_INT >= 26) {
                    foco[0] = new AudioFocusRequest.Builder(
                            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                            .setAudioAttributes(atributosNotificacao()).build();
                    am.requestAudioFocus(foco[0]);
                } else {
                    am.requestAudioFocus(null, AudioManager.STREAM_NOTIFICATION,
                            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
                }
            }
            if (Build.VERSION.SDK_INT >= 21) {
                mp.setAudioAttributes(atributosNotificacao());
            } else {
                mp.setAudioStreamType(AudioManager.STREAM_NOTIFICATION);
            }
            float v = Math.max(0f, Math.min(1f, volume));
            mp.setVolume(v, v);
            try (AssetFileDescriptor afd = ctx.getAssets().openFd(caminho)) {
                mp.setDataSource(afd.getFileDescriptor(),
                        afd.getStartOffset(), afd.getLength());
            }
            mp.setOnCompletionListener(player -> {
                player.release();
                liberarFoco(am, foco[0]);
            });
            mp.setOnErrorListener((player, what, extra) -> {
                Log.w(TAG, "MediaPlayer campainha erro " + what + "/" + extra);
                player.release();
                liberarFoco(am, foco[0]);
                return true;
            });
            mp.prepare();
            mp.start();
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Tocar " + caminho + " falhou: " + e.getMessage());
            try { mp.release(); } catch (Exception ignored) { /* já logado acima */ }
            liberarFoco(am, foco[0]);
            return false;
        }
    }

    private static AudioAttributes atributosNotificacao() {
        return new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
    }

    private static void liberarFoco(AudioManager am, AudioFocusRequest foco) {
        try {
            if (am == null) return;
            if (Build.VERSION.SDK_INT >= 26 && foco != null) {
                am.abandonAudioFocusRequest(foco);
            } else {
                am.abandonAudioFocus(null);
            }
        } catch (Exception e) {
            Log.w(TAG, "Liberar foco falhou: " + e.getMessage());
        }
    }

    // ---------------- Rádio em segundo plano (comando, sem módulo) ----------------

    private void tocarRadio(String url, String nome) {
        pararRadio();
        radioNomeAtual = nome;
        getSharedPreferences("painel", MODE_PRIVATE).edit()
                .putString("radioAtual", nome).apply();
        MediaPlayer mp = new MediaPlayer();
        radioPlayer = mp;
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build());
            } else {
                mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            }
            mp.setDataSource(url);
            mp.setOnPreparedListener(player -> {
                player.start();
                mostrarNotinha("🎶 Rádio", "Tocando: " + nome, 6000);
            });
            mp.setOnErrorListener((player, what, extra) -> {
                Log.w(TAG, "Rádio erro " + what + "/" + extra + " (" + nome + ")");
                mostrarNotinha("🎶 Rádio", nome + " não respondeu agora 😢", 8000);
                if (radioPlayer == player) radioPlayer = null;
                player.release();
                return true;
            });
            mp.prepareAsync();
        } catch (Exception e) {
            Log.w(TAG, "Rádio falhou: " + e.getMessage());
            mostrarNotinha("🎶 Rádio", nome + " não respondeu agora 😢", 8000);
            if (radioPlayer == mp) radioPlayer = null;
            try { mp.release(); } catch (Exception ignored) { /* já logado acima */ }
        }
    }

    private void pararRadio() {
        if (radioPlayer != null) {
            try {
                if (radioPlayer.isPlaying()) radioPlayer.stop();
            } catch (Exception e) {
                Log.w(TAG, "Parar rádio: " + e.getMessage());
            }
            radioPlayer.release();
            radioPlayer = null;
            radioNomeAtual = null;
            getSharedPreferences("painel", MODE_PRIVATE).edit()
                    .putString("radioAtual", "").apply();
        }
    }


    // ---------------- Chamada pro celular (botão da tela inicial) ----------------

    /**
     * Botão "Chamar Wellington" do launcher: grava comando
     * chamada_celular (Edge Function comando-tv; se recusar, insert
     * direto, mesmo caminho que já funcionava) e o painel adm no
     * celular mostra notificação em tela toda. Não mexe em nenhuma
     * tabela do Pé-de-Meia.
     */
    private void chamarWellington() {
        String dados = "{\"origem\":\"tv\",\"texto\":\"A TV tá te chamando!\"}";
        boolean ok = false;
        try {
            HttpURLConnection c = conexao("/functions/v1/comando-tv", "POST");
            c.setDoOutput(true);
            try (OutputStream os = c.getOutputStream()) {
                os.write(("{\"tipo\":\"chamada_celular\",\"dados\":" + dados + "}")
                        .getBytes(StandardCharsets.UTF_8));
            }
            ok = c.getResponseCode() < 300;
            if (!ok) Log.w(TAG, "comando-tv chamada: HTTP " + c.getResponseCode());
        } catch (Exception e) {
            Log.w(TAG, "comando-tv chamada falhou: " + e.getMessage());
        }
        if (!ok) {
            try {
                HttpURLConnection c = conexao("/rest/v1/comandos_tv", "POST");
                c.setDoOutput(true);
                try (OutputStream os = c.getOutputStream()) {
                    os.write(("{\"tipo\":\"chamada_celular\",\"dados\":" + dados + "}")
                            .getBytes(StandardCharsets.UTF_8));
                }
                ok = c.getResponseCode() < 300;
            } catch (Exception e) {
                Log.w(TAG, "Insert chamada falhou: " + e.getMessage());
            }
        }
        final boolean enviado = ok;
        handler.post(() -> mostrarNotinha("📞 Chamar Wellington",
                enviado ? "Chamada enviada pro celular dele 💙"
                        : "Não consegui chamar agora 😢", 8000));
    }

    // ---------------- Notinha / foto no canto superior direito ----------------

    private int dp(int valor) {
        return Math.round(valor * getResources().getDisplayMetrics().density);
    }

    private LinearLayout caixaNotinha() {
        LinearLayout caixa = new LinearLayout(this);
        caixa.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable fundo = new GradientDrawable();
        fundo.setColor(Color.parseColor("#F2123056"));
        fundo.setCornerRadius(dp(18));
        fundo.setStroke(dp(2), Color.parseColor("#7FD0FF"));
        caixa.setBackground(fundo);
        caixa.setPadding(dp(20), dp(14), dp(20), dp(14));
        return caixa;
    }

    private WindowManager.LayoutParams parametrosCanto() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                dp(420), WindowManager.LayoutParams.WRAP_CONTENT,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.x = dp(28);
        lp.y = dp(28);
        return lp;
    }

    private void exibirCartao(View caixa, long duracaoMs) {
        if (!podeSobrepor()) {
            Log.w(TAG, "Sem permissão de sobreposição; cartão não exibido");
            return;
        }
        try {
            WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            removerCartao();
            cartaoAtual = caixa;
            wm.addView(caixa, parametrosCanto());
            handler.postDelayed(() -> {
                if (cartaoAtual == caixa) removerCartao();
            }, duracaoMs);
        } catch (Exception e) {
            Log.w(TAG, "Exibir cartão falhou: " + e.getMessage());
        }
    }

    private void removerCartao() {
        if (cartaoAtual == null) return;
        try {
            WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            wm.removeView(cartaoAtual);
        } catch (Exception e) {
            Log.w(TAG, "Remover cartão: " + e.getMessage());
        }
        cartaoAtual = null;
    }

    /** Notinha educada: discreta, canto superior direito, some sozinha. */
    void mostrarNotinha(String titulo, String texto, long duracaoMs) {
        LinearLayout caixa = caixaNotinha();
        TextView t = new TextView(this);
        t.setText(titulo);
        t.setTextColor(Color.WHITE);
        t.setTextSize(20);
        t.setTypeface(null, Typeface.BOLD);
        TextView s = new TextView(this);
        s.setText(texto);
        s.setTextColor(Color.parseColor("#BFE3FF"));
        s.setTextSize(16);
        caixa.addView(t);
        caixa.addView(s);
        exibirCartao(caixa, duracaoMs);
    }

    private void mostrarFoto(Bitmap foto, String legenda, long duracaoMs) {
        LinearLayout caixa = caixaNotinha();
        ImageView imagem = new ImageView(this);
        imagem.setImageBitmap(foto);
        imagem.setAdjustViewBounds(true);
        imagem.setMaxHeight(dp(300));
        caixa.addView(imagem);
        if (legenda != null && !legenda.trim().isEmpty()) {
            TextView s = new TextView(this);
            s.setText(legenda.trim());
            s.setTextColor(Color.parseColor("#BFE3FF"));
            s.setTextSize(16);
            caixa.addView(s);
        }
        exibirCartao(caixa, duracaoMs);
    }

    // ---------------- Download binário (foto / papel de parede) ----------------

    static File arquivoPapelParede(Context ctx) {
        return new File(ctx.getFilesDir(), "papel_parede.img");
    }

    private byte[] baixarBytes(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setInstanceFollowRedirects(true);
        if (c.getResponseCode() != 200) {
            Log.w(TAG, "Download HTTP " + c.getResponseCode() + " em " + url);
            return null;
        }
        try (InputStream entrada = c.getInputStream();
             ByteArrayOutputStream saida = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[16384];
            int lidos;
            while ((lidos = entrada.read(buffer)) > 0) {
                saida.write(buffer, 0, lidos);
                if (saida.size() > MAX_DOWNLOAD_BYTES) {
                    Log.w(TAG, "Download grande demais, abortando: " + url);
                    return null;
                }
            }
            return saida.toByteArray();
        }
    }

    private Bitmap baixarBitmap(String url) {
        try {
            byte[] bytes = baixarBytes(url);
            if (bytes == null) return null;
            BitmapFactory.Options limites = new BitmapFactory.Options();
            limites.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, limites);
            int amostra = 1;
            while (limites.outWidth / amostra > 1024
                    || limites.outHeight / amostra > 1024) {
                amostra *= 2;
            }
            BitmapFactory.Options opcoes = new BitmapFactory.Options();
            opcoes.inSampleSize = amostra;
            Bitmap foto = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opcoes);
            if (foto == null) Log.w(TAG, "Foto baixada não é imagem válida");
            return foto;
        } catch (Exception e) {
            Log.w(TAG, "Baixar foto falhou: " + e.getMessage());
            return null;
        }
    }

    /** Baixa binário e grava atômico (temp + rename): reboot não corrompe. */
    private File baixarParaArquivo(String url, File destino) {
        try {
            byte[] bytes = baixarBytes(url);
            if (bytes == null || bytes.length == 0) return null;
            if (BitmapFactory.decodeByteArray(bytes, 0, bytes.length) == null) {
                Log.w(TAG, "Papel de parede baixado não é imagem válida");
                return null;
            }
            File temporario = new File(destino.getParentFile(), destino.getName() + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(temporario)) {
                fos.write(bytes);
            }
            if (!temporario.renameTo(destino)) {
                Log.w(TAG, "Não consegui gravar o papel de parede");
                return null;
            }
            return destino;
        } catch (Exception e) {
            Log.w(TAG, "Baixar papel de parede falhou: " + e.getMessage());
            return null;
        }
    }

    // ---------------- Supabase REST (pendentes / executado / batimento) ----------------

    private HttpURLConnection conexao(String caminho, String metodo) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(SUPABASE_URL + caminho).openConnection();
        c.setRequestMethod(metodo);
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setRequestProperty("apikey", SUPABASE_KEY);
        c.setRequestProperty("Authorization", "Bearer " + SUPABASE_KEY);
        c.setRequestProperty("Content-Type", "application/json");
        return c;
    }

    private static String agoraISO() {
        SimpleDateFormat formato = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        formato.setTimeZone(TimeZone.getTimeZone("UTC"));
        return formato.format(new Date());
    }

    private void marcarExecutado(long id) {
        try {
            HttpURLConnection c = conexao("/rest/v1/comandos_tv?id=eq." + id, "PATCH");
            c.setDoOutput(true);
            String corpo = "{\"executado_em\":\"" + agoraISO() + "\"}";
            try (OutputStream os = c.getOutputStream()) {
                os.write(corpo.getBytes(StandardCharsets.UTF_8));
            }
            int codigo = c.getResponseCode();
            if (codigo >= 300) Log.w(TAG, "Marcar executado " + id + ": HTTP " + codigo);
        } catch (Exception e) {
            Log.w(TAG, "Marcar executado " + id + " falhou: " + e.getMessage());
        }
    }

    /** Batimento espaçado (5 min) com a versão real, pro painel adm. */
    private void mandarSinal() {
        try {
            HttpURLConnection c = conexao("/rest/v1/status_tv", "POST");
            c.setRequestProperty("Prefer", "resolution=merge-duplicates");
            c.setDoOutput(true);
            String corpo = "{\"id\":1,\"versao\":\"" + VERSAO
                    + "\",\"ultimo_sinal\":\"" + agoraISO() + "\"}";
            try (OutputStream os = c.getOutputStream()) {
                os.write(corpo.getBytes(StandardCharsets.UTF_8));
            }
            int codigo = c.getResponseCode();
            if (codigo >= 300) Log.w(TAG, "Batimento: HTTP " + codigo);
        } catch (Exception e) {
            Log.w(TAG, "Batimento falhou: " + e.getMessage());
        }
    }
}
