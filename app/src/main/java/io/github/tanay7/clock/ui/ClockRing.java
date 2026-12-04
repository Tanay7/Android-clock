package io.github.tanay7.clock.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import io.github.tanay7.clock.core.TimeMath;

/**
 * The main dial: 60 second ticks that light up as the minute fills, a millisecond sweep ring, a
 * 24-hour ring, and the digital time in the middle. Drawn every frame without allocating.
 */
final class ClockRing extends View {

    private final Hud hud;
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG), arc = new Paint(Paint.ANTI_ALIAS_FLAG),
            big = new Paint(Paint.ANTI_ALIAS_FLAG), ms = new Paint(Paint.ANTI_ALIAS_FLAG),
            small = new Paint(Paint.ANTI_ALIAS_FLAG), tiny = new Paint(Paint.ANTI_ALIAS_FLAG),
            dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final StringBuilder sb = new StringBuilder(48);
    private char[] chars = new char[64];

    private long msOfDay, days;
    private boolean h24 = true, showMs = true;
    private String top = "", status = "";
    private int statusColor;
    private float cx, cy, r;

    ClockRing(Context c, Hud hud) {
        super(c);
        this.hud = hud;
        tick.setStrokeCap(Paint.Cap.ROUND);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        big.setTypeface(hud.digitsBold);
        big.setTextAlign(Paint.Align.CENTER);
        big.setColor(hud.text);
        ms.setTypeface(hud.digits);
        ms.setTextAlign(Paint.Align.CENTER);
        ms.setColor(hud.primary);
        if (hud.tabular()) {
            big.setFontFeatureSettings("tnum");
            ms.setFontFeatureSettings("tnum");
        }
        small.setTypeface(hud.monoBold);
        small.setTextAlign(Paint.Align.CENTER);
        small.setLetterSpacing(0.12f);
        tiny.setTypeface(hud.mono);
        tiny.setTextAlign(Paint.Align.CENTER);
        tiny.setColor(hud.text3);
        statusColor = hud.text3;
    }

    void set(long msOfDay, long days, boolean h24, boolean showMs) {
        this.msOfDay = msOfDay;
        this.days = days;
        this.h24 = h24;
        this.showMs = showMs;
        invalidate();
    }

    void labels(String top, String status, int statusColor) {
        this.top = top;
        this.status = status;
        this.statusColor = statusColor;
    }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        setMeasuredDimension(width, Math.min(width, hud.dp(400)));
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        cx = w / 2f;
        cy = h / 2f;
        r = Math.min(w, h) / 2f - hud.dp(10);
        float inner = r - hud.dp(44);
        big.setTextSize(100);
        float k = inner * 1.62f / big.measureText("88:88:88");
        big.setTextSize(100 * k);
        big.setShadowLayer(hud.dp(14), 0, 0, Hud.alpha(hud.primary, 0xB0));
        ms.setTextSize(big.getTextSize() * 0.42f);
        ms.setShadowLayer(hud.dp(10), 0, 0, Hud.alpha(hud.primary, 0xC0));
        small.setTextSize(Math.max(hud.dp(10), r * 0.07f));
        tiny.setTextSize(Math.max(hud.dp(8), r * 0.05f));
    }

    @Override protected void onDraw(Canvas c) {
        long secOfMin = msOfDay / 1000 % 60;
        float frac = (msOfDay % 1000) / 1000f;

        // 60 second ticks: the minute so far lights up, brightest at the current second
        for (int i = 0; i < 60; i++) {
            boolean major = i % 5 == 0;
            double a = Math.toRadians(i * 6 - 90);
            float len = hud.dp(major ? 13 : 7), cos = (float) Math.cos(a), sin = (float) Math.sin(a);
            float x0 = cx + cos * r, y0 = cy + sin * r, x1 = cx + cos * (r - len), y1 = cy + sin * (r - len);
            if (i <= secOfMin) {
                int al = (int) (0x40 + 0xBF * (secOfMin == 0 ? 1f : (float) i / secOfMin));
                if (i == secOfMin) {
                    tick.setColor(Hud.alpha(hud.primary, 0x50));
                    tick.setStrokeWidth(hud.dp(major ? 8 : 6));
                    c.drawLine(x0, y0, x1, y1, tick);
                    al = 0xFF;
                }
                tick.setColor(Hud.alpha(hud.primary, al));
            } else {
                tick.setColor(Hud.alpha(hud.text3, major ? 0x90 : 0x48));
            }
            tick.setStrokeWidth(hud.dp(major ? 2.4f : 1.4f));
            c.drawLine(x0, y0, x1, y1, tick);
        }

        // millisecond ring
        float r2 = r - hud.dp(24);
        oval.set(cx - r2, cy - r2, cx + r2, cy + r2);
        arc.setStrokeWidth(hud.dp(3));
        arc.setColor(Hud.alpha(hud.track, 0xA0));
        c.drawCircle(cx, cy, r2, arc);
        arc.setColor(Hud.alpha(hud.primary, 0x38));
        arc.setStrokeWidth(hud.dp(10));
        c.drawArc(oval, -90, frac * 360f, false, arc);
        arc.setColor(hud.primary);
        arc.setStrokeWidth(hud.dp(3));
        c.drawArc(oval, -90, frac * 360f, false, arc);
        double ha = Math.toRadians(frac * 360f - 90);
        float hx = cx + (float) Math.cos(ha) * r2, hy = cy + (float) Math.sin(ha) * r2;
        dot.setColor(Hud.alpha(hud.primary, 0x45));
        c.drawCircle(hx, hy, hud.dp(9), dot);
        dot.setColor(hud.text);
        c.drawCircle(hx, hy, hud.dp(3), dot);

        // 24-hour ring, midnight at the top
        float r3 = r - hud.dp(40);
        oval.set(cx - r3, cy - r3, cx + r3, cy + r3);
        arc.setStrokeWidth(hud.dp(1.2f));
        arc.setColor(Hud.alpha(hud.text3, 0x60));
        c.drawCircle(cx, cy, r3, arc);
        arc.setStrokeWidth(hud.dp(2.5f));
        arc.setColor(hud.heroEnd);
        c.drawArc(oval, -90, msOfDay / (float) TimeMath.MS_PER_DAY * 360f, false, arc);
        for (int hr = 0; hr < 24; hr++) {
            double a = Math.toRadians(hr * 15 - 90);
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
            tick.setColor(Hud.alpha(hud.text3, 0x90));
            tick.setStrokeWidth(hud.dp(1));
            c.drawLine(cx + cos * (r3 - hud.dp(4)), cy + sin * (r3 - hud.dp(4)), cx + cos * r3, cy + sin * r3, tick);
            if (hr % 6 == 0) {
                float lr = r3 - hud.dp(12);
                sb.setLength(0);
                TimeMath.pad(sb, hr, 2);
                draw(c, cx + cos * lr, cy + sin * lr + tiny.getTextSize() * 0.35f, tiny);
            }
        }

        // the time
        small.setColor(hud.text2);
        sb.setLength(0);
        sb.append(top);
        draw(c, cx, cy - r3 * 0.42f, small);
        sb.setLength(0);
        TimeMath.hms(sb, msOfDay, h24);
        float base = cy + big.getTextSize() * 0.18f;
        draw(c, cx, base, big);
        sb.setLength(0);
        if (showMs) {
            sb.append('.');
            TimeMath.pad(sb, msOfDay % 1000, 3);
        }
        if (!h24) sb.append(showMs ? "  " : "").append(msOfDay < TimeMath.MS_PER_DAY / 2 ? "AM" : "PM");
        if (sb.length() > 0) draw(c, cx, base + ms.getTextSize() * 1.15f, ms);
        sb.setLength(0);
        sb.append(TimeMath.DOW[TimeMath.isoDow(days) - 1]).append("  ");
        TimeMath.ymd(sb, days);
        small.setColor(hud.text2);
        draw(c, cx, cy + r3 * 0.56f, small);
        sb.setLength(0);
        sb.append(status);
        small.setColor(statusColor);
        draw(c, cx, cy + r3 * 0.72f, small);
    }

    private void draw(Canvas c, float x, float y, Paint p) {
        int n = sb.length();
        if (n > chars.length) chars = new char[n * 2];
        sb.getChars(0, n, chars, 0);
        c.drawText(chars, 0, n, x, y, p);
    }
}
