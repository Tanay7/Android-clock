package io.github.tanay7.clock.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.FileInputStream;
import java.io.InputStream;

import org.junit.Test;

public class CoreTest {

    private static final long S = TimeMath.NS_PER_S;

    @Test public void leapSeconds() {
        assertEquals(10, TimeMath.taiMinusUtc(0));
        assertEquals(19, TimeMath.taiMinusUtc(TimeMath.GPS_EPOCH_UNIX_S));
        assertEquals(0, TimeMath.gpsMinusUtc(TimeMath.GPS_EPOCH_UNIX_S));
        assertEquals(17, TimeMath.gpsMinusUtc(1483228799L)); // 2016-12-31T23:59:59Z
        assertEquals(18, TimeMath.gpsMinusUtc(1483228800L)); // 2017-01-01
        assertEquals(37, TimeMath.taiMinusUtc(1_800_000_000L));
    }

    @Test public void gpsRoundTrip() {
        long unix = 1_796_400_000_123_456_789L; // 2026-12-04
        long gps = TimeMath.gpsNanosFromUnix(unix);
        assertEquals(unix - TimeMath.GPS_EPOCH_UNIX_S * S + 18 * S, gps);
        assertEquals(unix, TimeMath.unixNanosFromGps(gps, -1));
        assertEquals(unix, TimeMath.unixNanosFromGps(gps, 18));
        assertEquals(TimeMath.GPS_EPOCH_UNIX_S * S, TimeMath.unixNanosFromGps(0, -1));
    }

    @Test public void julianAndSidereal() {
        assertEquals(2451545.0, TimeMath.jd(946_728_000_000L), 1e-9); // J2000.0
        assertEquals(51544.5, TimeMath.mjd(946_728_000_000L), 1e-9);
        // GMST at J2000.0 is 18h 41m 50.548s
        assertEquals(18 + 41 / 60.0 + 50.548 / 3600.0, TimeMath.gmstHours(946_728_000_000L), 1e-6);
        assertEquals("18:41:50.5", TimeMath.hours(TimeMath.gmstHours(946_728_000_000L)));
        // Longitude 90° E adds 6 sidereal hours
        assertEquals(0.697374558, TimeMath.lmstHours(946_728_000_000L, 90), 1e-6);
        assertEquals(6 * 3_600_000L, TimeMath.meanSolarMsOfDay(0, 90));
    }

    @Test public void calendar() {
        int[] c = new int[3];
        TimeMath.civil(0, c);
        assertEquals("1970-1-1", c[0] + "-" + c[1] + "-" + c[2]);
        long d = TimeMath.days(2026, 12, 4);
        TimeMath.civil(d, c);
        assertEquals("2026-12-4", c[0] + "-" + c[1] + "-" + c[2]);
        assertEquals(java.time.LocalDate.of(2026, 12, 4).toEpochDay(), d);
        assertEquals(5, TimeMath.isoDow(d)); // Friday
        assertEquals(338, TimeMath.dayOfYear(d));
        for (long day = -800_000; day < 800_000; day += 97) { // against java.time
            java.time.LocalDate ld = java.time.LocalDate.ofEpochDay(day);
            TimeMath.civil(day, c);
            assertEquals(ld.getYear(), c[0]);
            assertEquals(ld.getMonthValue(), c[1]);
            assertEquals(ld.getDayOfMonth(), c[2]);
            assertEquals(day, TimeMath.days(c[0], c[1], c[2]));
            assertEquals(ld.getDayOfWeek().getValue(), TimeMath.isoDow(day));
            TimeMath.isoWeek(day, c);
            assertEquals(ld.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR), c[0]);
            assertEquals(ld.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR), c[1]);
        }
    }

    @Test public void formatting() {
        StringBuilder b = new StringBuilder();
        TimeMath.hms(b, 13 * 3_600_000L + 5 * 60_000 + 9_999, true);
        assertEquals("13:05:09", b.toString());
        b.setLength(0);
        TimeMath.hms(b, 9_000, false);
        assertEquals("12:00:09", b.toString());
        assertEquals("+05:30", TimeMath.offset(19_800_000));
        assertEquals("-03:30", TimeMath.offset(-12_600_000));
        assertEquals("+00:00", TimeMath.offset(0));
        assertEquals("420 ns", TimeMath.duration(420));
        assertEquals("3.20 µs", TimeMath.duration(3_200));
        assertEquals("12.4 ms", TimeMath.duration(12_400_000));
        assertEquals("-0.25", TimeMath.fixed(-0.25, 2));
    }

    @Test public void dst() {
        // New York, 2026: EDT from 8 March 07:00 UTC to 1 November 06:00 UTC
        long july = java.time.Instant.parse("2026-07-01T12:00:00Z").toEpochMilli();
        DstInfo i = new DstInfo("America/New_York", july);
        assertTrue(i.inDst);
        assertEquals(-4 * 3_600_000L, i.offsetMs);
        assertEquals(-5 * 3_600_000L, i.standardMs);
        assertEquals(3_600_000L, i.savingMs);
        assertEquals(java.time.Instant.parse("2026-11-01T06:00:00Z").toEpochMilli(), (long) i.nextMs);
        assertEquals(java.time.Instant.parse("2026-03-08T07:00:00Z").toEpochMilli(), (long) i.prevMs);
        assertEquals("EDT", i.abbreviation);
        assertTrue(i.observesDst());
        DstInfo k = new DstInfo("Asia/Kolkata", july);
        assertFalse(k.inDst);
        assertFalse(k.observesDst());
        assertEquals(19_800_000L, k.offsetMs);
        // Southern hemisphere: Sydney is on daylight time in January
        assertTrue(new DstInfo("Australia/Sydney", java.time.Instant.parse("2027-01-15T00:00:00Z").toEpochMilli()).inDst);
    }

    @Test public void zoneFinder() throws Exception {
        ZoneFinder f;
        try (InputStream in = new FileInputStream(new java.io.File("src/main/assets/tzgrid.bin").exists() ? "src/main/assets/tzgrid.bin" : "app/src/main/assets/tzgrid.bin")) {
            f = new ZoneFinder(in);
        }
        assertTrue(f.zoneCount() > 400);
        assertEquals("Europe/Paris", f.find(48.86, 2.35).zone);
        assertEquals("Asia/Kolkata", f.find(19.07, 72.88).zone);         // Mumbai
        assertEquals("America/New_York", f.find(40.71, -74.0).zone);
        assertEquals("America/Phoenix", f.find(33.45, -112.07).zone);
        assertEquals("America/Denver", f.find(39.74, -104.99).zone);
        assertEquals("America/Indiana/Indianapolis", f.find(39.77, -86.16).zone);
        assertEquals("Asia/Tokyo", f.find(35.0, 135.7).zone);            // Kyoto
        assertEquals("Australia/Adelaide", f.find(-34.93, 138.6).zone);
        assertEquals("Europe/London", f.find(51.5074, -0.1278).zone);
        assertEquals("America/St_Johns", f.find(47.56, -52.71).zone);
        ZoneFinder.Result sea = f.find(-40, -130);                      // South Pacific
        assertTrue(sea.ocean);
        assertEquals("Etc/GMT+9", sea.zone);
        assertEquals("Etc/GMT-12", f.find(0, 179.99).zone);
    }

    @Test public void clockModelFixesAndDrift() {
        ClockModel m = new ClockModel();
        long sys = 5 * S;
        assertFalse(m.synced());
        assertEquals(1_000 + sys, m.utcNanos(1_000, sys));
        long trueOff = 1_796_400_000L * S; // UTC − elapsed
        double ppm = 12.5e-6;              // the boot clock runs 12.5 ppm slow
        // fixes every second for 20 minutes, with 0–40 ms reporting delay on the boot clock
        java.util.Random r = new java.util.Random(7);
        for (int t = 0; t < 1200; t++) {
            long el = 100 * S + t * S;
            long utc = el + trueOff + Math.round(ppm * (el - 100 * S));
            long delay = (long) (r.nextDouble() * 40e6);
            m.addFix(Math.floorDiv(utc, TimeMath.NS_PER_MS), el + delay, 0);
        }
        long el = 100 * S + 1199 * S;
        long truth = el + trueOff + Math.round(ppm * (el - 100 * S));
        assertTrue(m.synced());
        assertEquals(ClockModel.SRC_GNSS_FIX, m.source(el));
        assertTrue("error " + (m.utcNanos(el, 0) - truth), Math.abs(m.utcNanos(el, 0) - truth) < 2 * TimeMath.NS_PER_MS);
        assertTrue(m.driftKnown());
        assertEquals(12.5, m.driftPpm(), 1.0);
        // one hour of holdover: drift keeps it within a few ms (free running would be 45 ms off)
        long later = el + 3600 * S;
        long truthLater = later + trueOff + Math.round(ppm * (later - 100 * S));
        assertEquals(ClockModel.SRC_RESTORED, m.source(later));
        assertTrue("holdover error " + (m.utcNanos(later, 0) - truthLater),
                Math.abs(m.utcNanos(later, 0) - truthLater) < 6 * TimeMath.NS_PER_MS);
        // save and restore in the same boot
        ClockModel n = new ClockModel();
        assertTrue(n.restore(m.save(), later));
        assertEquals(m.utcNanos(later, 0), n.utcNanos(later, 0));
        assertFalse(new ClockModel().restore(m.save(), 1)); // boot clock went back: rebooted
    }

    @Test public void rawSmoothing() {
        // 30 readings with ±2 µs timestamp jitter: the fitted offset is far closer than one reading
        ClockModel m = new ClockModel();
        long off = 1_796_400_000L * S;
        java.util.Random r = new java.util.Random(11);
        double ppm = 8e-6;
        long el = 0;
        for (int t = 0; t < 30; t++) {
            el = 50 * S + t * S;
            long jitter = Math.round(r.nextGaussian() * 2000);
            m.addRaw(el + off + Math.round(ppm * (el - 50 * S)) + jitter, el, 2000, -1, 4);
        }
        long truth = el + off + Math.round(ppm * (el - 50 * S));
        long err = m.utcNanos(el, 0) - truth;
        assertTrue("fit error " + err, Math.abs(err) < 1500);
        assertTrue(m.uncertaintyNs(el) < 2000);
        // a clock discontinuity starts the window again
        m.addRaw(el + S + off + 5_000_000, el + S, 2000, -1, 5);
        assertEquals(el + S + off + 5_000_000, m.utcNanos(el + S, 0));
    }

    @Test public void rawKalman() {
        // 10 minutes of readings with ±50 µs timestamp jitter, a 3 ppm clock whose rate wanders, and
        // one 5 ms glitch: the filter ends far closer than one reading, and knows the rate
        ClockModel m = new ClockModel();
        long off = 1_796_400_000L * S;
        java.util.Random r = new java.util.Random(5);
        double rate = 3000, phase = 0; // ns/s, ns
        long el = 0;
        for (int t = 0; t < 600; t++) {
            el = 100 * S + t * S;
            if (t > 0) {
                rate += r.nextGaussian() * 0.5;
                phase += rate;
            }
            long glitch = t == 300 ? 5_000_000 : 0;
            m.addRaw(el + off + Math.round(phase + r.nextGaussian() * 50_000) + glitch, el, 50_000, 18, 2);
        }
        long truth = el + off + Math.round(phase);
        long err = m.utcNanos(el, 0) - truth;
        assertTrue("filter error " + err, Math.abs(err) < 10_000);
        double unc = m.uncertaintyNs(el);
        assertTrue("uncertainty " + unc, unc < 25_000 && unc > Math.abs(err) / 3.0);
        assertTrue(m.driftKnown());
        assertEquals(rate * 1e-3, m.driftPpm(), 0.02);
        // holdover a minute later uses the measured rate
        long later = el + 60 * S;
        assertTrue(Math.abs(m.utcNanos(later, 0) - (truth + 60 * S + Math.round(rate * 60))) < 60_000);
    }

    @Test public void seedFromLastFix() {
        ClockModel m = new ClockModel();
        long off = 1_796_400_000L * S;
        assertTrue(m.seed(Math.floorDiv(100 * S + off, TimeMath.NS_PER_MS), 100 * S, 160 * S));
        assertEquals(ClockModel.SRC_RESTORED, m.source(160 * S));
        assertEquals(1e6 + 60e9 * 20e-6, m.uncertaintyNs(160 * S), 1);
        assertFalse(m.seed(1, 200 * S, 160 * S)); // from the future: refused
        m.addRaw(150 * S + off, 150 * S, 50, 18, 0);
        assertFalse(m.seed(Math.floorDiv(100 * S + off, TimeMath.NS_PER_MS), 100 * S, 160 * S)); // worse than what we have
    }

    @Test public void rawBeatsFixes() {
        ClockModel m = new ClockModel();
        long off = 1_796_400_000L * S;
        m.addRaw(10 * S + off + 7, 10 * S, 30, 18, 0);
        m.addFix(Math.floorDiv(11 * S + off, TimeMath.NS_PER_MS) - 50, 11 * S, 0); // a worse fix
        assertEquals(ClockModel.SRC_GNSS_RAW, m.source(11 * S));
        assertEquals(11 * S + off + 7, m.utcNanos(11 * S, 0));
        assertEquals(18, m.receiverLeap());
        assertEquals(30, m.uncertaintyNs(10 * S), 1e-9);
    }
}
