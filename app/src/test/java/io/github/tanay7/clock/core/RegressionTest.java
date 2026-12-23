package io.github.tanay7.clock.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.time.Instant;
import java.util.Random;
import java.util.TimeZone;

import org.junit.Test;

/** One test for every bug found in the audit of 2.1, and the formulas against independent sources. */
public class RegressionTest {

    private static final long S = TimeMath.NS_PER_S, MS = TimeMath.NS_PER_MS;
    /** UTC − boot clock in the simulations. */
    private static final long OFF = 1_796_400_000L * S;

    private static long ms(long ns) {
        return Math.floorDiv(ns, MS);
    }

    private static double err(ClockModel m, long el) {
        return m.utcNanos(el, 0) - OFF - el;
    }

    // ------------------------------------------------------------------ clock model

    /** "Forget the sync and drift" brought back offsets from before it. */
    @Test public void resetForgetsOldFixes() {
        ClockModel m = new ClockModel();
        for (int i = 0; i < 10; i++) m.addFix(ms(OFF + (100 + i) * S) + 5000, (100 + i) * S, 1e6); // 5 s wrong
        m.reset();
        assertFalse(m.synced());
        m.addFix(ms(OFF + 200 * S), 200 * S, 1e6);
        assertEquals(0, err(m, 200 * S), 1e6);
    }

    /** A damaged saved sync was refused but half applied; NaN was accepted. */
    @Test public void damagedSyncIsRefusedWhole() {
        String good = "1796400000000000000,50,1000.0,1.0E-6,true";
        for (String bad : new String[]{"", ",", "x", "123,50,abc,0,false", "123,50", "1,1,NaN,0.0,true", "1,1,1.0,NaN,true",
                "1,1,-5.0,0.0,true", "1,1,Infinity,0.0,true", "1,-1,1.0,0.0,true", "1,1,1.0,0.1,true", "1,1,1.0,0.0"}) {
            ClockModel m = new ClockModel();
            assertFalse(bad, m.restore(bad, 100 * S));
            assertFalse(bad, m.synced());
            assertEquals(bad, 7, m.utcNanos(3, 4));
        }
        ClockModel m = new ClockModel();
        assertTrue(m.restore(good, 100 * S));
        assertEquals(good, m.save());
    }

    /** After six seconds without raw readings, one fix 30 ms late replaced a clock good to microseconds. */
    @Test public void fixDoesNotReplaceBetterHoldover() {
        ClockModel m = new ClockModel();
        Random r = new Random(3);
        for (int t = 0; t < 300; t++) m.addRaw(OFF + (100 + t) * S + Math.round(r.nextGaussian() * 20_000), (100 + t) * S, 20_000, 18);
        m.addFix(ms(OFF + 406 * S) - 30, 406 * S, 0);
        assertTrue("error " + err(m, 406 * S), Math.abs(err(m, 406 * S)) < 40_000);
        // but a fix that shows the holdover wrong does
        m.addFix(ms(OFF + 407 * S) + 200, 407 * S, 1e6);
        assertEquals(200e6, err(m, 407 * S), 1e6);
        assertEquals(ClockModel.SRC_GNSS_FIX, m.source(407 * S));
    }

    /**
     * The uncertainty shown must be honest whatever the receiver claims. A receiver claiming 14 ns with
     * 20 µs of real noise was off by a millisecond with ± 6 µs shown.
     */
    @Test public void uncertaintyIsHonest() {
        double[][] cases = { // claimed sd, real sd, constant error (ns)
                {14, 20_000, 0}, {14, 1_000_000, 0}, {1000, 20_000, 0}, {20_000, 20_000, 0}, {46_000, 46_000, 0},
                {500_000, 500_000, 0}, {46_000, 2_000, 40_000}, {46_000, 0, 46_000}, {14, 14, 0}};
        for (double[] c : cases) {
            int bad = 0, n = 0;
            double se = 0, shown = 0;
            for (int seed = 0; seed < 40; seed++) {
                ClockModel m = new ClockModel();
                Random r = new Random(seed);
                double rate = (r.nextDouble() - 0.5) * 30_000, phase = 0; // up to ±15 ppm, wandering
                for (int t = 0; t < 400; t++) {
                    long el = (100 + t) * S;
                    if (t > 0) phase += rate += r.nextGaussian() * 2;
                    m.addRaw(OFF + el + Math.round(phase + c[2] + r.nextGaussian() * c[1]), el, c[0], 18);
                    if (t < 60) continue;
                    double e = Math.abs(err(m, el) - phase);
                    if (e > 3 * m.uncertaintyNs(el)) bad++;
                    se += e * e;
                    shown += m.uncertaintyNs(el);
                    n++;
                }
            }
            String what = "claimed " + c[0] + " real " + c[1] + ": rms error " + Math.round(Math.sqrt(se / n)) + " ns, shown ± " + Math.round(shown / n);
            if (System.getenv("VERBOSE") != null) System.out.println(what + ", " + bad + " of " + n + " beyond 3×");
            assertTrue(what + ", " + bad + " of " + n + " beyond 3×", bad <= n / 200);
            assertTrue(what, shown / n < Math.max(40, 1.5 * Math.max(c[0], c[1])));
            if (c[1] >= 20_000) assertTrue(what, Math.sqrt(se / n) < c[1] / 2); // averaging helps
        }
    }

    /** One glitch among the first readings sent the rate, and the time, running away. */
    @Test public void earlyGlitch() {
        for (int at = 1; at < 12; at++) {
            for (long jump : new long[]{5 * MS, -5 * MS, 700 * MS, 300_000}) {
                ClockModel m = new ClockModel();
                for (int t = 0; t < 40; t++) {
                    long el = (100 + t) * S;
                    m.addRaw(OFF + el + (t == at ? jump : 0), el, 1000, 18);
                    if (t != at || t > 1) assertEquals("glitch at " + at + ", reading " + t, 0, err(m, el), 5_000);
                }
            }
        }
    }

    /** Repeated and out-of-order readings change nothing. */
    @Test public void staleReadings() {
        ClockModel m = new ClockModel();
        for (int t = 0; t < 20; t++) m.addRaw(OFF + (100 + t) * S, (100 + t) * S, 1000, 18);
        String before = m.save();
        m.addRaw(OFF + 119 * S + 500, 119 * S, 1000, 18);
        m.addRaw(OFF + 90 * S + 500, 90 * S, 1000, 18);
        assertEquals(before, m.save());
        m = new ClockModel();
        m.addFix(ms(OFF + 100 * S), 100 * S, 1e6);
        before = m.save();
        m.addFix(ms(OFF + 100 * S) + 300, 100 * S, 1e6);
        m.addFix(ms(OFF + 90 * S) + 300, 90 * S, 1e6);
        assertEquals(before, m.save());
    }

    /** First fixes a second ahead (leap seconds not known yet) held the clock wrong for a minute. */
    @Test public void receiverCorrectsItsTime() {
        for (int wrong : new int[]{1000, -1000, 17_000}) {
            ClockModel m = new ClockModel();
            for (int t = 0; t < 10; t++) m.addFix(ms(OFF + (100 + t) * S) + (t < 4 ? wrong : 0), (100 + t) * S, 1e6);
            assertEquals(0, err(m, 109 * S), 1e6);
        }
        // one wild fix alone is ignored
        ClockModel m = new ClockModel();
        for (int t = 0; t < 10; t++) m.addFix(ms(OFF + (100 + t) * S) + (t == 5 ? 90_000 : 0), (100 + t) * S, 1e6);
        assertEquals(0, err(m, 109 * S), 1e6);
    }

    /** A wrong last fix, kept by Android, replaced the app's own saved sync when it started. */
    @Test public void wrongLastFixDoesNotReplaceTheSavedSync() {
        ClockModel m = new ClockModel();
        assertTrue(m.restore(OFF + ",100000000000,5000000.0,0.0,false", 200 * S));
        assertFalse(m.seed(ms(OFF + 190 * S) + 8_000_000, 190 * S, 1e6, 200 * S));
        assertEquals(0, err(m, 200 * S), 1);
        assertTrue("a good one is used", m.seed(ms(OFF + 190 * S) + 3, 190 * S, 1e6, 200 * S));
        assertEquals(3e6, err(m, 190 * S), 1e6);
        // nor does one wrong first fix; if the kept sync is the wrong one, the third fix corrects it
        m.addFix(ms(OFF + 201 * S) + 2_700_000, 201 * S, 1e6);
        assertEquals(3e6, err(m, 201 * S), 1e6);
        m = new ClockModel();
        assertTrue(m.seed(ms(OFF + 190 * S) + 8_000_000, 190 * S, 1e6, 200 * S));
        for (int t = 201; t <= 203; t++) m.addFix(ms(OFF + t * S), t * S, 1e6);
        assertEquals(0, err(m, 203 * S), 1e6);
    }

    /** Fixes on whole seconds are exact: adding half a millisecond to them was a bias. */
    @Test public void fixesOnExactEpochsAreNotShifted() {
        ClockModel m = new ClockModel();
        for (int t = 0; t < 70; t++) m.addFix(ms(OFF + (100 + t) * S), (100 + t) * S, 1e6);
        assertEquals(0, err(m, 169 * S), 1);
        m = new ClockModel();
        m.addFix(ms(OFF + 100 * S + 123_700_000), 100 * S + 123_700_000, 1e6); // truncated
        assertEquals(0, err(m, 100 * S + 123_700_000), 500_000);
    }

    /** A fix whose stamp comes without an uncertainty was shown as ± 1 ms however late the fixes came. */
    @Test public void unstampedFixesAreLessCertain() {
        ClockModel m = new ClockModel();
        Random r = new Random(1);
        for (int t = 0; t < 60; t++) m.addFix(ms(OFF + (100 + t) * S), (100 + t) * S + Math.round(r.nextDouble() * 80e6), 0);
        double unc = m.uncertaintyNs(160 * S);
        assertTrue("± " + unc, unc > 20e6 && Math.abs(err(m, 160 * S)) < unc);
    }

    /** Drift is only used in place of the raw clock's when it is really known better. */
    @Test public void driftFromFixesDoesNotSpoilRawDrift() {
        ClockModel m = new ClockModel();
        Random r = new Random(9);
        long el = 0;
        for (int t = 0; t < 600; t++) {
            el = (100 + t) * S;
            m.addRaw(OFF + el + 5000L * t + Math.round(r.nextGaussian() * 10_000), el, 10_000, 18);
        }
        assertEquals(5, m.driftPpm(), 0.05);
        for (int t = 600; t < 3000; t++) {
            el = (100 + t) * S;
            m.addFix(ms(OFF + el + 5000L * t), el + Math.round(r.nextDouble() * 20e6), 5e6);
            assertEquals(5, m.driftPpm(), 0.5);
        }
        assertTrue(Math.abs(err(m, el) - 5000L * 2999) < m.uncertaintyNs(el));
    }

    // ------------------------------------------------------------------ leap seconds

    @Test public void rawTimeAWholeSecondOffIsNeverUsed() {
        long unix = OFF + 123_456_789L, gps = unix - TimeMath.GPS_EPOCH_UNIX_S * S + 18 * S;
        for (long late = 0; late < 900; late += 50) { // the fix is stamped up to 0.9 s late
            long fix = unix - late * MS;
            assertEquals(18, TimeMath.agreeingLeap(gps, 18, fix));
            assertEquals(18, TimeMath.agreeingLeap(gps, -1, fix));
            assertEquals("a wrong receiver value falls back to the table", 18, TimeMath.agreeingLeap(gps, 17, fix));
            assertEquals(18, TimeMath.agreeingLeap(gps, 19, fix));
            assertEquals(18, TimeMath.agreeingLeap(gps, 0, fix));
            assertEquals("GPS time itself a second off", -1, TimeMath.agreeingLeap(gps + S, 18, fix));
            assertEquals(-1, TimeMath.agreeingLeap(gps - S, 18, fix));
        }
        // a leap second after the table's last: the receiver knows it
        assertEquals(19, TimeMath.agreeingLeap(gps + S, 19, unix));
    }

    /** The table, and GPS to UTC around every leap second, against the IERS dates. */
    @Test public void leapTable() {
        String[] dates = {"1972-01-01", "1972-07-01", "1973-01-01", "1974-01-01", "1975-01-01", "1976-01-01", "1977-01-01", "1978-01-01",
                "1979-01-01", "1980-01-01", "1981-07-01", "1982-07-01", "1983-07-01", "1985-07-01", "1988-01-01", "1990-01-01", "1991-01-01",
                "1992-07-01", "1993-07-01", "1994-07-01", "1996-01-01", "1997-07-01", "1999-01-01", "2006-01-01", "2009-01-01", "2012-07-01",
                "2015-07-01", "2017-01-01"};
        assertEquals(dates.length, TimeMath.LEAP_AT.length);
        assertEquals(dates.length, TimeMath.TAI_UTC.length);
        for (int i = 0; i < dates.length; i++) {
            long t = Instant.parse(dates[i] + "T00:00:00Z").getEpochSecond();
            assertEquals(dates[i], t, TimeMath.LEAP_AT[i]);
            assertEquals(10 + i, TimeMath.taiMinusUtc(t));
            if (t <= TimeMath.GPS_EPOCH_UNIX_S) continue;
            for (long d : new long[]{-2 * S, -1, 0, 1, 2 * S}) {
                long unix = t * S + d, gps = unix - TimeMath.GPS_EPOCH_UNIX_S * S + (10 + i - (d < 0 ? 1 : 0) - 19) * S;
                assertEquals(dates[i] + " " + d, unix, TimeMath.unixNanosFromGps(gps, -1));
            }
        }
        assertEquals(Instant.parse("2027-06-28T00:00:00Z").getEpochSecond(), TimeMath.LEAP_TABLE_EXPIRES);
        assertEquals(Instant.parse("1980-01-06T00:00:00Z").getEpochSecond(), TimeMath.GPS_EPOCH_UNIX_S);
    }

    // ------------------------------------------------------------------ zones

    /** 28 zone ids ("EST", "HST", "IST"…) crashed; every id must work and match java.util.TimeZone. */
    @Test public void everyZoneId() {
        long[] when = new long[60];
        for (int i = 0; i < when.length; i++) when[i] = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli() + i * 13L * TimeMath.MS_PER_DAY + i * 3_700_000L;
        for (String id : TimeZone.getAvailableIDs()) {
            TimeZone z = TimeZone.getTimeZone(id);
            for (long t : when) {
                DstInfo d = new DstInfo(id, t);
                assertEquals(id + " " + t, z.getOffset(t), d.offsetMs);
                assertEquals(id, d.offsetMs, d.standardMs + d.savingMs);
                assertTrue(d.covers(id, t));
                if (d.nextMs != null) {
                    assertEquals(id, d.nextBeforeMs, d.offsetMs);
                    assertEquals(id, z.getOffset(d.nextMs - 1), d.nextBeforeMs);
                    assertEquals(id, z.getOffset(d.nextMs), d.nextAfterMs);
                    assertFalse(d.covers(id, d.nextMs));
                    DstInfo after = new DstInfo(id, d.nextMs);
                    assertEquals(id, d.nextMs, after.prevMs);
                    assertEquals(id, d.nextInDst, after.inDst);
                    assertTrue(after.covers(id, d.nextMs));
                    assertFalse(after.covers(id, d.nextMs - 1));
                }
            }
        }
        assertFalse(new DstInfo("Asia/Kolkata", OFF / MS).covers("Asia/Dubai", OFF / MS));
    }

    /** A zone about to change its standard offset is not one that uses daylight saving. */
    @Test public void standardOffsetChangeIsNotDst() {
        // Kazakhstan moved Almaty from +06 to +05 on 1 March 2024; it has no daylight saving
        DstInfo d = new DstInfo("Asia/Almaty", Instant.parse("2024-02-01T00:00:00Z").toEpochMilli());
        assertNotNull(d.nextMs);
        assertFalse(d.inDst);
        assertFalse(d.observesDst());
        assertTrue(new DstInfo("Europe/Dublin", Instant.parse("2026-12-01T00:00:00Z").toEpochMilli()).observesDst());
    }

    @Test public void notAPosition() throws Exception {
        File f = new File("src/main/assets/tzgrid.bin");
        ZoneFinder z;
        try (InputStream in = new FileInputStream(f.exists() ? f : new File("app/" + f))) {
            z = new ZoneFinder(in);
        }
        assertNull(z.find(Double.NaN, 0));
        assertNull(z.find(0, Double.NaN));
        assertNull(z.find(Double.POSITIVE_INFINITY, 0));
        assertNull(z.find(91, 0));
        for (double[] p : new double[][]{{90, 180}, {-90, -180}, {90, -180}, {-90, 180}, {0, 360}, {0, 0}}) assertNotNull(z.find(p[0], p[1]));
        assertEquals(z.find(0, 180).zone, z.find(0, -180).zone); // the date line
        // the remembered cell never answers for another
        for (int i = 0; i < 3; i++) {
            assertEquals("Asia/Kolkata", z.find(19.07, 72.88).zone);
            assertEquals("Asia/Kolkata", z.find(19.07, 72.88).zone);
            assertEquals("Europe/Dublin", z.find(53.35, -6.26).zone);
        }
        // every cell of a coarse sweep of the world has a zone this device knows
        java.util.Set<String> ids = new java.util.HashSet<>(java.util.Arrays.asList(TimeZone.getAvailableIDs()));
        for (double la = -89.5; la < 90; la += 3) {
            for (double lo = -179.5; lo < 180; lo += 3) {
                ZoneFinder.Result r = z.find(la, lo);
                assertNotNull(la + "," + lo, r);
                assertTrue(r.zone, ids.contains(r.zone));
            }
        }
    }

    // ------------------------------------------------------------------ formatting and formulas

    /** Rounding showed "1000 ns", "1000.0 µs", "1000.0 ms". */
    @Test public void durationsNeverShowAThousand() {
        assertEquals("999 ns", TimeMath.duration(999.4));
        assertEquals("1.00 µs", TimeMath.duration(999.6));
        assertEquals("999.9 µs", TimeMath.duration(999_940));
        assertEquals("1.00 ms", TimeMath.duration(999_960));
        assertEquals("1.00 s", TimeMath.duration(999_960_000.0));
        assertEquals("10.0 µs", TimeMath.duration(9_996));
        assertEquals("2.0 min", TimeMath.duration(119.999e9));
        assertEquals("2.0 h", TimeMath.duration(7_199e9));
        assertEquals("-1.00 ms", TimeMath.duration(-999_960));
        Random r = new Random(2);
        for (int i = 0; i < 200_000; i++) {
            double ns = Math.exp(r.nextDouble() * Math.log(3600e9 * 900));
            String[] p = TimeMath.duration(ns).split(" ");
            double v = Double.parseDouble(p[0]);
            double unit = p[1].equals("ns") ? 1 : p[1].equals("µs") ? 1e3 : p[1].equals("ms") ? 1e6 : p[1].equals("s") ? 1e9 : p[1].equals("min") ? 60e9 : 3600e9;
            assertTrue(ns + " → " + v + " " + p[1], v < 1000 && Math.abs(v * unit - ns) <= unit * 0.5 && Math.abs(v * unit - ns) <= Math.max(0.5, 0.05 * ns));
        }
    }

    @Test public void numbersAgainstTheJdk() {
        StringBuilder b = new StringBuilder();
        for (int w = 1; w < 6; w++) {
            for (long v : new long[]{0, 1, 9, 10, 11, 99, 100, 101, 999, 1000, 9999, 12_345, 99_999, 123_456, -5, -42}) {
                b.setLength(0);
                TimeMath.pad(b, v, w);
                assertEquals((v < 0 ? "-" : "") + String.format("%0" + w + "d", Math.abs(v)), b.toString());
            }
        }
        for (long s = 0; s < 86_400; s++) {
            java.time.LocalTime t = java.time.LocalTime.ofSecondOfDay(s);
            b.setLength(0);
            TimeMath.hms(b, s * 1000 + 999, true);
            assertEquals(String.format("%02d:%02d:%02d", t.getHour(), t.getMinute(), t.getSecond()), b.toString());
            b.setLength(0);
            TimeMath.hms(b, s * 1000, false);
            assertEquals((t.getHour() + 11) % 12 + 1, Integer.parseInt(b.substring(0, 2)));
        }
        Random r = new Random(4);
        for (int i = 0; i < 50_000; i++) {
            int secs = r.nextInt(2 * 64_800) - 64_800;
            String z = java.time.ZoneOffset.ofTotalSeconds(secs).getId();
            assertEquals(z.equals("Z") ? "+00:00" : z, TimeMath.offset(secs * 1000L));
            double v = (r.nextDouble() - 0.5) * 1e6;
            int d = r.nextInt(7);
            assertEquals(v, Double.parseDouble(TimeMath.fixed(v, d)), 0.5001 * Math.pow(10, -d));
        }
        assertEquals("0.00", TimeMath.fixed(-0.001, 2));
        assertEquals("23:59:59.9", TimeMath.hours(23.99999999));
        assertEquals("00:00:00.0", TimeMath.hours(TimeMath.wrap24(-24)));
    }

    /** Sidereal time against the IAU 1982 formula (Meeus, Astronomical Algorithms, 12.4). */
    @Test public void siderealTimeAgainstIau1982() {
        for (int y = 1980; y <= 2100; y += 3) {
            long t = Instant.parse(y + "-04-10T19:21:00Z").toEpochMilli();
            double jd = TimeMath.jd(t), c = (jd - 2451545.0) / 36525;
            double deg = 280.46061837 + 360.98564736629 * (jd - 2451545.0) + 0.000387933 * c * c - c * c * c / 38_710_000;
            double h = ((deg / 15) % 24 + 24) % 24, d = Math.abs(h - TimeMath.gmstHours(t));
            assertEquals("" + y, 0, Math.min(d, 24 - d) * 3600, 0.11);
        }
        // Meeus example 12.b: 10 April 1987, 19:21 UT = 8h 34m 57.0896s
        assertEquals("08:34:57.0", TimeMath.hours(TimeMath.gmstHours(Instant.parse("1987-04-10T19:21:00Z").toEpochMilli())));
        assertEquals(2446896.30625, TimeMath.jd(Instant.parse("1987-04-10T19:21:00Z").toEpochMilli()), 1e-8);
        assertNotEquals(TimeMath.lmstHours(0, 0), TimeMath.lmstHours(0, 1), 1e-6);
        for (int lon = -180; lon <= 180; lon += 15) {
            long day = TimeMath.MS_PER_DAY;
            assertEquals(Math.floorMod(12 * 3_600_000L + lon / 15 * 3_600_000L, day), TimeMath.meanSolarMsOfDay(12 * 3_600_000L, lon));
        }
    }

    /** A tiny negative angle showed as "24:00:00.0". */
    @Test public void siderealTimeStaysBelow24() {
        for (double h : new double[]{-1e-17, -24 - 1e-17, -1e-300, 24, 48, -0.0, 23.999999999999996}) {
            double w = TimeMath.wrap24(h);
            assertTrue(h + " → " + w, w >= 0 && w < 24);
            assertTrue(TimeMath.hours(w), TimeMath.hours(w).compareTo("24") < 0);
        }
    }
}
