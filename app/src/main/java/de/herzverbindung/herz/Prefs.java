package de.herzverbindung.herz;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.SecureRandom;
import java.util.UUID;

/** Speichert Kopplungscode, Namen und Partner-Zustand. */
final class Prefs {
    private static final String FILE = "herz";
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int MAX_NAME = 30;

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    // ---------- Code ----------

    /** Code ohne Bindestriche, Grossbuchstaben; leer = nicht gekoppelt. */
    static String getCode(Context c) {
        return sp(c).getString("code", "");
    }

    /** Startet eine neue Kopplung: alles vom alten Partner wird verworfen. */
    static void setCode(Context c, String code) {
        clearPairing(c);
        sp(c).edit().putString("code", normalize(code)).apply();
    }

    static void clearPairing(Context c) {
        sp(c).edit()
                .remove("code").remove("lastId")
                .remove("partnerDev").remove("partnerName").remove("alias")
                .remove("pendingDev").remove("pendingName")
                .remove("waiting")
                .apply();
    }

    static String normalize(String s) {
        return s == null ? "" : s.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
    }

    static boolean isValid(String normalized) {
        return normalized.length() == 12;
    }

    static String generateCode() {
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i++) sb.append(ALPHABET.charAt(r.nextInt(ALPHABET.length())));
        return sb.toString();
    }

    static String pretty(String code) {
        if (code.length() != 12) return code;
        return code.substring(0, 4) + "-" + code.substring(4, 8) + "-" + code.substring(8, 12);
    }

    static String topic(Context c) {
        return "herz-" + getCode(c).toLowerCase();
    }

    // ---------- Dieses Geraet ----------

    static String getDeviceId(Context c) {
        SharedPreferences p = sp(c);
        String id = p.getString("device", null);
        if (id == null) {
            id = UUID.randomUUID().toString().substring(0, 8);
            p.edit().putString("device", id).apply();
        }
        return id;
    }

    static String clip(String s) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > MAX_NAME ? s.substring(0, MAX_NAME) : s;
    }

    static String getMyName(Context c) {
        return sp(c).getString("myName", "");
    }

    static void setMyName(Context c, String name) {
        sp(c).edit().putString("myName", clip(name)).apply();
    }

    // ---------- Partner ----------

    static String getPartnerDev(Context c) {
        return sp(c).getString("partnerDev", "");
    }

    static boolean isConnected(Context c) {
        return !getPartnerDev(c).isEmpty();
    }

    static String getPartnerName(Context c) {
        return sp(c).getString("partnerName", "");
    }

    static void setPartner(Context c, String dev, String name) {
        sp(c).edit()
                .putString("partnerDev", dev)
                .putString("partnerName", clip(name))
                .remove("pendingDev").remove("pendingName")
                .remove("waiting")
                .apply();
    }

    static void setPartnerName(Context c, String name) {
        sp(c).edit().putString("partnerName", clip(name)).apply();
    }

    /** Name, den nur dieses Handy für den Partner verwendet (leer = Originalname). */
    static String getAlias(Context c) {
        return sp(c).getString("alias", "");
    }

    static void setAlias(Context c, String alias) {
        String a = clip(alias);
        if (a.isEmpty()) sp(c).edit().remove("alias").apply();
        else sp(c).edit().putString("alias", a).apply();
    }

    /** Der Name, der auf diesem Handy angezeigt wird. */
    static String display(Context c) {
        String a = getAlias(c);
        if (!a.isEmpty()) return a;
        String n = getPartnerName(c);
        return n.isEmpty() ? "Dein Schatz" : n;
    }

    // ---------- Anfragen ----------

    static boolean isWaiting(Context c) {
        return sp(c).getBoolean("waiting", false);
    }

    static void setWaiting(Context c, boolean w) {
        sp(c).edit().putBoolean("waiting", w).apply();
    }

    static String getPendingDev(Context c) {
        return sp(c).getString("pendingDev", "");
    }

    static String getPendingName(Context c) {
        return sp(c).getString("pendingName", "");
    }

    static void setPending(Context c, String dev, String name) {
        sp(c).edit().putString("pendingDev", dev).putString("pendingName", clip(name)).apply();
    }

    static void clearPending(Context c) {
        sp(c).edit().remove("pendingDev").remove("pendingName").apply();
    }

    // ---------- Hinweis für die Oberfläche ----------

    static void setNotice(Context c, String text) {
        sp(c).edit().putString("notice", text).apply();
    }

    static String takeNotice(Context c) {
        String n = sp(c).getString("notice", null);
        if (n != null) sp(c).edit().remove("notice").apply();
        return n;
    }

    // ---------- Nachrichten-Position ----------

    static String getLastId(Context c) {
        return sp(c).getString("lastId", null);
    }

    static void setLastId(Context c, String id) {
        sp(c).edit().putString("lastId", id).apply();
    }
}
package de.herzverbindung.herz;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.SecureRandom;
import java.util.UUID;

/** Speichert Kopplungscode und Geräte-ID. */
final class Prefs {
    private static final String FILE = "herz";
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Code ohne Bindestriche, Großbuchstaben; leer = nicht gekoppelt. */
    static String getCode(Context c) {
        return sp(c).getString("code", "");
    }

    static void setCode(Context c, String code) {
        sp(c).edit().putString("code", normalize(code)).remove("lastId").apply();
    }

    static void clearCode(Context c) {
        sp(c).edit().remove("code").remove("lastId").apply();
    }

    static String normalize(String s) {
        return s == null ? "" : s.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
    }

    static boolean isValid(String normalized) {
        return normalized.length() == 12;
    }

    static String generateCode() {
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i++) sb.append(ALPHABET.charAt(r.nextInt(ALPHABET.length())));
        return sb.toString();
    }

    static String pretty(String code) {
        if (code.length() != 12) return code;
        return code.substring(0, 4) + "-" + code.substring(4, 8) + "-" + code.substring(8, 12);
    }

    static String getDeviceId(Context c) {
        SharedPreferences p = sp(c);
        String id = p.getString("device", null);
        if (id == null) {
            id = UUID.randomUUID().toString().substring(0, 8);
            p.edit().putString("device", id).apply();
        }
        return id;
    }

    static String getLastId(Context c) {
        return sp(c).getString("lastId", null);
    }

    static void setLastId(Context c, String id) {
        sp(c).edit().putString("lastId", id).apply();
    }

    static String topic(Context c) {
        return "herz-" + getCode(c).toLowerCase();
    }
}
