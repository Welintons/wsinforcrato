package br.com.painelluna;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Base64;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.OptIn;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.HashSet;
import java.util.List;

/**
 * Painel do Dante v4.3 — launcher Android TV do Wellington.
 * Tela inicial local (assets), módulos Apps/Agenda/Pé-de-Meia/Rádio/IPTV/
 * Mini Apps. IPTV toca em ExoPlayer nativo (mini player + tela cheia, parar
 * de verdade). Campainha roda em serviço (CampainhaService) com pop-up sobre
 * outros apps. Ícone do app: a Luna (cabelo prateado, orelhinhas e rabinho
 * azuis, olhos azuis). Nenhuma credencial no APK: login do IPTV é digitado
 * na TV e fica salvo só nela.
 */
@OptIn(markerClass = UnstableApi.class)
public class MainActivity extends Activity {
    private WebView webView;
    private PlayerView iptvView;
    private ExoPlayer iptvPlayer;
    private String iptvUrl = null;
    private boolean iptvCheia = false;
    private int[] iptvArea = null;
    private PowerManager.WakeLock wakeLock;
    private View telaApagada;

    public class Bridge {
        @JavascriptInterface
        public String listarApps() {
            try {
                PackageManager pm = getPackageManager();
                Intent main = new Intent(Intent.ACTION_MAIN, null);
                main.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
                Intent lean = new Intent(Intent.ACTION_MAIN, null);
                lean.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
                apps.addAll(pm.queryIntentActivities(lean, 0));
                JSONArray arr = new JSONArray();
                HashSet<String> vistos = new HashSet<>();
                for (ResolveInfo ri : apps) {
                    String pkg = ri.activityInfo.packageName;
                    if (pkg.equals(getPackageName()) || vistos.contains(pkg)) continue;
                    vistos.add(pkg);
                    JSONObject o = new JSONObject();
                    o.put("nome", ri.loadLabel(pm).toString());
                    o.put("pacote", pkg);
                    try {
                        Drawable d = ri.loadIcon(pm);
                        Bitmap b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
                        Canvas c = new Canvas(b);
                        d.setBounds(0, 0, 96, 96);
                        d.draw(c);
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        b.compress(Bitmap.CompressFormat.PNG, 100, out);
                        o.put("icone", "data:image/png;base64," +
                                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP));
                    } catch (Exception e) {
                        o.put("icone", "");
                    }
                    arr.put(o);
                }
                return arr.toString();
            } catch (Exception e) {
                return "[]";
            }
        }

        @JavascriptInterface
        public boolean abrirApp(String pacote) {
            try {
                Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(pacote);
                if (i == null) i = getPackageManager().getLaunchIntentForPackage(pacote);
                if (i == null) return false;
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public void sair() {
            runOnUiThread(() -> moveTaskToBack(true));
        }

        // ---- IPTV nativo ----
        @JavascriptInterface
        public void iptvArea(double x, double y, double w, double h,
                             double viewportW, double viewportH) {
            runOnUiThread(() -> {
                int telaW = getWindow().getDecorView().getWidth();
                int telaH = getWindow().getDecorView().getHeight();
                if (telaW == 0 || viewportW == 0) return;
                double sx = telaW / viewportW, sy = telaH / viewportH;
                iptvArea = new int[]{(int) (x * sx), (int) (y * sy),
                        (int) (w * sx), (int) (h * sy)};
                aplicarIptvLayout();
            });
        }

        @JavascriptInterface
        public void iptvTocar(String url) {
            runOnUiThread(() -> tocarIptv(url));
        }

        /** Parar de verdade: solta o player, nada rodando escondido. */
        @JavascriptInterface
        public void iptvParar() {
            runOnUiThread(() -> pararIptv());
        }

        @JavascriptInterface
        public void iptvTelaCheia(boolean cheia) {
            runOnUiThread(() -> {
                iptvCheia = cheia;
                aplicarIptvLayout();
            });
        }


        // ---- Mini Apps de verdade: pacote do GitHub, copia pra dentro ----
        // Motor em MiniApps.java: instalar/atualizar baixa do GitHub e copia
        // pra dentro do launcher (offline depois); excluir apaga a cópia.
        // Campainha também é pacote (som/card vêm do GitHub, sem APK novo).
        @JavascriptInterface
        public String miniListar() {
            return MiniApps.listar(MainActivity.this).toString();
        }
        @JavascriptInterface
        public String miniInstalar(String id, String pacoteUrl, String metaJson) {
            return MiniApps.instalar(MainActivity.this, id, pacoteUrl, metaJson);
        }
        @JavascriptInterface
        public String miniExcluir(String id) {
            return MiniApps.excluir(MainActivity.this, id);
        }
        @JavascriptInterface
        public String miniAbrir(String id) {
            return MiniApps.abrir(MainActivity.this, id);
        }

        // ---- Campainha / wakelock / tela ----
        @JavascriptInterface
        public void definirSomCampainha(String som) {
            getSharedPreferences("painel", MODE_PRIVATE).edit()
                    .putString("campainhaSom", som).apply();
        }

        @JavascriptInterface
        public void testarCampainha() {
            runOnUiThread(() -> { tocarSomLocal(); mostrarCardLocal(); });
        }

        /** Volume independente da campainha (0-100), salvo nesta TV. */
        @JavascriptInterface
        public int obterVolumeCampainha() {
            return Math.round(CampainhaService.volumeCampainha(MainActivity.this) * 100f);
        }

        @JavascriptInterface
        public void definirVolumeCampainha(int pct) {
            CampainhaService.definirVolumeCampainha(MainActivity.this, pct / 100f);
        }

        @JavascriptInterface
        public void wakelock(boolean ligado) {
            runOnUiThread(() -> definirWakelock(ligado));
        }

        /** Apaga só a tela pelo launcher (Power do controle pode derrubar o wakelock). */
        @JavascriptInterface
        public void apagarTela() {
            runOnUiThread(() -> {
                if (telaApagada != null) telaApagada.setVisibility(View.VISIBLE);
            });
        }
    }

    private void tocarSomLocal() {
        SharedPreferences p = getSharedPreferences("painel", MODE_PRIVATE);
        String som = p.getString("campainhaSom", "dingdong");
        CampainhaService.tocarSomCampainha(this, som);
    }

    private void mostrarCardLocal() {
        // Card de teste dentro do próprio launcher (o pop-up real vem do serviço)
        webView.evaluateJavascript(
                "window.__campainhaTeste && window.__campainhaTeste()", null);
    }

    private void definirWakelock(boolean ligado) {
        try {
            if (ligado) {
                if (wakeLock == null) {
                    PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                    wakeLock = pm.newWakeLock(
                            PowerManager.PARTIAL_WAKE_LOCK, "PainelDoDante:campainha");
                    wakeLock.setReferenceCounted(false);
                }
                if (!wakeLock.isHeld()) wakeLock.acquire();
            } else if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception ignored) {}
    }

    // ---------------- IPTV player ----------------
    private void tocarIptv(String url) {
        if (url == null || url.trim().isEmpty()) return;
        iptvUrl = url.trim();
        if (iptvPlayer == null) {
            iptvPlayer = new ExoPlayer.Builder(this).build();
            iptvPlayer.addListener(new Player.Listener() {
                @Override
                public void onPlayerError(PlaybackException error) {
                    // Tela bonita de reconexão fica na página (__iptvErro)
                    webView.evaluateJavascript(
                            "window.__iptvErro && window.__iptvErro()", null);
                }
            });
            iptvView.setPlayer(iptvPlayer);
        }
        iptvPlayer.setMediaItem(MediaItem.fromUri(iptvUrl));
        iptvPlayer.setPlayWhenReady(true);
        iptvPlayer.prepare();
        aplicarIptvLayout();
    }

    private void pararIptv() {
        iptvUrl = null;
        iptvCheia = false;
        if (iptvPlayer != null) {
            iptvPlayer.stop();
            iptvPlayer.clearMediaItems();
            iptvPlayer.release();
            iptvPlayer = null;
        }
        aplicarIptvLayout();
    }

    private void aplicarIptvLayout() {
        if (iptvView == null) return;
        if (iptvUrl == null) {
            iptvView.setVisibility(View.GONE);
            return;
        }
        FrameLayout.LayoutParams lp;
        if (iptvCheia) {
            lp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT);
            lp.gravity = Gravity.TOP | Gravity.START;
        } else if (iptvArea != null) {
            lp = new FrameLayout.LayoutParams(iptvArea[2], iptvArea[3]);
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.leftMargin = iptvArea[0];
            lp.topMargin = iptvArea[1];
        } else {
            int telaW = getWindow().getDecorView().getWidth();
            int w = telaW > 0 ? (int) (telaW * 0.32) : 560;
            lp = new FrameLayout.LayoutParams(w, w * 9 / 16);
            lp.gravity = Gravity.BOTTOM | Gravity.END;
            lp.bottomMargin = 140;
            lp.rightMargin = 40;
        }
        iptvView.setLayoutParams(lp);
        iptvView.setVisibility(View.VISIBLE);
        iptvView.bringToFront();
        if (telaApagada != null && telaApagada.getVisibility() == View.VISIBLE) {
            telaApagada.bringToFront();
        }
    }

    // ---------------- Permissões na primeira abertura ----------------
    private void pedirPermissoesPrimeiraVez() {
        SharedPreferences p = getSharedPreferences("painel", MODE_PRIVATE);
        if (p.getBoolean("permissoesPedidas", false)) return;
        p.edit().putBoolean("permissoesPedidas", true).apply();
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(
                    new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception ignored) {}
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        FrameLayout raiz = new FrameLayout(this);

        webView = new WebView(this);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new Bridge(), "LunaTV");
        webView.setFocusable(true);
        raiz.addView(webView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        iptvView = new PlayerView(this);
        iptvView.setUseController(false);
        iptvView.setVisibility(View.GONE);
        iptvView.setFocusable(false);
        raiz.addView(iptvView);

        // Tela apagada pelo launcher: preto total, qualquer tecla acorda.
        TextView apagada = new TextView(this);
        apagada.setBackgroundColor(Color.BLACK);
        apagada.setVisibility(View.GONE);
        apagada.setFocusable(false);
        telaApagada = apagada;
        raiz.addView(telaApagada, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(raiz);
        webView.requestFocus();
        webView.loadUrl("file:///android_asset/index.html");

        // Mini apps instalados atualizam sozinhos do GitHub (sem APK novo)
        new Thread(() -> MiniApps.atualizarInstalados(this)).start();

        // Campainha em segundo plano + sinal de vida pro painel adm
        try {
            Intent svc = new Intent(this, CampainhaService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
            else startService(svc);
        } catch (Exception ignored) {}
        pedirPermissoesPrimeiraVez();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (telaApagada != null && telaApagada.getVisibility() == View.VISIBLE) {
            telaApagada.setVisibility(View.GONE);
            return true; // qualquer tecla só acorda a tela
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            webView.evaluateJavascript("window.__voltar && window.__voltar()", null);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        pararIptv();
        definirWakelock(false);
        if (webView != null) webView.destroy();
        super.onDestroy();
    }
}
