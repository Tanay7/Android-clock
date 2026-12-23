package io.github.tanay7.clock.ui;

import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.format.DateFormat;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import io.github.tanay7.clock.R;
import io.github.tanay7.clock.core.ClockModel;
import io.github.tanay7.clock.core.DstInfo;
import io.github.tanay7.clock.core.TimeMath;

/** The Clock screen: the precise local time, four chosen time zones and how good the time is. */
final class ClockPage {

    private static final long DAY = TimeMath.MS_PER_DAY;

    private final MainActivity a;
    private final Ui ui;
    final ScrollView view;
    private final BigTime big;
    private final TextView zoneLine, dateLine, dstLine, srcLine, tipText, tipAction, statusTitle, statusSub, statusDot;
    private final LinearLayout tip;
    final TextView[][] cards = new TextView[4][4]; // city, time, info, relative
    private final TimeZone[] zones = new TimeZone[4];
    private SimpleDateFormat dateFmt;
    private String dateZone = "";
    private long lastDateSecond = Long.MIN_VALUE;

    ClockPage(MainActivity a, Ui ui, boolean wide) {
        this.a = a;
        this.ui = ui;
        view = new ScrollView(a);
        view.setClipToPadding(false);
        LinearLayout col = ui.column();
        col.setPadding(0, ui.dp(4), 0, ui.dp(16));
        view.addView(col);

        // a tip when the satellites cannot be read
        tip = ui.column();
        tip.setBackgroundResource(R.drawable.bg_tip);
        tip.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        tipText = ui.text("", 14, ui.text, false);
        tip.addView(tipText);
        tipAction = ui.text("", 14, ui.primary, true);
        tipAction.setPadding(0, ui.dp(8), 0, 0);
        tip.addView(tipAction);
        tip.setOnClickListener(v -> a.fixSource());
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        tl.setMargins(ui.dp(16), ui.dp(6), ui.dp(16), ui.dp(6));
        col.addView(tip, tl);
        tip.setVisibility(View.GONE);

        LinearLayout left = col, right = col;
        if (wide) {
            LinearLayout two = ui.row();
            two.setGravity(Gravity.TOP);
            left = ui.column();
            right = ui.column();
            two.addView(left, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
            two.addView(right, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
            col.addView(two);
        }

        // hero: the time here
        LinearLayout hero = ui.column();
        hero.setBackgroundResource(R.drawable.bg_hero);
        hero.setPadding(ui.dp(20), ui.dp(18), ui.dp(20), ui.dp(18));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        hl.setMargins(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(6));
        left.addView(hero, hl);
        int on = ui.onPrimary;
        zoneLine = ui.text("", 15, Ui.alpha(on, 0xE0), true);
        zoneLine.setOnClickListener(v -> a.topZone());
        hero.addView(zoneLine);
        big = new BigTime(a, ui, 76, on);
        big.setPadding(0, ui.dp(6), 0, ui.dp(2));
        hero.addView(big, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        dateLine = ui.text("", 15, on, false);
        dateLine.setPadding(0, ui.dp(6), 0, 0);
        hero.addView(dateLine);
        dstLine = ui.text("", 13, Ui.alpha(on, 0xD0), false);
        dstLine.setPadding(0, ui.dp(4), 0, 0);
        hero.addView(dstLine);
        srcLine = ui.text("", 13, on, true);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(Ui.alpha(on, 0x26));
        pill.setCornerRadius(ui.dp(100));
        srcLine.setBackground(pill);
        srcLine.setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP);
        sl.topMargin = ui.dp(12);
        hero.addView(srcLine, sl);
        srcLine.setOnClickListener(v -> a.show(1));

        // precision summary
        LinearLayout status = ui.card(left);
        status.setOrientation(LinearLayout.HORIZONTAL);
        status.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = ui.text("●", 18, ui.good, false);
        status.addView(statusDot);
        LinearLayout st = ui.column();
        st.setPadding(ui.dp(12), 0, ui.dp(8), 0);
        statusTitle = ui.text("", 15, ui.text, true);
        statusSub = ui.text("", 13, ui.text2, false);
        st.addView(statusTitle);
        st.addView(statusSub);
        status.addView(st, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        status.addView(ui.text("›", 22, ui.text3, false));
        status.setOnClickListener(v -> a.show(1));

        // the four zones
        ui.label(right, "Time zones");
        for (int r = 0; r < 2; r++) {
            LinearLayout line = ui.row();
            line.setPadding(ui.dp(10), 0, ui.dp(10), 0);
            for (int k = 0; k < 2; k++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.WRAP, 1);
                lp.setMargins(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
                line.addView(zoneCard(r * 2 + k), lp);
            }
            right.addView(line);
        }
        TextView hint = ui.text("Tap a zone to change it. The same four show in the home-screen widget.", 12, ui.text3, false);
        hint.setPadding(ui.dp(20), ui.dp(6), ui.dp(20), 0);
        right.addView(hint);
        loadZones();
    }

    private View zoneCard(int slot) {
        LinearLayout k = ui.column();
        k.setBackgroundResource(R.drawable.bg_card);
        k.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        TextView city = ui.text("", 15, ui.text, true);
        city.setSingleLine(true);
        city.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView time = ui.digits(30, ui.text, true);
        Ui.fit(time, 14, 30);
        time.setPadding(0, ui.dp(4), 0, ui.dp(2));
        TextView info = ui.text("", 12, ui.text2, false);
        info.setSingleLine(true);
        TextView rel = ui.text("", 12, ui.text3, false);
        rel.setSingleLine(true);
        k.addView(city);
        k.addView(time, new LinearLayout.LayoutParams(Ui.MATCH, ui.dp(42)));
        k.addView(info);
        k.addView(rel);
        k.setOnClickListener(v -> a.pickZone(slot));
        k.setContentDescription("Time zone " + (slot + 1) + ", tap to change");
        cards[slot] = new TextView[]{city, time, info, rel};
        return k;
    }

    void loadZones() {
        for (int i = 0; i < 4; i++) {
            String id = a.prefs.zone(i);
            zones[i] = TimeZone.getTimeZone(id);
            Ui.set(cards[i][0], city(id));
        }
    }

    static String city(String id) {
        return Prefs.city(id);
    }

    /** Every frame. */
    void frame(long localMs) {
        big.set(Math.floorMod(localMs, DAY), a.h24, a.showMs);
    }

    /** Ten times a second. */
    void tick() {
        long utcMs = a.utcMs;
        TimeZone home = a.home;
        DstInfo dst = a.dst;

        // tip
        String t = a.problem();
        tip.setVisibility(t == null ? View.GONE : View.VISIBLE);
        if (t != null) {
            Ui.set(tipText, t);
            Ui.set(tipAction, a.problemAction());
        }

        // hero
        String place = city(home.getID());
        Ui.set(zoneLine, place.equals("UTC") ? "UTC · Coordinated Universal Time"
                : place + (dst.abbreviation.isEmpty() ? "" : " · " + dst.abbreviation) + " · UTC" + TimeMath.offset(dst.offsetMs));
        long second = Math.floorDiv(utcMs, 1000);
        if (second != lastDateSecond || !dateZone.equals(home.getID())) {
            lastDateSecond = second;
            if (!dateZone.equals(home.getID())) {
                dateZone = home.getID();
                dateFmt = new SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMMyyyy"), Locale.getDefault());
                dateFmt.setTimeZone(home);
            }
            long days = Math.floorDiv(utcMs + dst.offsetMs, DAY);
            int[] w = new int[2];
            TimeMath.isoWeek(days, w);
            Ui.set(dateLine, dateFmt.format(new Date(utcMs)) + " · week " + w[1]);
            String change = dst.nextMs == null ? "" : " · " + (dst.inDst ? "ends " : dst.nextAfterMs > dst.nextBeforeMs ? "starts " : "changes ")
                    + shortDate(dst.nextMs, home);
            Ui.set(dstLine, dst.inDst ? "Daylight saving on" + change : dst.observesDst() ? "Standard time" + change : "No daylight saving");
        }
        int src = a.src;
        Ui.set(srcLine, "● " + ClockModel.SRC_NAMES[src] + (Double.isNaN(a.unc) ? " · not synced" : " · ±" + TimeMath.duration(a.unc)));

        // status card
        statusDot.setTextColor(a.srcColor());
        Ui.set(statusTitle, Double.isNaN(a.unc) ? "Not synced to satellites yet" : "Accurate to ±" + TimeMath.duration(a.unc));
        Ui.set(statusSub, a.engine.satUsed + " of " + a.engine.satCount + " satellites"
                + (a.model.synced() ? " · synced " + TimeMath.duration(a.model.ageNs(a.el)) + " ago" : ""));

        // zones
        long homeOff = dst.offsetMs, homeDays = Math.floorDiv(utcMs + homeOff, DAY);
        StringBuilder sb = new StringBuilder(16);
        for (int i = 0; i < 4; i++) {
            TimeZone z = zones[i];
            long o = z.getOffset(utcMs), l = utcMs + o;
            sb.setLength(0);
            TimeMath.hms(sb, Math.floorMod(l, DAY), a.h24);
            if (a.h24) {
                Ui.set(cards[i][1], sb.toString());
            } else {
                int n = sb.length();
                sb.append(Math.floorMod(l, DAY) < DAY / 2 ? " AM" : " PM");
                SpannableString t12 = new SpannableString(sb);
                t12.setSpan(new RelativeSizeSpan(0.55f), n, t12.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                Ui.set(cards[i][1], t12);
            }
            boolean inDst = z.inDaylightTime(new Date(utcMs));
            String ab = DstInfo.abbreviation(z, inDst);
            Ui.set(cards[i][2], (ab.isEmpty() ? "" : ab + " · ") + "UTC" + TimeMath.offset(o) + (inDst ? " · DST" : ""));
            long dd = Math.floorDiv(l, DAY) - homeDays;
            String diff = o == homeOff ? "Same time" : (o > homeOff ? "+" : "−") + hours(Math.abs(o - homeOff));
            Ui.set(cards[i][3], diff + (dd == 0 ? " · today" : dd > 0 ? " · tomorrow" : " · yesterday"));
        }
    }

    private static String hours(long ms) {
        long m = ms / 60_000;
        return m % 60 == 0 ? (m / 60) + " h" : (m / 60) + " h " + (m % 60) + " min";
    }

    private static String shortDate(long ms, TimeZone z) {
        SimpleDateFormat f = new SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMMyyyy"), Locale.getDefault());
        f.setTimeZone(z);
        return f.format(new Date(ms));
    }
}
