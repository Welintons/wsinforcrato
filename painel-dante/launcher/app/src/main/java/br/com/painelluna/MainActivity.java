package br.com.painelluna;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Base64;
import android.util.Log;
import android.view.KeyEvent;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Painel do Dante v5.0 — launcher Android TV leve do Wellington.
 * Tela inicial local (assets): Apps, Agenda, Pé-de-Meia, área inteligente
 * discreta no canto superior direito, relógio/clima discretos.
 * Fora: rádio (módulo), IPTV/ExoPlayer, WS Play, loja/mini apps,
 * wakelock e apagar tela. Rádio e campainha vivem no serviço
 * (CampainhaService) via comandos do painel adm/chat.
 * Sem FLAG_KEEP_SCREEN_ON: a TV dorme no tempo dela.
 */
public class MainActivity extends Activity {
    private static final String TAG = "PainelDanteMain";
    private WebView webView;
    /** Cache de ícones de apps (não regenera PNG a cada listagem). */
    private final Map<String, String> cacheIcones = new ConcurrentHashMap<>();

    private final BroadcastReceiver papelParedeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            aplicarPapelParedeNaPagina();
        }
    };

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
                    o.put("icone", iconeDoApp(pm, ri, pkg));
                    arr.put(o);
                }
                return arr.toString();
            } catch (Exception e) {
                Log.w(TAG, "listarApps falhou: " + e.getMessage());
                return "[]";
            }
        }

        /** Ícone menor (64px) e com cache: listagem bem mais leve que a v4.4. */
        private String iconeDoApp(PackageManager pm, ResolveInfo ri, String pkg) {
            String emCache = cacheIcones.get(pkg);
            if (emCache != null) return emCache;
            try {
                Drawable d = ri.loadIcon(pm);
                Bitmap b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                d.setBounds(0, 0, 64, 64);
                d.draw(c);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.PNG, 90, out);
                String icone = "data:image/png;base64,"
                        + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
                cacheIcones.put(pkg, icone);
                return icone;
            } catch (Exception e) {
                Log.w(TAG, "Ícone de " + pkg + " falhou: " + e.getMessage());
                return "";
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
                Log.w(TAG, "abrirApp " + pacote + " falhou: " + e.getMessage());
                return false;
            }
        }

        @JavascriptInterface
        public void sair() {
            runOnUiThread(() -> moveTaskToBack(true));
        }

        // ---- Campainha interna (config fica no painel adm; aqui só o básico) ----
        @JavascriptInterface
        public void definirSomCampainha(String som) {
            getSharedPreferences("painel", MODE_PRIVATE).edit()
                    .putString("campainhaSom", som).apply();
        }

        @JavascriptInterface
        public int obterVolumeCampainha() {
            return Math.round(CampainhaService.volumeCampainha(MainActivity.this) * 100f);
        }

        @JavascriptInterface
        public void definirVolumeCampainha(int pct) {
            CampainhaService.definirVolumeCampainha(MainActivity.this, pct / 100f);
        }

        /** Botão Chamar Wellington: notificação tela toda no celular dele. */
        @JavascriptInterface
        public void chamarWellington() {
            Intent i = new Intent(MainActivity.this, CampainhaService.class);
            i.putExtra("acao_local", "chamar_wellington");
            try {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
                else startService(i);
            } catch (Exception e) {
                Log.w(TAG, "chamarWellington falhou: " + e.getMessage());
            }
        }

        /** Rádio na própria TV (botão Rádio da tela inicial). */
        @JavascriptInterface
        public void tocarRadio(String url, String nome) {
            Intent i = new Intent(MainActivity.this, CampainhaService.class);
            i.putExtra("acao_local", "radio_tocar");
            i.putExtra("url", url);
            i.putExtra("nome", nome);
            try {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
                else startService(i);
            } catch (Exception e) {
                Log.w(TAG, "tocarRadio falhou: " + e.getMessage());
            }
        }

        @JavascriptInterface
        public void pararRadio() {
            Intent i = new Intent(MainActivity.this, CampainhaService.class);
            i.putExtra("acao_local", "radio_parar");
            try {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
                else startService(i);
            } catch (Exception e) {
                Log.w(TAG, "pararRadio falhou: " + e.getMessage());
            }
        }

        @JavascriptInterface
        public String radioAtual() {
            return getSharedPreferences("painel", MODE_PRIVATE)
                    .getString("radioAtual", "");
        }

        /** Papel de parede salvo na TV (comando papel_parede); "" = fundo padrão. */
        @JavascriptInterface
        public String obterPapelParede() {
            File arquivo = CampainhaService.arquivoPapelParede(MainActivity.this);
            return arquivo.exists() ? "file://" + arquivo.getAbsolutePath() : "";
        }
    }

    private void aplicarPapelParedeNaPagina() {
        if (webView != null) {
            webView.evaluateJavascript(
                    "window.__aplicarPapelParede && window.__aplicarPapelParede()", null);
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
            } catch (Exception e) {
                Log.w(TAG, "Pedir sobreposição falhou: " + e.getMessage());
            }
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        // Sem FLAG_KEEP_SCREEN_ON (definição do Wellington na v5).

        FrameLayout raiz = new FrameLayout(this);
        webView = new WebView(this);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true); // favoritos dos apps
        s.setMediaPlaybackRequiresUserGesture(true); // página não toca mídia
        s.setAllowFileAccess(true); // papel de parede salvo na TV (files/)
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (url.startsWith("file:///android_asset/")) return false;
                Log.w(TAG, "Navegação bloqueada na página local: " + url);
                return true; // página é local; nada navega pra fora
            }
        });
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new Bridge(), "LunaTV");
        webView.setFocusable(true);
        raiz.addView(webView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(raiz);
        webView.requestFocus();
        webView.loadUrl("file:///android_asset/index.html");

        // Serviço da campainha/comandos (também sobe no boot)
        try {
            Intent svc = new Intent(this, CampainhaService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
            else startService(svc);
        } catch (Exception e) {
            Log.w(TAG, "Subir serviço falhou: " + e.getMessage());
        }
        pedirPermissoesPrimeiraVez();
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filtro = new IntentFilter(CampainhaService.ACAO_PAPEL_PAREDE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(papelParedeReceiver, filtro, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(papelParedeReceiver, filtro);
        }
        aplicarPapelParedeNaPagina(); // cobre troca feita com launcher fechado/reboot
    }

    @Override
    protected void onPause() {
        try {
            unregisterReceiver(papelParedeReceiver);
        } catch (Exception e) {
            Log.w(TAG, "Desregistrar receiver: " + e.getMessage());
        }
        super.onPause();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            webView.evaluateJavascript("window.__voltar && window.__voltar()", null);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        if (webView != null) webView.destroy();
        super.onDestroy();
    }
}
