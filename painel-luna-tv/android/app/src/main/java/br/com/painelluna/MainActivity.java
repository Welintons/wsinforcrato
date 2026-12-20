package br.com.painelluna;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.wifi.WifiManager;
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
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Painel Luna TV v3.0 — launcher com módulos.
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
        public void cameraTocar(String url) {
            runOnUiThread(() -> tocarCamera(url));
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
    private void tocarCamera(String url) {
        if (url == null || url.trim().isEmpty()) return;
        cameraUrl = url.trim();
        if (cameraPlayer == null) {
            cameraPlayer = new ExoPlayer.Builder(this).build();
            cameraPlayer.addListener(new Player.Listener() {
                @Override
                public void onPlayerError(PlaybackException error) {
                    webView.evaluateJavascript(
                            "window.__cameraErro && window.__cameraErro(" +
                                    JSONObject.quote("Não consegui conectar na câmera. " +
                                            "Confira IP, usuário, senha e caminho RTSP.") + ")",
                            null);
                }

                @Override
                public void onPlaybackStateChanged(int state) {
                    if (state == Player.STATE_READY) {
                        webView.evaluateJavascript(
                                "window.__cameraTocando && window.__cameraTocando()", null);
                    }
                }
            });
            cameraView.setPlayer(cameraPlayer);
        }
        RtspMediaSource fonte = new RtspMediaSource.Factory()
                .setForceUseRtpTcp(true)
                .createMediaSource(MediaItem.fromUri(cameraUrl));
        cameraPlayer.setMediaSource(fonte);
        cameraPlayer.setPlayWhenReady(true);
        cameraPlayer.prepare();
        aplicarCameraLayout();
    }

    private void pararCamera() {
        cameraUrl = null;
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

    /** ONVIF WS-Discovery (multicast) + varredura TCP das portas típicas de câmera. */
    private String varrerRede() throws Exception {
        Set<String> onvif = ConcurrentHashMap.newKeySet();
        ConcurrentHashMap<String, Set<Integer>> achados = new ConcurrentHashMap<>();

        WifiManager.MulticastLock lock = null;
        try {
            WifiManager wifi = (WifiManager) getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wifi != null) {
                lock = wifi.createMulticastLock("painel-luna-onvif");
                lock.setReferenceCounted(false);
                lock.acquire();
            }
        } catch (Exception ignored) {
        }

        Thread descoberta = new Thread(() -> {
            try (MulticastSocket socket = new MulticastSocket()) {
                socket.setSoTimeout(3000);
                String probe = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                        "<e:Envelope xmlns:e=\"http://www.w3.org/2003/05/soap-envelope\" " +
                        "xmlns:w=\"http://schemas.xmlsoap.org/ws/2004/08/addressing\" " +
                        "xmlns:d=\"http://schemas.xmlsoap.org/ws/2005/04/discovery\" " +
                        "xmlns:dn=\"http://www.onvif.org/ver10/network/wsdl\">" +
                        "<e:Header><w:MessageID>uuid:" + UUID.randomUUID() + "</w:MessageID>" +
                        "<w:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To>" +
                        "<w:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action>" +
                        "</e:Header><e:Body><d:Probe><d:Types>dn:NetworkVideoTransmitter</d:Types>" +
                        "</d:Probe></e:Body></e:Envelope>";
                byte[] dados = probe.getBytes(StandardCharsets.UTF_8);
                InetAddress grupo = InetAddress.getByName("239.255.255.250");
                socket.send(new DatagramPacket(dados, dados.length, grupo, 3702));
                byte[] buffer = new byte[8192];
                long fim = System.currentTimeMillis() + 3000;
                while (System.currentTimeMillis() < fim) {
                    DatagramPacket resposta = new DatagramPacket(buffer, buffer.length);
                    try {
                        socket.receive(resposta);
                    } catch (Exception e) {
                        break;
                    }
                    String ip = resposta.getAddress().getHostAddress();
                    if (ip != null) onvif.add(ip);
                }
            } catch (Exception ignored) {
            }
        });
        descoberta.start();

        String meuIp = ipLocal();
        if (meuIp != null) {
            String base = meuIp.substring(0, meuIp.lastIndexOf('.') + 1);
            int[] portas = {554, 8554, 37777, 8000, 80};
            ExecutorService pool = Executors.newFixedThreadPool(64);
            for (int i = 1; i <= 254; i++) {
                final String ip = base + i;
                if (ip.equals(meuIp)) continue;
                pool.execute(() -> {
                    for (int porta : portas) {
                        try (Socket s = new Socket()) {
                            s.connect(new InetSocketAddress(ip, porta), 250);
                            achados.computeIfAbsent(ip,
                                    k -> ConcurrentHashMap.newKeySet()).add(porta);
                            if (porta == 554 || porta == 8554) break;
                        } catch (Exception ignored) {
                        }
                    }
                });
            }
            pool.shutdown();
            pool.awaitTermination(20, TimeUnit.SECONDS);
        }
        descoberta.join(4000);
        if (lock != null) {
            try { lock.release(); } catch (Exception ignored) { }
        }

        Set<String> ips = new HashSet<>(achados.keySet());
        ips.addAll(onvif);
        List<String> ordenados = new ArrayList<>(ips);
        Collections.sort(ordenados, (a, b) -> {
            boolean aCam = onvif.contains(a) || temRtsp(achados.get(a));
            boolean bCam = onvif.contains(b) || temRtsp(achados.get(b));
            if (aCam != bCam) return aCam ? -1 : 1;
            return a.compareTo(b);
        });
        JSONArray arr = new JSONArray();
        for (String ip : ordenados) {
            JSONObject o = new JSONObject();
            o.put("ip", ip);
            o.put("onvif", onvif.contains(ip));
            JSONArray ps = new JSONArray();
            Set<Integer> portas = achados.get(ip);
            if (portas != null) {
                List<Integer> lista = new ArrayList<>(portas);
                Collections.sort(lista);
                for (int p : lista) ps.put(p);
            }
            o.put("portas", ps);
            arr.put(o);
        }
        return arr.toString();
    }

    private boolean temRtsp(Set<Integer> portas) {
        return portas != null && (portas.contains(554) || portas.contains(8554));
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
