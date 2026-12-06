package de.herzverbindung.herz;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

/** Zeigt ein pulsierendes Herz, auch ueber dem Sperrbildschirm. */
public class HeartActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable closer = this::finish;
    private HeartView heart;
    private TextView text;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(20, 2, 12));

        heart = new HeartView(this);
        heart.startBeating();
        root.addView(heart, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        text = new TextView(this);
        text.setTextColor(Color.WHITE);
        text.setTextSize(22);
        text.setGravity(Gravity.CENTER);
        int pad = (int) (48 * getResources().getDisplayMetrics().density);
        text.setPadding(pad, pad, pad, pad);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        root.addView(text, lp);
        updateText();

        root.setOnClickListener(v -> finish());
        setContentView(root);
        scheduleClose();
        cancelNotification();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        updateText();
        scheduleClose();
        cancelNotification();
    }

    private void updateText() {
        text.setText(Prefs.display(this) + " denkt an dich");
    }

    private void scheduleClose() {
        handler.removeCallbacks(closer);
        handler.postDelayed(closer, 10000);
    }

    private void cancelNotification() {
        try {
            getSystemService(NotificationManager.class).cancel(HeartService.ID_HEART);
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(closer);
        super.onDestroy();
    }
}
package de.herzverbindung.herz;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

/** Zeigt ein pulsierendes Herz, auch über dem Sperrbildschirm. */
public class HeartActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable closer = this::finish;
    private HeartView heart;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(20, 2, 12));

        heart = new HeartView(this);
        heart.startBeating();
        root.addView(heart, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView text = new TextView(this);
        text.setText("Dein Schatz denkt an dich");
        text.setTextColor(Color.WHITE);
        text.setTextSize(22);
        text.setGravity(Gravity.CENTER);
        int pad = (int) (48 * getResources().getDisplayMetrics().density);
        text.setPadding(pad, pad, pad, pad);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        root.addView(text, lp);

        root.setOnClickListener(v -> finish());
        setContentView(root);
        scheduleClose();
        cancelNotification();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        scheduleClose();
        cancelNotification();
    }

    private void scheduleClose() {
        handler.removeCallbacks(closer);
        handler.postDelayed(closer, 10000);
    }

    private void cancelNotification() {
        try {
            getSystemService(NotificationManager.class).cancel(HeartService.ID_HEART);
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(closer);
        super.onDestroy();
    }
}
