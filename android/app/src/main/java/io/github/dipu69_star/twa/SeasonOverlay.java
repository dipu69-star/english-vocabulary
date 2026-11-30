package io.github.dipu69_star.twa;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import java.util.Calendar;
import java.util.Random;

/**
 * Lightweight seasonal particles over the main screen, like the web app:
 * small delicate snow in winter (Nov–Feb), rising embers in summer (Mar–Jun),
 * nothing in the rainy/autumn months. Capped particle count, allocation-free
 * drawing, and the loop only runs while the view is attached and resumed.
 */
public class SeasonOverlay extends View {
    private static final int MAX = 30;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random();
    private final float[] x = new float[MAX], y = new float[MAX];
    private final float[] sp = new float[MAX], sz = new float[MAX], ph = new float[MAX];
    private int mode = 0; // 0 none, 1 snow, 2 embers
    private boolean running = false, seeded = false;
    private int snowColor = 0xFFFFFFFF;

    /** Snow tint — white on dark themes, a grey-blue on light themes so it stays visible. */
    public void setSnowColor(int c) { snowColor = c; }

    public SeasonOverlay(Context ctx) {
        super(ctx);
        setClickable(false);
        setFocusable(false);
        int m = Calendar.getInstance().get(Calendar.MONTH);
        if (m == 10 || m == 11 || m == 0 || m == 1) mode = 1;       // winter
        else if (m >= 2 && m <= 5) mode = 2;                        // summer
    }

    public void setRunning(boolean r) {
        if (running == r) return;
        running = r;
        if (r && mode != 0) postInvalidate();
    }

    private void seed(int w, int h) {
        for (int i = 0; i < MAX; i++) {
            x[i] = rnd.nextFloat() * w;
            y[i] = rnd.nextFloat() * h;
            sp[i] = 0.5f + rnd.nextFloat() * 1.1f;
            sz[i] = 1.5f + rnd.nextFloat() * 2.6f;
            ph[i] = rnd.nextFloat() * 6.28f;
        }
        seeded = true;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (mode == 0 || getWidth() == 0) return;
        if (!seeded) seed(getWidth(), getHeight());
        int w = getWidth(), h = getHeight();
        for (int i = 0; i < MAX; i++) {
            if (mode == 1) { // snow: fall + gentle sway
                y[i] += sp[i];
                x[i] += Math.sin(ph[i] += 0.01f) * 0.4f;
                if (y[i] > h + 6) { y[i] = -6; x[i] = rnd.nextFloat() * w; }
                paint.setColor(snowColor);
                paint.setAlpha(150);
                c.drawCircle(x[i], y[i], sz[i], paint);
            } else { // embers: rise + flicker
                y[i] -= sp[i] * 1.4f;
                x[i] += Math.sin(ph[i] += 0.02f) * 0.5f;
                if (y[i] < -6) { y[i] = h + 6; x[i] = rnd.nextFloat() * w; }
                int a = 110 + (int) (70 * (0.5 + 0.5 * Math.sin(ph[i] * 3)));
                paint.setColor(0xFFFF9A3C);
                paint.setAlpha(a);
                c.drawCircle(x[i], y[i], sz[i] * 0.8f, paint);
            }
        }
        if (running) postInvalidateDelayed(33);
    }
}
