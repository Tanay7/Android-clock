package io.github.tanay7.clock.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.res.Configuration;
import android.location.GnssClock;
import android.location.Location;
import android.location.LocationManager;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TimeZone;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import io.github.tanay7.clock.core.TimeMath;
import io.github.tanay7.clock.gnss.GnssEngine;

/**
 * Exploration: a random user on a phone with a random sky (seeded, so a failure can be repeated).
 * After every step the clock must still agree with itself and, while synced, with the truth.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MonkeyTest extends Phone {

    private static final int STEPS = Integer.getInteger("monkey.steps", 160);

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    public void phone() {
        explore(101);
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp-port-mdpi")
    public void tinyPhone() {
        explore(202);
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w1280dp-h800dp-land-xhdpi")
    public void tabletInArabic() {
        explore(303);
    }

    private void explore(int seed) {
        Random r = new Random(seed);
        if (r.nextInt(4) > 0) allowLocation();
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, 7);
        open();
        List<String> log = new ArrayList<>();
        try {
            for (int i = 0; i < STEPS; i++) {
                log.add(step(r));
                if (log.size() > 12) log.remove(0);
                int ms = 20 + r.nextInt(400);
                run(ms);
                run(20);
                long idle = (elapsed() - ctl.get().el) / MS;
                assertTrue("not drawn for " + idle + " ms", idle < ms + 60);
                consistent(ctl.get(), errorNs(ctl.get()));
            }
        } catch (Throwable t) {
            throw new AssertionError("seed " + seed + ", last steps " + log + ": " + t, t);
        }
    }

    private String step(Random r) {
        MainActivity a = ctl.get();
        Dialog open = ShadowDialog.getLatestDialog();
        boolean dialog = open != null && open.isShowing();
        int k = r.nextInt(100);
        if (dialog && k < 60) return inDialog(r, (AlertDialog) open);
        if (k < 25) {
            List<View> targets = new ArrayList<>();
            clickable(a.getWindow().getDecorView(), targets);
            View v = targets.get(r.nextInt(targets.size()));
            v.performClick();
            return "tap " + v.getClass().getSimpleName() + " " + (v instanceof TextView ? ((TextView) v).getText() : v.getContentDescription());
        }
        if (k < 30) {
            View page = ((ViewGroup) a.clockPage().view.getParent()) != null ? a.clockPage().view : null;
            if (page != null) ((ScrollView) page).scrollTo(0, r.nextInt(2000));
            return "scroll";
        }
        if (k < 34) {
            Configuration c = new Configuration(app.getResources().getConfiguration());
            int w = 300 + r.nextInt(1000), h = 300 + r.nextInt(1000);
            c.screenWidthDp = w;
            c.screenHeightDp = h;
            c.orientation = w > h ? Configuration.ORIENTATION_LANDSCAPE : Configuration.ORIENTATION_PORTRAIT;
            c.uiMode = (c.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | (r.nextBoolean() ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
            ctl.configurationChange(c);
            return "resize " + w + "×" + h;
        }
        if (k < 38) {
            ctl.pause().stop();
            run(r.nextInt(5) * 60_000L);
            ctl.start().resume();
            return "leave and return";
        }
        if (k < 40) {
            ctl.close();
            if (r.nextBoolean()) GnssEngine.reset();
            open();
            return "close and open";
        }
        if (k < 42) {
            boolean on = r.nextBoolean();
            lm.setProviderEnabled(LocationManager.GPS_PROVIDER, on);
            return "location " + on;
        }
        if (k < 44) {
            allowLocation();
            ctl.get().onRequestPermissionsResult(1, new String[]{"x"}, new int[]{0});
            return "allow";
        }
        if (k < 46) {
            String[] ids = TimeZone.getAvailableIDs();
            String id = ids[r.nextInt(ids.length)];
            TimeZone.setDefault(TimeZone.getTimeZone(id));
            return "phone zone " + id;
        }
        if (k < 48) {
            long wall = r.nextInt(200_000) - 100_000;
            MainActivity.wallNs = () -> elapsed() + trueOffset + wall * MS;
            return "phone clock off by " + wall + " ms";
        }
        if (k < 53) {
            lat = r.nextDouble() * 180 - 90;
            lon = r.nextDouble() * 360 - 180;
            return "fly to " + lat + "," + lon;
        }
        if (k < 56) {
            GnssClock c = new GnssClock();
            c.setTimeNanos(r.nextLong());
            c.setFullBiasNanos(r.nextLong());
            if (r.nextBoolean()) c.setBiasNanos(r.nextDouble() * 1e18);
            if (r.nextBoolean()) c.setElapsedRealtimeNanos(r.nextLong());
            if (r.nextBoolean()) c.setLeapSecond(r.nextInt());
            send(c);
            return "garbage raw clock";
        }
        if (k < 58) {
            if (!a.model.synced()) return "nothing"; // a first fix cannot be checked against anything
            Location l = location(r.nextInt(20_000_000) - 10_000_000L);
            if (r.nextBoolean()) l.setLatitude(Double.NaN);
            lm.simulateLocation(l);
            return "one wrong fix";
        }
        if (k < 60) {
            raw = r.nextBoolean();
            claimedNs = Math.pow(10, 1 + r.nextInt(5));
            leap = new int[]{18, 18, -1, 17, 19, 0}[r.nextInt(6)];
            return "receiver raw " + raw + " claims " + claimedNs + " leap " + leap;
        }
        sky(1 + r.nextInt(2));
        return "sky";
    }

    private String inDialog(Random r, AlertDialog d) {
        ListView list = d.getListView();
        List<View> found = new ArrayList<>();
        all(d.getWindow().getDecorView(), found);
        EditText search = null;
        for (View v : found) {
            if (v instanceof ListView) list = (ListView) v;
            if (v instanceof EditText) search = (EditText) v;
        }
        int k = r.nextInt(10);
        if (search != null && k < 3) {
            String[] words = {"", "ist", "+5:30", "\u22124", "new york", "zzzz", "(", "UTC+05", "kolkata", "\\", "İ"};
            search.setText(words[r.nextInt(words.length)]);
            return "search " + search.getText();
        }
        if (list != null && list.getAdapter() != null && list.getAdapter().getCount() > 0 && k < 9) {
            int i = r.nextInt(list.getAdapter().getCount());
            list.getAdapter().getView(i, null, list);
            list.performItemClick(null, i, list.getAdapter().getItemId(i));
            return "choose item " + i;
        }
        d.cancel();
        return "cancel";
    }

    /** The large clock, the zone cards and the daylight saving state agree; the error fits the ± shown. */
    static void consistent(MainActivity a, long errorNs) {
        assertNotNull(a.dst);
        assertEquals(a.home.getID(), a.dst.zoneId);
        assertEquals(a.home.getOffset(a.utcMs), a.dst.offsetMs);
        if (a.model.synced()) {
            assertTrue("error " + errorNs + " ± " + a.unc, Math.abs(errorNs) < 3 * a.unc + 3 * MS);
        }
        if (a.prefs.tab() != 0) return;
        for (int i = 0; i < 4; i++) {
            TimeZone z = TimeZone.getTimeZone(a.prefs.zone(i));
            StringBuilder b = new StringBuilder();
            TimeMath.hms(b, Math.floorMod(a.utcMs + z.getOffset(a.utcMs), TimeMath.MS_PER_DAY), a.h24);
            String card = a.clockPage().cards[i][1].getText().toString();
            assertEquals(z.getID(), b.toString(), card.substring(0, 8));
        }
    }

    private static void all(View v, List<View> out) {
        out.add(v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) all(((ViewGroup) v).getChildAt(i), out);
    }

    private static void clickable(View v, List<View> out) {
        List<View> l = new ArrayList<>();
        all(v, l);
        for (View x : l) {
            boolean shown = x.hasOnClickListeners();
            for (Object p = x; p instanceof View; p = ((View) p).getParent()) shown &= ((View) p).getVisibility() == View.VISIBLE;
            if (shown) out.add(x);
        }
    }
}
