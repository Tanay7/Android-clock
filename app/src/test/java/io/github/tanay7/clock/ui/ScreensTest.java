package io.github.tanay7.clock.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.location.Location;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowSystemClock;

import io.github.tanay7.clock.core.ClockModel;
import io.github.tanay7.clock.core.TimeMath;
import io.github.tanay7.clock.gnss.GnssEngine;

/**
 * Both screens on a small phone, a phone, a phone in landscape, an unfolded foldable, a tablet and a
 * desktop window, with a simulated sky. Saves screenshots to $SCREENSHOTS when it is set.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScreensTest {

    /** 2026-12-04 17:41:27.318 UTC (09:41 in Los Angeles). */
    private static final long TRUE_MS = 1_796_406_087_318L;
    private Application app;
    private TimeZone savedZone;
    /** GPS time and the boot clock at the last simulated measurement. */
    private long skyUtcNs, skyEl;

    private java.util.function.LongSupplier savedClock;

    @Before
    public void setUp() {
        savedClock = MainActivity.wallNs;
        savedZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
        GnssEngine.reset();
        // frames only when the test moves the clock (the clock is drawn every frame, so free-running
        // frames would never let the looper go idle)
        ShadowChoreographer.setPaused(true);
        app = RuntimeEnvironment.getApplication();
        new Prefs(app).sp.edit().clear().commit();
        ShadowSystemClock.advanceBy(Duration.ofMinutes(20)); // a phone that has been on a while
        new Prefs(app).put("topMode", Prefs.TOP_DEVICE); // the default, UTC, has its own test
        // the phone's own clock: 37 ms fast
        final long wall = (TRUE_MS + 37) * TimeMath.NS_PER_MS - SystemClock.elapsedRealtimeNanos();
        MainActivity.wallNs = () -> wall + SystemClock.elapsedRealtimeNanos();
    }

    @After
    public void tearDown() {
        GnssEngine.reset();
        TimeZone.setDefault(savedZone);
        MainActivity.wallNs = savedClock;
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    /** Lets the frame loop run for a while (frames are timed by the main looper's clock). */
    private static void run(int ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    /** A receiver in Los Angeles with raw measurements, 14 of 22 satellites in the fix. */
    private void sky(GnssEngine e) {
        long el = SystemClock.elapsedRealtimeNanos();
        long trueNow = TRUE_MS * TimeMath.NS_PER_MS + 2_400_000; // a little later than the phone thinks
        skyUtcNs = trueNow;
        skyEl = el;
        Random noise = new Random(1); // stamps that vary by 20 µs, on a receiver that claims ± 46 µs
        for (int k = 0; k < 40; k++) {
            long at = el - (39 - k) * TimeMath.NS_PER_S;
            e.model.addRaw(trueNow - (el - at) + Math.round(noise.nextGaussian() * 20_000), at, 46_000, 18);
            e.model.addFix((trueNow - (el - at)) / TimeMath.NS_PER_MS - 3, at, 0);
        }
        Location l = new Location("gps");
        l.setLatitude(34.0522);
        l.setLongitude(-118.2437);
        l.setAltitude(89);
        l.setAccuracy(3.8f);
        l.setSpeed(0);
        l.setTime(trueNow / TimeMath.NS_PER_MS);
        l.setElapsedRealtimeNanos(el);
        e.fix = l;
        e.fixElapsedNs = el;
        e.running = e.providerOn = e.rawUsable = true;
        e.rawNote = "locked";
        e.rawUncNs = 46_000;
        e.ttffMs = 4210;
        e.startedElapsedNs = el - 45 * TimeMath.NS_PER_S;
        int[] types = {1, 1, 1, 1, 1, 1, 1, 3, 3, 3, 6, 6, 6, 6, 5, 5, 5, 5, 4, 2, 7, 1};
        int[] svid = {2, 5, 12, 13, 15, 18, 25, 4, 15, 21, 3, 8, 13, 26, 19, 22, 35, 44, 194, 131, 9, 29};
        int n = types.length;
        e.svid = svid;
        e.type = types;
        e.cn0 = new float[n];
        e.elev = new float[n];
        e.azim = new float[n];
        e.used = new boolean[n];
        int used = 0;
        for (int i = 0; i < n; i++) {
            e.cn0[i] = 18 + (i * 37 % 29);
            e.elev[i] = 8 + (i * 47 % 80);
            e.azim[i] = (i * 139) % 360;
            e.used[i] = e.cn0[i] > 27 && i != n - 1;
            if (e.used[i]) used++;
        }
        e.satCount = n;
        e.satUsed = used;
    }

    static void shot(Activity a, String name) {
        if (System.getenv("SCREENSHOTS") != null) save(draw(a), name);
    }

    static Bitmap draw(Activity a) {
        idle();
        View root = a.getWindow().getDecorView();
        assertTrue("laid out", root.getWidth() > 0 && root.getHeight() > 0);
        Bitmap b = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(b));
        return b;
    }

    static void save(Bitmap b, String name) {
        File dir = new File(System.getenv("SCREENSHOTS"));
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    static List<TextView> texts(View v, List<TextView> out) {
        if (v instanceof TextView) out.add((TextView) v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) texts(g.getChildAt(i), out);
        }
        return out;
    }

    /** Somewhere on the screen, also below the fold. */
    static boolean has(Activity a, String text) {
        for (TextView t : texts(a.getWindow().getDecorView(), new ArrayList<>())) {
            if (t.getText() != null && t.getText().toString().toLowerCase(Locale.ROOT).contains(text.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private MainActivity open() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        sky(GnssEngine.get(app));
        ActivityController<MainActivity> ctl = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity a = ctl.get();
        run(400);
        return a;
    }

    private void both(String size) {
        MainActivity a = open();
        a.show(0);
        run(300);
        assertTrue(has(a, "Time zones"));
        for (String city : new String[]{"Kolkata", "Dublin", "Denver", "Chicago"}) assertTrue(city, has(a, city));
        assertTrue("source", has(a, "GPS raw clock"));
        assertTrue("accuracy", has(a, "Accurate to"));
        assertEquals("America/Los_Angeles", a.home.getID());
        // the satellites' time, not the phone's (37 ms fast), from the last frame
        long gps = skyUtcNs + (a.el - skyEl);
        assertEquals(gps, a.utcNs, 50_000);
        long ahead = a.el - SystemClock.elapsedRealtimeNanos();
        assertTrue("lead " + ahead, a.leadNs >= 0 && ahead > -20 * TimeMath.NS_PER_MS && ahead < 100 * TimeMath.NS_PER_MS);
        assertTrue(clockText(a).startsWith("09:41:2"));
        new Prefs(app).put("topMode", Prefs.TOP_UTC);
        a.resolveHome();
        run(300);
        assertEquals("UTC", a.home.getID());
        shot(a, size + "-1-clock");
        a.show(1);
        run(300);
        assertTrue(has(a, "Satellites"));
        assertTrue(has(a, "Daylight saving"));
        assertTrue("phone clock error", has(a, "ms fast"));
        shot(a, size + "-2-precision");
        a.finish();
    }

    /** The big digits, to the second. */
    private static String clockText(MainActivity a) {
        long local = a.utcMs + a.home.getOffset(a.utcMs);
        StringBuilder sb = new StringBuilder();
        TimeMath.hms(sb, Math.floorMod(local, 86_400_000L), true);
        return sb.substring(0, 8);
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    public void phone() {
        both("phone");
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-hdpi")
    public void smallPhone() {
        both("small");
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    public void phoneLandscape() {
        both("phone-land");
    }

    @Test
    @Config(qualifiers = "w673dp-h841dp-port-xhdpi")
    public void foldableUnfolded() {
        both("foldable");
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    public void tabletLandscape() {
        both("tablet");
    }

    @Test
    @Config(qualifiers = "w1920dp-h1080dp-land-mdpi")
    public void desktopWindow() {
        both("desktop");
    }

    /**
     * 12-hour times fit the zone cards on the narrowest phone, and zones with no short name show
     * only their UTC offset (the phone's old "Asia/Calcutta" shows as Kolkata).
     */
    @Test
    @Config(qualifiers = "w360dp-h640dp-port-hdpi")
    public void twelveHourFits() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Calcutta"));
        Prefs p = new Prefs(app);
        p.put("h24", false);
        p.put("zone2", "America/Denver");
        p.put("zone3", "America/Chicago");
        MainActivity a = open();
        a.show(0);
        run(300);
        for (int i = 0; i < 4; i++) {
            TextView t = a.clockPage().cards[i][1];
            String s = t.getText().toString();
            assertTrue(s, s.endsWith("AM") || s.endsWith("PM"));
            android.text.Layout l = t.getLayout();
            assertEquals(s, 1, l.getLineCount());
            assertEquals(s, s.length(), l.getLineEnd(0));
            assertTrue(s + " is " + l.getLineWidth(0) + " wide in " + t.getWidth(),
                    l.getLineWidth(0) <= t.getWidth() - t.getTotalPaddingLeft() - t.getTotalPaddingRight());
        }
        assertTrue(has(a, "Kolkata · IST · UTC+05:30") || has(a, "Kolkata · UTC+05:30"));
        assertTrue(!has(a, "GMT+05:30"));
        shot(a, "small-12h");
    }

    /** A new install shows UTC on the top card, and so does an update over any earlier choice. */
    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    public void utcOnTopByDefault() {
        new Prefs(app).sp.edit().clear().putInt("zoneMode", 2).putString("zoneId", "Asia/Kolkata").commit(); // as 2.0.0 left them
        MainActivity a = open();
        a.show(0);
        run(300);
        assertEquals("UTC", a.home.getID());
        assertTrue(has(a, "UTC · Coordinated Universal Time"));
        assertTrue(has(a, "+5 h 30 min · today")); // Kolkata, from UTC
        shot(a, "utc-1-clock");
    }

    /** A resize or rotation rebuilds the screen; the sync and the tab stay. */
    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    public void recreateKeepsSyncAndTab() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION);
        sky(GnssEngine.get(app));
        ActivityController<MainActivity> ctl = Robolectric.buildActivity(MainActivity.class).setup();
        run(200);
        ctl.get().show(1);
        android.content.res.Configuration land = new android.content.res.Configuration(app.getResources().getConfiguration());
        land.orientation = android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        land.screenWidthDp = 891;
        land.screenHeightDp = 411;
        ctl.configurationChange(land);
        run(200);
        MainActivity a = ctl.get();
        assertEquals(1, new Prefs(a).tab());
        assertEquals(ClockModel.SRC_GNSS_RAW, a.model.source(SystemClock.elapsedRealtimeNanos()));
        assertTrue(has(a, "Satellites"));
        ctl.pause().stop().destroy();
    }

    /** Without permission: the tip explains, and the phone's clock is shown. */
    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    public void noPermission() {
        ActivityController<MainActivity> ctl = Robolectric.buildActivity(MainActivity.class).setup();
        run(200);
        MainActivity a = ctl.get();
        assertTrue(has(a, "Allow precise location"));
        assertEquals(ClockModel.SRC_SYSTEM, a.src);
        shot(a, "no-permission");
    }

    /** README pictures: a light and a paper background. */
    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    public void themes() {
        String[] names = {"theme_light", "theme_old_paper", "theme_black"};
        for (String n : names) {
            for (int t = 0; t < Appearance.THEME_NAMES.length; t++) {
                if (!app.getResources().getResourceEntryName(Appearance.THEME_NAMES[t]).equals(n)) continue;
                Prefs p = new Prefs(app);
                p.put("theme", t);
                if (Appearance.MATCHING_ACCENT[t] >= 0) p.put("accent", Appearance.MATCHING_ACCENT[t]);
                p.put("tab", 0);
                MainActivity a = open();
                assertTrue(has(a, "Time zones"));
                shot(a, "theme-" + n.substring(6));
                a.finish();
                GnssEngine.reset();
            }
        }
    }
}
