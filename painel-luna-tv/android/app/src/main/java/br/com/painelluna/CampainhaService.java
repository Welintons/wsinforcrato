package br.com.painelluna;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.graphics.Color;
import android.graphics.PixelFormat;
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
 * Serviço da campainha do Painel do Dante.
 * Consulta comandos pendentes no Supabase (tabela comandos_tv), toca o som
 * escolhido e mostra o card por cima de qualquer app. Manual: cada comando
 * do painel adm = um toque. Também manda o sinal de vida (status_tv) pro
 * painel adm saber se a TV está ligada. Só a chave publishable pública aqui.
 */
public class CampainhaService extends Service {
    static final String SUPABASE_URL = "https://vaskkqtlqpljmbujyoaq.supabase.co";
    static final String SUPABASE_KEY = "sb_publishable_SzRyhnB5McL_HI9wakVxmA_TH6gtlrq";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean rodando = false;
    private long ultimoSinal = 0;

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
            boolean ativa = getSharedPreferences("painel", MODE_PRIVATE)
                    .getBoolean("campainhaAtiva", true);
            if (!ativa) return;
            String som = dados.optString("som", somEscolhido());
            handler.post(() -> {
                tocarSom(som);
                mostrarCard("🔔 Wellington tá lá fora!", "Abre a porta pra ele 💙");
            });
        } else if ("recado".equals(tipo)) {
            String texto = dados.optString("texto", "");
            if (!texto.isEmpty()) {
                handler.post(() -> mostrarCard("📝 Recado", texto));
            }
        }
    }

    private String somEscolhido() {
        SharedPreferences p = getSharedPreferences("painel", MODE_PRIVATE);
        return p.getString("campainhaSom", "dingdong");
    }

    void tocarSom(String som) {
        try {
            String nome = "voz-luna".equals(som) ? "voz-luna.mp3" : "dingdong.wav";
            java.io.File arquivo = decodificarSom(this, nome);
            MediaPlayer mp = new MediaPlayer();
            mp.setDataSource(arquivo.getAbsolutePath());
            mp.setOnCompletionListener(MediaPlayer::release);
            mp.prepare();
            mp.start();
        } catch (Exception ignored) {}
    }

    /** Sons moram no APK como texto base64 (offline); decodifica pra cache. */
    static java.io.File decodificarSom(android.content.Context ctx, String nome) throws Exception {
        java.io.File destino = new java.io.File(ctx.getCacheDir(), nome);
        if (!destino.exists()) {
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    ctx.getAssets().open("sons/" + nome + ".b64"), StandardCharsets.UTF_8))) {
                String linha;
                while ((linha = r.readLine()) != null) sb.append(linha.trim());
            }
            byte[] dados = android.util.Base64.decode(sb.toString(), android.util.Base64.DEFAULT);
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(destino)) {
                fos.write(dados);
            }
        }
        return destino;
    }

    /** Card grande por cima de qualquer app (precisa permissão de sobreposição). */
    void mostrarCard(String titulo, String texto) {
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
            }, 9000);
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
        String corpo = "{\"id\":1,\"versao\":\"4.1\",\"ultimo_sinal\":\"" + java.time.Instant.now().toString() + "\"}";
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
