package de.herzverbindung.liste;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Hält eine Verbindung zum gemeinsamen Kanal, solange die App offen ist, empfängt Änderungen
 * des Partners und sendet eigene Änderungen gesammelt ab.
 *
 * Nachrichten (JSON):
 *   {"t":"ops","d":geraet,"o":[...]}  Änderungen an Listen und Einträgen
 *   {"t":"req","d":geraet}            Bitte um einen vollständigen Abgleich
 */
final class Sync {
    interface Listener {
        /** Wird im UI-Thread aufgerufen, wenn der Partner etwas geändert hat. */
        void onRemoteChange();
    }

    private static final int BATCH_CHARS = 1800; // ntfy erlaubt höchstens 4096 Byte (Emojis zählen doppelt)
    private static final long HELLO_GAP = 15000;

    private final Store store;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Thread worker;
    private AtomicBoolean stopFlag;
    private volatile HttpURLConnection conn;
    private volatile boolean flushPending = false;
    private volatile boolean flushRunning = false;
    private volatile long lastHello = 0;

    Sync(Store store, Listener listener) {
        this.store = store;
        this.listener = listener;
    }

    synchronized void start() {
        if (worker != null && worker.isAlive()) return;
        final String topic = store.topic();
        final AtomicBoolean flag = new AtomicBoolean(false);
        stopFlag = flag;
        worker = new Thread(() -> loop(topic, flag), "liste-listener");
        worker.start();
    }

    synchronized void stop() {
        if (stopFlag != null) stopFlag.set(true);
        HttpURLConnection c = conn;
        if (c != null) {
            try { c.disconnect(); } catch (Exception ignored) { }
        }
        if (worker != null) worker.interrupt();
        worker = null;
    }

    /** Nach jeder eigenen Änderung aufrufen: sendet kurz danach alles Neue. */
    void changed() {
        scheduleFlush(600);
    }

    // ---------- Empfangen ----------

    private void loop(String topic, AtomicBoolean stop) {
        long backoff = 3000;
        while (!stop.get()) {
            HttpURLConnection c = null;
            try {
                String since = store.getLastId();
                if (since == null) {
                    since = String.valueOf(System.currentTimeMillis() / 1000);
                    store.setLastId(since);
                }
                URL url = new URL(Net.BASE + topic + "/json?since=" + since);
                c = (HttpURLConnection) url.openConnection();
                conn = c;
                c.setConnectTimeout(15000);
                c.setReadTimeout(120000); // ntfy sendet alle ~45 s ein Lebenszeichen
                int rc = c.getResponseCode();
                if (rc != 200) {
                    store.setLastId(null); // Position unbekannt: ab jetzt neu starten
                    throw new IOException("HTTP " + rc);
                }
                BufferedReader r = new BufferedReader(
                        new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                backoff = 3000;
                hello();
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
            if (!id.isEmpty()) store.setLastId(id);

            JSONObject m = new JSONObject(o.optString("message", ""));
            if (m.optString("d").equals(store.deviceId())) return; // eigene Nachricht
            String type = m.optString("t");
            if ("req".equals(type)) {
                sendDumpAsync();
            } else if ("ops".equals(type)) {
                JSONArray ops = m.optJSONArray("o");
                if (ops != null && store.applyOps(ops)) {
                    main.post(listener::onRemoteChange);
                }
            }
        } catch (Exception ignored) {
        }
    }

    // ---------- Senden ----------

    /** Fragt den Partner nach seinem Stand und schickt gleichzeitig den eigenen. */
    private void hello() {
        long now = System.currentTimeMillis();
        if (now - lastHello < HELLO_GAP) return;
        lastHello = now;
        new Thread(() -> {
            String topic = store.topic();
            try {
                JSONObject req = new JSONObject();
                req.put("t", "req");
                req.put("d", store.deviceId());
                Net.send(topic, req.toString());
            } catch (Exception ignored) {
            }
            sendOps(topic, store.dumpOps());
        }).start();
    }

    private void sendDumpAsync() {
        new Thread(() -> sendOps(store.topic(), store.dumpOps())).start();
    }

    private void scheduleFlush(long delay) {
        if (flushPending) return;
        flushPending = true;
        main.postDelayed(() -> {
            flushPending = false;
            flush();
        }, delay);
    }

    private void flush() {
        if (flushRunning) {
            scheduleFlush(500);
            return;
        }
        flushRunning = true;
        new Thread(() -> {
            try {
                Map<String, Long> keys = store.dirtySnapshot();
                if (keys.isEmpty()) return;
                String topic = store.topic();
                if (sendOps(topic, store.opsFor(keys))) {
                    store.clearDirty(keys);
                } else {
                    AtomicBoolean f = stopFlag;
                    if (f != null && !f.get()) main.post(() -> scheduleFlush(5000));
                }
            } finally {
                flushRunning = false;
            }
        }).start();
    }

    /** Blockierend. Teilt die Änderungen in Pakete, die in eine Nachricht passen. */
    private boolean sendOps(String topic, List<JSONObject> ops) {
        if (store.getCode().isEmpty()) return true;
        try {
            JSONArray batch = new JSONArray();
            int size = 0;
            for (JSONObject op : ops) {
                int len = op.toString().length();
                if (batch.length() > 0 && size + len > BATCH_CHARS) {
                    if (!sendBatch(topic, batch)) return false;
                    batch = new JSONArray();
                    size = 0;
                }
                batch.put(op);
                size += len;
            }
            return batch.length() == 0 || sendBatch(topic, batch);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean sendBatch(String topic, JSONArray batch) throws Exception {
        JSONObject env = new JSONObject();
        env.put("t", "ops");
        env.put("d", store.deviceId());
        env.put("o", batch);
        return Net.send(topic, env.toString());
    }
}
