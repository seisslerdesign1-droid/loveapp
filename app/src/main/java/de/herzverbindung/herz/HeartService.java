package de.herzverbindung.herz;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/** Hält eine dauerhafte Verbindung zum Partner-Kanal und reagiert auf Herzen. */
public class HeartService extends Service {
    static final String CH_STATUS = "status";
    static final String CH_HEART = "heart";
    static final int ID_STATUS = 1;
    static final int ID_HEART = 2;

    private Thread worker;
    private AtomicBoolean stopFlag;
    private volatile HttpURLConnection conn;
    private String currentTopic = "";

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);

        NotificationChannel status = new NotificationChannel(
                CH_STATUS, "Verbindung", NotificationManager.IMPORTANCE_MIN);
        status.setShowBadge(false);
        nm.createNotificationChannel(status);

        NotificationChannel heart = new NotificationChannel(
                CH_HEART, "Herzen", NotificationManager.IMPORTANCE_HIGH);
        heart.enableVibration(false); // Vibration machen wir selbst
        heart.setSound(null, null);
        heart.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(heart);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (Prefs.getCode(this).isEmpty()) {
            stopSelf();
            return START_NOT_STICKY;
        }

        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CH_STATUS)
                .setSmallIcon(R.drawable.ic_heart)
                .setContentTitle("Herz ist verbunden")
                .setContentText("Du bekommst Herzen von deinem Partner")
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID_STATUS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(ID_STATUS, n);
        }

        startWorker();
        return START_STICKY;
    }

    private synchronized void startWorker() {
        String topic = Prefs.topic(this);
        if (worker != null && worker.isAlive() && topic.equals(currentTopic)) return;
        stopWorker();
        currentTopic = topic;
        final AtomicBoolean flag = new AtomicBoolean(false);
        stopFlag = flag;
        final String t = topic;
        worker = new Thread(() -> loop(t, flag), "herz-listener");
        worker.start();
    }

    private synchronized void stopWorker() {
        if (stopFlag != null) stopFlag.set(true);
        HttpURLConnection c = conn;
        if (c != null) {
            try { c.disconnect(); } catch (Exception ignored) { }
        }
        if (worker != null) worker.interrupt();
        worker = null;
    }

    private void loop(String topic, AtomicBoolean stop) {
        long backoff = 3000;
        while (!stop.get()) {
            HttpURLConnection c = null;
            try {
                String since = Prefs.getLastId(this);
                if (since == null) {
                    since = String.valueOf(System.currentTimeMillis() / 1000);
                    Prefs.setLastId(this, since);
                }
                URL url = new URL(Net.BASE + topic + "/json?since=" + since);
                c = (HttpURLConnection) url.openConnection();
                conn = c;
                c.setConnectTimeout(15000);
                c.setReadTimeout(120000); // ntfy sendet alle ~45 s ein Lebenszeichen
                BufferedReader r = new BufferedReader(
                        new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                backoff = 3000;
                String line;
                while (!stop.get() && (line = r.readLine()) != null) {
                    handleLine(line);
                }
            } catch (Exception ignored) {
                // Verbindung weg: unten neu versuchen
            } finally {
                if (c != null) c.disconnect();
            }
            if (stop.get()) break;
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException e) {
                break;
            }
            backoff = Math.min(backoff * 2, 30000);
        }
    }

    private void handleLine(String line) {
        try {
            JSONObject o = new JSONObject(line);
            if (!"message".equals(o.optString("event"))) return;
            String id = o.optString("id", "");
            if (!id.isEmpty()) Prefs.setLastId(this, id);
            String msg = o.optString("message", "");
            if (!msg.startsWith("H|")) return;
            if (msg.substring(2).equals(Prefs.getDeviceId(this))) return; // eigenes Herz
            long time = o.optLong("time", 0);
            if (time > 0 && System.currentTimeMillis() / 1000 - time > 1800) return; // zu alt
            onHeart();
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private void onHeart() {
        vibrateHeartbeat(this);

        // Bildschirm kurz aufwecken
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            PowerManager.WakeLock wl = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "herz:wake");
            wl.acquire(5000);
        } catch (Exception ignored) {
        }

        Intent show = new Intent(this, HeartActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 2, show,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification n = new Notification.Builder(this, CH_HEART)
                .setSmallIcon(R.drawable.ic_heart)
                .setContentTitle("❤ Ein Herz für dich")
                .setContentText("Dein Schatz denkt an dich")
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(pi)
                .setFullScreenIntent(pi, true)
                .setAutoCancel(true)
                .setTimeoutAfter(20000)
                .build();
        try {
            getSystemService(NotificationManager.class).notify(ID_HEART, n);
        } catch (Exception ignored) {
        }

        // Direkt öffnen, wenn erlaubt (App im Vordergrund oder "über anderen Apps anzeigen")
        try {
            if (MainActivity.visible || Settings.canDrawOverlays(this)) {
                startActivity(show);
            }
        } catch (Exception ignored) {
        }
    }

    static void vibrateHeartbeat(Context c) {
        try {
            Vibrator v;
            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager vm = (VibratorManager) c.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                v = vm.getDefaultVibrator();
            } else {
                v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            }
            long[] pattern = {0, 130, 110, 230, 650, 130, 110, 230};
            v.vibrate(VibrationEffect.createWaveform(pattern, -1));
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onDestroy() {
        stopWorker();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
