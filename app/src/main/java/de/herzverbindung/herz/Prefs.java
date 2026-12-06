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
