package br.com.painelluna;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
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

import androidx.annotation.OptIn;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.rtsp.RtspMediaSource;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ConnectException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Painel Luna TV v3.3 — launcher com módulos.
 * Câmera: só o padrão RTSP XMEye/XM (user=..._password=..._channel=0_stream=0|1|2),
 * com escolha de qualidade e troca automática pro stream leve se o decodificador
 * da TV não aguentar (a lógica de troca fica na página; aqui vai o código do erro).
 * A câmera local (RTSP) roda num PlayerView nativo (ExoPlayer/Media3) sobre o
 * WebView, porque WebView não toca RTSP. Nenhuma credencial fica no APK: a
 * configuração da câmera é digitada na TV e guardada só nela (localStorage).
 */
@OptIn(markerClass = UnstableApi.class)
public class MainActivity extends Activity {
    private WebView webView;
    private PlayerView cameraView;
    private ExoPlayer cameraPlayer;
    private String cameraUrl = null;
    private int cameraTentativaId = 0;
    private boolean cameraTelaCheia = false;
    private boolean cameraMiniVisivel = true;
    private int[] cameraArea = null; // x, y, w, h em pixels da tela
    private final AtomicBoolean buscandoCameras = new AtomicBoolean(false);

    // ---------------- Bridge JS ----------------
    public class Bridge {
        @JavascriptInterface
        public String listarApps() {
            try {
                PackageManager pm = getPackageManager();
                Intent main = new Intent(Intent.ACTION_MAIN, null);
                main.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> apps = pm.queryIntentActivities(main, 0, tentativaId);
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

        // ---- Câmera RTSP ----
        /** Posiciona o mini player sobre o espaço reservado na página (coords CSS). */
        @JavascriptInterface
        public void cameraArea(double x, double y, double w, double h,
                               double viewportW, double viewportH) {
            runOnUiThread(() -> {
                int telaW = getWindow().getDecorView().getWidth();
                int telaH = getWindow().getDecorView().getHeight();
                if (telaW == 0 || viewportW == 0) return;
                double sx = telaW / viewportW, sy = telaH / viewportH;
                cameraArea = new int[]{(int) (x * sx), (int) (y * sy),
                        (int) (w * sx), (int) (h * sy)};
                aplicarCameraLayout();
            });
        }

        @JavascriptInterface
        public void cameraTocar(String url, int tentativaId) {
            runOnUiThread(() -> tocarCamera(url, tentativaId));
        }

        @JavascriptInterface
        public void cameraParar() {
            runOnUiThread(() -> pararCamera());
        }

        @JavascriptInterface
        public void cameraTelaCheia(boolean cheia) {
            runOnUiThread(() -> {
                cameraTelaCheia = cheia;
                aplicarCameraLayout();
            });
        }

        /** Esconde/mostra o mini player (ex.: quando um módulo abre por cima). */
        @JavascriptInterface
        public void cameraMiniVisivel(boolean visivel) {
            runOnUiThread(() -> {
                cameraMiniVisivel = visivel;
                aplicarCameraLayout();
            });
        }

        /** Busca câmeras na rede local; resultado chega em window.__camerasEncontradas(json). */
        @JavascriptInterface
        public void buscarCameras() {
            if (!buscandoCameras.compareAndSet(false, true)) return;
            new Thread(() -> {
                String json;
                try {
                    json = varrerRede();
                } catch (Exception e) {
                    json = "[]";
                }
                buscandoCameras.set(false);
                final String resultado = json;
                runOnUiThread(() -> webView.evaluateJavascript(
                        "window.__camerasEncontradas && window.__camerasEncontradas(" +
                                JSONObject.quote(resultado) + ")", null));
            }).start();
        }
    }

    // ---------------- Câmera: player ----------------
    private void tocarCamera(String url, int tentativaId) {
        if (url == null || url.trim().isEmpty()) return;
        final String alvo = url.trim();
        cameraUrl = alvo;
        cameraTentativaId = tentativaId;
        // Pré-checagem: o IP responde na porta RTSP? Isso separa na tela
        // "IP não responde / porta fechada" de "usuário/senha recusados".
        new Thread(() -> {
            String host = null;
            int porta = 554;
            try {
                Uri uri = Uri.parse(alvo);
                host = uri.getHost();
                if (uri.getPort() > 0) porta = uri.getPort();
            } catch (Exception ignored) {
            }
            if (host == null || host.isEmpty()) {
                enviarErroCamera("IP da câmera inválido ou vazio.",
                        "Confira o IP digitado (ex.: 192.168.0.10).", 0, tentativaId);
                return;
            }
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(host, porta), 3000);
            } catch (ConnectException e) {
                enviarErroCamera("Porta " + porta + " fechada no IP " + host +
                                " — a câmera recusou a conexão.",
                        "IP errado, RTSP desligado na câmera ou outro aparelho nesse IP. " +
                                mascararSenha(String.valueOf(e.getMessage())), 0, tentativaId);
                return;
            } catch (SocketTimeoutException e) {
                enviarErroCamera("O IP " + host + " não respondeu (tempo esgotado).",
                        "Câmera desligada, fora da rede ou em Wi-Fi/cabo diferente da TV.", 0, tentativaId);
                return;
            } catch (UnknownHostException e) {
                enviarErroCamera("Não achei o IP " + host + " na rede.",
                        "Confira se o IP está certo e se a câmera está na mesma rede da TV.", 0, tentativaId);
                return;
            } catch (Exception e) {
                enviarErroCamera("Não consegui alcançar a câmera em " + host + ":" + porta + ".",
                        mascararSenha(e.getClass().getSimpleName() + ": " + e.getMessage()), 0, tentativaId);
                return;
            }
            runOnUiThread(() -> {
                if (alvo.equals(cameraUrl) && tentativaId == cameraTentativaId) {
                    iniciarPlayerCamera(alvo);
                }
            });
        }).start();
        aplicarCameraLayout();
    }

    private void iniciarPlayerCamera(String url) {
        if (cameraPlayer == null) {
            cameraPlayer = new ExoPlayer.Builder(this).build();
            cameraPlayer.addListener(new Player.Listener() {
                @Override
                public void onPlayerError(PlaybackException error) {
                    String detalhe = error.getErrorCodeName() + " (código " +
                            error.errorCode + ")";
                    String msg = error.getMessage();
                    if (msg != null && !msg.trim().isEmpty()) detalhe += " — " + msg;
                    Throwable causa = error.getCause();
                    if (causa != null && causa.getMessage() != null &&
                            !causa.getMessage().trim().isEmpty() &&
                            !causa.getMessage().equals(msg)) {
                        detalhe += " | causa: " + causa.getClass().getSimpleName() +
                                ": " + causa.getMessage();
                    }
                    enviarErroCamera(motivoErroPlayer(error, detalhe),
                            mascararSenha(detalhe), error.errorCode, cameraTentativaId);
                }

                @Override
                public void onPlaybackStateChanged(int state) {
                    if (state == Player.STATE_READY) {
                        webView.evaluateJavascript(
                                "window.__cameraTocando && window.__cameraTocando(" +
                                        cameraTentativaId + ")", null);
                    }
                }
            });
            cameraView.setPlayer(cameraPlayer);
        }
        RtspMediaSource fonte = new RtspMediaSource.Factory()
                .setForceUseRtpTcp(true)
                .setTimeoutMs(10000)
                .createMediaSource(MediaItem.fromUri(url));
        cameraPlayer.setMediaSource(fonte);
        cameraPlayer.setPlayWhenReady(true);
        cameraPlayer.prepare();
        aplicarCameraLayout();
    }

    /** Traduz o erro do player pra um motivo claro na tela. */
    private String motivoErroPlayer(PlaybackException error, String detalhe) {
        String texto = (detalhe == null ? "" : detalhe).toLowerCase();
        if (error.errorCode == 4001 || error.errorCode == 4002 ||
                error.errorCode == 4003 || error.errorCode == 4004 ||
                texto.contains("decoder") || texto.contains("exceeds_capabilities") ||
                texto.contains("format_supported=no")) {
            return "A TV não aguentou a resolução/codec desse vídeo da câmera " +
                    "(limitação do decodificador, código " + error.errorCode + ").";
        }
        if (texto.contains("401") || texto.contains("unauthorized") ||
                texto.contains("authentication")) {
            return "Usuário ou senha recusados pela câmera. Confira o login e a senha.";
        }
        if (texto.contains("404") || texto.contains("not found")) {
            return "A câmera respondeu, mas não achou o vídeo nesse endereço (404).";
        }
        if (texto.contains("timeout") || texto.contains("timed out")) {
            return "Tempo esgotado esperando o vídeo da câmera.";
        }
        if (texto.contains("connection refused") || texto.contains("connectexception")) {
            return "A câmera recusou a conexão (porta RTSP fechada ou IP errado).";
        }
        if (texto.contains("unknownhost") || texto.contains("unable to resolve")) {
            return "Não achei a câmera nesse IP na rede.";
        }
        return "Erro do player ao abrir o vídeo (código " + error.errorCode + ").";
    }

    private void enviarErroCamera(String motivo, String detalhe, int codigo, int tentativa) {
        runOnUiThread(() -> webView.evaluateJavascript(
                "window.__cameraErro && window.__cameraErro(" +
                        JSONObject.quote(motivo) + ", " +
                        JSONObject.quote(detalhe == null ? "" : detalhe) + ", " +
                        codigo + ", " + tentativa + ")",
                null));
    }

    /** Nunca deixa a senha da câmera aparecer numa mensagem de erro na tela. */
    private String mascararSenha(String texto) {
        if (texto == null) return "";
        return texto.replaceAll("_password=[^_\\s]*", "_password=••••");
    }

    private void pararCamera() {
        cameraUrl = null;
        cameraTentativaId = 0;
        if (cameraPlayer != null) {
            cameraPlayer.stop();
            cameraPlayer.clearMediaItems();
        }
        aplicarCameraLayout();
    }

    private void aplicarCameraLayout() {
        if (cameraView == null) return;
        boolean temCamera = cameraUrl != null;
        if (!temCamera || (!cameraTelaCheia && !cameraMiniVisivel)) {
            cameraView.setVisibility(View.GONE);
            return;
        }
        FrameLayout.LayoutParams lp;
        if (cameraTelaCheia) {
            lp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT);
            lp.gravity = Gravity.TOP | Gravity.START;
        } else if (cameraArea != null) {
            lp = new FrameLayout.LayoutParams(cameraArea[2], cameraArea[3]);
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.leftMargin = cameraArea[0];
            lp.topMargin = cameraArea[1];
        } else {
            int telaW = getWindow().getDecorView().getWidth();
            int w = telaW > 0 ? (int) (telaW * 0.26) : 480;
            lp = new FrameLayout.LayoutParams(w, w * 9 / 16);
            lp.gravity = Gravity.TOP | Gravity.END;
            lp.topMargin = 24;
            lp.rightMargin = 24;
        }
        cameraView.setLayoutParams(lp);
        cameraView.setVisibility(View.VISIBLE);
        cameraView.bringToFront();
    }

    // ---------------- Câmera: busca na rede local ----------------
    private String ipLocal() {
        try {
            List<NetworkInterface> interfaces =
                    Collections.list(NetworkInterface.getNetworkInterfaces());
            for (NetworkInterface ni : interfaces) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress addr : Collections.list(ni.getInetAddresses())) {
                    String host = addr.getHostAddress();
                    if (host != null && host.contains(".") && !host.startsWith("127.")) {
                        return host;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Varredura TCP só da porta RTSP 554 na sub-rede da TV. */
    private String varrerRede() throws Exception {
        Set<String> achados = ConcurrentHashMap.newKeySet();
        String meuIp = ipLocal();
        if (meuIp != null) {
            String base = meuIp.substring(0, meuIp.lastIndexOf('.') + 1);
            ExecutorService pool = Executors.newFixedThreadPool(64);
            for (int i = 1; i <= 254; i++) {
                final String ip = base + i;
                if (ip.equals(meuIp)) continue;
                pool.execute(() -> {
                    try (Socket s = new Socket()) {
                        s.connect(new InetSocketAddress(ip, 554), 300);
                        achados.add(ip);
                    } catch (Exception ignored) {
                    }
                });
            }
            pool.shutdown();
            pool.awaitTermination(20, TimeUnit.SECONDS);
        }
        List<String> ordenados = new ArrayList<>(achados);
        Collections.sort(ordenados);
        JSONArray arr = new JSONArray();
        for (String ip : ordenados) {
            JSONObject o = new JSONObject();
            o.put("ip", ip);
            o.put("portas", new JSONArray().put(554));
            arr.put(o);
        }
        return arr.toString();
    }

    // ---------------- Activity ----------------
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

        cameraView = new PlayerView(this);
        cameraView.setUseController(false);
        cameraView.setVisibility(View.GONE);
        cameraView.setFocusable(false);
        raiz.addView(cameraView);

        setContentView(raiz);
        webView.requestFocus();
        webView.loadUrl("file:///android_asset/index.html");
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            // Back nunca fecha direto: a página fecha a camada aberta
            // (tela cheia da câmera → módulo → confirmação de sair).
            webView.evaluateJavascript("window.__voltar && window.__voltar()", null);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (cameraPlayer != null) cameraPlayer.setPlayWhenReady(false);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (cameraPlayer != null && cameraUrl != null) cameraPlayer.setPlayWhenReady(true);
    }

    @Override
    protected void onDestroy() {
        if (cameraPlayer != null) cameraPlayer.release();
        if (webView != null) webView.destroy();
        super.onDestroy();
    }
}
