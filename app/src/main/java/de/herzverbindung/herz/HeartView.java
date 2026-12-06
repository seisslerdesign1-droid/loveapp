package de.herzverbindung.herz;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Zeichnet ein großes Herz, optional pulsierend. */
class HeartView extends View {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float scale = 1f;
    private float pressScale = 1f;
    private ValueAnimator beat;

    HeartView(Context c) {
        super(c);
        fill.setColor(Color.rgb(233, 30, 99));
        fill.setStyle(Paint.Style.FILL);
        glow.setColor(Color.argb(60, 255, 80, 140));
        glow.setStyle(Paint.Style.FILL);
    }

    void startBeating() {
        if (beat != null) return;
        beat = ValueAnimator.ofFloat(0f, 1f);
        beat.setDuration(1100);
        beat.setRepeatCount(ValueAnimator.INFINITE);
        beat.setInterpolator(new LinearInterpolator());
        beat.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            // zwei Schläge, dann Pause
            float s;
            if (t < 0.15f) s = 1f + 0.10f * (t / 0.15f);
            else if (t < 0.30f) s = 1.10f - 0.10f * ((t - 0.15f) / 0.15f);
            else if (t < 0.45f) s = 1f + 0.07f * ((t - 0.30f) / 0.15f);
            else if (t < 0.60f) s = 1.07f - 0.07f * ((t - 0.45f) / 0.15f);
            else s = 1f;
            scale = s;
            invalidate();
        });
        beat.start();
    }

    void stopBeating() {
        if (beat != null) {
            beat.cancel();
            beat = null;
        }
        scale = 1f;
        invalidate();
    }

    /** Kurzes Eindrücken beim Antippen. */
    void pop() {
        ValueAnimator a = ValueAnimator.ofFloat(0.85f, 1f);
        a.setDuration(220);
        a.addUpdateListener(v -> {
            pressScale = (float) v.getAnimatedValue();
            invalidate();
        });
        a.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopBeating();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float size = Math.min(w, h) * 0.42f * scale * pressScale;
        float cx = w / 2f;
        float cy = h / 2f;

        buildHeart(cx, cy, size * 1.12f);
        canvas.drawPath(path, glow);
        buildHeart(cx, cy, size);
        canvas.drawPath(path, fill);
    }

    private void buildHeart(float cx, float cy, float size) {
        path.reset();
        // klassische Herzkurve; x in [-16,16], y in [-17,12]
        final int steps = 120;
        float k = size / 16f;
        for (int i = 0; i <= steps; i++) {
            double t = Math.PI * 2 * i / steps;
            double x = 16 * Math.pow(Math.sin(t), 3);
            double y = 13 * Math.cos(t) - 5 * Math.cos(2 * t) - 2 * Math.cos(3 * t) - Math.cos(4 * t);
            float px = cx + (float) x * k;
            float py = cy - (float) y * k + size * 0.08f;
            if (i == 0) path.moveTo(px, py);
            else path.lineTo(px, py);
        }
        path.close();
    }
}
