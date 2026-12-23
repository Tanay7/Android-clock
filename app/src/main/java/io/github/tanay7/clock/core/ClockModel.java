package io.github.tanay7.clock.core;

import java.util.Arrays;

/**
 * The disciplined clock. True UTC is kept as an offset from the phone's monotonic boot clock
 * ({@code SystemClock.elapsedRealtimeNanos}), which never jumps when the wall clock is set and keeps
 * counting in deep sleep. GNSS samples set the offset; between them it is carried forward with the
 * measured rate error (drift) of the phone's crystal.
 *
 * <p>All times are nanoseconds; "elapsed" is the boot clock. Single-threaded (main looper).
 */
public final class ClockModel {

    public static final int SRC_SYSTEM = 0, SRC_RESTORED = 1, SRC_GNSS_FIX = 2, SRC_GNSS_RAW = 3;
    public static final String[] SRC_NAMES = {"Phone clock", "Holdover", "GPS fix", "GPS raw clock"};

    // ---- position fixes
    /** The best of this many fixes is used. */
    static final int FIX_WINDOW = 60;
    /** Fixes this far from what is known are ignored; three in a row mean the receiver corrected its time. */
    static final long FIX_STEP_NS = 500 * TimeMath.NS_PER_MS;
    /** The least uncertainty assumed for a fix whose time stamp comes without one. */
    static final double UNSTAMPED_NS = 10e6;
    /** A fix may be reported this late, so a better clock may be this far ahead of it. */
    static final long FIX_LATE_NS = 900 * TimeMath.NS_PER_MS;

    // ---- raw clock filter
    /**
     * The phone's clock as the filter sees it: white frequency noise (1e-8 at 1 s, in ns²/s), a random
     * walk of its rate (2 ppb/√s, temperature; in (ns/s)²/s) and ±20 ppm (in (ns/s)²) until measured.
     */
    static final double Q_PHASE = 100, Q_RATE = 4, RATE_PRIOR = 4e8;
    /** How many readings the noise is estimated from, and how many make that estimate usable. */
    static final int NOISE_WINDOW = 31, NOISE_MIN = 10;
    /** Differences up to this are never taken for a jump (ns). */
    static final double GATE_MIN = 1000;
    /** While raw readings are this recent, fixes are not used. */
    static final long RAW_FRESH_NS = 5 * TimeMath.NS_PER_S;

    // ---- drift
    /** One sample of the fix clock every 10 s, up to two hours. */
    static final long DRIFT_STEP_NS = 10 * TimeMath.NS_PER_S;
    static final int DRIFT_MAX = 720;
    /** The least span of those samples for a drift. */
    static final long DRIFT_MIN_SPAN_NS = 300 * TimeMath.NS_PER_S;
    /** The drift counts as known once its standard error is below this (ns/s, so 0.3 ppm). */
    static final double DRIFT_KNOWN_SD = 300;
    /** Error growth assumed without a drift measurement, and with one (20 ppm, 1 ppm). */
    static final double FREE_RUN = 20e-6, TRACKED = 1e-6;

    private int source;
    private long offsetNs;          // UTC unix ns − elapsed ns, at anchorNs
    private long anchorNs;          // elapsed of the last sync
    private double uncNs;           // uncertainty at the anchor
    private double drift;           // d(offset)/d(elapsed), dimensionless (1e-6 = 1 ppm)
    private double driftSd;         // its standard error, ns/s
    private boolean driftKnown, driftFromRaw;
    private long driftAt;           // elapsed when it was measured
    private int leap;               // GPS − UTC reported by the receiver, -1 = from the table

    private final long[] fixOffset = new long[FIX_WINDOW], fixAt = new long[FIX_WINDOW];
    private final double[] fixUnc = new double[FIX_WINDOW]; // NaN = not reported
    private int fixCount, fixNext, fixSteps;

    // Kalman filter: offset kOff at boot-clock time kAt, rate kRate (ns of offset per s), covariance
    private boolean kOn;
    private long kAt, kOff;
    private double kRate, p00, p01, p11;
    private double kNoise;          // the least noise variance assumed since the filter (re)started
    private int kN, kReject;
    // the last two readings, and the size of the noise in recent ones
    private int zCount;
    private long z1, t1, z2, t2;
    private final double[] noise = new double[NOISE_WINDOW], sorted = new double[NOISE_WINDOW];
    private int noiseCount, noiseNext;

    private final long[] dAt = new long[DRIFT_MAX], dOff = new long[DRIFT_MAX];
    private int dCount, dHead;

    public ClockModel() {
        reset();
    }

    /** Forgets everything. */
    public void reset() {
        source = SRC_SYSTEM;
        offsetNs = anchorNs = 0;
        uncNs = 0;
        drift = 0;
        driftSd = Double.POSITIVE_INFINITY;
        driftKnown = driftFromRaw = false;
        driftAt = 0;
        leap = -1;
        fixCount = fixNext = fixSteps = 0;
        kOn = false;
        zCount = noiseCount = noiseNext = 0;
        dCount = dHead = 0;
    }

    // ------------------------------------------------------------------ position fixes

    /**
     * A position fix: its GNSS time (UTC ms), the boot-clock time it was stamped with and that stamp's
     * uncertainty (0 or NaN when not reported: the stamp may then be made on arrival, so late).
     */
    public void addFix(long utcMs, long elapsedNs, double stampUncNs) {
        long off = fixOffsetNs(utcMs, elapsedNs);
        if (fixCount > 0 && elapsedNs <= fixAt[(fixNext + FIX_WINDOW - 1) % FIX_WINDOW]) return; // the same fix again
        long expected = fixCount > 0 ? carried(bestFix(elapsedNs), elapsedNs) : source != SRC_SYSTEM ? offsetAt(elapsedNs) : off;
        if (Math.abs(off - expected) > FIX_STEP_NS) {
            if (++fixSteps < 3) return;
            fixCount = 0; // the receiver's time really changed (e.g. it learnt a leap second)
            dCount = 0;
        }
        fixSteps = 0;
        fixOffset[fixNext] = off;
        fixAt[fixNext] = elapsedNs;
        fixUnc[fixNext] = stampUncNs > 0 ? stampUncNs : Double.NaN;
        fixNext = (fixNext + 1) % FIX_WINDOW;
        if (fixCount < FIX_WINDOW) fixCount++;
        if (source == SRC_GNSS_RAW && elapsedNs - anchorNs < RAW_FRESH_NS) return;

        int b = bestFix(elapsedNs);
        long best = carried(b, elapsedNs);
        double unc = fixUnc[b];
        if (Double.isNaN(unc)) {
            double late = 0;
            for (int k = 1; k <= fixCount; k++) late += best - carried((fixNext - k + FIX_WINDOW) % FIX_WINDOW, elapsedNs);
            unc = Math.max(UNSTAMPED_NS, 2 * late / fixCount);
        }
        unc = Math.max(TimeMath.NS_PER_MS, unc) + growth() * (elapsedNs - fixAt[b]);
        if (source != SRC_SYSTEM && source != SRC_GNSS_FIX) {
            // holdover from a better clock stays in use until a fix is better, unless they disagree
            double held = uncertaintyNs(elapsedNs);
            long diff = best - offsetAt(elapsedNs);
            if (held < unc && diff < 3 * (held + unc) && diff > -FIX_LATE_NS) return;
        }
        set(SRC_GNSS_FIX, best, elapsedNs, unc);
        if (fixCount == FIX_WINDOW) addDriftSample(elapsedNs, best); // a part-filled window is still biased
    }

    /**
     * UTC − boot clock from a fix. Milliseconds are truncated, so they are centred, unless the fix is on
     * a whole tenth of a second: then it was most likely made at exactly that time.
     */
    private static long fixOffsetNs(long utcMs, long elapsedNs) {
        return utcMs * TimeMath.NS_PER_MS - elapsedNs + (utcMs % 100 == 0 ? 0 : TimeMath.NS_PER_MS / 2);
    }

    /**
     * The least-delayed fix. A late stamp only makes the offset smaller, so that is the largest offset,
     * each carried to now and less what the phone's clock may have drifted since.
     */
    private int bestFix(long nowNs) {
        int best = -1;
        double top = 0;
        long ref = fixOffset[(fixNext + FIX_WINDOW - 1) % FIX_WINDOW];
        for (int k = 1; k <= fixCount; k++) {
            int i = (fixNext - k + FIX_WINDOW) % FIX_WINDOW;
            double v = (carried(i, nowNs) - ref) - growth() * (nowNs - fixAt[i]);
            if (best < 0 || v > top) {
                best = i;
                top = v;
            }
        }
        return best;
    }

    private long carried(int i, long nowNs) {
        return fixOffset[i] + Math.round(drift * (nowNs - fixAt[i]));
    }

    // ------------------------------------------------------------------ raw GNSS clock

    /**
     * A raw GNSS clock reading: UTC Unix ns at an elapsed time, with the uncertainty the receiver
     * claims and its GPS − UTC (-1 when the table was used). A Kalman filter follows the offset between
     * UTC and the boot clock and the boot clock's rate error, so every reading counts, weighted by how
     * well the phone's clock can have held since.
     *
     * <p>The noise of the readings is measured, not taken from the receiver. Averaging removes that
     * noise only: if the receiver claims a much larger uncertainty than the noise seen, the rest may be
     * a constant error and stays in the uncertainty shown. Isolated jumps (over 10σ) are ignored;
     * three in a row restart the filter.
     */
    public void addRaw(long unixNs, long elapsedNs, double claimedNs, int receiverLeap) {
        if (zCount > 0 && elapsedNs <= t1) return; // stale or repeated
        long z = unixNs - elapsedNs;
        watchNoise(z, elapsedNs);
        leap = receiverLeap;
        double claimed = Math.max(1, claimedNs * claimedNs), seen = noiseVariance();
        boolean measured = noiseCount >= NOISE_MIN;
        double r = measured ? Math.max(1, seen) : Math.max(claimed, seen);
        // once the noise is measured: if far too little was assumed so far, start again
        if (kOn && !(noiseCount == NOISE_MIN && r > 4 * kNoise)) {
            kNoise = Math.min(kNoise, r);
            double dt = (elapsedNs - kAt) / 1e9;
            long pred = kOff + Math.round(kRate * dt);
            double a00 = p00 + 2 * dt * p01 + dt * dt * p11 + Q_PHASE * dt + Q_RATE * dt * dt * dt / 3;
            double a01 = p01 + dt * p11 + Q_RATE * dt * dt / 2, a11 = p11 + Q_RATE * dt;
            double y = z - pred, s = a00 + r;
            if (y * y <= Math.max(GATE_MIN * GATE_MIN, 100 * s)) {
                double k0 = a00 / s, k1 = a01 / s;
                kOff = pred + Math.round(k0 * y);
                kRate += k1 * y;
                p00 = (1 - k0) * a00;
                p01 = (1 - k0) * a01;
                p11 = a11 - k1 * a01;
                kAt = elapsedNs;
                kN++;
                kReject = 0;
                if (measured) {
                    drift = kRate / 1e9;
                    driftSd = Math.sqrt(p11);
                    driftAt = elapsedNs;
                    driftFromRaw = true;
                    driftKnown = driftSd < DRIFT_KNOWN_SD;
                }
                set(SRC_GNSS_RAW, kOff, elapsedNs,
                        measured ? Math.sqrt(Math.min(r, 4 * p00) + Math.max(0, claimed - 2 * seen)) : Math.sqrt(r));
                return;
            }
            if (++kReject < 3) return; // a glitch
            if (kN < NOISE_MIN) driftKnown = false; // restarting again so soon: the drift must be wrong
        }
        kOn = true;
        kAt = elapsedNs;
        kOff = z;
        if (!driftKnown) {
            drift = 0;
            driftSd = Math.sqrt(RATE_PRIOR);
        }
        kRate = drift * 1e9;
        kNoise = p00 = r;
        p01 = 0;
        p11 = driftKnown ? 1e6 : RATE_PRIOR; // a known drift may have changed by 1 ppm
        kN = 1;
        kReject = 0;
        set(SRC_GNSS_RAW, z, elapsedNs, Math.sqrt(r));
    }

    /**
     * Notes how far a reading is from the line through the two before it. That does not depend on the
     * offset, the rate or the filter, only on the noise of the three readings.
     */
    private void watchNoise(long z, long t) {
        if (zCount == 2) {
            double a = (t1 - t2) / 1e9, b = (t - t1) / 1e9, q = b / a;
            if (a < 10 && b < 10 && q < 3) {
                noise[noiseNext] = Math.abs((z - z1) - q * (z1 - z2)) / Math.sqrt(1 + (1 + q) * (1 + q) + q * q);
                noiseNext = (noiseNext + 1) % NOISE_WINDOW;
                if (noiseCount < NOISE_WINDOW) noiseCount++;
            }
        } else {
            zCount++;
        }
        z2 = z1;
        t2 = t1;
        z1 = z;
        t1 = t;
    }

    /** The variance of the readings' noise, from its median so that glitches do not count; 0 if unknown. */
    private double noiseVariance() {
        if (noiseCount == 0) return 0;
        System.arraycopy(noise, 0, sorted, 0, noiseCount);
        Arrays.sort(sorted, 0, noiseCount);
        double sd = sorted[noiseCount / 2] / 0.6745; // the median of |x| for a normal x of sd 1
        return sd * sd;
    }

    // ------------------------------------------------------------------ holdover from before

    /**
     * A GNSS time known from before this app ran (the receiver's last fix, from any app): used only
     * when nothing better is known, as holdover from that moment. One fix cannot be checked, so a sync
     * kept from many wins when they disagree.
     */
    public boolean seed(long utcMs, long elapsedNs, double stampUncNs, long elapsedNowNs) {
        if (elapsedNs <= 0 || elapsedNs > elapsedNowNs) return false;
        double unc = stampUncNs > 0 ? Math.max(TimeMath.NS_PER_MS, stampUncNs) : UNSTAMPED_NS;
        long off = fixOffsetNs(utcMs, elapsedNs);
        if (source != SRC_SYSTEM && (uncertaintyNs(elapsedNowNs) <= unc + growth() * (elapsedNowNs - elapsedNs)
                || Math.abs(off - offsetAt(elapsedNs)) > FIX_STEP_NS)) return false;
        set(SRC_RESTORED, off, elapsedNs, unc);
        return true;
    }

    /** The anchor and drift as text; valid only within the same boot (the caller adds the boot count). */
    public String save() {
        if (source == SRC_SYSTEM) return "";
        return offsetNs + "," + anchorNs + "," + uncNs + "," + drift + "," + driftKnown;
    }

    /** Restores a saved anchor as holdover, unless it is damaged or from after now (the phone restarted). */
    public boolean restore(String s, long elapsedNowNs) {
        try {
            String[] p = s.split(",");
            long off = Long.parseLong(p[0]), at = Long.parseLong(p[1]);
            double unc = Double.parseDouble(p[2]), d = Double.parseDouble(p[3]);
            boolean known = Boolean.parseBoolean(p[4]);
            if (at < 0 || at > elapsedNowNs || !(unc >= 0 && unc < 1e15) || !(Math.abs(d) <= 500e-6)) return false;
            reset();
            drift = d;
            driftKnown = known;
            if (known) driftSd = DRIFT_KNOWN_SD;
            set(SRC_RESTORED, off, at, unc);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ drift from fixes

    private void set(int src, long off, long at, double unc) {
        source = src;
        offsetNs = off;
        anchorNs = at;
        uncNs = unc;
    }

    private void addDriftSample(long at, long off) {
        if (dCount > 0 && at - dAt[(dHead + dCount - 1) % DRIFT_MAX] < DRIFT_STEP_NS) return;
        int i = (dHead + dCount) % DRIFT_MAX;
        if (dCount == DRIFT_MAX) dHead = (dHead + 1) % DRIFT_MAX;
        else dCount++;
        dAt[i] = at;
        dOff[i] = off;
        fitDrift();
    }

    /** Least-squares slope of offset against elapsed time, used when it is better than what is known. */
    private void fitDrift() {
        long t0 = dAt[dHead], o0 = dOff[dHead];
        if (dCount < 3 || dAt[(dHead + dCount - 1) % DRIFT_MAX] - t0 < DRIFT_MIN_SPAN_NS) return;
        double n = dCount, sx = 0, sy = 0;
        for (int k = 0; k < dCount; k++) {
            int i = (dHead + k) % DRIFT_MAX;
            sx += (dAt[i] - t0) / 1e9;
            sy += dOff[i] - o0;
        }
        double mx = sx / n, my = sy / n, sxx = 0, sxy = 0, syy = 0;
        for (int k = 0; k < dCount; k++) {
            int i = (dHead + k) % DRIFT_MAX;
            double x = (dAt[i] - t0) / 1e9 - mx, y = (dOff[i] - o0) - my;
            sxx += x * x;
            sxy += x * y;
            syy += y * y;
        }
        double slope = sxy / sxx; // ns per s
        double sd = Math.sqrt(Math.max(0, syy - slope * sxy) / (n - 2) / sxx);
        if (Math.abs(slope) > 500e3 || sd > DRIFT_KNOWN_SD) return;
        long now = dAt[(dHead + dCount - 1) % DRIFT_MAX];
        // the raw clock's drift is better at first, but less certain as time passes
        if (driftKnown && driftFromRaw && sd * sd > driftSd * driftSd + Q_RATE * (now - driftAt) / 1e9) return;
        drift = slope / 1e9;
        driftSd = sd;
        driftAt = now;
        driftKnown = true;
        driftFromRaw = false;
    }

    // ------------------------------------------------------------------ reading

    public boolean synced() {
        return source != SRC_SYSTEM;
    }

    private long offsetAt(long elapsedNs) {
        return offsetNs + Math.round(drift * (elapsedNs - anchorNs));
    }

    /** UTC Unix nanoseconds at a boot-clock time, or the phone's own clock when never synced. */
    public long utcNanos(long elapsedNs, long systemOffsetNs) {
        return elapsedNs + (source == SRC_SYSTEM ? systemOffsetNs : offsetAt(elapsedNs));
    }

    /** How fast the error may grow without a sync, dimensionless. */
    private double growth() {
        return driftKnown ? TRACKED : Math.min(FREE_RUN, Math.max(TRACKED, 2e-9 * driftSd));
    }

    /** Estimated uncertainty at a boot-clock time, NaN when not synced. */
    public double uncertaintyNs(long elapsedNs) {
        if (source == SRC_SYSTEM) return Double.NaN;
        return uncNs + Math.abs(elapsedNs - anchorNs) * growth();
    }

    /** The source, holdover when the last sync is older than 3 s. */
    public int source(long elapsedNs) {
        if (source == SRC_SYSTEM) return SRC_SYSTEM;
        return elapsedNs - anchorNs > 3 * TimeMath.NS_PER_S ? SRC_RESTORED : source;
    }

    public long ageNs(long elapsedNs) {
        return elapsedNs - anchorNs;
    }

    public double driftPpm() {
        return drift * 1e6;
    }

    public boolean driftKnown() {
        return driftKnown;
    }

    public int receiverLeap() {
        return leap;
    }
}
