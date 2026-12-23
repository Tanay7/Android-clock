package io.github.tanay7.clock.core;

/**
 * Time scales, calendar arithmetic and number formatting. What runs on every frame ({@link #hms} and
 * {@link #pad}) does not allocate.
 */
public final class TimeMath {

    private TimeMath() {}

    public static final long NS_PER_MS = 1_000_000L, NS_PER_S = 1_000_000_000L, MS_PER_DAY = 86_400_000L;
    /** 1980-01-06T00:00:00Z, the start of GPS time, as a Unix second. */
    public static final long GPS_EPOCH_UNIX_S = 315_964_800L;
    /** TAI − GPS, fixed since 1980. */
    public static final int TAI_MINUS_GPS = 19;

    /** Unix second from which TAI−UTC (next array) applies: IERS leap-seconds.list. */
    static final long[] LEAP_AT = {
            63072000L, // 1 Jan 1972
            78796800L, // 1 Jul 1972
            94694400L, // 1 Jan 1973
            126230400L, // 1 Jan 1974
            157766400L, // 1 Jan 1975
            189302400L, // 1 Jan 1976
            220924800L, // 1 Jan 1977
            252460800L, // 1 Jan 1978
            283996800L, // 1 Jan 1979
            315532800L, // 1 Jan 1980
            362793600L, // 1 Jul 1981
            394329600L, // 1 Jul 1982
            425865600L, // 1 Jul 1983
            489024000L, // 1 Jul 1985
            567993600L, // 1 Jan 1988
            631152000L, // 1 Jan 1990
            662688000L, // 1 Jan 1991
            709948800L, // 1 Jul 1992
            741484800L, // 1 Jul 1993
            773020800L, // 1 Jul 1994
            820454400L, // 1 Jan 1996
            867715200L, // 1 Jul 1997
            915148800L, // 1 Jan 1999
            1136073600L, // 1 Jan 2006
            1230768000L, // 1 Jan 2009
            1341100800L, // 1 Jul 2012
            1435708800L, // 1 Jul 2015
            1483228800L, // 1 Jan 2017
    };
    static final int[] TAI_UTC = {10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37};
    /** The table is known good until this Unix second (2027-06-28); IERS announces leap seconds 6 months ahead. */
    public static final long LEAP_TABLE_EXPIRES = 1814140800L;

    /** TAI − UTC in seconds at a Unix second (10 before 1972). */
    public static int taiMinusUtc(long unixS) {
        int r = 10;
        for (int i = 0; i < LEAP_AT.length && unixS >= LEAP_AT[i]; i++) r = TAI_UTC[i];
        return r;
    }

    /** GPS − UTC in seconds (the leap seconds GPS time is ahead of UTC). */
    public static int gpsMinusUtc(long unixS) {
        return taiMinusUtc(unixS) - TAI_MINUS_GPS;
    }

    /**
     * UTC as Unix nanoseconds from GPS time in nanoseconds since the GPS epoch. {@code leap} is the
     * receiver's GPS − UTC, or a negative number to use the leap-second table.
     */
    public static long unixNanosFromGps(long gpsNs, int leap) {
        long unixNs = gpsNs + GPS_EPOCH_UNIX_S * NS_PER_S;
        if (leap < 0) {
            long s = Math.floorDiv(unixNs, NS_PER_S);
            leap = gpsMinusUtc(s - gpsMinusUtc(s));
        }
        return unixNs - leap * NS_PER_S;
    }

    /**
     * Checks a raw GPS time against the UTC of a position fix at the same moment: the GPS − UTC to use
     * (the receiver's, else the table's), or -1 when neither agrees. A fix may be stamped up to 0.9 s
     * late, which puts the raw time ahead of it; a leap-second error is a whole second, so it never fits.
     */
    public static int agreeingLeap(long gpsNs, int receiverLeap, long fixUnixNs) {
        if (receiverLeap >= 0 && agrees(unixNanosFromGps(gpsNs, receiverLeap) - fixUnixNs)) return receiverLeap;
        long unixNs = unixNanosFromGps(gpsNs, -1);
        return agrees(unixNs - fixUnixNs) ? gpsMinusUtc(Math.floorDiv(unixNs, NS_PER_S)) : -1;
    }

    private static boolean agrees(long rawAheadNs) {
        return rawAheadNs > -100 * NS_PER_MS && rawAheadNs < 900 * NS_PER_MS;
    }

    /** Modified Julian Date (UTC) from Unix milliseconds. */
    public static double mjd(long unixMs) {
        return 40587.0 + unixMs / (double) MS_PER_DAY;
    }

    /** Julian Date (UTC). */
    public static double jd(long unixMs) {
        return 2440587.5 + unixMs / (double) MS_PER_DAY;
    }

    /**
     * Greenwich mean sidereal time in hours [0, 24), USNO formula (good to 0.1 s per century).
     * UT1 is taken as UTC: |UT1 − UTC| stays below 0.9 s.
     */
    public static double gmstHours(long unixMs) {
        double d = (unixMs - 946_728_000_000L) / (double) MS_PER_DAY; // days since J2000.0
        return wrap24(18.697374558 + 24.06570982441908 * d);
    }

    /** Local mean sidereal time in hours for an east-positive longitude. */
    public static double lmstHours(long unixMs, double lonDeg) {
        return wrap24(gmstHours(unixMs) + lonDeg / 15.0);
    }

    /** Local mean solar time as milliseconds of the day for an east-positive longitude. */
    public static long meanSolarMsOfDay(long unixMs, double lonDeg) {
        return Math.floorMod(unixMs + Math.round(lonDeg / 15.0 * 3_600_000.0), MS_PER_DAY);
    }

    static double wrap24(double h) {
        h %= 24.0;
        if (h < 0) h += 24.0;
        return h < 24.0 ? h : 0; // a tiny negative number plus 24 rounds to 24
    }

    // ------------------------------------------------------------------ calendar

    /** Days since 1970-01-01 → {year, month 1-12, day 1-31} (H. Hinnant's civil_from_days). */
    public static void civil(long days, int[] out) {
        long z = days + 719_468;
        long era = Math.floorDiv(z, 146_097);
        long doe = z - era * 146_097;
        long yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
        long doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
        long mp = (5 * doy + 2) / 153;
        long d = doy - (153 * mp + 2) / 5 + 1;
        long m = mp < 10 ? mp + 3 : mp - 9;
        out[0] = (int) (yoe + era * 400 + (m <= 2 ? 1 : 0));
        out[1] = (int) m;
        out[2] = (int) d;
    }

    /** {year, month, day} → days since 1970-01-01. */
    public static long days(int y, int m, int d) {
        y -= m <= 2 ? 1 : 0;
        long era = Math.floorDiv(y, 400);
        long yoe = y - era * 400;
        long doy = (153L * (m + (m > 2 ? -3 : 9)) + 2) / 5 + d - 1;
        long doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
        return era * 146_097 + doe - 719_468;
    }

    /** ISO day of week, Monday 1 … Sunday 7. */
    public static int isoDow(long days) {
        return Math.floorMod(days + 3, 7) + 1;
    }

    public static int dayOfYear(long days) {
        int[] c = new int[3];
        civil(days, c);
        return (int) (days - days(c[0], 1, 1)) + 1;
    }

    /** ISO 8601 week as {week-based year, week 1-53}. */
    public static void isoWeek(long days, int[] out) {
        long thursday = days - isoDow(days) + 4; // the week's Thursday decides its year
        int[] c = new int[3];
        civil(thursday, c);
        out[0] = c[0];
        out[1] = (int) ((thursday - days(c[0], 1, 1)) / 7) + 1;
    }

    // ------------------------------------------------------------------ formatting

    public static void pad(StringBuilder b, long v, int width) {
        if (v < 0) {
            b.append('-');
            v = -v;
        }
        long p = 10;
        for (int i = 1; i < width; i++) {
            if (v < p) b.append('0');
            p *= 10;
        }
        b.append(v);
    }

    /** "HH:MM:SS" (or 12-hour "hh:MM:SS") of a millisecond-of-day. */
    public static void hms(StringBuilder b, long msOfDay, boolean h24) {
        long s = msOfDay / 1000;
        long h = s / 3600;
        if (!h24) h = h % 12 == 0 ? 12 : h % 12;
        pad(b, h, 2);
        b.append(':');
        pad(b, s / 60 % 60, 2);
        b.append(':');
        pad(b, s % 60, 2);
    }

    /** "YYYY-MM-DD". */
    public static void ymd(StringBuilder b, long days) {
        int[] c = new int[3];
        civil(days, c);
        pad(b, c[0], 4);
        b.append('-');
        pad(b, c[1], 2);
        b.append('-');
        pad(b, c[2], 2);
    }

    /** "+05:30" from an offset in milliseconds (seconds shown when not whole minutes, e.g. LMT). */
    public static String offset(long offsetMs) {
        StringBuilder b = new StringBuilder(9);
        long s = Math.abs(offsetMs) / 1000;
        b.append(offsetMs < 0 ? '-' : '+');
        pad(b, s / 3600, 2);
        b.append(':');
        pad(b, s / 60 % 60, 2);
        if (s % 60 != 0) {
            b.append(':');
            pad(b, s % 60, 2);
        }
        return b.toString();
    }

    /** Hours as "HH:MM:SS.s" (sidereal time). */
    public static String hours(double h) {
        long ds = (long) Math.floor(h * 36_000.0); // tenths of a second
        StringBuilder b = new StringBuilder(10);
        pad(b, ds / 36_000, 2);
        b.append(':');
        pad(b, ds / 600 % 60, 2);
        b.append(':');
        pad(b, ds / 10 % 60, 2);
        b.append('.').append(ds % 10);
        return b.toString();
    }

    /** A duration in nanoseconds with a fitting unit: "420 ns", "3.20 µs", "12.4 ms", "1.20 s". */
    public static String duration(double ns) {
        double a = Math.abs(ns);
        // limits just below the next unit, so that rounding never shows "1000.0 µs"
        if (a < 999.5) return Math.round(ns) + " ns";
        if (a < 999_950) return fixed(ns / 1e3, a < 9_995 ? 2 : 1) + " µs";
        if (a < 999_950_000) return fixed(ns / 1e6, a < 9_995_000 ? 2 : 1) + " ms";
        if (a < 119.995e9) return fixed(ns / 1e9, 2) + " s";
        if (a < 7197e9) return fixed(ns / 60e9, 1) + " min";
        return fixed(ns / 3600e9, 1) + " h";
    }

    /** A number with a fixed count of decimals, without Locale (always a dot). */
    public static String fixed(double v, int decimals) {
        long p = 1;
        for (int i = 0; i < decimals; i++) p *= 10;
        long r = Math.round(Math.abs(v) * p);
        StringBuilder b = new StringBuilder();
        if (v < 0 && r != 0) b.append('-');
        b.append(r / p);
        if (decimals > 0) {
            b.append('.');
            pad(b, r % p, decimals);
        }
        return b.toString();
    }
}
