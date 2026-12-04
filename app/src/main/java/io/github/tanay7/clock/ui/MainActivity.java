package io.github.tanay7.clock.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;

import io.github.tanay7.clock.R;
import io.github.tanay7.clock.core.ClockModel;
import io.github.tanay7.clock.core.DstInfo;
import io.github.tanay7.clock.core.TimeMath;
import io.github.tanay7.clock.core.ZoneFinder;
import io.github.tanay7.clock.gnss.GnssEngine;

/** The clock: one scrolling HUD of instruments, redrawn every display frame. */
public final class MainActivity extends Activity implements GnssEngine.Listener, Choreographer.FrameCallback {

    private static final long MS = TimeMath.NS_PER_MS, DAY = TimeMath.MS_PER_DAY;

    private Prefs prefs;
    private Hud hud;
    private ClockModel model;
    private GnssEngine gnss;
    private volatile ZoneFinder finder;
    private String signature;
    private int bootCount;

    private boolean framing, h24, showMs, lead;
    private long leadNs, lastPanelMs;
    private TimeZone home;
    private DstInfo dst;
    private ZoneFinder.Result gpsZone;

    private ClockRing ring;
    private SkyPlot sky;
    private SignalBars bars;
    private TextView led, chipSrc, chipSat, chipUnc, chipAge, legend, satNote;
    private TextView vSource, vUnc, vAge, vDrift, vSys, vLeap, vRaw, vTtff;
    private TextView vUtc, vGps, vTai, vUnix, vJd, vMjd, vDoy, vWeek, vGmst, vLst, vSolar;
    private TextView vZone, vAbbr, vOffset, vDst, vStd, vNext, vNextIn, vPrev;
    private TextView vLat, vLon, vAlt, vAcc, vGpsZone;
    private LinearLayout worldBody;
    private final List<TextView[]> worldRows = new ArrayList<>();
    private final List<TimeZone> worldZones = new ArrayList<>();
    private final StringBuilder sb = new StringBuilder(64);
    private final int[] ymd = new int[3];

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = new Prefs(this);
        Appearance.apply(this, prefs);
        signature = prefs.signature();
        hud = new Hud(this, prefs.font());
        model = new ClockModel();
        bootCount = Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        if (bootCount >= 0 && bootCount == prefs.syncBoot() && !prefs.sync().isEmpty()) {
            model.restore(prefs.sync(), SystemClock.elapsedRealtimeNanos());
        }
        gnss = new GnssEngine(this, model, this);
        build();
        new Thread(() -> {
            try (InputStream in = getAssets().open("tzgrid.bin")) {
                finder = new ZoneFinder(in);
                runOnUiThread(this::onGnss);
            } catch (Exception ignored) {
                // no offline map: GPS zone stays off
            }
        }, "tzgrid").start();
        if (!GnssEngine.permitted(this)) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        if (!signature.equals(prefs.signature())) {
            recreate();
            return;
        }
        applyPrefs();
        resolveHome();
        loadWorld();
        gnss.start(this);
        framing = true;
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void applyPrefs() {
        h24 = prefs.h24();
        showMs = prefs.millis();
        lead = prefs.displayLead();
        float hz = getWindowManager().getDefaultDisplay().getRefreshRate();
        leadNs = (long) (1e9 / (hz > 1 ? hz : 60));
        if (prefs.keepOn()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override protected void onStop() {
        super.onStop();
        framing = false;
        Choreographer.getInstance().removeFrameCallback(this);
        gnss.stop();
        prefs.put("sync", model.save());
        prefs.put("syncBoot", bootCount);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (GnssEngine.permitted(this)) gnss.start(this);
    }

    // ------------------------------------------------------------------ layout

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackground(hud.new Backdrop());
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        root.addView(scroll);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, 0, hud.dp(24));
        scroll.addView(col);

        // top bar
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(hud.dp(18), hud.dp(10), hud.dp(6), 0);
        led = hud.text(14, hud.good, true);
        led.setText("◉");
        bar.addView(led);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(hud.dp(10), 0, 0, 0);
        TextView t = hud.text(17, hud.text, true);
        t.setLetterSpacing(0.3f);
        t.setText("GPS·CLOCK");
        t.setShadowLayer(hud.dp(8), 0, 0, Hud.alpha(hud.primary, 0x90));
        titles.addView(t);
        TextView sub = hud.label("PRECISION TIME · FULLY OFFLINE", hud.text3);
        sub.setTextSize(9);
        sub.setPadding(0, hud.dp(4), 0, 0);
        titles.addView(sub);
        bar.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView gear = new ImageView(this);
        gear.setImageResource(R.drawable.ic_settings);
        gear.setColorFilter(hud.text2);
        gear.setScaleType(ImageView.ScaleType.CENTER);
        gear.setOnClickListener(v -> settings());
        gear.setContentDescription("Settings");
        bar.addView(gear, new LinearLayout.LayoutParams(hud.dp(48), hud.dp(48)));
        col.addView(bar);

        ring = new ClockRing(this, hud);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
        rl.setMargins(hud.dp(8), hud.dp(4), hud.dp(8), 0);
        col.addView(ring, rl);
        ring.setOnClickListener(v -> fixSource());

        // status chips
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(hud.dp(14), hud.dp(6), hud.dp(14), 0);
        chipSrc = chip(chips);
        chipSat = chip(chips);
        chipUnc = chip(chips);
        chipAge = chip(chips);
        chipSrc.setOnClickListener(v -> fixSource());
        hs.addView(chips);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-2, -2);
        hl.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(hs, hl);

        LinearLayout p = hud.panel(col, "01", "TIME SOURCE", null);
        vSource = hud.row(p, "SOURCE");
        vUnc = hud.row(p, "UNCERTAINTY");
        vAge = hud.row(p, "LAST SYNC");
        vDrift = hud.row(p, "CRYSTAL DRIFT");
        vSys = hud.row(p, "PHONE CLOCK ERROR");
        vLeap = hud.row(p, "LEAP SECONDS");
        vRaw = hud.row(p, "RAW GNSS CLOCK");
        vTtff = hud.row(p, "FIRST FIX");

        p = hud.panel(col, "02", "TIMESCALES", null);
        vUtc = hud.row(p, "UTC");
        vGps = hud.row(p, "GPS");
        vTai = hud.row(p, "TAI");
        vUnix = hud.row(p, "UNIX");
        vJd = hud.row(p, "JULIAN DATE");
        vMjd = hud.row(p, "MJD");
        vDoy = hud.row(p, "DAY OF YEAR");
        vWeek = hud.row(p, "ISO WEEK");
        vGmst = hud.row(p, "GMST");
        vLst = hud.row(p, "LOCAL SIDEREAL");
        vSolar = hud.row(p, "MEAN SOLAR");

        TextView zoneChip = hud.chip();
        zoneChip.setText("CHANGE");
        zoneChip.setOnClickListener(v -> zoneMode());
        p = hud.panel(col, "03", "ZONE · DAYLIGHT SAVING", zoneChip);
        vZone = hud.row(p, "ZONE");
        vAbbr = hud.row(p, "NAME");
        vOffset = hud.row(p, "UTC OFFSET");
        vDst = hud.row(p, "DST");
        vStd = hud.row(p, "STANDARD");
        vNext = hud.row(p, "NEXT CHANGE");
        vNextIn = hud.row(p, "COUNTDOWN");
        vPrev = hud.row(p, "LAST CHANGE");

        p = hud.panel(col, "04", "SATELLITES", null);
        satNote = hud.text(12, hud.warn, false);
        satNote.setPadding(0, hud.dp(4), 0, hud.dp(4));
        satNote.setOnClickListener(v -> fixSource());
        p.addView(satNote);
        sky = new SkyPlot(this, hud);
        p.addView(sky);
        legend = hud.text(11, hud.text2, false);
        legend.setGravity(Gravity.CENTER);
        legend.setPadding(0, hud.dp(8), 0, hud.dp(8));
        p.addView(legend);
        bars = new SignalBars(this, hud);
        p.addView(bars);
        TextView cap = hud.label("SIGNAL C/N0 · dB-Hz", hud.text3);
        cap.setTextSize(9);
        cap.setGravity(Gravity.CENTER);
        p.addView(cap, new LinearLayout.LayoutParams(-1, -2));

        p = hud.panel(col, "05", "POSITION", null);
        vLat = hud.row(p, "LATITUDE");
        vLon = hud.row(p, "LONGITUDE");
        vAlt = hud.row(p, "ALTITUDE");
        vAcc = hud.row(p, "ACCURACY");
        vGpsZone = hud.row(p, "ZONE HERE");

        TextView add = hud.chip();
        add.setText("+ ADD");
        add.setOnClickListener(v -> ZonePicker.show(this, hud, "Add a world clock", id -> {
            prefs.put("world", prefs.world().isEmpty() ? id : prefs.world() + "," + id);
            loadWorld();
        }));
        worldBody = hud.panel(col, "06", "WORLD CLOCK", add);

        TextView foot = hud.label("NO NETWORK PERMISSION · TIME FROM SATELLITES ONLY", hud.text3);
        foot.setTextSize(9);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(hud.dp(16), hud.dp(18), hud.dp(16), 0);
        col.addView(foot, new LinearLayout.LayoutParams(-1, -2));

        // edge to edge: keep content clear of the status and navigation bars
        root.setOnApplyWindowInsetsListener((v, in) -> {
            scroll.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(),
                    in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        else root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        setContentView(root);
    }

    private TextView chip(LinearLayout parent) {
        TextView c = hud.chip();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginEnd(hud.dp(5));
        parent.addView(c, lp);
        return c;
    }

    // ------------------------------------------------------------------ every frame

    @Override public void doFrame(long frameTimeNanos) {
        if (!framing) return;
        long now = SystemClock.elapsedRealtimeNanos();
        long el = now + (lead ? leadNs : 0); // the time this frame will be on screen
        long sysOff = System.currentTimeMillis() * MS - now;
        long utcNs = model.utcNanos(el, sysOff);
        long utcMs = Math.floorDiv(utcNs, MS);
        long local = utcMs + home.getOffset(utcMs);
        long msOfDay = Math.floorMod(local, DAY);
        ring.set(msOfDay, Math.floorDiv(local, DAY), h24, showMs);
        sky.set(gnss, Math.floorMod(utcMs, 60_000L) / 60_000f);
        if (Math.abs(utcMs - lastPanelMs) >= 100) { // also catches the clock stepping back
            lastPanelMs = utcMs;
            panels(el, utcNs, utcMs, sysOff);
        }
        Choreographer.getInstance().postFrameCallback(this);
    }

    /** Ten times a second: chips and panels. */
    private void panels(long el, long utcNs, long utcMs, long sysOff) {
        int src = model.source(el);
        double unc = model.uncertaintyNs(el);
        boolean noPerm = !GnssEngine.permitted(this), off = gnss.running && !gnss.providerOn;
        int srcColor = src == ClockModel.SRC_GNSS_RAW || src == ClockModel.SRC_GNSS_FIX ? hud.good
                : src == ClockModel.SRC_RESTORED ? hud.warn : hud.bad;
        String srcName = ClockModel.SRC_NAMES[src];
        led.setTextColor((utcMs / 500) % 2 == 0 || src >= ClockModel.SRC_GNSS_FIX ? srcColor : Hud.alpha(srcColor, 0x40));
        chipSrc.setText("◉ " + (noPerm ? "ALLOW LOCATION" : off ? "LOCATION OFF" : srcName));
        hud.tint(chipSrc, noPerm || off ? hud.bad : srcColor);
        chipSat.setText("SAT " + gnss.satUsed + "/" + gnss.satCount);
        hud.tint(chipSat, gnss.satUsed >= 4 ? hud.good : gnss.satCount > 0 ? hud.warn : hud.text3);
        chipUnc.setText(Double.isNaN(unc) ? "± ?" : "± " + TimeMath.duration(unc));
        hud.tint(chipUnc, Double.isNaN(unc) ? hud.text3 : unc < 1e6 ? hud.good : unc < 50e6 ? hud.warn : hud.bad);
        chipAge.setText(model.synced() ? "AGE " + TimeMath.duration(model.ageNs(el)) : "NO SYNC");
        hud.tint(chipAge, hud.primary);

        if (dst == null || !dst.zoneId.equals(home.getID()) || (dst.nextMs != null && utcMs >= dst.nextMs)
                || Math.abs(utcMs - dst.atMs) > 60_000) {
            dst = new DstInfo(home.getID(), utcMs);
        }
        String zoneLabel = (dst != null ? dst.abbreviation + " · " : "") + "UTC" + TimeMath.offset(home.getOffset(utcMs));
        ring.labels(zoneLabel, Double.isNaN(unc) ? "UNSYNCED · PHONE CLOCK" : srcName + " ±" + TimeMath.duration(unc), srcColor);

        // 01 time source
        vSource.setText(noPerm ? "location permission needed" : off ? "location is off — tap the dial" : srcName);
        vSource.setTextColor(noPerm || off ? hud.bad : srcColor);
        vUnc.setText(Double.isNaN(unc) ? "—" : "± " + TimeMath.duration(unc));
        vAge.setText(model.synced() ? TimeMath.duration(model.ageNs(el)) + " ago" : "never");
        vDrift.setText(model.driftKnown() ? TimeMath.fixed(model.driftPpm(), 3) + " ppm  (" + TimeMath.duration(model.driftPpm() * 86_400e3) + "/day)" : "measuring…");
        long sysErr = (el + sysOff) - utcNs;
        vSys.setText(model.synced() ? (sysErr >= 0 ? "+" : "") + TimeMath.duration(sysErr) + (sysErr >= 0 ? " fast" : " slow") : "—");
        vSys.setTextColor(!model.synced() ? hud.text3 : Math.abs(sysErr) < 100e6 ? hud.good : Math.abs(sysErr) < 1e9 ? hud.warn : hud.bad);
        int leapTable = TimeMath.gpsMinusUtc(utcMs / 1000);
        int rl = model.receiverLeap();
        vLeap.setText("GPS−UTC " + (rl >= 0 ? rl + " s (receiver)" : leapTable + " s (IERS table)")
                + (utcMs / 1000 > TimeMath.LEAP_TABLE_EXPIRES ? " ⚠ table expired" : ""));
        vRaw.setText(gnss.rawUsable ? "locked · bias ±" + TimeMath.duration(gnss.rawBiasUncNs) : gnss.rawNote);
        vRaw.setTextColor(gnss.rawUsable ? hud.good : hud.text2);
        vTtff.setText(gnss.ttffMs >= 0 ? TimeMath.fixed(gnss.ttffMs / 1000.0, 1) + " s" : gnss.running ? "acquiring… "
                + TimeMath.duration(SystemClock.elapsedRealtimeNanos() - gnss.startedElapsedNs) : "—");

        // 02 timescales
        vUtc.setText(stamp(utcMs, 0));
        long gpsMs = utcMs + leapTable * 1000L;
        vGps.setText(stamp(gpsMs, 0) + "  W" + Math.floorDiv(gpsMs - TimeMath.GPS_EPOCH_UNIX_S * 1000, 604_800_000L));
        vTai.setText(stamp(utcMs + TimeMath.taiMinusUtc(utcMs / 1000) * 1000L, 0));
        sb.setLength(0);
        sb.append(Math.floorDiv(utcMs, 1000)).append('.');
        TimeMath.pad(sb, Math.floorMod(utcMs, 1000), 3);
        vUnix.setText(sb.toString());
        vJd.setText(TimeMath.fixed(TimeMath.jd(utcMs), 6));
        vMjd.setText(TimeMath.fixed(TimeMath.mjd(utcMs), 6));
        long local = utcMs + home.getOffset(utcMs), days = Math.floorDiv(local, DAY);
        vDoy.setText(TimeMath.dayOfYear(days) + " / " + (TimeMath.days(year(days) + 1, 1, 1) - TimeMath.days(year(days), 1, 1)));
        TimeMath.isoWeek(days, ymd);
        vWeek.setText(ymd[0] + "-W" + (ymd[1] < 10 ? "0" : "") + ymd[1] + "-" + TimeMath.isoDow(days));
        vGmst.setText(TimeMath.hours(TimeMath.gmstHours(utcMs)));
        if (gnss.fix != null) {
            double lon = gnss.fix.getLongitude();
            vLst.setText(TimeMath.hours(TimeMath.lmstHours(utcMs, lon)));
            sb.setLength(0);
            TimeMath.hms(sb, TimeMath.meanSolarMsOfDay(utcMs, lon), true);
            vSolar.setText(sb.toString());
        } else {
            vLst.setText("needs a fix");
            vSolar.setText("needs a fix");
        }

        // 03 zone and daylight saving
        vZone.setText(home.getID());
        vAbbr.setText(dst.abbreviation + " · " + home.getDisplayName(dst.inDst, TimeZone.LONG));
        vOffset.setText("UTC" + TimeMath.offset(dst.offsetMs));
        boolean observes = dst.observesDst();
        vDst.setText(dst.inDst ? "ACTIVE  +" + TimeMath.offset(dst.savingMs).substring(1) : observes ? "standard time now" : "not observed");
        vDst.setTextColor(dst.inDst ? hud.warn : hud.text);
        vStd.setText("UTC" + TimeMath.offset(dst.standardMs));
        if (dst.nextMs != null) {
            vNext.setText(stamp(dst.nextMs + dst.nextBeforeMs, -1) + " local");
            long left = dst.nextMs - utcMs;
            sb.setLength(0);
            sb.append(left / DAY).append("d ");
            TimeMath.hms(sb, left % DAY, true);
            vNextIn.setText(sb.append(" → UTC").append(TimeMath.offset(dst.nextAfterMs)).toString());
        } else {
            vNext.setText("none scheduled");
            vNextIn.setText("—");
        }
        vPrev.setText(dst.prevMs != null ? stamp(dst.prevMs + dst.prevBeforeMs, -1) + " → " + TimeMath.offset(dst.prevAfterMs) : "—");

        // 04 satellites
        sky.set(gnss, Math.floorMod(utcMs, 60_000L) / 60_000f);
        bars.set(gnss);
        satNote.setVisibility(noPerm || off || !gnss.hasGps() ? View.VISIBLE : View.GONE);
        satNote.setText(!gnss.hasGps() ? "This device has no GPS receiver." : noPerm
                ? "Tap to allow location: satellites are the only time source." : "Location is off. Tap to turn it on.");
        if (utcMs % 1000 < 100) legend.setText(legend());

        // 05 position
        if (gnss.fix != null) {
            double la = gnss.fix.getLatitude(), lo = gnss.fix.getLongitude();
            vLat.setText(TimeMath.fixed(Math.abs(la), 6) + "° " + (la >= 0 ? "N" : "S"));
            vLon.setText(TimeMath.fixed(Math.abs(lo), 6) + "° " + (lo >= 0 ? "E" : "W"));
            vAlt.setText(gnss.fix.hasAltitude() ? TimeMath.fixed(gnss.fix.getAltitude(), 1) + " m" : "—");
            vAcc.setText(gnss.fix.hasAccuracy() ? "± " + TimeMath.fixed(gnss.fix.getAccuracy(), 1) + " m" : "—");
            vGpsZone.setText(gpsZone == null ? (finder == null ? "loading map…" : "—")
                    : gpsZone.zone + (gpsZone.ocean ? " (sea)" : "") + (gpsZone.nearby ? " (nearest known)" : ""));
        } else {
            String w = gnss.running ? "waiting for fix" : "—";
            vLat.setText(w);
            vLon.setText(w);
            vAlt.setText("—");
            vAcc.setText("—");
            vGpsZone.setText("—");
        }

        // 06 world clock
        long homeOff = home.getOffset(utcMs), homeDays = Math.floorDiv(utcMs + homeOff, DAY);
        for (int i = 0; i < worldRows.size(); i++) {
            TimeZone z = worldZones.get(i);
            TextView[] r = worldRows.get(i);
            long o = z.getOffset(utcMs), l = utcMs + o;
            sb.setLength(0);
            TimeMath.hms(sb, Math.floorMod(l, DAY), h24);
            if (!h24) sb.append(Math.floorMod(l, DAY) < DAY / 2 ? " AM" : " PM");
            r[1].setText(sb.toString());
            long dd = Math.floorDiv(l, DAY) - homeDays;
            boolean inDst = z.inDaylightTime(new java.util.Date(utcMs));
            r[2].setText("UTC" + TimeMath.offset(o) + "  " + z.getDisplayName(inDst, TimeZone.SHORT)
                    + (inDst ? "  DST" : "") + (dd == 0 ? "" : dd > 0 ? "  +" + dd + "D" : "  " + dd + "D"));
            r[3].setText(o == homeOff ? "same as home" : (o > homeOff ? "+" : "") + TimeMath.fixed((o - homeOff) / 3_600_000.0, 2) + " h");
        }
    }

    private int year(long days) {
        TimeMath.civil(days, ymd);
        return ymd[0];
    }

    /** "2026-12-04 12:34:56.789" of a millisecond count (already shifted to its scale or zone); zone -1: "2026-12-04 12:34". */
    private String stamp(long ms, int zone) {
        StringBuilder b = new StringBuilder(24);
        TimeMath.ymd(b, Math.floorDiv(ms, DAY));
        b.append(' ');
        TimeMath.hms(b, Math.floorMod(ms, DAY), true);
        if (zone < 0) b.setLength(b.length() - 3);
        if (zone == 0) {
            b.append('.');
            TimeMath.pad(b, Math.floorMod(ms, 1000), 3);
        }
        return b.toString();
    }

    private CharSequence legend() {
        int[] seen = new int[8], used = new int[8];
        for (int i = 0; i < Math.min(gnss.satCount, gnss.type.length); i++) {
            int t = gnss.type[i] >= 0 && gnss.type[i] < 8 ? gnss.type[i] : 0;
            seen[t]++;
            if (gnss.used[i]) used[t]++;
        }
        SpannableStringBuilder b = new SpannableStringBuilder();
        for (int t : new int[]{1, 3, 6, 5, 4, 7, 2, 0}) {
            if (seen[t] == 0) continue;
            int start = b.length();
            b.append("■ ");
            b.setSpan(new ForegroundColorSpan(SkyPlot.color(hud, t)), start, start + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.append(GnssEngine.CONSTELLATIONS[t]).append(' ').append(String.valueOf(used[t])).append('/').append(String.valueOf(seen[t])).append("   ");
        }
        return b.length() == 0 ? (gnss.running ? "searching the sky…" : "receiver idle") : b;
    }

    // ------------------------------------------------------------------ GNSS events

    @Override public void onGnss() {
        if (gnss.fix != null && finder != null) {
            ZoneFinder.Result r = finder.find(gnss.fix.getLatitude(), gnss.fix.getLongitude());
            if (r != null) {
                gpsZone = r;
                if (!r.zone.equals(prefs.gpsZone())) {
                    prefs.put("gpsZone", r.zone);
                    if (prefs.zoneMode() == Prefs.ZONE_GPS) resolveHome();
                }
            }
        }
    }

    private void fixSource() {
        if (!GnssEngine.permitted(this)) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
        } else if (!gnss.providerOn) {
            try {
                startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
            } catch (RuntimeException ignored) {
                // no settings screen
            }
        }
    }

    // ------------------------------------------------------------------ zones

    private void resolveHome() {
        String id;
        switch (prefs.zoneMode()) {
            case Prefs.ZONE_GPS:
                id = prefs.gpsZone().isEmpty() ? TimeZone.getDefault().getID() : prefs.gpsZone();
                break;
            case Prefs.ZONE_FIXED:
                id = prefs.zoneId();
                break;
            default:
                id = TimeZone.getDefault().getID();
        }
        home = TimeZone.getTimeZone(id);
        dst = null;
    }

    private void loadWorld() {
        worldBody.removeViews(2, worldBody.getChildCount() - 2); // keep the header and its line
        worldRows.clear();
        worldZones.clear();
        String w = prefs.world();
        if (w.isEmpty()) return;
        for (String id : w.split(",")) {
            TimeZone z = TimeZone.getTimeZone(id);
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, hud.dp(8), 0, hud.dp(8));
            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            String city = id.substring(id.lastIndexOf('/') + 1).replace('_', ' ').toUpperCase(java.util.Locale.ROOT);
            TextView name = hud.text(14, hud.text, true);
            name.setText(city);
            name.setLetterSpacing(0.08f);
            left.addView(name);
            TextView info = hud.text(11, hud.text3, false);
            info.setPadding(0, hud.dp(4), 0, 0);
            left.addView(info);
            r.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout right = new LinearLayout(this);
            right.setOrientation(LinearLayout.VERTICAL);
            right.setGravity(Gravity.END);
            TextView time = hud.text(22, hud.primary, false);
            time.setTypeface(hud.digits);
            if (hud.tabular()) time.setFontFeatureSettings("tnum");
            time.setShadowLayer(hud.dp(6), 0, 0, Hud.alpha(hud.primary, 0x80));
            right.addView(time);
            TextView diff = hud.text(10, hud.text3, false);
            diff.setPadding(0, hud.dp(4), 0, 0);
            right.addView(diff);
            r.addView(right);
            r.setOnLongClickListener(v -> {
                worldMenu(id);
                return true;
            });
            r.setOnClickListener(v -> worldMenu(id));
            worldBody.addView(r);
            worldRows.add(new TextView[]{name, time, info, diff});
            worldZones.add(z);
        }
    }

    private void worldMenu(String id) {
        new AlertDialog.Builder(this).setTitle(id).setItems(new String[]{"Make this the home zone", "Remove"}, (d, which) -> {
            if (which == 0) {
                prefs.put("zoneMode", Prefs.ZONE_FIXED);
                prefs.put("zoneId", id);
                resolveHome();
            } else {
                List<String> l = new ArrayList<>(Arrays.asList(prefs.world().split(",")));
                l.remove(id);
                prefs.put("world", android.text.TextUtils.join(",", l));
                loadWorld();
            }
        }).show();
    }

    private void zoneMode() {
        String device = TimeZone.getDefault().getID();
        String gps = prefs.gpsZone().isEmpty() ? "after the first fix" : prefs.gpsZone();
        String[] items = {"Phone's zone (" + device + ")", "From GPS position, offline (" + gps + ")", "Choose any zone…"};
        new AlertDialog.Builder(this).setTitle("Home time zone").setSingleChoiceItems(items, prefs.zoneMode(), (d, which) -> {
            d.dismiss();
            if (which == Prefs.ZONE_FIXED) {
                ZonePicker.show(this, hud, "Home time zone", id -> {
                    prefs.put("zoneMode", Prefs.ZONE_FIXED);
                    prefs.put("zoneId", id);
                    resolveHome();
                });
            } else {
                prefs.put("zoneMode", which);
                resolveHome();
            }
        }).show();
    }

    // ------------------------------------------------------------------ settings

    private void settings() {
        String[] items = {
                "Background · " + getString(Appearance.THEME_NAMES[clamp(prefs.theme(), Appearance.THEME_NAMES.length)]),
                "Accent · " + Appearance.ACCENT_NAMES[clamp(prefs.accent(), Appearance.ACCENT_NAMES.length)],
                "Digits font · " + Prefs.FONTS[clamp(prefs.font(), Prefs.FONTS.length)],
                "Home time zone · " + home.getID(),
                "24-hour clock · " + onOff(prefs.h24()),
                "Milliseconds · " + onOff(prefs.millis()),
                "Keep screen on · " + onOff(prefs.keepOn()),
                "Display latency compensation · " + onOff(prefs.displayLead()),
                "Forget sync and drift history",
                "How precise is it?"};
        new AlertDialog.Builder(this).setTitle("Settings").setItems(items, (d, which) -> {
            switch (which) {
                case 0: themes(); break;
                case 1: accents(); break;
                case 2:
                    new AlertDialog.Builder(this).setTitle("Digits font").setSingleChoiceItems(Prefs.FONTS, prefs.font(), (dd, f) -> {
                        dd.dismiss();
                        prefs.put("font", f);
                        recreate();
                    }).show();
                    break;
                case 3: zoneMode(); break;
                case 4: toggle("h24", !prefs.h24()); break;
                case 5: toggle("millis", !prefs.millis()); break;
                case 6: toggle("keepOn", !prefs.keepOn()); break;
                case 7: toggle("lead", !prefs.displayLead()); break;
                case 8:
                    model.reset();
                    prefs.put("sync", "");
                    break;
                default: about();
            }
        }).show();
    }

    private void toggle(String key, boolean v) {
        prefs.put(key, v);
        applyPrefs();
        settings();
    }

    private static String onOff(boolean b) {
        return b ? "ON" : "OFF";
    }

    private static int clamp(int v, int n) {
        return v >= 0 && v < n ? v : 0;
    }

    private void themes() {
        final List<Integer> order = new ArrayList<>();
        List<CharSequence> labels = new ArrayList<>();
        for (int g = 0; g < Appearance.THEME_GROUPS.length; g++) {
            for (int t : Appearance.THEME_GROUPS[g]) {
                int[] s = Appearance.swatch(this, t);
                SpannableString l = new SpannableString("██ ●  " + getString(Appearance.THEME_NAMES[t])
                        + (t == prefs.theme() ? "  ✓" : "") + "   · " + getString(Appearance.THEME_GROUP_NAMES[g]));
                l.setSpan(new ForegroundColorSpan(s[0] | 0xFF000000), 0, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                l.setSpan(new ForegroundColorSpan(s[1] | 0xFF000000), 3, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (t == prefs.theme()) l.setSpan(new StyleSpan(Typeface.BOLD), 0, l.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                order.add(t);
                labels.add(l);
            }
        }
        new AlertDialog.Builder(this).setTitle("Background").setItems(labels.toArray(new CharSequence[0]), (d, which) -> {
            int t = order.get(which);
            prefs.put("theme", t);
            if (Appearance.MATCHING_ACCENT[t] >= 0) prefs.put("accent", Appearance.MATCHING_ACCENT[t]);
            recreate();
        }).show();
    }

    private void accents() {
        CharSequence[] labels = new CharSequence[Appearance.ACCENT_NAMES.length];
        for (int i = 0; i < labels.length; i++) {
            SpannableString l = new SpannableString("●  " + Appearance.ACCENT_NAMES[i] + (i == prefs.accent() ? "  ✓" : ""));
            l.setSpan(new ForegroundColorSpan(Appearance.accentColor(this, i) | 0xFF000000), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            labels[i] = l;
        }
        new AlertDialog.Builder(this).setTitle("Accent").setItems(labels, (d, which) -> {
            prefs.put("accent", which);
            recreate();
        }).show();
    }

    private void about() {
        TextView t = hud.text(13, hud.text, false);
        t.setTypeface(Typeface.DEFAULT);
        t.setPadding(hud.dp(22), hud.dp(12), hud.dp(22), 0);
        t.setLineSpacing(0, 1.2f);
        t.setText("Time comes only from the satellites — the app has no network permission.\n\n"
                + "• GNSS raw clock (Android 10+, raw measurements): GPS time = TimeNanos − (FullBiasNanos + BiasNanos), "
                + "stamped by the receiver on the phone's boot clock. Typically well under a microsecond to tens of microseconds.\n\n"
                + "• GNSS fix: each fix's satellite time (1 ms resolution) with the boot-clock time it was computed; "
                + "the least-delayed of the last 60 fixes is used. Typically about 1–5 ms.\n\n"
                + "• Holdover: between syncs (and offline, until the phone restarts) the clock runs on the boot clock, "
                + "corrected by the crystal drift measured against the satellites. The uncertainty shown grows with age.\n\n"
                + "• The screen shows the time each frame will have when it is displayed (one refresh ahead).\n\n"
                + "• GPS − UTC leap seconds come from the receiver when it reports them, else from the built-in IERS table. "
                + "Daylight saving and every zone come from the phone's own tz database. "
                + "The GPS zone comes from a built-in 0.05° world map of zone borders.\n\n"
                + "Get a clear view of the sky for the first fix; after that the time holds without satellites.");
        ScrollView s = new ScrollView(this);
        s.addView(t);
        new AlertDialog.Builder(this).setTitle("How precise is it?").setView(s).setPositiveButton("OK", null).show();
    }
}
