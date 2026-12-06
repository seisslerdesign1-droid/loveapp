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

/** Haelt eine dauerhafte Verbindung zum Partner-Kanal und reagiert auf Nachrichten. */
public class HeartService extends Service {
    static final String CH_STATUS = "status";
    static final String CH_HEART = "heart";
    static final int ID_STATUS = 1;
    static final int ID_HEART = 2;
    static final int ID_INFO = 3;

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

    // ---------- Nachrichten ----------
    // H|geraet            Herz
    // J|geraet|name       Verbindungsanfrage
    // A|geraet|name       Anfrage angenommen
    // D|geraet            Anfrage abgelehnt
    // N|geraet|name       Name geaendert
    // X|geraet            Verbindung getrennt

    private void handleLine(String line) {
        try {
            JSONObject o = new JSONObject(line);
            if (!"message".equals(o.optString("event"))) return;
            String id = o.optString("id", "");
            if (!id.isEmpty()) Prefs.setLastId(this, id);

            String msg = o.optString("message", "");
            String[] p = msg.split("[|]", 3);
            if (p.length < 2) return;
            String type = p[0];
            String dev = p[1];
            String name = p.length > 2 ? p[2] : "";
            if (dev.equals(Prefs.getDeviceId(this))) return; // eigene Nachricht

            switch (type) {
                case "H": {
                    if (!dev.equals(Prefs.getPartnerDev(this))) return; // nur vom Partner
                    long time = o.optLong("time", 0);
                    if (time > 0 && System.currentTimeMillis() / 1000 - time > 1800) return; // zu alt
                    onHeart();
                    break;
                }
                case "J":
                    onJoin(dev, name);
                    break;
                case "A":
                    onAccepted(dev, name);
                    break;
                case "D":
                    onDeclined();
                    break;
                case "N":
                    if (dev.equals(Prefs.getPartnerDev(this))) {
                        Prefs.setPartnerName(this, name);
                        notifyUi();
                    }
                    break;
                case "X":
                    onPartnerLeft(dev);
                    break;
                default:
                    break;
            }
        } catch (Exception ignored) {
        }
    }

    private void onJoin(String dev, String name) {
        String partner = Prefs.getPartnerDev(this);
        if (!partner.isEmpty()) {
            // Schon verbunden: derselbe Partner fragt nochmal, dann Zusage wiederholen
            if (partner.equals(dev)) {
                sendAsync("A|" + Prefs.getDeviceId(this) + "|" + Prefs.getMyName(this));
            }
            return;
        }
        if (Prefs.isWaiting(this)) return; // wir sind selbst der Anfragende
        String shown = name.trim().isEmpty() ? "Jemand" : name.trim();
        Prefs.setPending(this, dev, shown);
        notifyUi();
        vibrateHeartbeat(this);
        info(ID_INFO, "Verbindungsanfrage", shown + " möchte sich mit dir verbinden");
    }

    private void onAccepted(String dev, String name) {
        if (!Prefs.isWaiting(this)) return;
        Prefs.setPartner(this, dev, name);
        notifyUi();
        vibrateHeartbeat(this);
        info(ID_INFO, "Verbunden", Prefs.display(this) + " hat deine Anfrage angenommen");
    }

    private void onDeclined() {
        if (!Prefs.isWaiting(this)) return;
        Prefs.clearPairing(this);
        Prefs.setNotice(this, "Deine Anfrage wurde abgelehnt.");
        notifyUi();
        stopSelf();
    }

    private void onPartnerLeft(String dev) {
        if (!dev.equals(Prefs.getPartnerDev(this))) return;
        Prefs.clearPairing(this);
        Prefs.setNotice(this, "Dein Partner hat die Verbindung getrennt.");
        notifyUi();
        stopSelf();
    }

    private void notifyUi() {
        Runnable r = MainActivity.onChange;
        if (r != null) r.run();
    }

    private void sendAsync(final String body) {
        final String topic = Prefs.topic(this);
        new Thread(() -> Net.send(topic, body)).start();
    }

    private void info(int id, String title, String text) {
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 3, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CH_HEART)
                .setSmallIcon(R.drawable.ic_heart)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        try {
            getSystemService(NotificationManager.class).notify(id, n);
        } catch (Exception ignored) {
        }
    }

    // ---------- Herz anzeigen ----------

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
                .setContentTitle("❤ " + Prefs.display(this) + " denkt an dich")
                .setContentText("Ein Herz für dich")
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

        // Direkt oeffnen, wenn erlaubt (App im Vordergrund oder "ueber anderen Apps anzeigen")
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
