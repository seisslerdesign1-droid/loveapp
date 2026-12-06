package de.herzverbindung.herz;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Prefs.getCode(context).isEmpty()) {
            try {
                context.startForegroundService(new Intent(context, HeartService.class));
            } catch (Exception ignored) {
                // Start im Hintergrund nicht erlaubt: App beim nächsten Öffnen starten
            }
        }
    }
}
