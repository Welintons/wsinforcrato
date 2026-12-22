package br.com.paineldante.adm;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

/** Sobe a escuta da chamada da TV sozinho ao ligar o celular. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            Intent svc = new Intent(context, ChamadaService.class);
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(svc);
            else context.startService(svc);
        } catch (Exception e) {
            Log.w("PainelAdmBoot", "Subir escuta da chamada falhou: " + e.getMessage());
        }
    }
}
