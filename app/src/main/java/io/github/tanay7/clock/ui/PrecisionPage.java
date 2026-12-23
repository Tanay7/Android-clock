package io.github.tanay7.clock.ui;

import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Display;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.TimeZone;

import io.github.tanay7.clock.core.ClockModel;
import io.github.tanay7.clock.core.DstInfo;
import io.github.tanay7.clock.core.TimeMath;
import io.github.tanay7.clock.gnss.GnssEngine;

/** The Precision screen: where the time comes from, the satellites, time scales and daylight saving. */
final class PrecisionPage {

    private static final long DAY = TimeMath.MS_PER_DAY;

    private final MainActivity a;
    private final Ui ui;
    final ScrollView view;
    private final SkyPlot sky;
    private final SignalBars bars;
    private final TextView legend;
    private final TextView vSource, vUnc, vAge, vPhone, vDrift, vDisplay, vRaw, vLeap, vTtff;
    private final TextView vUtc, vGps, vTai, vUnix, vJd, vMjd, vDoy, vWeek, vGmst, vLst, vSolar;
    private final TextView vZone, vName, vOffset, vDst, vStd, vNext, vIn, vPrev;
    private final TextView vLat, vLon, vAlt, vAcc, vHere;
    private final StringBuilder sb = new StringBuilder(32);
    private final int[] tmp = new int[3];
    private String hz = "";
    /** What the daylight saving card was made for. */
    private DstInfo shown;

    PrecisionPage(MainActivity a, Ui ui, boolean columns) {
        this.a = a;
        this.ui = ui;
        view = new ScrollView(a);
        view.setClipToPadding(false);
        LinearLayout col = ui.column();
        col.setPadding(0, ui.dp(4), 0, ui.dp(16));
        view.addView(col);
        LinearLayout left = col, right = col;
        if (columns) {
            LinearLayout two = ui.row();
            two.setGravity(Gravity.TOP);
            left = ui.column();
            right = ui.column();
            two.addView(left, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
            two.addView(right, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
            col.addView(two);
        }

        LinearLayout k = ui.card(left);
        ui.title(k, "Accuracy");
        vSource = ui.row(k, "Source");
        vUnc = ui.row(k, "Uncertainty");
        vAge = ui.row(k, "Last sync");
        vPhone = ui.row(k, "Phone clock");
        vDrift = ui.row(k, "Crystal drift");
        vDisplay = ui.row(k, "Display delay");
        vRaw = ui.row(k, "Raw GNSS clock");
        vLeap = ui.row(k, "Leap seconds");
        vTtff = ui.row(k, "First fix");

        k = ui.card(right);
        ui.title(k, "Satellites");
        sky = new SkyPlot(a, ui);
        k.addView(sky);
        legend = ui.text("", 13, ui.text2, false);
        legend.setGravity(Gravity.CENTER);
        legend.setPadding(0, ui.dp(8), 0, ui.dp(8));
        k.addView(legend);
        bars = new SignalBars(a, ui);
        k.addView(bars);
        TextView cap = ui.text("Signal strength, dB-Hz · solid bars are used in the fix", 12, ui.text2, false);
        cap.setGravity(Gravity.CENTER);
        k.addView(cap, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));

        k = ui.card(left);
        ui.title(k, "Time scales");
        vUtc = ui.row(k, "UTC");
        vGps = ui.row(k, "GPS");
        vTai = ui.row(k, "TAI");
        vUnix = ui.row(k, "Unix");
        vJd = ui.row(k, "Julian date");
        vMjd = ui.row(k, "Modified JD");
        vDoy = ui.row(k, "Day of year");
        vWeek = ui.row(k, "ISO week");
        vGmst = ui.row(k, "Sidereal (GMST)");
        vLst = ui.row(k, "Local sidereal");
        vSolar = ui.row(k, "Mean solar time");

        k = ui.card(right);
        ui.title(k, "Daylight saving");
        vZone = ui.row(k, "Zone");
        vName = ui.row(k, "Name");
        vOffset = ui.row(k, "UTC offset");
        vDst = ui.row(k, "Daylight saving");
        vStd = ui.row(k, "Standard offset");
        vNext = ui.row(k, "Next change");
        vIn = ui.row(k, "In");
        vPrev = ui.row(k, "Last change");

        k = ui.card(right);
        ui.title(k, "Position");
        vLat = ui.row(k, "Latitude");
        vLon = ui.row(k, "Longitude");
        vAlt = ui.row(k, "Altitude");
        vAcc = ui.row(k, "Accuracy");
        vHere = ui.row(k, "Time zone here");
    }

    /** Every frame: the sky plot's sweep is a second hand. */
    void frame() {
        sky.set(a.engine, Math.floorMod(a.utcMs, 60_000L) / 60_000f);
    }

    /** Ten times a second: what changes faster than the seconds. */
    void tick() {
        ClockModel m = a.model;
        long utcMs = a.utcMs;
        boolean synced = m.synced();
        Ui.set(vUnc, synced ? "± " + TimeMath.duration(a.unc) : "—");
        Ui.set(vAge, synced ? TimeMath.duration(Math.max(0, m.ageNs(a.el))) + " ago" : "never");
        long err = (a.el + a.sysOff) - a.utcNs;
        Ui.set(vPhone, synced ? TimeMath.duration(Math.abs(err)) + (err >= 0 ? " fast" : " slow") : "—");
        vPhone.setTextColor(!synced ? ui.text : Math.abs(err) < 100e6 ? ui.good : Math.abs(err) < 1e9 ? ui.warn : ui.bad);
        Ui.set(vDisplay, !a.lead ? "not corrected" : a.leadNs > 0 ? TimeMath.duration(a.leadNs) + " ahead, to mid-frame" + hz : "no frame timing");

        int leap = m.receiverLeap() >= 0 ? m.receiverLeap() : TimeMath.gpsMinusUtc(Math.floorDiv(utcMs, 1000));
        long gpsMs = utcMs + leap * 1000L;
        Ui.set(vUtc, stamp(utcMs));
        Ui.set(vGps, stamp(gpsMs) + " · week " + Math.floorDiv(gpsMs - TimeMath.GPS_EPOCH_UNIX_S * 1000, 604_800_000L));
        Ui.set(vTai, stamp(gpsMs + TimeMath.TAI_MINUS_GPS * 1000L));
        sb.setLength(0);
        sb.append(Math.floorDiv(utcMs, 1000)).append('.');
        TimeMath.pad(sb, Math.floorMod(utcMs, 1000), 3);
        Ui.set(vUnix, sb.toString());
        Ui.set(vMjd, TimeMath.fixed(TimeMath.mjd(utcMs), 6));
        Ui.set(vJd, TimeMath.fixed(TimeMath.jd(utcMs), 6));
        Ui.set(vGmst, TimeMath.hours(TimeMath.gmstHours(utcMs)));
        if (a.engine.fix != null) Ui.set(vLst, TimeMath.hours(TimeMath.lmstHours(utcMs, a.engine.fix.getLongitude())));
    }

    /** As each second begins. */
    void second() {
        GnssEngine g = a.engine;
        ClockModel m = a.model;
        long utcMs = a.utcMs;

        Ui.set(vSource, a.problem != null ? a.problemShort() : ClockModel.SRC_NAMES[a.src]);
        vSource.setTextColor(a.srcColor());
        Ui.set(vDrift, m.driftKnown() ? TimeMath.fixed(m.driftPpm(), 3) + " ppm" : "measuring…");
        boolean raw = g.rawUsable && a.src == ClockModel.SRC_GNSS_RAW;
        Ui.set(vRaw, raw ? "in use · ±" + TimeMath.duration(g.rawUncNs) + " each" : g.rawUsable ? "no readings now" : g.rawNote);
        vRaw.setTextColor(raw ? ui.good : ui.text);
        long utcS = Math.floorDiv(utcMs, 1000);
        Ui.set(vLeap, m.receiverLeap() >= 0 ? m.receiverLeap() + " s, from the receiver" : TimeMath.gpsMinusUtc(utcS) + " s, built-in table"
                + (utcS > TimeMath.LEAP_TABLE_EXPIRES ? " (may be out of date)" : ""));
        Ui.set(vTtff, g.ttffMs >= 0 ? TimeMath.fixed(g.ttffMs / 1000.0, 1) + " s"
                : !g.running ? "—" : g.fixedSinceStart() ? "already tracking"
                : "searching… " + TimeMath.duration(SystemClock.elapsedRealtimeNanos() - g.startedElapsedNs));
        Display d = a.display();
        hz = d == null ? "" : " · " + Math.round(d.getRefreshRate()) + " Hz";

        DstInfo dst = a.dst;
        long days = Math.floorDiv(utcMs + dst.offsetMs, DAY);
        TimeMath.civil(days, tmp);
        long yearDays = TimeMath.days(tmp[0] + 1, 1, 1) - TimeMath.days(tmp[0], 1, 1);
        Ui.set(vDoy, TimeMath.dayOfYear(days) + " of " + yearDays);
        TimeMath.isoWeek(days, tmp);
        Ui.set(vWeek, tmp[0] + "-W" + (tmp[1] < 10 ? "0" : "") + tmp[1] + "-" + TimeMath.isoDow(days));

        if (dst != shown) {
            shown = dst;
            Ui.set(vZone, dst.zoneId);
            Ui.set(vName, (dst.abbreviation.isEmpty() ? "" : dst.abbreviation + " · ") + a.home.getDisplayName(dst.inDst, TimeZone.LONG));
            Ui.set(vOffset, "UTC" + TimeMath.offset(dst.offsetMs));
            Ui.set(vDst, dst.inDst ? "on, " + TimeMath.offset(dst.savingMs) : dst.observesDst() ? "off" : "not used");
            Ui.set(vStd, "UTC" + TimeMath.offset(dst.standardMs));
            Ui.set(vNext, dst.nextMs == null ? "none scheduled" : wall(dst.nextMs + dst.nextBeforeMs) + " → UTC" + TimeMath.offset(dst.nextAfterMs));
            Ui.set(vPrev, dst.prevMs == null ? "—" : wall(dst.prevMs + dst.prevBeforeMs) + " → UTC" + TimeMath.offset(dst.prevAfterMs));
        }
        if (dst.nextMs == null) {
            Ui.set(vIn, "—");
        } else {
            long left = dst.nextMs - utcMs;
            sb.setLength(0);
            sb.append(left / DAY).append(" d ");
            TimeMath.hms(sb, left % DAY, true);
            Ui.set(vIn, sb.toString());
        }

        if (g.fix != null) {
            double la = g.fix.getLatitude(), lo = g.fix.getLongitude();
            Ui.set(vLat, TimeMath.fixed(Math.abs(la), 6) + "° " + (la >= 0 ? "N" : "S"));
            Ui.set(vLon, TimeMath.fixed(Math.abs(lo), 6) + "° " + (lo >= 0 ? "E" : "W"));
            Ui.set(vAlt, g.fix.hasAltitude() ? TimeMath.fixed(g.fix.getAltitude(), 1) + " m" : "—");
            Ui.set(vAcc, g.fix.hasAccuracy() ? "± " + TimeMath.fixed(g.fix.getAccuracy(), 1) + " m" : "—");
            Ui.set(vHere, a.gpsZone == null ? "—" : a.gpsZone.zone + (a.gpsZone.ocean ? " (at sea)" : ""));
            sb.setLength(0);
            TimeMath.hms(sb, TimeMath.meanSolarMsOfDay(utcMs, lo), true);
            Ui.set(vSolar, sb.toString());
        } else {
            String w = g.running ? "waiting for a fix" : "—";
            for (TextView v : new TextView[]{vLat, vLon}) Ui.set(v, w);
            for (TextView v : new TextView[]{vAlt, vAcc, vHere}) Ui.set(v, "—");
            for (TextView v : new TextView[]{vLst, vSolar}) Ui.set(v, "needs a position");
        }
        bars.set(g);
        legend.setText(legend(g));
    }

    private CharSequence legend(GnssEngine g) {
        int[] seen = new int[8], used = new int[8];
        for (int i = 0; i < Math.min(g.satCount, g.type.length); i++) {
            int t = g.type[i] >= 0 && g.type[i] < 8 ? g.type[i] : 0;
            seen[t]++;
            if (g.used[i]) used[t]++;
        }
        SpannableStringBuilder b = new SpannableStringBuilder();
        for (int t : new int[]{1, 3, 6, 5, 4, 7, 2, 0}) {
            if (seen[t] == 0) continue;
            if (b.length() > 0) b.append("   ");
            int start = b.length();
            b.append("● ");
            b.setSpan(new ForegroundColorSpan(SkyPlot.color(ui, t)), start, start + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.append(GnssEngine.CONSTELLATIONS[t]).append(' ').append(String.valueOf(used[t])).append('/').append(String.valueOf(seen[t]));
        }
        return b.length() == 0 ? (g.running ? "Looking for satellites… a clear view of the sky helps." : "Receiver idle") : b;
    }

    /** "2026-12-04 17:42:37.434". */
    private static String stamp(long ms) {
        StringBuilder b = new StringBuilder(24);
        TimeMath.ymd(b, Math.floorDiv(ms, DAY));
        b.append(' ');
        TimeMath.hms(b, Math.floorMod(ms, DAY), true);
        b.append('.');
        TimeMath.pad(b, Math.floorMod(ms, 1000), 3);
        return b.toString();
    }

    /** "2027-03-14 02:00" (a wall-clock time). */
    private static String wall(long ms) {
        StringBuilder b = new StringBuilder(18);
        TimeMath.ymd(b, Math.floorDiv(ms, DAY));
        b.append(' ');
        TimeMath.hms(b, Math.floorMod(ms, DAY), true);
        b.setLength(b.length() - 3);
        return b.toString();
    }
}
