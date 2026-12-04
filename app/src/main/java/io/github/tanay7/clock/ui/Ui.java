package io.github.tanay7.clock.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.tanay7.clock.R;

/** Colours of the current background and accent, and the card, row and label building blocks. */
final class Ui {

    static final int MATCH = -1, WRAP = -2;

    final Context c;
    final float d;
    final int bg, surface, surface2, outline, text, text2, text3, primary, primaryContainer, onPrimary,
            heroEnd, good, warn, bad, violet, track;
    final Typeface digits, digitsBold;
    private final boolean tabular;

    Ui(Context c, int font) {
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
        onPrimary = c.getColor(R.color.on_primary);
        heroEnd = c.getColor(R.color.hero_end);
        good = c.getColor(R.color.income);
        warn = c.getColor(R.color.warning);
        bad = c.getColor(R.color.expense);
        violet = c.getColor(R.color.transfer);
        track = c.getColor(R.color.track);
        Typeface reg, bold;
        switch (font) {
            case 1:
                reg = Typeface.MONOSPACE;
                bold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);
                break;
            case 2:
                reg = Typeface.create("sans-serif-condensed", Typeface.NORMAL);
                bold = Typeface.create("sans-serif-condensed", Typeface.BOLD);
                break;
            case 3:
                reg = Typeface.create("sans-serif-light", Typeface.NORMAL);
                bold = Typeface.create("sans-serif-light", Typeface.NORMAL);
                break;
            default:
                reg = asset("inter_regular.ttf");
                bold = asset("inter_semibold.ttf");
        }
        digits = reg;
        digitsBold = bold;
        tabular = font != 1;
    }

    private Typeface asset(String f) {
        try {
            return Typeface.createFromAsset(c.getAssets(), "fonts/" + f);
        } catch (RuntimeException e) {
            return Typeface.DEFAULT;
        }
    }

    static int widthDp(Context c) {
        return c.getResources().getConfiguration().screenWidthDp;
    }

    int dp(float v) {
        return Math.round(v * d);
    }

    static int alpha(int color, int a) {
        return (color & 0x00FFFFFF) | (a << 24);
    }

    TextView text(CharSequence s, float sp, int color, boolean bold) {
        TextView v = new TextView(c);
        v.setText(s);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setTextColor(color);
        v.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return v;
    }

    /** Numbers in the digits font with tabular figures, so they do not shift as they change. */
    TextView digits(float sp, int color, boolean bold) {
        TextView v = text("", sp, color, false);
        v.setTypeface(bold ? digitsBold : digits);
        if (tabular) v.setFontFeatureSettings("tnum");
        v.setSingleLine(true);
        return v;
    }

    void tabular(android.graphics.Paint p) {
        if (tabular) p.setFontFeatureSettings("tnum");
    }

    /** Shrinks a one-line text to fit its width and height. */
    static void fit(TextView v, int minSp, int maxSp) {
        v.setMaxLines(1);
        // auto-size ignores the width of a horizontally scrolling (single-line) text
        v.setHorizontallyScrolling(false);
        v.setAutoSizeTextTypeUniformWithConfiguration(minSp, maxSp, 1, TypedValue.COMPLEX_UNIT_SP);
    }

    /** A rounded card (as in Budget Tracker), added to a parent column. */
    LinearLayout card(ViewGroup parent) {
        LinearLayout k = column();
        k.setBackgroundResource(R.drawable.bg_card);
        k.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.setMargins(dp(16), dp(6), dp(16), dp(6));
        parent.addView(k, lp);
        return k;
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout row() {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    /** A section label above cards: small capitals, as in the trackers. */
    TextView label(ViewGroup parent, String s) {
        TextView v = text(s.toUpperCase(java.util.Locale.ROOT), 13, text3, true);
        v.setLetterSpacing(0.05f);
        v.setPadding(dp(20), dp(16), dp(20), dp(4));
        parent.addView(v, new LinearLayout.LayoutParams(MATCH, WRAP));
        return v;
    }

    /** The card's title line. */
    TextView title(LinearLayout card, String s) {
        TextView v = text(s, 16, text, true);
        v.setPadding(0, 0, 0, dp(6));
        card.addView(v);
        return v;
    }

    /** "Key ........ value" in a card; returns the value. */
    TextView row(LinearLayout card, String key) {
        LinearLayout r = row();
        r.setPadding(0, dp(7), 0, dp(7));
        r.setMinimumHeight(dp(36));
        TextView k = text(key, 14, text2, false);
        r.addView(k, new LinearLayout.LayoutParams(WRAP, WRAP));
        TextView v = text("—", 15, text, false);
        v.setTypeface(digits);
        if (tabular) v.setFontFeatureSettings("tnum");
        v.setGravity(Gravity.END);
        v.setMaxLines(2);
        v.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(0, WRAP, 1);
        vl.setMarginStart(dp(12));
        r.addView(v, vl);
        card.addView(r);
        return v;
    }

    View divider(LinearLayout card) {
        View v = new View(c);
        v.setBackgroundColor(outline);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, Math.max(1, dp(1)));
        lp.setMargins(0, dp(6), 0, dp(6));
        card.addView(v, lp);
        return v;
    }

    /** Sets text only when it changed (no relayout ten times a second for nothing). */
    static void set(TextView v, CharSequence s) {
        if (!TextUtils.equals(v.getText(), s)) v.setText(s);
    }
}
