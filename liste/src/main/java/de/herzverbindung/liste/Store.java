package de.herzverbindung.liste;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Speichert Kopplungscode und alle Listen und führt Änderungen beider Handys zusammen.
 * Beim Zusammenführen gewinnt pro Liste und pro Eintrag die jeweils neueste Änderung.
 * Gelöschtes bleibt als Markierung erhalten, damit es auch beim Partner verschwindet.
 */
final class Store {
    static final int NAMES = 0;
    static final int ITEMS = 1;
    static final int MAX_NAME = 40;
    static final int MAX_TEXT = 100;
    static final int MAX_COUNT = 9999;

    private static final String FILE = "liste";
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    static final class Item {
        String id = "";
        String text = "";
        int count = 1;
        boolean del;
        long ts;
        long cr;
        String dev = "";
    }

    static final class Lst {
        String id = "";
        String name = "";
        int type;
        boolean del;
        long ts;
        long cr;
        String dev = "";
        final List<Item> items = new ArrayList<>();

        Item find(String itemId) {
            for (Item i : items) if (i.id.equals(itemId)) return i;
            return null;
        }
    }

    private static Store inst;

    static synchronized Store get(Context c) {
        if (inst == null) inst = new Store(c.getApplicationContext());
        return inst;
    }

    private final SharedPreferences sp;
    private final Map<String, Lst> lists = new LinkedHashMap<>();
    /** Noch nicht gesendete Änderungen: Schlüssel → Zeitstempel der Änderung. */
    private final Map<String, Long> dirty = new LinkedHashMap<>();
    private long lastTs = 0;

    private Store(Context c) {
        sp = c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        load();
    }

    // ---------- Code ----------

    synchronized String getCode() {
        return sp.getString("code", "");
    }

    synchronized void setCode(String code) {
        wipeData();
        sp.edit().putString("code", normalize(code)).remove("lastId").apply();
    }

    /** Trennt die Verbindung und löscht alle Listen auf diesem Handy. */
    synchronized void clearAll() {
        wipeData();
        sp.edit().remove("code").remove("lastId").apply();
    }

    private void wipeData() {
        lists.clear();
        dirty.clear();
        sp.edit().remove("data").apply();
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

    synchronized String topic() {
        return "liste-" + getCode().toLowerCase();
    }

    synchronized String deviceId() {
        String id = sp.getString("device", null);
        if (id == null) {
            id = UUID.randomUUID().toString().substring(0, 8);
            sp.edit().putString("device", id).apply();
        }
        return id;
    }

    synchronized String getLastId() {
        return sp.getString("lastId", null);
    }

    synchronized void setLastId(String id) {
        if (id == null) sp.edit().remove("lastId").apply();
        else sp.edit().putString("lastId", id).apply();
    }

    static String clip(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    // ---------- Lesen (Kopien, damit die Oberfläche sicher darauf zugreifen kann) ----------

    synchronized List<Lst> snapshotLists() {
        List<Lst> out = new ArrayList<>();
        for (Lst l : lists.values()) {
            if (!l.del) out.add(copy(l));
        }
        Collections.sort(out, new Comparator<Lst>() {
            @Override
            public int compare(Lst a, Lst b) {
                return Long.compare(a.cr, b.cr);
            }
        });
        return out;
    }

    /** Liste mit allen nicht gelöschten Einträgen oder null, wenn es sie nicht (mehr) gibt. */
    synchronized Lst snapshotList(String id) {
        Lst l = lists.get(id);
        if (l == null || l.del) return null;
        return copy(l);
    }

    private Lst copy(Lst l) {
        Lst c = new Lst();
        c.id = l.id;
        c.name = l.name;
        c.type = l.type;
        c.cr = l.cr;
        c.ts = l.ts;
        c.dev = l.dev;
        for (Item i : l.items) {
            if (i.del) continue;
            Item n = new Item();
            n.id = i.id;
            n.text = i.text;
            n.count = i.count;
            n.cr = i.cr;
            n.ts = i.ts;
            n.dev = i.dev;
            c.items.add(n);
        }
        Collections.sort(c.items, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                return Long.compare(a.cr, b.cr);
            }
        });
        return c;
    }

    // ---------- Ändern (eigene Änderungen) ----------

    private long now() {
        long t = System.currentTimeMillis();
        if (t <= lastTs) t = lastTs + 1;
        lastTs = t;
        return t;
    }

    private void markList(Lst l) {
        dirty.put("l:" + l.id, l.ts);
    }

    private void markItem(Lst l, Item i) {
        dirty.put("i:" + l.id + ":" + i.id, i.ts);
    }

    private static String newId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    synchronized String createList(int type, String name) {
        Lst l = new Lst();
        l.id = newId();
        l.name = clip(name, MAX_NAME);
        l.type = type;
        l.cr = now();
        l.ts = l.cr;
        l.dev = deviceId();
        lists.put(l.id, l);
        markList(l);
        save();
        return l.id;
    }

    synchronized void renameList(String id, String name) {
        Lst l = lists.get(id);
        String n = clip(name, MAX_NAME);
        if (l == null || n.isEmpty() || n.equals(l.name)) return;
        l.name = n;
        touch(l);
    }

    synchronized void deleteList(String id) {
        Lst l = lists.get(id);
        if (l == null) return;
        l.del = true;
        touch(l);
    }

    private void touch(Lst l) {
        l.ts = now();
        l.dev = deviceId();
        markList(l);
        save();
    }

    synchronized void addItem(String listId, String text, int count) {
        Lst l = lists.get(listId);
        String t = clip(text, MAX_TEXT);
        if (l == null || l.del || t.isEmpty()) return;
        Item i = new Item();
        i.id = newId();
        i.text = t;
        i.count = Math.max(0, Math.min(MAX_COUNT, count));
        i.cr = now();
        i.ts = i.cr;
        i.dev = deviceId();
        l.items.add(i);
        markItem(l, i);
        save();
    }

    synchronized void setCount(String listId, String itemId, int count) {
        Lst l = lists.get(listId);
        Item i = l == null ? null : l.find(itemId);
        int c = Math.max(0, Math.min(MAX_COUNT, count));
        if (i == null || i.del || i.count == c) return;
        i.count = c;
        touchItem(l, i);
    }

    synchronized void setText(String listId, String itemId, String text) {
        Lst l = lists.get(listId);
        Item i = l == null ? null : l.find(itemId);
        String t = clip(text, MAX_TEXT);
        if (i == null || i.del || t.isEmpty() || t.equals(i.text)) return;
        i.text = t;
        touchItem(l, i);
    }

    synchronized void deleteItem(String listId, String itemId) {
        Lst l = lists.get(listId);
        Item i = l == null ? null : l.find(itemId);
        if (i == null || i.del) return;
        i.del = true;
        touchItem(l, i);
    }

    private void touchItem(Lst l, Item i) {
        i.ts = now();
        i.dev = deviceId();
        markItem(l, i);
        save();
    }

    // ---------- Synchronisation ----------

    private static boolean newer(long ts, String dev, long curTs, String curDev) {
        if (ts != curTs) return ts > curTs;
        return dev.compareTo(curDev) > 0;
    }

    private JSONObject listOp(Lst l) throws Exception {
        JSONObject o = new JSONObject();
        o.put("k", "l");
        o.put("id", l.id);
        o.put("n", l.name);
        o.put("ty", l.type);
        o.put("del", l.del ? 1 : 0);
        o.put("ts", l.ts);
        o.put("cr", l.cr);
        o.put("d", l.dev);
        return o;
    }

    private JSONObject itemOp(Lst l, Item i) throws Exception {
        JSONObject o = new JSONObject();
        o.put("k", "i");
        o.put("l", l.id);
        o.put("id", i.id);
        o.put("x", i.text);
        o.put("c", i.count);
        o.put("del", i.del ? 1 : 0);
        o.put("ts", i.ts);
        o.put("cr", i.cr);
        o.put("d", i.dev);
        return o;
    }

    synchronized Map<String, Long> dirtySnapshot() {
        return new HashMap<>(dirty);
    }

    /** Entfernt gesendete Änderungen, aber nur, wenn sie inzwischen nicht erneut geändert wurden. */
    synchronized void clearDirty(Map<String, Long> sent) {
        for (Map.Entry<String, Long> e : sent.entrySet()) {
            Long cur = dirty.get(e.getKey());
            if (cur != null && cur.equals(e.getValue())) dirty.remove(e.getKey());
        }
    }

    synchronized List<JSONObject> opsFor(Map<String, Long> keys) {
        List<JSONObject> out = new ArrayList<>();
        try {
            // Listen zuerst, damit Einträge beim Partner immer eine Liste vorfinden
            for (String k : keys.keySet()) {
                if (k.startsWith("l:")) {
                    Lst l = lists.get(k.substring(2));
                    if (l != null) out.add(listOp(l));
                }
            }
            for (String k : keys.keySet()) {
                if (k.startsWith("i:")) {
                    String[] p = k.split(":", 3);
                    Lst l = lists.get(p[1]);
                    Item i = l == null ? null : l.find(p[2]);
                    if (i != null) out.add(itemOp(l, i));
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** Alles, was dieses Handy kennt – für den Abgleich nach dem Verbinden. */
    synchronized List<JSONObject> dumpOps() {
        List<JSONObject> out = new ArrayList<>();
        try {
            for (Lst l : lists.values()) {
                out.add(listOp(l));
                for (Item i : l.items) out.add(itemOp(l, i));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** Übernimmt Änderungen des Partners. Gibt true zurück, wenn sich etwas geändert hat. */
    synchronized boolean applyOps(JSONArray ops) {
        boolean changed = false;
        for (int n = 0; n < ops.length(); n++) {
            JSONObject o = ops.optJSONObject(n);
            if (o == null) continue;
            String kind = o.optString("k");
            String dev = o.optString("d");
            long ts = o.optLong("ts");
            if ("l".equals(kind)) {
                String id = o.optString("id");
                if (id.isEmpty()) continue;
                Lst l = lists.get(id);
                if (l == null) {
                    l = new Lst();
                    l.id = id;
                    l.ts = -1;
                    lists.put(id, l);
                }
                if (l.ts == -1 || newer(ts, dev, l.ts, l.dev)) {
                    l.name = clip(o.optString("n"), MAX_NAME);
                    l.type = o.optInt("ty") == ITEMS ? ITEMS : NAMES;
                    l.del = o.optInt("del") == 1;
                    l.ts = ts;
                    l.cr = o.optLong("cr", ts);
                    l.dev = dev;
                    changed = true;
                }
            } else if ("i".equals(kind)) {
                Lst l = lists.get(o.optString("l"));
                String id = o.optString("id");
                if (l == null || id.isEmpty()) continue;
                Item i = l.find(id);
                if (i == null) {
                    i = new Item();
                    i.id = id;
                    i.ts = -1;
                    l.items.add(i);
                }
                if (i.ts == -1 || newer(ts, dev, i.ts, i.dev)) {
                    i.text = clip(o.optString("x"), MAX_TEXT);
                    i.count = Math.max(0, Math.min(MAX_COUNT, o.optInt("c", 1)));
                    i.del = o.optInt("del") == 1;
                    i.ts = ts;
                    i.cr = o.optLong("cr", ts);
                    i.dev = dev;
                    changed = true;
                }
            }
            if (ts > lastTs) lastTs = ts; // eigene Zeitstempel bleiben danach immer neuer
        }
        if (changed) save();
        return changed;
    }

    // ---------- Speichern ----------

    private void save() {
        try {
            JSONArray arr = new JSONArray();
            for (Lst l : lists.values()) {
                JSONObject o = listOp(l);
                JSONArray its = new JSONArray();
                for (Item i : l.items) its.put(itemOp(l, i));
                o.put("items", its);
                arr.put(o);
            }
            sp.edit().putString("data", arr.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private void load() {
        try {
            String s = sp.getString("data", null);
            if (s == null) return;
            JSONArray arr = new JSONArray(s);
            for (int n = 0; n < arr.length(); n++) {
                JSONObject o = arr.getJSONObject(n);
                Lst l = new Lst();
                l.id = o.optString("id");
                l.name = o.optString("n");
                l.type = o.optInt("ty");
                l.del = o.optInt("del") == 1;
                l.ts = o.optLong("ts");
                l.cr = o.optLong("cr");
                l.dev = o.optString("d");
                JSONArray its = o.optJSONArray("items");
                if (its != null) {
                    for (int k = 0; k < its.length(); k++) {
                        JSONObject p = its.getJSONObject(k);
                        Item i = new Item();
                        i.id = p.optString("id");
                        i.text = p.optString("x");
                        i.count = p.optInt("c", 1);
                        i.del = p.optInt("del") == 1;
                        i.ts = p.optLong("ts");
                        i.cr = p.optLong("cr");
                        i.dev = p.optString("d");
                        l.items.add(i);
                        if (i.ts > lastTs) lastTs = i.ts;
                    }
                }
                lists.put(l.id, l);
                if (l.ts > lastTs) lastTs = l.ts;
            }
        } catch (Exception ignored) {
        }
    }
}
