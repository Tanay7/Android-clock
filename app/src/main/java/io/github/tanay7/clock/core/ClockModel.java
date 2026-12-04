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
    /** Raw clock readings are smoothed over the last 30 s (a weighted line through them). */
    static final int RAW_WINDOW = 30;
    static final long RAW_SPAN_NS = 30 * TimeMath.NS_PER_S;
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
    private final long[] rAt = new long[RAW_WINDOW], rOff = new long[RAW_WINDOW];
    private final double[] rUnc = new double[RAW_WINDOW];
    private int rCount, rNext, rDisc = Integer.MIN_VALUE;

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
     * A raw GNSS clock reading: UTC Unix ns at an elapsed time, with its uncertainty. Readings since the
     * receiver's last clock discontinuity, over the last 30 s, are fitted with a weighted line (weights
     * 1/σ²) so the boot-clock timestamp jitter averages out; the line's value now is the offset.
     */
    public void addRaw(long unixNs, long elapsedNs, double uncNs, int receiverLeap, int discontinuity) {
        lastRawNs = elapsedNs;
        leap = receiverLeap;
        if (discontinuity != rDisc) { // the receiver's clock restarted: earlier readings no longer line up
            rDisc = discontinuity;
            rCount = 0;
        }
        long off = unixNs - elapsedNs;
        rAt[rNext] = elapsedNs;
        rOff[rNext] = off;
        rUnc[rNext] = Math.max(1, uncNs);
        rNext = (rNext + 1) % RAW_WINDOW;
        if (rCount < RAW_WINDOW) rCount++;
        double sw = 0, sx = 0, sy = 0, sxx = 0, sxy = 0;
        int n = 0;
        for (int i = 0; i < rCount; i++) {
            if (elapsedNs - rAt[i] > RAW_SPAN_NS || rAt[i] > elapsedNs) continue;
            double w = 1 / (rUnc[i] * rUnc[i]), x = (rAt[i] - elapsedNs) / 1e9, y = rOff[i] - off;
            sw += w;
            sx += w * x;
            sy += w * y;
            sxx += w * x * x;
            sxy += w * x * y;
            n++;
        }
        double a = 0, b = 0, den = sw * sxx - sx * sx;
        if (n >= 3 && den > 0) {
            b = (sw * sxy - sx * sy) / den;
            a = (sy - b * sx) / sw;
        }
        double rss = 0;
        for (int i = 0; i < rCount; i++) {
            if (elapsedNs - rAt[i] > RAW_SPAN_NS || rAt[i] > elapsedNs) continue;
            double x = (rAt[i] - elapsedNs) / 1e9, e = rOff[i] - off - a - b * x;
            rss += e * e / (rUnc[i] * rUnc[i]);
        }
        double unc = uncNs;
        if (n >= 3) { // the fit's own error at its end, never better than the scatter shows
            double se = 2 * Math.sqrt(1 / sw) * Math.max(1, Math.sqrt(rss / (n - 2)));
            unc = Math.min(uncNs, se);
        }
        set(SRC_GNSS_RAW, off + Math.round(a), elapsedNs, unc, true);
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
        dCount = fixCount = rCount = 0;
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
