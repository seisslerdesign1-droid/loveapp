package de.herzverbindung.herz;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    static volatile boolean visible = false;
    /** Wird vom Dienst aufgerufen, wenn sich Partner-Zustand oder Namen ändern. */
    static volatile Runnable onChange = null;

    private static final int PINK = Color.rgb(233, 30, 99);
    private long lastSend = 0;
    private ScrollView scroll;
    private HeartView heartView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(24, 10, 18));
        scroll.setFillViewport(true);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        onChange = () -> runOnUiThread(this::render);
        if (!Prefs.getCode(this).isEmpty()) {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            }
            startHeartService();
        }
        render();
    }

    @Override
    protected void onPause() {
        visible = false;
        onChange = null;
        if (heartView != null) heartView.stopBeating();
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        startHeartService();
        render();
    }

    private void startHeartService() {
        try {
            startForegroundService(new Intent(this, HeartService.class));
        } catch (Exception e) {
            toast("Dienst konnte nicht gestartet werden");
        }
    }

    // ---------- UI ----------

    private void render() {
        String notice = Prefs.takeNotice(this);
        if (notice != null) toast(notice);

        scroll.removeAllViews();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(20), dp(32), dp(20), dp(24));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (Prefs.getCode(this).isEmpty()) {
            renderPairing(root);
        } else {
            renderPaired(root);
        }
    }

    private void renderPairing(LinearLayout root) {
        heartView = null;
        root.addView(label("❤ Herz", 34, PINK));
        root.addView(label("Gib deinen Namen ein und verbinde dich mit deinem Partner.\nEiner erstellt einen Code, der andere gibt ihn ein.",
                16, Color.WHITE), margins(0, 12, 0, 24));

        root.addView(label("Dein Name", 13, Color.LTGRAY));
        final EditText name = nameField(Prefs.getMyName(this));
        name.setHint("z. B. Anna");
        root.addView(name, matchWrap());

        Button create = button("Neuen Code erstellen");
        create.setOnClickListener(v -> {
            String n = readName(name);
            if (n == null) return;
            Prefs.setMyName(this, n);
            Prefs.setCode(this, Prefs.generateCode());
            onPaired();
        });
        root.addView(create, margins(0, 16, 0, 0));

        root.addView(label("oder Code vom Partner eingeben", 14, Color.LTGRAY), margins(0, 28, 0, 8));

        final EditText input = new EditText(this);
        input.setHint("XXXX-XXXX-XXXX");
        input.setHintTextColor(Color.GRAY);
        input.setTextColor(Color.WHITE);
        input.setGravity(Gravity.CENTER);
        input.setTextSize(22);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        root.addView(input, matchWrap());

        Button join = button("Anfrage senden");
        join.setOnClickListener(v -> {
            String n = readName(name);
            if (n == null) return;
            String code = Prefs.normalize(input.getText().toString());
            if (!Prefs.isValid(code)) {
                toast("Der Code hat 12 Zeichen, zum Beispiel ABCD-EFGH-JK23");
                return;
            }
            Prefs.setMyName(this, n);
            Prefs.setCode(this, code);
            Prefs.setWaiting(this, true);
            sendJoin();
            onPaired();
        });
        root.addView(join, margins(0, 8, 0, 0));
    }

    private void onPaired() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        startHeartService();
        render();
    }

    private void renderPaired(LinearLayout root) {
        final String code = Prefs.getCode(this);
        final boolean connected = Prefs.isConnected(this);
        final boolean waiting = Prefs.isWaiting(this);
        final String pendingDev = Prefs.getPendingDev(this);
        heartView = null;

        if (connected) {
            heartView = new HeartView(this);
            heartView.startBeating();
            heartView.setOnClickListener(v -> sendHeart());
            root.addView(heartView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(320)));

            root.addView(label("Tippe aufs Herz – " + Prefs.display(this) + " bekommt es sofort.",
                    16, Color.WHITE), margins(0, 0, 0, 8));
            root.addView(label("Verbunden mit " + Prefs.display(this), 13, Color.LTGRAY));

            Button alias = button("Name von " + Prefs.display(this) + " bei mir ändern");
            alias.setOnClickListener(v -> showAliasDialog());
            root.addView(alias, margins(0, 8, 0, 0));

            Button mine = button("Mein Name: " + Prefs.getMyName(this) + " (ändern)");
            mine.setOnClickListener(v -> showMyNameDialog());
            root.addView(mine, matchWrap());
        } else {
            root.addView(label("❤ Herz", 34, PINK));
            if (!waiting && !pendingDev.isEmpty()) {
                root.addView(label(Prefs.getPendingName(this) + " möchte sich mit dir verbinden",
                        20, Color.WHITE), margins(0, 16, 0, 16));
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                Button accept = button("Annehmen");
                accept.setOnClickListener(v -> {
                    Prefs.setPartner(this, Prefs.getPendingDev(this), Prefs.getPendingName(this));
                    sendAsync("A|" + Prefs.getDeviceId(this) + "|" + Prefs.getMyName(this));
                    render();
                });
                Button decline = button("Ablehnen");
                decline.setOnClickListener(v -> {
                    Prefs.clearPending(this);
                    sendAsync("D|" + Prefs.getDeviceId(this));
                    render();
                });
                LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                row.addView(accept, half);
                row.addView(decline, half);
                root.addView(row, matchWrap());
            } else if (waiting) {
                root.addView(label("Anfrage gesendet.\nWarte, bis dein Partner sie bestätigt.",
                        16, Color.WHITE), margins(0, 16, 0, 8));
                Button again = button("Anfrage erneut senden");
                again.setOnClickListener(v -> sendJoin());
                root.addView(again, matchWrap());
            } else {
                root.addView(label("Warte darauf, dass dein Partner den Code eingibt.",
                        16, Color.WHITE), margins(0, 16, 0, 8));
            }
        }

        if (!waiting) {
            root.addView(label("Dein Code", 13, Color.LTGRAY), margins(0, 20, 0, 0));
            root.addView(label(Prefs.pretty(code), 24, Color.WHITE));

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            Button share = button("Code teilen");
            share.setOnClickListener(v -> {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_TEXT, "Unser Herz-Code: " + Prefs.pretty(code));
                startActivity(Intent.createChooser(i, "Code senden"));
            });
            Button copy = button("Kopieren");
            copy.setOnClickListener(v -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("Herz-Code", Prefs.pretty(code)));
                toast("Code kopiert");
            });
            LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            row.addView(share, half);
            row.addView(copy, half);
            root.addView(row, margins(0, 8, 0, 0));
        }

        root.addView(label("Einrichtung – damit das Herz auch bei gesperrtem Handy ankommt",
                15, Color.rgb(255, 160, 190)), margins(0, 28, 0, 4));

        root.addView(setupButton("Benachrichtigungen", notificationsOk(), v -> {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            } else {
                open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            }
        }));
        if (Build.VERSION.SDK_INT >= 34) {
            root.addView(setupButton("Vollbild-Benachrichtigungen", fullScreenOk(), v ->
                    open(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                            Uri.parse("package:" + getPackageName())))));
        }
        root.addView(setupButton("Über anderen Apps anzeigen", Settings.canDrawOverlays(this), v ->
                open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())))));
        root.addView(setupButton("Akku-Optimierung ausschalten", batteryOk(), v ->
                open(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())))));

        Button unpair = button("Verbindung trennen");
        unpair.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Verbindung trennen?")
                .setMessage("Ihr bekommt dann keine Herzen mehr voneinander, bis ihr euch neu verbindet.")
                .setPositiveButton("Trennen", (d, w) -> {
                    sendAsync("X|" + Prefs.getDeviceId(this));
                    Prefs.clearPairing(this);
                    stopService(new Intent(this, HeartService.class));
                    render();
                })
                .setNegativeButton("Abbrechen", null)
                .show());
        root.addView(unpair, margins(0, 24, 0, 0));
    }

    // ---------- Namen ----------

    private EditText nameField(String initial) {
        EditText e = new EditText(this);
        e.setText(initial);
        e.setHintTextColor(Color.GRAY);
        e.setTextColor(Color.WHITE);
        e.setGravity(Gravity.CENTER);
        e.setTextSize(20);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(30)});
        return e;
    }

    private String readName(EditText e) {
        String n = Prefs.clip(e.getText().toString());
        if (n.isEmpty()) {
            toast("Bitte gib zuerst deinen Namen ein");
            return null;
        }
        return n;
    }

    private void showAliasDialog() {
        final EditText in = nameField(Prefs.display(this));
        in.setTextColor(Color.BLACK);
        in.setSelection(in.getText().length());
        new AlertDialog.Builder(this)
                .setTitle("Wie soll dein Partner bei dir heißen?")
                .setMessage("Das siehst nur du. Dein Partner sieht weiterhin seinen eigenen Namen.")
                .setView(in)
                .setPositiveButton("Speichern", (d, w) -> {
                    Prefs.setAlias(this, in.getText().toString());
                    render();
                })
                .setNeutralButton("Originalname", (d, w) -> {
                    Prefs.setAlias(this, "");
                    render();
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void showMyNameDialog() {
        final EditText in = nameField(Prefs.getMyName(this));
        in.setTextColor(Color.BLACK);
        in.setSelection(in.getText().length());
        new AlertDialog.Builder(this)
                .setTitle("Dein Name")
                .setMessage("Diesen Namen sieht dein Partner. Er kann ihn bei sich aber verändern.")
                .setView(in)
                .setPositiveButton("Speichern", (d, w) -> {
                    String n = Prefs.clip(in.getText().toString());
                    if (n.isEmpty()) return;
                    Prefs.setMyName(this, n);
                    sendAsync("N|" + Prefs.getDeviceId(this) + "|" + n);
                    render();
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    // ---------- Senden ----------

    private void sendAsync(final String body) {
        final String topic = Prefs.topic(this);
        new Thread(() -> Net.send(topic, body)).start();
    }

    private void sendJoin() {
        final String topic = Prefs.topic(this);
        final String body = "J|" + Prefs.getDeviceId(this) + "|" + Prefs.getMyName(this);
        new Thread(() -> {
            final boolean ok = Net.send(topic, body);
            runOnUiThread(() -> toast(ok ? "Anfrage gesendet" : "Nicht gesendet – Internet prüfen"));
        }).start();
    }

    private void sendHeart() {
        if (!Prefs.isConnected(this)) return;
        long now = System.currentTimeMillis();
        if (now - lastSend < 1200) return;
        lastSend = now;
        if (heartView != null) {
            heartView.pop();
            heartView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        }
        final String topic = Prefs.topic(this);
        final String dev = Prefs.getDeviceId(this);
        new Thread(() -> {
            final boolean ok = Net.sendHeart(topic, dev);
            runOnUiThread(() -> toast(ok ? "❤ gesendet" : "Nicht gesendet – Internet prüfen"));
        }).start();
    }

    // ---------- Status ----------

    private boolean notificationsOk() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return false;
        return getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    private boolean fullScreenOk() {
        if (Build.VERSION.SDK_INT < 34) return true;
        return getSystemService(NotificationManager.class).canUseFullScreenIntent();
    }

    private boolean batteryOk() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    // ---------- Helfer ----------

    private Button setupButton(String text, boolean ok, View.OnClickListener l) {
        Button b = button((ok ? "✓  " : "✗  ") + text);
        b.setOnClickListener(l);
        return b;
    }

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {
                toast("Einstellung nicht gefunden");
            }
        }
    }

    private TextView label(String text, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        return b;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams margins(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = matchWrap();
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
package de.herzverbindung.herz;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    static volatile boolean visible = false;
    private long lastSend = 0;
    private ScrollView scroll;
    private HeartView heartView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(24, 10, 18));
        scroll.setFillViewport(true);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        if (!Prefs.getCode(this).isEmpty()) {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            }
            startHeartService();
        }
        render();
    }

    @Override
    protected void onPause() {
        visible = false;
        if (heartView != null) heartView.stopBeating();
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        startHeartService();
        render();
    }

    private void startHeartService() {
        try {
            startForegroundService(new Intent(this, HeartService.class));
        } catch (Exception e) {
            toast("Dienst konnte nicht gestartet werden");
        }
    }

    // ---------- UI ----------

    private void render() {
        scroll.removeAllViews();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(20), dp(32), dp(20), dp(24));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (Prefs.getCode(this).isEmpty()) {
            renderPairing(root);
        } else {
            renderPaired(root);
        }
    }

    private void renderPairing(LinearLayout root) {
        heartView = null;
        root.addView(label("❤ Herz", 34, Color.rgb(233, 30, 99)));
        root.addView(label("Verbinde dich mit deinem Partner.\nEiner erstellt einen Code, der andere gibt ihn ein.",
                16, Color.WHITE), margins(0, 12, 0, 32));

        Button create = button("Neuen Code erstellen");
        create.setOnClickListener(v -> {
            Prefs.setCode(this, Prefs.generateCode());
            onPaired();
        });
        root.addView(create, matchWrap());

        root.addView(label("oder Code vom Partner eingeben", 14, Color.LTGRAY), margins(0, 32, 0, 8));

        final EditText input = new EditText(this);
        input.setHint("XXXX-XXXX-XXXX");
        input.setHintTextColor(Color.GRAY);
        input.setTextColor(Color.WHITE);
        input.setGravity(Gravity.CENTER);
        input.setTextSize(22);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        root.addView(input, matchWrap());

        Button join = button("Verbinden");
        join.setOnClickListener(v -> {
            String code = Prefs.normalize(input.getText().toString());
            if (!Prefs.isValid(code)) {
                toast("Der Code hat 12 Zeichen, zum Beispiel ABCD-EFGH-JK23");
                return;
            }
            Prefs.setCode(this, code);
            onPaired();
        });
        root.addView(join, margins(0, 8, 0, 0));
    }

    private void onPaired() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        startHeartService();
        render();
    }

    private void renderPaired(LinearLayout root) {
        String code = Prefs.getCode(this);

        heartView = new HeartView(this);
        heartView.startBeating();
        heartView.setOnClickListener(v -> sendHeart());
        root.addView(heartView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(320)));

        root.addView(label("Tippe aufs Herz – dein Partner bekommt es sofort.", 16, Color.WHITE),
                margins(0, 0, 0, 16));
        root.addView(label("Dein Code", 13, Color.LTGRAY));
        TextView codeView = label(Prefs.pretty(code), 24, Color.WHITE);
        root.addView(codeView);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button share = button("Code teilen");
        share.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, "Unser Herz-Code: " + Prefs.pretty(code));
            startActivity(Intent.createChooser(i, "Code senden"));
        });
        Button copy = button("Kopieren");
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("Herz-Code", Prefs.pretty(code)));
            toast("Code kopiert");
        });
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(share, half);
        row.addView(copy, half);
        root.addView(row, margins(0, 8, 0, 0));

        root.addView(label("Einrichtung – damit das Herz auch bei gesperrtem Handy ankommt",
                15, Color.rgb(255, 160, 190)), margins(0, 28, 0, 4));

        root.addView(setupButton("Benachrichtigungen", notificationsOk(), v -> {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            } else {
                open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            }
        }));
        if (Build.VERSION.SDK_INT >= 34) {
            root.addView(setupButton("Vollbild-Benachrichtigungen", fullScreenOk(), v ->
                    open(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                            Uri.parse("package:" + getPackageName())))));
        }
        root.addView(setupButton("Über anderen Apps anzeigen", Settings.canDrawOverlays(this), v ->
                open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())))));
        root.addView(setupButton("Akku-Optimierung ausschalten", batteryOk(), v ->
                open(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())))));

        Button unpair = button("Verbindung trennen");
        unpair.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Verbindung trennen?")
                .setMessage("Ihr bekommt dann keine Herzen mehr voneinander, bis ihr euch neu verbindet.")
                .setPositiveButton("Trennen", (d, w) -> {
                    Prefs.clearCode(this);
                    stopService(new Intent(this, HeartService.class));
                    render();
                })
                .setNegativeButton("Abbrechen", null)
                .show());
        root.addView(unpair, margins(0, 24, 0, 0));
    }

    private void sendHeart() {
        long now = System.currentTimeMillis();
        if (now - lastSend < 1200) return;
        lastSend = now;
        if (heartView != null) {
            heartView.pop();
            heartView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        }
        final String topic = Prefs.topic(this);
        final String dev = Prefs.getDeviceId(this);
        new Thread(() -> {
            final boolean ok = Net.sendHeart(topic, dev);
            runOnUiThread(() -> toast(ok ? "❤ gesendet" : "Nicht gesendet – Internet prüfen"));
        }).start();
    }

    // ---------- Status ----------

    private boolean notificationsOk() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return false;
        return getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    private boolean fullScreenOk() {
        if (Build.VERSION.SDK_INT < 34) return true;
        return getSystemService(NotificationManager.class).canUseFullScreenIntent();
    }

    private boolean batteryOk() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    // ---------- Helfer ----------

    private Button setupButton(String text, boolean ok, View.OnClickListener l) {
        Button b = button((ok ? "✓  " : "✗  ") + text);
        b.setOnClickListener(l);
        return b;
    }

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {
                toast("Einstellung nicht gefunden");
            }
        }
    }

    private TextView label(String text, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        return b;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams margins(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = matchWrap();
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
