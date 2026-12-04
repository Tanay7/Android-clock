package io.github.tanay7.clock.ui;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.tanay7.clock.R;

/** The high-tech look: theme colours from the current background and accent, mono type, HUD panels. */
final class Hud {

    final Context c;
    final float d;
    final int bg, surface, surface2, outline, text, text2, text3, primary, primaryContainer, heroEnd, good, warn,
            bad, violet, track;
    final float stroke;
    final Typeface mono, monoBold, digits, digitsBold;

    Hud(Context c, int font) {
        this.c = c;
        d = c.getResources().getDisplayMetrics().density;
        bg = c.getColor(R.color.bg);
        surface = c.getColor(R.color.surface);
        surface2 = c.getColor(R.color.surface2);
        outline = c.getColor(R.color.outline);
        text = c.getColor(R.color.text);
        text2 = c.getColor(R.color.text2);
        text3 = c.getColor(R.color.text3);
        primary = c.getColor(R.color.primary);
        primaryContainer = c.getColor(R.color.primary_container);
        heroEnd = c.getColor(R.color.hero_end);
        good = c.getColor(R.color.income);
        warn = c.getColor(R.color.warning);
        bad = c.getColor(R.color.expense);
        violet = c.getColor(R.color.transfer);
        track = c.getColor(R.color.track);
        TypedArray t = c.obtainStyledAttributes(new int[]{R.attr.cStroke});
        stroke = t.getDimension(0, d);
        t.recycle();
        mono = Typeface.MONOSPACE;
        monoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);
        Typeface reg, bold;
        switch (font) {
            case 1:
                reg = asset("inter_regular.ttf");
                bold = asset("inter_semibold.ttf");
                break;
            case 2:
                reg = Typeface.create("sans-serif-condensed", Typeface.NORMAL);
                bold = Typeface.create("sans-serif-condensed", Typeface.BOLD);
                break;
            case 3:
                reg = Typeface.create("sans-serif-light", Typeface.NORMAL);
                bold = Typeface.create("sans-serif-thin", Typeface.NORMAL);
                break;
            default:
                reg = mono;
                bold = monoBold;
        }
        digits = reg;
        digitsBold = bold;
    }

    private Typeface asset(String f) {
        try {
            return Typeface.createFromAsset(c.getAssets(), "fonts/" + f);
        } catch (RuntimeException e) {
            return Typeface.DEFAULT;
        }
    }

    /** Inter needs tabular figures so digits do not dance. */
    boolean tabular() {
        return digits != mono;
    }

    int dp(float v) {
        return Math.round(v * d);
    }

    static int alpha(int color, int a) {
        return (color & 0x00FFFFFF) | (a << 24);
    }

    TextView text(float sp, int color, boolean bold) {
        TextView v = new TextView(c);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setTextColor(color);
        v.setTypeface(bold ? monoBold : mono);
        v.setIncludeFontPadding(false);
        return v;
    }

    /** Small spaced capitals: "// TIMESCALES". */
    TextView label(String s, int color) {
        TextView v = text(11, color, true);
        v.setLetterSpacing(0.18f);
        v.setText(s);
        return v;
    }

    /** A bracketed panel with a numbered header; returns the body to fill. */
    LinearLayout panel(ViewGroup parent, String index, String title, View right) {
        LinearLayout p = new LinearLayout(c);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackground(new Frame());
        p.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(14), dp(12), dp(14), 0);
        parent.addView(p, lp);
        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView idx = label(index, primary);
        idx.setShadowLayer(dp(6), 0, 0, primary);
        head.addView(idx);
        TextView t = label("  " + title, text2);
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (right != null) head.addView(right);
        p.addView(head);
        View line = new View(c);
        line.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{alpha(primary, 0xC0), alpha(primary, 0x30), alpha(primary, 0)}));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        ll.setMargins(0, dp(10), 0, dp(6));
        p.addView(line, ll);
        return p;
    }

    /** A "KEY ........ value" row; returns the value view. */
    TextView row(LinearLayout body, String key) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(5), 0, dp(5));
        TextView k = text(12, text3, false);
        k.setLetterSpacing(0.08f);
        k.setText(key);
        r.addView(k, new LinearLayout.LayoutParams(-2, -2));
        TextView v = text(15, text, false);
        v.setGravity(Gravity.END);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.START);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(0, -2, 1);
        vl.setMarginStart(dp(12));
        r.addView(v, vl);
        body.addView(r);
        return v;
    }

    /** A status chip: thin glowing outline in a signal colour. */
    TextView chip() {
        TextView v = text(11, text, true);
        v.setLetterSpacing(0.1f);
        v.setPadding(dp(10), dp(6), dp(10), dp(6));
        v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);
        tint(v, primary);
        return v;
    }

    void tint(TextView chip, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(alpha(color, 0x22));
        g.setStroke(Math.max(1, Math.round(stroke)), alpha(color, 0xB0));
        g.setCornerRadius(dp(3));
        chip.setBackground(g);
        chip.setTextColor(color);
    }

    /** Panel background: translucent surface, hairline outline, accent corner brackets. */
    final class Frame extends Drawable {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
                corner = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final android.graphics.Path p = new android.graphics.Path();

        Frame() {
            fill.setColor(alpha(surface, 0xD8));
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(stroke);
            line.setColor(outline);
            corner.setStyle(Paint.Style.STROKE);
            corner.setStrokeWidth(dp(2));
            corner.setColor(primary);
            corner.setStrokeCap(Paint.Cap.SQUARE);
        }

        @Override public void draw(Canvas cv) {
            Rect b = getBounds();
            float h = stroke / 2, k = dp(14), cut = dp(10);
            r.set(b.left + h, b.top + h, b.right - h, b.bottom - h);
            // chamfered top-right corner, like an instrument panel
            p.reset();
            p.moveTo(r.left, r.top);
            p.lineTo(r.right - cut, r.top);
            p.lineTo(r.right, r.top + cut);
            p.lineTo(r.right, r.bottom);
            p.lineTo(r.left, r.bottom);
            p.close();
            cv.drawPath(p, fill);
            cv.drawPath(p, line);
            float x0 = b.left + dp(1), y0 = b.top + dp(1), x1 = b.right - dp(1), y1 = b.bottom - dp(1);
            cv.drawLine(x0, y0, x0 + k, y0, corner);
            cv.drawLine(x0, y0, x0, y0 + k, corner);
            cv.drawLine(x0, y1, x0 + k, y1, corner);
            cv.drawLine(x0, y1, x0, y1 - k, corner);
            cv.drawLine(x1, y1, x1 - k, y1, corner);
            cv.drawLine(x1, y1, x1, y1 - k, corner);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Screen backdrop: the theme background, a fine grid and an accent glow behind the clock. */
    final class Backdrop extends Drawable {
        private final Paint grid = new Paint(), glow = new Paint();

        Backdrop() {
            grid.setColor(alpha(text, 0x0D));
            grid.setStrokeWidth(Math.max(1, d * 0.6f));
        }

        @Override protected void onBoundsChange(Rect b) {
            float r = Math.max(b.width(), dp(200)) * 0.75f;
            glow.setShader(new RadialGradient(b.exactCenterX(), dp(220), r,
                    new int[]{alpha(primary, 0x38), alpha(heroEnd, 0x10), alpha(primary, 0)}, new float[]{0, 0.55f, 1},
                    Shader.TileMode.CLAMP));
        }

        @Override public void draw(Canvas cv) {
            Rect b = getBounds();
            cv.drawColor(bg);
            float step = dp(28);
            for (float x = b.left; x < b.right; x += step) cv.drawLine(x, b.top, x, b.bottom, grid);
            for (float y = b.top; y < b.bottom; y += step) cv.drawLine(b.left, y, b.right, y, grid);
            cv.drawRect(b, glow);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}
