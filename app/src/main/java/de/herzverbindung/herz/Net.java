package de.herzverbindung.herz;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Sendet Nachrichten über ntfy.sh. */
final class Net {
    static final String BASE = "https://ntfy.sh/";

    private Net() {}

    /** Blockierend – nicht im UI-Thread aufrufen. */
    static boolean send(String topic, String body) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(BASE + topic).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setDoOutput(true);
            c.setRequestProperty("Title", "Herz");
            c.setRequestProperty("Priority", "min");
            byte[] data = body.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = c.getOutputStream()) {
                os.write(data);
            }
            int code = c.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    static boolean sendHeart(String topic, String deviceId) {
        return send(topic, "H|" + deviceId);
    }
}
package de.herzverbindung.herz;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Sendet ein Herz über ntfy.sh. */
final class Net {
    static final String BASE = "https://ntfy.sh/";

    private Net() {}

    /** Blockierend – nicht im UI-Thread aufrufen. */
    static boolean sendHeart(String topic, String deviceId) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(BASE + topic).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setDoOutput(true);
            c.setRequestProperty("Title", "Herz");
            c.setRequestProperty("Priority", "min");
            byte[] body = ("H|" + deviceId).getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = c.getOutputStream()) {
                os.write(body);
            }
            int code = c.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
