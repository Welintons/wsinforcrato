package br.com.painelluna;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Motor nativo mínimo da campainha do Painel do Dante (v4.4).
 * A campainha é MINI APP vindo do GitHub (mini-apps/pacotes/campainha/):
 * som, card e comportamento moram no pacote instalado na TV e atualizam
 * pela loja/automático, sem compilar APK. Aqui fica só o motor: consultar
 * comandos no Supabase (comandos_tv), tocar o som que o pacote mandar e
 * mostrar o card por cima de qualquer app. Manual: cada comando do painel
 * adm = um toque. Também manda o sinal de vida (status_tv) pro painel adm
 * saber se a TV está ligada. Só a chave publishable pública aqui.
 */
public class CampainhaService extends Service {
    static final String SUPABASE_URL = "https://vaskkqtlqpljmbujyoaq.supabase.co";
    static final String SUPABASE_KEY = "sb_publishable_SzRyhnB5McL_HI9wakVxmA_TH6gtlrq";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean rodando = false;
    private long ultimoSinal = 0;
    private long ultimaAtualizacaoMiniApps = 0;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        iniciarForeground();
        if (!rodando) {
            rodando = true;
            handler.post(this::ciclo);
        }
        return START_STICKY;
    }

    private void iniciarForeground() {
        String canal = "campainha";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null && nm.getNotificationChannel(canal) == null) {
                nm.createNotificationChannel(new NotificationChannel(
                        canal, "Campainha", NotificationManager.IMPORTANCE_LOW));
            }
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, canal)
                : new Notification.Builder(this);
        Notification n = b.setContentTitle("Painel do Dante")
                .setContentText("Campainha ativa")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .build();
        startForeground(1, n);
    }

    private void ciclo() {
        new Thread(() -> {
            try { consultarComandos(); } catch (Exception ignored) {}
            try {
                long agora = System.currentTimeMillis();
                // Mini apps instalados (campainha inclusa) atualizam do
                // GitHub sozinhos, de hora em hora, sem APK novo.
                if (agora - ultimaAtualizacaoMiniApps > 3600000) {
                    ultimaAtualizacaoMiniApps = agora;
                    MiniApps.atualizarInstalados(this);
                }
                if (agora - ultimoSinal > 60000) {
                    ultimoSinal = agora;
                    mandarSinal();
                }
            } catch (Exception ignored) {}
            handler.postDelayed(this::ciclo, 4000);
        }).start();
    }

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

    private void consultarComandos() throws Exception {
        HttpURLConnection c = conexao(
                "/rest/v1/comandos_tv?executado_em=is.null&order=id.asc&limit=5", "GET");
        if (c.getResponseCode() != 200) return;
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            String linha;
            while ((linha = r.readLine()) != null) sb.append(linha);
        }
        JSONArray comandos = new JSONArray(sb.toString());
        for (int i = 0; i < comandos.length(); i++) {
            JSONObject cmd = comandos.getJSONObject(i);
            long id = cmd.getLong("id");
            String tipo = cmd.optString("tipo", "");
            JSONObject dados = cmd.optJSONObject("dados");
            if (dados == null) dados = new JSONObject();
            executar(tipo, dados);
            marcarExecutado(id);
        }
    }

    private void executar(String tipo, JSONObject dados) {
        if ("campainha".equals(tipo)) {
            // Campainha excluída na loja = desativada de verdade.
            if (!MiniApps.campainhaAtiva(this)) return;
            JSONObject config = configPacote(this);
            String som = dados.optString("som",
                    somEscolhido(config.optString("somPadrao", "dingdong")));
            String titulo = config.optString("titulo", "🔔 Wellington tá lá fora!");
            String texto = config.optString("texto", "Abre a porta pra ele 💙");
            long duracao = config.optLong("duracaoMs", 9000);
            handler.post(() -> {
                tocarSom(som);
                mostrarCard(titulo, texto, duracao);
            });
        } else if ("recado".equals(tipo)) {
            String texto = dados.optString("texto", "");
            if (!texto.isEmpty()) {
                handler.post(() -> mostrarCard("📝 Recado", texto));
            }
        }
    }

    private String somEscolhido(String padrao) {
        SharedPreferences p = getSharedPreferences("painel", MODE_PRIVATE);
        return p.getString("campainhaSom", padrao);
    }

    /** Config do pacote da campainha instalado do GitHub (offline). */
    static JSONObject configPacote(Context ctx) {
        try {
            java.io.File config = new java.io.File(
                    MiniApps.pastaApp(ctx, "campainha"), "config.json");
            if (config.exists()) return new JSONObject(MiniApps.lerArquivo(config));
        } catch (Exception ignored) {}
        return new JSONObject();
    }

    void tocarSom(String som) {
        tocarSomCampainha(this, som);
    }

    /**
     * Volume independente da campainha (0..1), ajustado pelo Wellington na
     * página do mini app e salvo NESTA TV. Sem ajuste salvo, vale o
     * "volume" do config do pacote (GitHub) como padrão.
     */
    static float volumeCampainha(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences("painel", MODE_PRIVATE);
        float v = p.getFloat("campainhaVolume", -1f);
        if (v < 0f) {
            v = (float) configPacote(ctx).optDouble("volume", 0.7);
        }
        if (v < 0f) v = 0f;
        if (v > 1f) v = 1f;
        return v;
    }

    static void definirVolumeCampainha(Context ctx, float volume) {
        float v = Math.max(0f, Math.min(1f, volume));
        ctx.getSharedPreferences("painel", MODE_PRIVATE).edit()
                .putFloat("campainhaVolume", v).apply();
    }

    /**
     * Toca a campainha no canal de NOTIFICAÇÃO (decisão do Wellington,
     * v4.4): volume legal, SEM mexer no volume geral da TV nem no de
     * mídia — nada de setStreamVolume. O nível é o volume independente
     * do mini app (controle na página, salvo na TV) sobre o canal de
     * notificação do jeito que a TV já estiver. Foco transitório só
     * abaixa o que estiver tocando durante o toque.
     */
    static void tocarSomCampainha(android.content.Context ctx, String som) {
        final AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        final AudioFocusRequest[] foco = new AudioFocusRequest[1];
        try {
            java.io.File arquivo = arquivoDoSom(ctx, som);
            if (arquivo == null) return; // pacote ainda não baixado: só o card
            if (am != null) {
                if (Build.VERSION.SDK_INT >= 26) {
                    foco[0] = new AudioFocusRequest.Builder(
                            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                            .setAudioAttributes(new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                    .build())
                            .build();
                    am.requestAudioFocus(foco[0]);
                } else {
                    am.requestAudioFocus(null, AudioManager.STREAM_NOTIFICATION,
                            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
                }
            }
            MediaPlayer mp = new MediaPlayer();
            if (Build.VERSION.SDK_INT >= 21) {
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
            } else {
                mp.setAudioStreamType(AudioManager.STREAM_NOTIFICATION);
            }
            float volume = volumeCampainha(ctx);
            mp.setVolume(volume, volume);
            mp.setDataSource(arquivo.getAbsolutePath());
            MediaPlayer.OnCompletionListener fim = player -> {
                player.release();
                liberarFoco(am, foco[0]);
            };
            mp.setOnCompletionListener(fim);
            mp.setOnErrorListener((player, what, extra) -> {
                player.release();
                liberarFoco(am, foco[0]);
                return true;
            });
            mp.prepare();
            mp.start();
        } catch (Exception ignored) {
            liberarFoco(am, foco[0]);
        }
    }

    private static void liberarFoco(AudioManager am, AudioFocusRequest foco) {
        try {
            if (am == null) return;
            if (Build.VERSION.SDK_INT >= 26 && foco != null) {
                am.abandonAudioFocusRequest(foco);
            } else {
                am.abandonAudioFocus(null);
            }
        } catch (Exception ignored) {}
    }

    /**
     * Som vem do pacote instalado (sons/*.b64 dentro de miniapps/campainha/);
     * decodifica pra cache versionado pela versão do pacote, pra atualização
     * do GitHub trocar o áudio sem APK novo e sem reusar cache antigo.
     */
    static java.io.File arquivoDoSom(Context ctx, String som) throws Exception {
        JSONObject config = configPacote(ctx);
        JSONObject sons = config.optJSONObject("sons");
        String caminho = sons != null ? sons.optString(som, "") : "";
        if (caminho.isEmpty() && sons != null) {
            caminho = sons.optString(config.optString("somPadrao", "dingdong"), "");
        }
        if (caminho.isEmpty() || caminho.contains("..")) return null;
        java.io.File origem = new java.io.File(
                MiniApps.pastaApp(ctx, "campainha"), caminho);
        if (!origem.exists()) return null;
        String versao = config.optString("versao", "0");
        String nomeCache = "campainha-" + versao + "-"
                + origem.getName().replace(".b64", "");
        java.io.File destino = new java.io.File(ctx.getCacheDir(), nomeCache);
        if (!destino.exists() || destino.lastModified() < origem.lastModified()) {
            String b64 = MiniApps.lerArquivo(origem).replaceAll("\\s", "");
            byte[] dados = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(destino)) {
                fos.write(dados);
            }
        }
        return destino;
    }

    /** Card grande por cima de qualquer app (precisa permissão de sobreposição). */
    void mostrarCard(String titulo, String texto) { mostrarCard(titulo, texto, 9000); }

    void mostrarCard(String titulo, String texto, long duracaoMs) {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) return;
        try {
            WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            LinearLayout caixa = new LinearLayout(this);
            caixa.setOrientation(LinearLayout.VERTICAL);
            caixa.setBackgroundColor(Color.parseColor("#F2123056"));
            caixa.setPadding(60, 48, 60, 48);
            TextView t = new TextView(this);
            t.setText(titulo);
            t.setTextColor(Color.WHITE);
            t.setTextSize(34);
            TextView s = new TextView(this);
            s.setText(texto);
            s.setTextColor(Color.parseColor("#BFE3FF"));
            s.setTextSize(22);
            caixa.addView(t);
            caixa.addView(s);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    Build.VERSION.SDK_INT >= 26
                            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                            : WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.CENTER;
            wm.addView(caixa, lp);
            handler.postDelayed(() -> {
                try { wm.removeView(caixa); } catch (Exception ignored) {}
            }, duracaoMs > 0 ? duracaoMs : 9000);
        } catch (Exception ignored) {}
    }

    private void marcarExecutado(long id) {
        try {
            HttpURLConnection c = conexao("/rest/v1/comandos_tv?id=eq." + id, "PATCH");
            c.setDoOutput(true);
            String corpo = "{\"executado_em\":\"" + java.time.Instant.now().toString() + "\"}";
            try (OutputStream os = c.getOutputStream()) {
                os.write(corpo.getBytes(StandardCharsets.UTF_8));
            }
            c.getResponseCode();
        } catch (Exception ignored) {}
    }

    private void mandarSinal() throws Exception {
        HttpURLConnection c = conexao("/rest/v1/status_tv", "POST");
        c.setRequestProperty("Prefer", "resolution=merge-duplicates");
        c.setDoOutput(true);
        String corpo = "{\"id\":1,\"versao\":\"4.3\",\"ultimo_sinal\":\"" + java.time.Instant.now().toString() + "\"}";
        try (OutputStream os = c.getOutputStream()) {
            os.write(corpo.getBytes(StandardCharsets.UTF_8));
        }
        c.getResponseCode();
    }

    @Override
    public void onDestroy() {
        rodando = false;
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
