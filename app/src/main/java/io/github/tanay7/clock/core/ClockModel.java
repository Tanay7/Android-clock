package io.github.tanay7.clock.core;

/**
 * The disciplined clock. True UTC is kept as an offset from the phone's monotonic boot clock
 * ({@code SystemClock.elapsedRealtimeNanos}), which never jumps when the wall clock is set and keeps
 * counting in deep sleep. GNSS samples set the offset; between them the offset is carried forward
 * with the measured frequency error (drift) of the phone's crystal, so the time stays precise
 * offline long after the last satellite fix.
 *
 * <p>All times are nanoseconds; "elapsed" is the boot clock. Single-threaded (main looper).
 */
public final class ClockModel {

    public static final int SRC_SYSTEM = 0, SRC_RESTORED = 1, SRC_GNSS_FIX = 2, SRC_GNSS_RAW = 3;
    public static final String[] SRC_NAMES = {"Phone clock", "Holdover", "GPS fix", "GPS raw clock"};

    /** Fix-time window: the largest offset of the last N fixes has the least reporting delay. */
    static final int FIX_WINDOW = 60;
    /**
     * Raw clock filter: white frequency noise of the phone's clock (1e-8 at 1 s, in ns²/s) and a
     * random walk of its rate (2 ppb/√s, temperature; in (ns/s)²/s), with a prior on the rate of
     * ±100 ppm until it is measured.
     */
    static final double Q_PHASE = 100, Q_RATE = 4, RATE_PRIOR = 1e10;
    /** The filter's rate is used for holdover once it is known to ±50 ppb. */
    static final double RATE_KNOWN = 50;
    /** One drift sample every 10 s, up to two hours. */
    static final long DRIFT_STEP_NS = 10 * TimeMath.NS_PER_S;
    static final int DRIFT_MAX = 720;
    /** Drift is trusted once its samples span five minutes. */
    static final long DRIFT_MIN_SPAN_NS = 300 * TimeMath.NS_PER_S;
    /** A raw sample is preferred over fixes for this long. */
    static final long RAW_FRESH_NS = 5 * TimeMath.NS_PER_S;
    /** Assumed crystal error without a drift measurement, and the residual after one (ppm-ish). */
    static final double FREE_RUN = 20e-6, TRACKED = 1e-6;

    private int source = SRC_SYSTEM;
    private long offsetNs;          // UTC unix ns − elapsed ns, at anchorNs
    private long anchorNs;          // elapsed of the last sync
    private double uncNs;           // uncertainty at anchor
    private double drift;           // d(offset)/d(elapsed), dimensionless (1e-6 = 1 ppm)
    private boolean driftKnown;
    private int leap = -1;          // GPS − UTC reported by the receiver, -1 = from the table

    private final long[] fixOffset = new long[FIX_WINDOW], fixAt = new long[FIX_WINDOW];
    private int fixCount, fixNext;
    private long lastRawNs = Long.MIN_VALUE / 2;
    // raw clock Kalman filter: offset (kOff at boot-clock time kAt) and rate kRate (ns of offset per s)
    private boolean kOn;
    private long kAt, kOff;
    private double kRate, p00, p01, p11, kScatter;
    private int kN, kReject, rDisc = Integer.MIN_VALUE;

    private final long[] dAt = new long[DRIFT_MAX], dOff = new long[DRIFT_MAX];
    private int dCount, dHead;

    /** A position fix: GNSS time of the fix (UTC ms) and the boot-clock time it was computed. */
    public void addFix(long utcMs, long elapsedNs, double elapsedUncNs) {
        long off = utcMs * TimeMath.NS_PER_MS - elapsedNs;
        fixOffset[fixNext] = off;
        fixAt[fixNext] = elapsedNs;
        fixNext = (fixNext + 1) % FIX_WINDOW;
        if (fixCount < FIX_WINDOW) fixCount++;
        if (elapsedNs - lastRawNs < RAW_FRESH_NS && source == SRC_GNSS_RAW) return; // raw is better
        // Delay between the fix and its timestamp only makes the offset smaller: take the largest,
        // each carried to now with the drift so the window does not blur it.
        long best = Long.MIN_VALUE;
        for (int i = 0; i < fixCount; i++) {
            long carried = fixOffset[i] + Math.round(drift * (elapsedNs - fixAt[i]));
            if (carried > best) best = carried;
        }
        // Location time has millisecond resolution (truncated): centre it, ±0.5 ms
        set(SRC_GNSS_FIX, best + TimeMath.NS_PER_MS / 2, elapsedNs, Math.max(TimeMath.NS_PER_MS, elapsedUncNs),
                fixCount == FIX_WINDOW); // a part-filled window is biased early: no drift samples yet
    }

    /**
     * A raw GNSS clock reading: UTC Unix ns at an elapsed time, with its uncertainty. A Kalman filter
     * follows the offset between UTC and the boot clock and the boot clock's rate error, so every
     * reading since the receiver's last clock discontinuity counts, weighted by how well the phone's
     * clock can have held since. The noise assumed for the readings is never less than the scatter
     * actually seen, and isolated jumps (over 10σ) are ignored.
     */
    public void addRaw(long unixNs, long elapsedNs, double uncNs, int receiverLeap, int discontinuity) {
        lastRawNs = elapsedNs;
        leap = receiverLeap;
        long z = unixNs - elapsedNs;
        double r = Math.max(1, uncNs);
        r *= r;
        if (kOn && discontinuity == rDisc) {
            if (elapsedNs <= kAt) return; // stale or repeated
            double dt = (elapsedNs - kAt) / 1e9;
            long pred = kOff + Math.round(kRate * dt);
            double a00 = p00 + 2 * dt * p01 + dt * dt * p11 + Q_PHASE * dt + Q_RATE * dt * dt * dt / 3;
            double a01 = p01 + dt * p11 + Q_RATE * dt * dt / 2, a11 = p11 + Q_RATE * dt;
            double y = z - pred, rEff = Math.max(r, kScatter), s = a00 + rEff;
            if (kN < 5 || y * y <= 100 * s) {
                kReject = 0;
                kScatter += 0.05 * (y * y - a00 - kScatter); // the readings' own noise, as seen
                double k0 = a00 / s, k1 = a01 / s;
                kOff = pred + Math.round(k0 * y);
                kRate += k1 * y;
                p00 = (1 - k0) * a00;
                p01 = (1 - k0) * a01;
                p11 = a11 - k1 * a01;
                kAt = elapsedNs;
                kN++;
                boolean rateKnown = kN >= 30 && Math.sqrt(p11) < RATE_KNOWN;
                if (rateKnown) {
                    drift = kRate / 1e9;
                    driftKnown = true;
                }
                double unc = Math.min(uncNs * Math.sqrt(rEff / r), 2 * Math.sqrt(p00));
                set(SRC_GNSS_RAW, kOff, elapsedNs, unc, !rateKnown);
                return;
            }
            if (++kReject < 3) return; // a glitch: ignore it
            // three jumps in a row: the clock really moved, start again
        }
        // first reading, or the receiver's clock restarted: start from this reading, keeping a
        // rate that is already known (the phone's clock did not change)
        boolean keepRate = kOn && Math.sqrt(p11) < 1000;
        if (!keepRate) {
            kRate = driftKnown ? drift * 1e9 : 0;
            p11 = driftKnown ? 1e6 : RATE_PRIOR;
        }
        kOn = true;
        rDisc = discontinuity;
        kAt = elapsedNs;
        kOff = z;
        p00 = r;
        p01 = 0;
        kScatter = r;
        kN = 1;
        kReject = 0;
        set(SRC_GNSS_RAW, z, elapsedNs, uncNs, false);
    }

    /**
     * A GNSS time known from before this app ran (the receiver's last fix, from any app): used only
     * while nothing better is known, as holdover from that moment.
     */
    public boolean seed(long utcMs, long elapsedNs, long elapsedNowNs) {
        if (elapsedNs <= 0 || elapsedNs > elapsedNowNs) return false;
        double unc = TimeMath.NS_PER_MS + (elapsedNowNs - elapsedNs) * FREE_RUN;
        if (source != SRC_SYSTEM && uncertaintyNs(elapsedNowNs) <= unc) return false;
        source = SRC_RESTORED;
        offsetNs = utcMs * TimeMath.NS_PER_MS + TimeMath.NS_PER_MS / 2 - elapsedNs;
        anchorNs = elapsedNs;
        uncNs = TimeMath.NS_PER_MS;
        return true;
    }

    private void set(int src, long off, long at, double unc, boolean driftSample) {
        source = src;
        offsetNs = off;
        anchorNs = at;
        uncNs = unc;
        if (driftSample) addDriftSample(at, off);
    }

    private void addDriftSample(long at, long off) {
        if (dCount > 0) {
            int last = (dHead + dCount - 1) % DRIFT_MAX;
            if (at - dAt[last] < DRIFT_STEP_NS) return;
            if (at < dAt[last]) { // the boot clock went back: a reboot, start again
                dCount = 0;
                driftKnown = false;
            }
        }
        int i = (dHead + dCount) % DRIFT_MAX;
        if (dCount == DRIFT_MAX) dHead = (dHead + 1) % DRIFT_MAX;
        else dCount++;
        dAt[i] = at;
        dOff[i] = off;
        fitDrift();
    }

    /** Least-squares slope of offset against elapsed time. */
    private void fitDrift() {
        if (dCount < 3) return;
        long t0 = dAt[dHead], o0 = dOff[dHead];
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (int k = 0; k < dCount; k++) {
            int i = (dHead + k) % DRIFT_MAX;
            double x = (dAt[i] - t0) / 1e9, y = (dOff[i] - o0);
            sx += x;
            sy += y;
            sxx += x * x;
            sxy += x * y;
        }
        double n = dCount, den = n * sxx - sx * sx;
        long span = dAt[(dHead + dCount - 1) % DRIFT_MAX] - t0;
        if (den <= 0 || span < DRIFT_MIN_SPAN_NS) return;
        double slope = (n * sxy - sx * sy) / den / 1e9; // ns per ns
        if (Math.abs(slope) > 500e-6) return; // not a crystal: a clock step, ignore
        drift = slope;
        driftKnown = true;
    }

    // ------------------------------------------------------------------ reading

    public boolean synced() {
        return source != SRC_SYSTEM;
    }

    /** UTC Unix nanoseconds at a boot-clock time, or the phone's own clock when never synced. */
    public long utcNanos(long elapsedNs, long systemOffsetNs) {
        if (source == SRC_SYSTEM) return elapsedNs + systemOffsetNs;
        return elapsedNs + offsetNs + Math.round(drift * (elapsedNs - anchorNs));
    }

    /** Estimated uncertainty (one sigma-ish) at a boot-clock time, NaN when not synced. */
    public double uncertaintyNs(long elapsedNs) {
        if (source == SRC_SYSTEM) return Double.NaN;
        double age = Math.abs(elapsedNs - anchorNs);
        return uncNs + age * (driftKnown ? TRACKED : FREE_RUN);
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

    public long anchorNs() {
        return anchorNs;
    }

    public void reset() {
        source = SRC_SYSTEM;
        drift = 0;
        driftKnown = false;
        dCount = fixCount = 0;
        kOn = false;
        leap = -1;
    }

    // ------------------------------------------------------------------ keeping it across app restarts

    /** The anchor and drift as text; valid only within the same boot (the caller adds the boot count). */
    public String save() {
        if (source == SRC_SYSTEM) return "";
        return offsetNs + "," + anchorNs + "," + uncNs + "," + drift + "," + driftKnown;
    }

    /** Restores a saved anchor as holdover, if the boot clock has not gone back since. */
    public boolean restore(String s, long elapsedNowNs) {
        try {
            String[] p = s.split(",");
            long at = Long.parseLong(p[1]);
            if (at > elapsedNowNs) return false;
            source = SRC_RESTORED;
            offsetNs = Long.parseLong(p[0]);
            anchorNs = at;
            uncNs = Double.parseDouble(p[2]);
            drift = Double.parseDouble(p[3]);
            driftKnown = Boolean.parseBoolean(p[4]);
            dCount = 0;
            addDriftSample(at, offsetNs);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
