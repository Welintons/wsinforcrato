package br.com.paineldante.adm;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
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

/**
 * Escuta a chamada da TV (botão "Chamar Wellington" do launcher):
 * assina comandos_tv via Realtime e, ao chegar chamada_celular,
 * mostra notificação em TELA TODA (full-screen intent, categoria
 * chamada). Ao (re)conectar busca chamadas pendentes recentes.
 * Quem marca executado é o celular, depois de mostrar.
 */
public class ChamadaService extends Service {
    private static final String TAG = "PainelAdmChamada";
    static final String SUPABASE_URL = "https://vaskkqtlqpljmbujyoaq.supabase.co";
    // Chave publishable pública (a mesma do app web). Nenhuma chave secreta.
    static final String SUPABASE_KEY = "sb_publishable_SzRyhnB5McL_HI9wakVxmA_TH6gtlrq";
    static final String CANAL_CHAMADA = "chamada_tv";
    private static final String CANAL_SERVICO = "painel_adm";
    /** Chamada pendente mais velha que isso não estoura a tela (só marca). */
    private static final long VALIDADE_MS = 10 * 60 * 1000;

    private ScheduledExecutorService executor;
    private SupabaseRealtime realtime;
    private boolean iniciado = false;
    private final Set<Long> idsTratados = ConcurrentHashMap.newKeySet();

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public synchronized int onStartCommand(Intent intent, int flags, int startId) {
        iniciarForeground();
        if (!iniciado) {
            iniciado = true;
            executor = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "chamada-celular");
                t.setDaemon(true);
                return t;
            });
            realtime = new SupabaseRealtime(new SupabaseRealtime.Ouvinte() {
                @Override public void aoReceberComando(JSONObject registro) {
                    if ("chamada_celular".equals(registro.optString("tipo", ""))) {
                        executor.execute(() -> tratarChamada(registro, true));
                    }
                }
                @Override public void aoConectar() {
                    executor.execute(ChamadaService.this::buscarPendentes);
                }
            });
            realtime.iniciar();
        }
        return START_STICKY;
    }

    @Override
    public synchronized void onDestroy() {
        iniciado = false;
        if (realtime != null) realtime.parar();
        if (executor != null) executor.shutdownNow();
        super.onDestroy();
    }

    private void iniciarForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            if (nm.getNotificationChannel(CANAL_SERVICO) == null) {
                nm.createNotificationChannel(new NotificationChannel(CANAL_SERVICO,
                        "Painel do Dante", NotificationManager.IMPORTANCE_LOW));
            }
            if (nm.getNotificationChannel(CANAL_CHAMADA) == null) {
                NotificationChannel chamada = new NotificationChannel(CANAL_CHAMADA,
                        "Chamada da TV", NotificationManager.IMPORTANCE_HIGH);
                chamada.setDescription("A TV chamando em tela toda");
                chamada.enableVibration(true);
                nm.createNotificationChannel(chamada);
            }
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CANAL_SERVICO)
                : new Notification.Builder(this);
        Notification n = b.setContentTitle("Painel do Dante")
                .setContentText("Escutando a chamada da TV 📞")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                // FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                startForeground(1, n, 0x40000000);
            } else if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(1, n);
            }
        } catch (Exception e) {
            Log.w(TAG, "startForeground falhou: " + e.getMessage());
            try { startForeground(1, n); } catch (Exception ignored) { }
        }
    }

    private void buscarPendentes() {
        try {
            HttpURLConnection c = conexao("/rest/v1/comandos_tv?executado_em=is.null"
                    + "&tipo=eq.chamada_celular&order=id.desc&limit=5", "GET");
            if (c.getResponseCode() != 200) return;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String linha;
                while ((linha = r.readLine()) != null) sb.append(linha);
            }
            JSONArray comandos = new JSONArray(sb.toString());
            // Só a mais recente pode estourar a tela; as outras só marcam.
            for (int i = 0; i < comandos.length(); i++) {
                tratarChamada(comandos.getJSONObject(i), i == 0);
            }
        } catch (Exception e) {
            Log.w(TAG, "Buscar chamadas pendentes falhou: " + e.getMessage());
        }
    }

    private void tratarChamada(JSONObject cmd, boolean mostrar) {
        long id = cmd.optLong("id", -1);
        if (id < 0 || idsTratados.contains(id)) return;
        idsTratados.add(id);
        boolean recente = true;
        try {
            String criado = cmd.optString("criado_em", "");
            if (!criado.isEmpty()) {
                SimpleDateFormat f = new SimpleDateFormat(
                        "yyyy-MM-dd'T'HH:mm:ss", Locale.US);
                f.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date quando = f.parse(criado.substring(0, 19));
                recente = quando != null
                        && System.currentTimeMillis() - quando.getTime() < VALIDADE_MS;
            }
        } catch (Exception e) {
            Log.w(TAG, "Data da chamada ilegível: " + e.getMessage());
        }
        if (mostrar && recente) mostrarChamadaTelaToda(id);
        marcarExecutado(id);
    }

    /** Notificação de chamada em tela toda (full-screen intent). */
    private void mostrarChamadaTelaToda(long id) {
        Intent tela = new Intent(this, ChamadaActivity.class);
        tela.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flagsPI = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getActivity(this, (int) (id % 100000), tela, flagsPI);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CANAL_CHAMADA)
                : new Notification.Builder(this);
        Notification n = b.setContentTitle("📞 A TV tá te chamando!")
                .setContentText("Alguém apertou Chamar Wellington no Painel do Dante")
                .setSmallIcon(android.R.drawable.sym_call_incoming)
                .setCategory(Notification.CATEGORY_CALL)
                .setPriority(Notification.PRIORITY_MAX)
                .setFullScreenIntent(pi, true)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setOngoing(true)
                .build();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(2, n);
        // Se a tela já estiver desbloqueada/em uso, o sistema pode mostrar
        // só o heads-up; abrir a tela direto garante a tela toda pedida.
        try {
            startActivity(tela);
        } catch (Exception e) {
            Log.w(TAG, "Abrir tela de chamada direto falhou: " + e.getMessage());
        }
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

    private void marcarExecutado(long id) {
        try {
            HttpURLConnection c = conexao("/rest/v1/comandos_tv?id=eq." + id, "PATCH");
            c.setDoOutput(true);
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            String corpo = "{\"executado_em\":\"" + f.format(new Date()) + "\"}";
            try (OutputStream os = c.getOutputStream()) {
                os.write(corpo.getBytes(StandardCharsets.UTF_8));
            }
            if (c.getResponseCode() >= 300) {
                Log.w(TAG, "Marcar chamada executada: HTTP " + c.getResponseCode());
            }
        } catch (Exception e) {
            Log.w(TAG, "Marcar chamada executada falhou: " + e.getMessage());
        }
    }
}
