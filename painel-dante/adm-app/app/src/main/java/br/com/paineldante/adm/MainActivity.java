package br.com.paineldante.adm;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

/**
 * Painel adm do Painel do Dante — APK de celular (v1.0, preparado em
 * 22/12/2026 pra compilacao do dia seguinte, decisao do Wellington:
 * "o painel ADM vai nascer APK").
 *
 * A tela e o painel web aprovado ("WS e fofo"), copiado pra assets e
 * carregado local; rede so pro Supabase (status Realtime + comandos via
 * Edge Function comando-tv) e pro catalogo de radios.
 *
 * Ponte nativa minima (window.PainelAdm):
 *  - ligar(numero): abre o discador ja com o numero (ACTION_DIAL,
 *    sem permissao CALL_PHONE; quem aperta pra ligar e a pessoa).
 *  - abrirDiscador(): discador vazio.
 *  - salvarNumero/obterNumero: numero do atalho "Ligar pra mim",
 *    digitado pelo Wellington nas configuracoes e salvo SO no aparelho
 *    (SharedPreferences). Nenhum numero vem embutido no APK.
 *  - vibrar(ms): feedback curto ao enviar comando.
 */
public class MainActivity extends Activity {
    private static final int PEDIDO_ARQUIVO = 1001;
    private WebView webView;
    private ValueCallback<Uri[]> retornoArquivo;

    public class Ponte {
        @JavascriptInterface
        public void ligar(String numero) {
            final String limpo = numero == null ? "" : numero.replaceAll("[^0-9+]", "");
            runOnUiThread(() -> {
                if (limpo.isEmpty()) {
                    Toast.makeText(MainActivity.this,
                            "Cadastre seu numero em Mais > Configuracoes",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_DIAL,
                            Uri.parse("tel:" + limpo)));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this,
                            "Nao achei o discador neste aparelho",
                            Toast.LENGTH_LONG).show();
                }
            });
        }

        @JavascriptInterface
        public void abrirDiscador() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Intent.ACTION_DIAL));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this,
                            "Nao achei o discador neste aparelho",
                            Toast.LENGTH_LONG).show();
                }
            });
        }

        @JavascriptInterface
        public void salvarNumero(String numero) {
            prefs().edit().putString("numero_ligar",
                    numero == null ? "" : numero.trim()).apply();
        }

        @JavascriptInterface
        public String obterNumero() {
            return prefs().getString("numero_ligar", "");
        }

        @JavascriptInterface
        public void vibrar(int ms) {
            try {
                Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
                if (v == null) return;
                int tempo = Math.max(10, Math.min(ms, 400));
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createOneShot(
                            tempo, VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    v.vibrate(tempo);
                }
            } catch (Exception ignored) {
            }
        }
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("painel_adm", MODE_PRIVATE);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        webView = new WebView(this);
        webView.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(webView);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true); // localStorage das configuracoes
        s.setMediaPlaybackRequiresUserGesture(false);
        // A pagina mora em file:///android_asset e fala https com o
        // Supabase/GitHub Pages; sem isto o fetch de origem file://
        // pode ser barrado. E o nosso proprio painel, sem conteudo de fora.
        s.setAllowUniversalAccessFromFileURLs(true);

        webView.addJavascriptInterface(new Ponte(), "PainelAdm");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url.startsWith("file:///android_asset/")) return false;
                if (url.startsWith("tel:")) {
                    try {
                        startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse(url)));
                    } catch (Exception ignored) {
                    }
                    return true;
                }
                // Qualquer link externo abre fora do app, nao troca o painel.
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception ignored) {
                }
                return true;
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            // Seletor de foto (foto temporaria e papel de parede).
            @Override
            public boolean onShowFileChooser(WebView view,
                                             ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (retornoArquivo != null) retornoArquivo.onReceiveValue(null);
                retornoArquivo = callback;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                String[] aceitos = params.getAcceptTypes();
                if (aceitos != null && aceitos.length > 0
                        && aceitos[0] != null && !aceitos[0].isEmpty()) {
                    i.setType(aceitos[0]);
                    if (aceitos.length > 1) {
                        i.putExtra(Intent.EXTRA_MIME_TYPES, aceitos);
                    }
                } else {
                    i.setType("image/*");
                }
                try {
                    startActivityForResult(
                            Intent.createChooser(i, "Escolher imagem"),
                            PEDIDO_ARQUIVO);
                } catch (Exception e) {
                    retornoArquivo = null;
                    callback.onReceiveValue(null);
                    Toast.makeText(MainActivity.this,
                            "Nao achei app pra escolher foto",
                            Toast.LENGTH_LONG).show();
                }
                return true;
            }
        });

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        } else {
            webView.loadUrl("file:///android_asset/index.html");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PEDIDO_ARQUIVO || retornoArquivo == null) return;
        Uri[] resultado = null;
        if (resultCode == RESULT_OK && data != null && data.getData() != null) {
            resultado = new Uri[]{data.getData()};
        }
        retornoArquivo.onReceiveValue(resultado);
        retornoArquivo = null;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) webView.saveState(outState);
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
