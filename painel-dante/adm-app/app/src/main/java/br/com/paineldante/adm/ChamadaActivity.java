package br.com.paineldante.adm;

import android.app.Activity;
import android.app.NotificationManager;
import android.graphics.Color;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Tela toda da chamada da TV: aparece por cima, toca e vibra,
 * e só sai quando o Wellington confirmar (ou em 60s).
 */
public class ChamadaActivity extends Activity {
    private Ringtone toque;
    private Vibrator vibrador;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setGravity(Gravity.CENTER);
        raiz.setPadding(64, 64, 64, 64);
        raiz.setBackgroundColor(Color.parseColor("#071C40"));

        TextView emoji = new TextView(this);
        emoji.setText("📞");
        emoji.setTextSize(90);
        emoji.setGravity(Gravity.CENTER);
        raiz.addView(emoji);

        TextView titulo = new TextView(this);
        titulo.setText("A TV tá te chamando!");
        titulo.setTextColor(Color.WHITE);
        titulo.setTextSize(34);
        titulo.setGravity(Gravity.CENTER);
        raiz.addView(titulo);

        TextView texto = new TextView(this);
        texto.setText("Alguém apertou Chamar Wellington\nno Painel do Dante 💙");
        texto.setTextColor(Color.parseColor("#BFE3FF"));
        texto.setTextSize(19);
        texto.setGravity(Gravity.CENTER);
        texto.setPadding(0, 28, 0, 56);
        raiz.addView(texto);

        Button jaVi = new Button(this);
        jaVi.setText("Já vi 💙");
        jaVi.setTextSize(22);
        jaVi.setOnClickListener(v -> encerrar());
        raiz.addView(jaVi);

        setContentView(raiz);
        tocarEVibrar();
        handler.postDelayed(this::encerrar, 60000);
    }

    private void tocarEVibrar() {
        try {
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            toque = RingtoneManager.getRingtone(this, uri);
            if (toque != null) {
                if (Build.VERSION.SDK_INT >= 28) toque.setLooping(true);
                toque.play();
            }
        } catch (Exception ignored) { }
        try {
            vibrador = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (vibrador != null) {
                long[] padrao = {0, 600, 400, 600, 400};
                if (Build.VERSION.SDK_INT >= 26) {
                    vibrador.vibrate(VibrationEffect.createWaveform(padrao, 0));
                } else {
                    vibrador.vibrate(padrao, 0);
                }
            }
        } catch (Exception ignored) { }
    }

    private void encerrar() {
        handler.removeCallbacksAndMessages(null);
        try { if (toque != null) toque.stop(); } catch (Exception ignored) { }
        try { if (vibrador != null) vibrador.cancel(); } catch (Exception ignored) { }
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(2);
        finish();
    }

    @Override
    protected void onDestroy() {
        try { if (toque != null) toque.stop(); } catch (Exception ignored) { }
        try { if (vibrador != null) vibrador.cancel(); } catch (Exception ignored) { }
        super.onDestroy();
    }
}
