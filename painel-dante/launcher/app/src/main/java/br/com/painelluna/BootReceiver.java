package br.com.painelluna;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

/**
 * Sobe o serviço sozinho quando a TV liga (campainha/recados sem precisar
 * abrir o launcher). Também após atualizar o APK (MY_PACKAGE_REPLACED).
 */
public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "PainelDanteBoot";

    @Override
    public void onReceive(Context context, Intent intent) {
        String acao = intent != null ? intent.getAction() : null;
        if (!Intent.ACTION_BOOT_COMPLETED.equals(acao)
                && !"android.intent.action.QUICKBOOT_POWERON".equals(acao)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(acao)) {
            return;
        }
        try {
            Intent svc = new Intent(context, CampainhaService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(svc);
            } else {
                context.startService(svc);
            }
            Log.i(TAG, "Serviço iniciado no boot (" + acao + ")");
        } catch (Exception e) {
            // Android novo pode barrar FGS vindo do boot conforme o tipo;
            // o serviço sobe ao abrir o launcher. Logado, nunca silencioso.
            Log.w(TAG, "Não consegui subir o serviço no boot: " + e.getMessage());
        }
    }
}
