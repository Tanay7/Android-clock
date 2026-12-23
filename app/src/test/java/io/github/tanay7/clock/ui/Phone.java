package io.github.tanay7.clock.ui;

import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.location.GnssClock;
import android.location.GnssMeasurementsEvent;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationManager;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TimeZone;
import java.util.function.LongSupplier;

import org.junit.After;
import org.junit.Before;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowLocationManager;
import org.robolectric.shadows.ShadowSystemClock;

import io.github.tanay7.clock.core.TimeMath;
import io.github.tanay7.clock.gnss.GnssEngine;

/**
 * A simulated phone for the tests below: a boot clock, a wall clock 37 ms fast, and a GNSS receiver
 * whose events go through Android's LocationManager into the app, as on a real phone.
 */
abstract class Phone {

    static final long MS = TimeMath.NS_PER_MS, S = TimeMath.NS_PER_S;
    /** 2026-12-04 17:41:27 UTC at the start of each test. */
    static final long START_NS = 1_796_406_087L * S;

    final Random random = new Random(1);
    Application app;
    ShadowLocationManager lm;
    /** True UTC − boot clock. */
    long trueOffset;
    /** The receiver: jitter of the raw clock's stamps, the uncertainty it claims, its GPS − UTC (-1: none). */
    double jitterNs = 20_000, claimedNs = 20_000;
    int leap = 18;
    boolean raw = true;
    double lat = 34.0522, lon = -118.2437;
    ActivityController<MainActivity> ctl;
    private TimeZone savedZone;
    private LongSupplier savedClock;

    @Before
    public void bootPhone() {
        savedZone = TimeZone.getDefault();
        savedClock = MainActivity.wallNs;
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
        GnssEngine.reset();
        ShadowChoreographer.setPaused(true); // frames only when the test moves the clock
        app = RuntimeEnvironment.getApplication();
        new Prefs(app).sp.edit().clear().commit();
        ShadowSystemClock.advanceBy(Duration.ofMinutes(20));
        trueOffset = START_NS - SystemClock.elapsedRealtimeNanos();
        MainActivity.wallNs = () -> SystemClock.elapsedRealtimeNanos() + trueOffset + 37 * MS;
        lm = shadowOf((LocationManager) app.getSystemService(Application.LOCATION_SERVICE));
        lm.setLocationEnabled(true);
        lm.setProviderEnabled(LocationManager.GPS_PROVIDER, true);
    }

    @After
    public void switchOff() {
        if (ctl != null) ctl.close();
        GnssEngine.reset();
        TimeZone.setDefault(savedZone);
        MainActivity.wallNs = savedClock;
    }

    void allowLocation() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
    }

    MainActivity open() {
        ctl = Robolectric.buildActivity(MainActivity.class).setup();
        run(100);
        return ctl.get();
    }

    static void run(long ms) {
        try {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
        } catch (NullPointerException e) {
            // Robolectric 4.18: when the app calls recreate(), the new activity is created, started and
            // resumed, but then ActivityController wants a window that only appears once the looper idles
            boolean robolectric = false;
            for (StackTraceElement f : e.getStackTrace()) {
                if (f.getClassName().startsWith("io.github.tanay7") && !f.getClassName().endsWith(".Phone")) break;
                robolectric |= f.getClassName().endsWith(".ActivityController") && f.getMethodName().equals("windowFocusChanged");
            }
            if (!robolectric) throw e;
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
        }
    }

    static long elapsed() {
        return SystemClock.elapsedRealtimeNanos();
    }

    /** One second of the sky: a fix (reported 80 ms late), the satellites and a raw clock reading. */
    void sky() {
        run(700);
        satellites(14, 22);
        fix(0);
        if (raw) rawClock(0, leap);
        run(300);
    }

    void sky(int seconds) {
        for (int i = 0; i < seconds; i++) sky();
    }

    Location location(long errorMs) {
        Location l = new Location(LocationManager.GPS_PROVIDER);
        l.setLatitude(lat);
        l.setLongitude(lon);
        l.setAltitude(89);
        l.setAccuracy(3.8f);
        long at = elapsed() - 80 * MS;
        l.setTime(Math.floorDiv(at + trueOffset, MS) + errorMs);
        l.setElapsedRealtimeNanos(at);
        l.setElapsedRealtimeUncertaintyNanos(1e6);
        return l;
    }

    void fix(long errorMs) {
        lm.simulateLocation(location(errorMs));
    }

    void rawClock(long errorNs, int receiverLeap) {
        long at = elapsed() - 60 * MS, unix = at + trueOffset + errorNs + Math.round(random.nextGaussian() * jitterNs);
        long gps = unix - TimeMath.GPS_EPOCH_UNIX_S * S + 18 * S;
        GnssClock c = new GnssClock();
        c.setTimeNanos(at + 777_777_777L); // the receiver's own clock
        c.setFullBiasNanos(at + 777_777_777L - gps);
        c.setBiasNanos(0.25);
        c.setBiasUncertaintyNanos(12);
        if (receiverLeap >= 0) c.setLeapSecond(receiverLeap);
        c.setElapsedRealtimeNanos(at);
        c.setElapsedRealtimeUncertaintyNanos(claimedNs);
        c.setHardwareClockDiscontinuityCount(random.nextInt(1000)); // changes all the time
        send(c);
    }

    void send(GnssClock c) {
        lm.simulateGnssMeasurementsEvent(new GnssMeasurementsEvent.Builder().setClock(c).build());
    }

    void satellites(int used, int seen) {
        GnssStatus.Builder b = new GnssStatus.Builder();
        for (int i = 0; i < seen; i++) {
            b.addSatellite(1 + i % 7, 1 + i * 9, i < used ? 35 : 18, 5 + i * 3 % 85, i * 47 % 360, true, true, i < used, false, 0, false, 0);
        }
        lm.simulateGnssStatus(b.build());
    }

    /** How far the time shown is from the truth (at the moment it is shown for). */
    long errorNs(MainActivity a) {
        return a.utcNs - (a.el + trueOffset);
    }

    static List<TextView> texts(View v, List<TextView> out) {
        if (v instanceof TextView) out.add((TextView) v);
        if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) texts(((ViewGroup) v).getChildAt(i), out);
        }
        return out;
    }

    /** All visible text of the current screen, one line per view. */
    static String screen(MainActivity a) {
        StringBuilder b = new StringBuilder();
        for (TextView t : texts(a.getWindow().getDecorView(), new ArrayList<>())) {
            boolean shown = true;
            for (Object p = t; p instanceof View; p = ((View) p).getParent()) shown &= ((View) p).getVisibility() == View.VISIBLE;
            if (shown) b.append(t.getText()).append('\n');
        }
        return b.toString();
    }
}
