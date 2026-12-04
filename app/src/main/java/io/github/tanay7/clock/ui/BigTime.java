package io.github.tanay7.clock.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import io.github.tanay7.clock.core.TimeMath;

/**
 * The large time "12:42:37.434" and a thin bar sweeping through the current second. Its text size
 * follows its width, so it fits every screen from a small phone to a desktop window; drawn every
 * frame without allocating or relayout.
 */
final class BigTime extends View {

    private final Ui ui;
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG),
            bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final StringBuilder a = new StringBuilder(12), b = new StringBuilder(8);
    private char[] chars = new char[16];
    private long msOfDay;
    private boolean h24 = true, showMs = true;
    private final float maxPx;
    private int color, track;

    BigTime(Context c, Ui ui, float maxSp, int color) {
        super(c);
        this.ui = ui;
        this.color = color;
        track = Ui.alpha(color, 0x40);
        maxPx = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, maxSp, c.getResources().getDisplayMetrics());
        big.setTypeface(ui.digitsBold);
        small.setTypeface(ui.digits);
        ui.tabular(big);
        ui.tabular(small);
    }

    void set(long msOfDay, boolean h24, boolean showMs) {
        this.msOfDay = msOfDay;
        this.h24 = h24;
        this.showMs = showMs;
        invalidate();
    }

    @Override protected void onMeasure(int ws, int hs) {
        int w = MeasureSpec.getSize(ws);
        big.setTextSize(100);
        small.setTextSize(42);
        float k = (w - getPaddingLeft() - getPaddingRight()) / (big.measureText("88:88:88") + small.measureText(" .888 PM"));
        big.setTextSize(Math.min(maxPx, 100 * k));
        small.setTextSize(big.getTextSize() * 0.42f);
        Paint.FontMetrics fm = big.getFontMetrics();
        int h = (int) Math.ceil(-fm.ascent * 0.92f + fm.descent * 0.4f) + ui.dp(12) + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(w, h);
    }

    @Override protected void onDraw(Canvas c) {
        a.setLength(0);
        TimeMath.hms(a, msOfDay, h24);
        b.setLength(0);
        if (showMs) {
            b.append('.');
            TimeMath.pad(b, msOfDay % 1000, 3);
        }
        if (!h24) b.append(msOfDay < TimeMath.MS_PER_DAY / 2 ? " AM" : " PM");
        float x = getPaddingLeft(), base = getPaddingTop() - big.getFontMetrics().ascent * 0.92f;
        big.setColor(color);
        draw(c, a, x, base, big);
        small.setColor(Ui.alpha(color, 0xC8));
        draw(c, b, x + big.measureText(a, 0, a.length()) + ui.dp(2), base, small);
        // the second, sweeping
        float y = getHeight() - getPaddingBottom() - ui.dp(3), w = getWidth() - getPaddingLeft() - getPaddingRight();
        bar.setStrokeWidth(ui.dp(3));
        bar.setStrokeCap(Paint.Cap.ROUND);
        bar.setColor(track);
        c.drawLine(x, y, x + w, y, bar);
        bar.setColor(color);
        c.drawLine(x, y, x + w * (msOfDay % 1000) / 1000f, y, bar);
    }

    private void draw(Canvas c, StringBuilder sb, float x, float y, Paint p) {
        int n = sb.length();
        if (n > chars.length) chars = new char[n * 2];
        sb.getChars(0, n, chars, 0);
        c.drawText(chars, 0, n, x, y, p);
    }
}
