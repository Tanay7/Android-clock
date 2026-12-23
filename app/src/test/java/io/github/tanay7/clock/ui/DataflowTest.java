package io.github.tanay7.clock.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.location.GnssCapabilities;
import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.location.GnssClock;
import android.location.Location;
import android.location.LocationManager;
import android.provider.Settings;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import java.util.Locale;
import java.util.ArrayList;
import java.util.TimeZone;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import io.github.tanay7.clock.core.ClockModel;
import io.github.tanay7.clock.core.DstInfo;
import io.github.tanay7.clock.core.TimeMath;
import io.github.tanay7.clock.gnss.GnssEngine;

/** From the receiver's events, through Android's LocationManager, to what is on the screen. */
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
public class DataflowTest extends Phone {

    @Test
    public void satellitesToDigits() {
        allowLocation();
        MainActivity a = open();
        assertTrue(screen(a), screen(a).contains("not synced"));
        assertEquals("the phone's clock until then", 37 * MS, errorNs(a), 1000);
        fix(0);
        run(20);
        run(20); // the simulated Android 16 draws one frame per step
        assertTrue("shown at once, not at the next second", screen(a).contains("Accurate to ±"));
        sky();
        assertTrue("one fix is enough", a.model.synced());
        assertTrue(Math.abs(errorNs(a)) < 2 * MS);
        sky(60);
        assertEquals(ClockModel.SRC_GNSS_RAW, a.src);
        assertEquals("UTC", a.home.getID());
        String s = screen(a);
        assertTrue(s, s.contains("GPS raw clock · ±") && s.contains("14 of 22 satellites") && s.contains("UTC · Coordinated Universal Time"));
        for (int i = 0; i < 40; i++) {
            run(77);
            assertEquals(0, errorNs(a), 40_000);
            assertTrue(Math.abs(errorNs(a)) < 3 * a.unc);
        }
        assertEquals("America/Los_Angeles", a.gpsZone.zone);
        a.show(1);
        sky(2);
        s = screen(a);
        for (String t : new String[]{"37.0 ms fast", "18 s, from the receiver", "in use · ±20.0 µs each", "34.052200° N", "118.243700° W",
                "America/Los_Angeles", "week 2447", "89.0 m", "± 3.8 m"}) assertTrue(t + " in " + s, s.contains(t));
    }

    /** The cards showed each new second up to a tenth of a second after the large clock. */
    @Test
    public void cardsChangeWithTheDigits() {
        allowLocation();
        MainActivity a = open();
        sky(5);
        int changes = 0;
        String last = "";
        for (int i = 0; i < 300; i++) {
            run(17);
            String card = a.clockPage().cards[0][1].getText().toString();
            long kolkata = a.utcMs + 19_800_000L;
            StringBuilder b = new StringBuilder();
            TimeMath.hms(b, Math.floorMod(kolkata, 86_400_000L), false);
            assertEquals(b.toString(), card.substring(0, 8));
            if (!card.equals(last)) changes++;
            last = card;
        }
        assertTrue("" + changes, changes >= 5);
    }

    @Test
    public void badReceiverDataIsIgnored() {
        allowLocation();
        MainActivity a = open();
        sky(40);
        Location mock = location(3_600_000);
        mock.setMock(true);
        Location old = location(-1024L * 7 * 86_400_000); // a week number rollover
        Location future = location(5000);
        future.setElapsedRealtimeNanos(elapsed() + 3600 * S);
        for (int i = 0; i < 5; i++) {
            for (Location l : new Location[]{mock, old, future}) {
                l.setElapsedRealtimeNanos(l.getElapsedRealtimeNanos() + S);
                lm.simulateLocation(l);
            }
            rawClock(S, 18);                       // a second off
            rawClock(0, 17);                       // a wrong leap second: the table is used
            send(new GnssClock());                 // nothing set
            GnssClock c = new GnssClock();
            c.setTimeNanos(5);
            c.setFullBiasNanos(Long.MIN_VALUE);
            c.setBiasNanos(Double.NaN);
            c.setElapsedRealtimeNanos(elapsed());
            c.setElapsedRealtimeUncertaintyNanos(Double.NaN);
            send(c);
            run(1000);
            assertEquals(0, errorNs(a), 60_000);
        }
    }

    /** Raw readings stop (indoors, say): microseconds are kept, and "in use" is no longer claimed. */
    @Test
    public void holdover() {
        allowLocation();
        MainActivity a = open();
        sky(120);
        raw = false;
        sky(60);
        assertEquals(0, errorNs(a), 200_000);
        assertEquals(ClockModel.SRC_RESTORED, a.src);
        assertTrue(a.unc < MS);
        send(new GnssClock());
        a.show(1);
        run(1100);
        assertFalse(screen(a), screen(a).contains("in use"));
        assertTrue(screen(a), screen(a).contains("no GPS time yet"));
    }

    @Test
    public void locationSwitchedOffAndOn() {
        allowLocation();
        MainActivity a = open();
        sky(30);
        lm.setProviderEnabled(LocationManager.GPS_PROVIDER, false);
        run(1100);
        assertTrue(screen(a), screen(a).contains("Location is off") && screen(a).contains("0 of 0 satellites"));
        assertEquals("the time is kept", 0, errorNs(a), MS);
        a.fixSource();
        assertEquals(Settings.ACTION_LOCATION_SOURCE_SETTINGS, shadowOf(app).getNextStartedActivity().getAction());
        lm.setProviderEnabled(LocationManager.GPS_PROVIDER, true);
        sky(3);
        assertFalse(screen(a), screen(a).contains("Location is off"));
        assertEquals(ClockModel.SRC_GNSS_RAW, a.src);
    }

    /** The sync survives the app being closed, but not a restart of the phone. */
    @Test
    public void closedAndOpenedAgain() {
        allowLocation();
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, 7);
        MainActivity a = open();
        sky(120);
        ctl.close();
        assertFalse(GnssEngine.get(app).running);
        GnssEngine.reset(); // the process is gone
        run(600_000);
        a = open();
        assertTrue(new Prefs(app).sync() + " boot " + new Prefs(app).syncBoot(), a.model.synced());
        assertEquals(0, errorNs(a), 700_000);
        assertTrue(errorNs(a) + " ± " + a.unc, Math.abs(errorNs(a)) < a.unc);
        ctl.close();
        GnssEngine.reset();
        // after a restart the boot clock starts again, so the old sync would be wrong (here by an hour)
        new Prefs(app).put("sync", (trueOffset + 3600 * S) + "," + elapsed() + ",1000.0,0.0,true");
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, 8);
        a = open();
        assertTrue(Math.abs(errorNs(a)) < 100 * MS);
    }

    /** A second refusal is final for Android: the button then did nothing. It opens the app's settings now. */
    @Test
    public void permissionRefusedForGood() {
        MainActivity a = open();
        assertNotNull(shadowOf(a).getLastRequestedPermission());
        assertTrue(screen(a), screen(a).contains("Allow precise location"));
        a.onRequestPermissionsResult(1, new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, new int[]{-1});
        assertTrue(new Prefs(app).asked());
        a.fixSource();
        Intent i = shadowOf(app).getNextStartedActivity();
        while (i != null && !Settings.ACTION_APPLICATION_DETAILS_SETTINGS.equals(i.getAction())) i = shadowOf(app).getNextStartedActivity();
        assertNotNull(i);
        assertEquals("package:io.github.tanay7.clock", i.getData().toString());
        // allowed there: it works on return
        ctl.pause().stop();
        allowLocation();
        ctl.start().resume();
        sky(3);
        assertTrue(a.model.synced());
        assertFalse(screen(a), screen(a).contains("Allow precise"));
    }

    /** It is asked for once, not on every start. */
    @Test
    public void askedOnce() {
        new Prefs(app).put("asked", true);
        MainActivity a = open();
        assertNull(shadowOf(a).getLastRequestedPermission());
    }

    /** Everything versions 1.0 and 2.0 can have stored, and damaged values: it opens, on UTC. */
    @Test
    public void updateFromOlderVersions() {
        allowLocation();
        Object[][] sets = {
                {"theme", 10, "accent", 18, "font", 1, "h24", true, "millis", false, "keepOn", false, "lead", false, "zoneMode", 1, "zoneId", "Asia/Tokyo",
                        "gpsZone", "Asia/Kolkata", "world", "UTC,America/New_York", "sync", "1796400000000000000,50,1000.0,1.0E-6,true", "syncBoot", 3},
                {"zoneMode", 2, "zoneId", "Asia/Kolkata", "zone0", "UTC", "zone1", "Asia/Tokyo", "zone2", "EST", "zone3", "Asia/Calcutta", "tab", 1, "maxHz", false},
                {"theme", 999, "accent", -4, "font", 77, "topMode", 9, "tab", 12, "zone0", "Not/AZone", "zone1", "", "gpsZone", "x", "sync", "1,2,3", "syncBoot", 0},
                {"topMode", 3, "topZone", "Not/AZone"}, {"topMode", 2, "gpsZone", ""}};
        for (Object[] set : sets) {
            SharedPreferences.Editor e = new Prefs(app).sp.edit().clear();
            for (int i = 0; i < set.length; i += 2) {
                if (set[i + 1] instanceof Integer) e.putInt((String) set[i], (Integer) set[i + 1]);
                else if (set[i + 1] instanceof Boolean) e.putBoolean((String) set[i], (Boolean) set[i + 1]);
                else e.putString((String) set[i], (String) set[i + 1]);
            }
            e.commit();
            MainActivity a = open();
            sky(2);
            a.show(0);
            run(1100);
            if (new Prefs(app).topMode() != Prefs.TOP_GPS) assertEquals("UTC", a.home.getID());
            for (TextView[] card : a.clockPage().cards) for (TextView t : card) assertTrue(t.getText().length() > 0);
            assertFalse(screen(a).contains("Not/AZone"));
            ctl.close();
            ctl = null;
            GnssEngine.reset();
        }
    }

    /** The phone moves to another zone while the app is open. */
    @Test
    public void phoneChangesItsZone() {
        allowLocation();
        new Prefs(app).put("topMode", Prefs.TOP_DEVICE);
        MainActivity a = open();
        assertTrue(screen(a), screen(a).contains("Los Angeles · PST · UTC-08:00"));
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"));
        run(1100);
        assertTrue(screen(a), screen(a).contains("Kolkata") && screen(a).contains("UTC+05:30"));
    }

    /** Daylight saving ends while the app is on screen: every part changes in the same second. */
    @Test
    public void daylightSavingEndsOnScreen() {
        allowLocation();
        long end = java.time.Instant.parse("2027-11-07T09:00:00Z").toEpochMilli(); // 2:00 PDT → 1:00 PST
        trueOffset = (end - 5000) * MS - elapsed();
        new Prefs(app).put("topMode", Prefs.TOP_DEVICE);
        new Prefs(app).put("zone0", "America/Los_Angeles");
        MainActivity a = open();
        for (int i = 0; i < 100; i++) {
            run(100);
            boolean before = a.utcMs < end;
            assertEquals(before ? "PDT" : "PST", a.dst.abbreviation);
            String card = a.clockPage().cards[0][1].getText().toString();
            assertTrue(card, card.startsWith(before ? "01:59:5" : "01:00:0"));
            assertEquals(before ? "PDT · UTC-07:00 · DST" : "PST · UTC-08:00", a.clockPage().cards[0][2].getText().toString());
            assertTrue(screen(a), screen(a).contains(before ? "Daylight saving on · ends" : "Standard time · starts"));
        }
        assertTrue(a.utcMs > end);
    }

    /** Every zone on the top card, on a zone card and on the Precision page. Some 28 crashed the app. */
    @Test
    public void everyZoneOnScreen() {
        allowLocation();
        MainActivity a = open();
        sky(2);
        Prefs p = new Prefs(app);
        p.put("topMode", Prefs.TOP_FIXED);
        String[] ids = TimeZone.getAvailableIDs();
        for (int i = 0; i < ids.length; i++) {
            p.put("topZone", ids[i]);
            for (int k = 0; k < 4; k++) p.put("zone" + k, ids[(i + 1 + k * 7) % ids.length]);
            a.show(i % 2);
            a.clockPage().loadZones();
            a.resolveHome();
            run(20);
            assertEquals(ids[i], a.home.getID());
            if (i % 2 == 0) {
                for (int k = 0; k < 4; k++) {
                    String id = ids[(i + 1 + k * 7) % ids.length];
                    assertTrue(id, a.clockPage().cards[k][2].getText().toString().contains(TimeMath.offset(TimeZone.getTimeZone(id).getOffset(a.utcMs))));
                    assertEquals(Prefs.city(id), a.clockPage().cards[k][0].getText().toString());
                }
            } else {
                assertTrue(screen(a).contains(ids[i]));
            }
        }
    }

    /** "Etc/GMT+9" is nine hours behind UTC: it was shown as "GMT+9". */
    @Test
    public void zoneNames() {
        String[][] names = {{"Etc/GMT+9", "UTC\u22129"}, {"Etc/GMT-14", "UTC+14"}, {"Etc/UTC", "UTC"}, {"UTC", "UTC"}, {"Etc/GMT", "GMT"},
                {"GMT+05:30", "GMT+05:30"}, {"GMT-03:00", "GMT-03:00"},
                {"America/Argentina/Buenos_Aires", "Buenos Aires"}, {"Asia/Calcutta", "Kolkata"}, {"America/New_York", "New York"}};
        for (String[] n : names) assertEquals(n[1], Prefs.city(n[0]));
    }

    /** Each frame is drawn for the middle of its time on screen. */
    @Test
    public void frameTimes() {
        for (int hz : new int[]{60, 90, 120, 144}) {
            long period = S / hz, now = 5 * S, present = now + 2 * period;
            assertEquals(present + period / 2, MainActivity.shownAt(now, present, period));
        }
        assertEquals("in the past", 5 * S, MainActivity.shownAt(5 * S, 4 * S, 8 * MS));
        assertEquals("far ahead", 5 * S, MainActivity.shownAt(5 * S, 6 * S, 8 * MS));
        assertEquals(5 * S, MainActivity.shownAt(5 * S, Long.MIN_VALUE / 2, 8 * MS));
    }

    /** TalkBack could not read the large clock at all. */
    @Test
    public void digitsCanBeReadOut() {
        allowLocation();
        MainActivity a = open();
        sky(2);
        View big = null;
        for (View v : views(a.clockPage().view)) if (v instanceof BigTime) big = v;
        AccessibilityNodeInfo i = big.createAccessibilityNodeInfo();
        assertEquals("05:41 PM", i.getText().toString());
    }

    private static java.util.List<View> views(View v) {
        java.util.List<View> l = new ArrayList<>();
        l.add(v);
        if (v instanceof android.view.ViewGroup) {
            for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) l.addAll(views(((android.view.ViewGroup) v).getChildAt(i)));
        }
        return l;
    }

    @Test
    public void zoneAbbreviationsDoNotRepeatTheOffset() {
        Locale saved = Locale.getDefault();
        try {
            for (String language : new String[]{"en-US", "en-IN", "fr", "ar", "hi", "fa", "my", "ja"}) {
                Locale.setDefault(Locale.forLanguageTag(language));
                for (String id : TimeZone.getAvailableIDs()) {
                    String s = DstInfo.abbreviation(TimeZone.getTimeZone(id), false);
                    assertFalse(language + " " + id + " " + s, s.chars().anyMatch(Character::isDigit));
                }
            }
        } finally {
            Locale.setDefault(saved);
        }
    }

    /** The note stayed "location off" after location was back, until (or without) the next raw reading. */
    @Test
    public void rawClockNoteFollowsTheReceiver() {
        allowLocation();
        raw = false;
        lm.setGnssCapabilities(new GnssCapabilities.Builder().setHasMeasurements(true).build());
        MainActivity a = open();
        a.show(1);
        sky(2);
        assertTrue(screen(a), screen(a).contains("Raw GNSS clock\nwaiting"));
        lm.setProviderEnabled(LocationManager.GPS_PROVIDER, false);
        run(1100);
        assertTrue(screen(a).contains("Raw GNSS clock\nlocation off"));
        lm.setProviderEnabled(LocationManager.GPS_PROVIDER, true);
        run(1100);
        assertTrue(screen(a), screen(a).contains("Raw GNSS clock\nwaiting"));
        raw = true;
        sky(3);
        assertTrue(screen(a), screen(a).contains("Raw GNSS clock\nin use"));
        run(5000); // the readings stop, with no word from the receiver
        assertTrue(screen(a), screen(a).contains("Raw GNSS clock\nno readings now"));
    }

    /** Android no longer reports it as a status, so a receiver without raw measurements was "waiting" for ever. */
    @Test
    public void receiverWithoutRawMeasurements() {
        allowLocation();
        raw = false;
        lm.setGnssCapabilities(new GnssCapabilities.Builder().setHasMeasurements(false).build());
        MainActivity a = open();
        a.show(1);
        sky(2);
        assertTrue(screen(a), screen(a).contains("Raw GNSS clock\nnot supported by this receiver"));
        assertTrue("fixes are used", a.model.synced());
    }

    /** With the receiver already running for another app no "first fix" is reported: it said "searching…" for ever. */
    @Test
    public void firstFixOfAReceiverAlreadyRunning() {
        allowLocation();
        MainActivity a = open();
        a.show(1);
        run(1100);
        assertTrue(screen(a), screen(a).contains("First fix\nsearching"));
        sky(2);
        assertTrue(screen(a), screen(a).contains("First fix\nalready tracking"));
    }

    /** "From GPS position" shows the phone's zone until the first position, also when that changes. */
    @Test
    public void gpsZoneBeforeTheFirstPosition() {
        new Prefs(app).put("topMode", Prefs.TOP_GPS);
        allowLocation();
        MainActivity a = open();
        assertEquals("America/Los_Angeles", a.home.getID());
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
        run(1100);
        run(20);
        assertEquals("Asia/Tokyo", a.home.getID());
        assertEquals("Asia/Tokyo", a.dst.zoneId);
    }
}
