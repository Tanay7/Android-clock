package io.github.tanay7.clock.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.SweepGradient;
import android.view.View;

import io.github.tanay7.clock.gnss.GnssEngine;

/**
 * Polar sky view of the satellites (north up, zenith in the middle), coloured by constellation,
 * filled when used in the fix. The radar sweep is a second hand: it points at the true second.
 */
final class SkyPlot extends View {

    private final Ui hud;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
            label = new Paint(Paint.ANTI_ALIAS_FLAG), sweep = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DashPathEffect dash;
    private GnssEngine g;
    private float sweepDeg, cx, cy, r;

    SkyPlot(Context c, Ui hud) {
        super(c);
        this.hud = hud;
        line.setStyle(Paint.Style.STROKE);
        label.setTypeface(hud.digits);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTextSize(hud.dp(10));
        dash = new DashPathEffect(new float[]{hud.dp(3), hud.dp(4)}, 0);
    }

    void set(GnssEngine g, float secondFraction) {
        this.g = g;
        sweepDeg = secondFraction * 360f;
        invalidate();
    }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        setMeasuredDimension(width, Math.min(width, hud.dp(300)));
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        cx = w / 2f;
        cy = h / 2f;
        r = Math.min(w, h) / 2f - hud.dp(16);
        sweep.setShader(new SweepGradient(cx, cy, new int[]{0, 0, Ui.alpha(hud.primary, 0x70)}, new float[]{0, 0.86f, 1}));
    }

    @Override protected void onDraw(Canvas c) {
        // the sweep, its bright edge at the current second (0° of the gradient is 3 o'clock)
        c.save();
        c.rotate(sweepDeg - 90, cx, cy);
        c.drawCircle(cx, cy, r, sweep);
        c.restore();
        double sa = Math.toRadians(sweepDeg - 90);
        line.setColor(Ui.alpha(hud.primary, 0xD0));
        line.setStrokeWidth(hud.dp(1.5f));
        c.drawLine(cx, cy, cx + (float) Math.cos(sa) * r, cy + (float) Math.sin(sa) * r, line);

        // elevation rings 0°, 30°, 60° and the cross
        line.setStrokeWidth(Math.max(1, hud.d));
        line.setColor(Ui.alpha(hud.text3, 0x80));
        line.setPathEffect(null);
        c.drawCircle(cx, cy, r, line);
        line.setPathEffect(dash);
        c.drawCircle(cx, cy, r * 2 / 3f, line);
        c.drawCircle(cx, cy, r / 3f, line);
        c.drawLine(cx - r, cy, cx + r, cy, line);
        c.drawLine(cx, cy - r, cx, cy + r, line);
        line.setPathEffect(null);
        label.setColor(hud.text2);
        float th = label.getTextSize() * 0.35f;
        c.drawText("N", cx, cy - r - hud.dp(4), label);
        c.drawText("S", cx, cy + r + hud.dp(12), label);
        c.drawText("E", cx + r + hud.dp(8), cy + th, label);
        c.drawText("W", cx - r - hud.dp(8), cy + th, label);
        label.setColor(hud.text3);
        c.drawText("30°", cx + hud.dp(12), cy - r * 2 / 3f + hud.dp(10), label);
        c.drawText("60°", cx + hud.dp(12), cy - r / 3f + hud.dp(10), label);

        if (g == null) return;
        int n = Math.min(g.satCount, g.svid.length);
        for (int i = 0; i < n; i++) {
            float el = g.elev[i], az = g.azim[i];
            if (el <= 0 && az == 0) continue; // no position known
            double a = Math.toRadians(az);
            float rr = r * (90 - Math.max(0, el)) / 90f;
            float x = cx + (float) Math.sin(a) * rr, y = cy - (float) Math.cos(a) * rr;
            int col = color(hud, g.type[i]);
            float size = hud.dp(3) + Math.min(1f, g.cn0[i] / 50f) * hud.dp(4);
            float diff = Math.abs(((sweepDeg - az) % 360 + 360) % 360);
            boolean ping = diff < 25; // the sweep just passed it
            if (g.used[i]) {
                fill.setColor(Ui.alpha(col, ping ? 0x70 : 0x35));
                c.drawCircle(x, y, size * (ping ? 2.8f : 2.2f), fill);
                fill.setColor(col);
                c.drawCircle(x, y, size, fill);
            } else {
                line.setColor(Ui.alpha(col, ping ? 0xFF : 0xA0));
                line.setStrokeWidth(hud.dp(1.5f));
                c.drawCircle(x, y, size, line);
            }
            label.setColor(Ui.alpha(hud.text2, 0xC0));
            c.drawText(number(g.svid[i]), x, y - size - hud.dp(3), label);
        }
    }

    private static final String[] NUMBERS = new String[300];

    /** A satellite number as text, kept: it is drawn on every frame. */
    static String number(int n) {
        if (n < 0 || n >= NUMBERS.length) return Integer.toString(n);
        if (NUMBERS[n] == null) NUMBERS[n] = Integer.toString(n);
        return NUMBERS[n];
    }

    /** Constellation colours from the theme. */
    static int color(Ui h, int constellation) {
        switch (constellation) {
            case 1: return h.primary;     // GPS
            case 3: return h.bad;         // GLONASS
            case 6: return h.violet;      // Galileo
            case 5: return h.warn;        // BeiDou
            case 4: return h.good;        // QZSS
            case 7: return h.heroEnd;     // NavIC
            case 2: return h.text3;       // SBAS
            default: return h.text2;
        }
    }
}

/** Signal strength (C/N0) of every tracked satellite: solid when used in the fix. */
final class SignalBars extends View {

    private final Ui hud;
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG), grid = new Paint(), label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private GnssEngine g;
    private Integer[] order = new Integer[0];

    SignalBars(Context c, Ui hud) {
        super(c);
        this.hud = hud;
        grid.setStrokeWidth(Math.max(1, hud.d * 0.7f));
        grid.setPathEffect(new DashPathEffect(new float[]{hud.dp(2), hud.dp(3)}, 0));
        grid.setStyle(Paint.Style.STROKE);
        label.setTypeface(hud.digits);
        label.setTextSize(hud.dp(8));
        label.setTextAlign(Paint.Align.CENTER);
    }

    void set(GnssEngine g) {
        this.g = g;
        invalidate();
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), hud.dp(120));
    }

    @Override protected void onDraw(Canvas c) {
        float left = hud.dp(22), bottom = getHeight() - hud.dp(14), top = hud.dp(4), w = getWidth() - left;
        float scale = (bottom - top) / 55f;
        grid.setColor(Ui.alpha(hud.text3, 0x70));
        label.setColor(hud.text3);
        label.setTextAlign(Paint.Align.RIGHT);
        for (int db = 10; db <= 50; db += 20) {
            float y = bottom - db * scale;
            c.drawLine(left, y, getWidth(), y, grid);
            c.drawText(Integer.toString(db), left - hud.dp(4), y + hud.dp(3), label);
        }
        label.setTextAlign(Paint.Align.CENTER);
        if (g == null) return;
        int n = Math.min(g.satCount, g.cn0.length), shown = 0;
        if (order.length != n) order = new Integer[n];
        for (int i = 0; i < n; i++) if (g.cn0[i] > 0) order[shown++] = i;
        if (shown == 0) return;
        final GnssEngine e = g;
        java.util.Arrays.sort(order, 0, shown, (a, b) -> e.type[a] != e.type[b] ? e.type[a] - e.type[b] : e.svid[a] - e.svid[b]);
        float slot = w / shown, bw = Math.min(hud.dp(14), slot * 0.7f);
        for (int k = 0; k < shown; k++) {
            int i = order[k];
            float x = left + slot * k + (slot - bw) / 2, y = bottom - Math.min(55, g.cn0[i]) * scale;
            int col = SkyPlot.color(hud, g.type[i]);
            bar.setColor(g.used[i] ? col : Ui.alpha(col, 0x55));
            c.drawRect(x, y, x + bw, bottom, bar);
            bar.setColor(Ui.alpha(hud.text, 0xD0));
            c.drawRect(x, y, x + bw, y + hud.dp(1.5f), bar);
            if (slot >= hud.dp(12)) c.drawText(SkyPlot.number(g.svid[i]), x + bw / 2, bottom + hud.dp(10), label);
        }
    }
}
