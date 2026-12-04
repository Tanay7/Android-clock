package io.github.tanay7.clock.gnss;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.GnssClock;
import android.location.GnssMeasurementsEvent;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import io.github.tanay7.clock.core.ClockModel;
import io.github.tanay7.clock.core.TimeMath;

/**
 * Reads time from the GNSS receiver only: no network, no NTP, no assistance servers asked for.
 *
 * <ol>
 * <li>Raw GNSS clock (Android 10+ with raw measurements): GPS time = TimeNanos − (FullBiasNanos +
 * BiasNanos), stamped by the receiver with the boot clock — sub-microsecond on good chips.</li>
 * <li>Position fixes: the GNSS time of each fix and the boot-clock time it was computed
 * (millisecond resolution), filtered for reporting delay in {@link ClockModel}.</li>
 * </ol>
 */
public final class GnssEngine {

    public interface Listener {
        void onGnss();
    }

    public static final String[] CONSTELLATIONS = {"UNK", "GPS", "SBAS", "GLO", "QZSS", "BDS", "GAL", "NAVIC"};

    private final LocationManager lm;
    private final ClockModel model;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());

    public boolean running, providerOn, rawSeen, rawUsable;
    public String rawNote = "waiting";
    public Location fix;
    public long fixElapsedNs;
    public int ttffMs = -1;
    public int leapFromReceiver = -1;
    public double rawBiasUncNs = Double.NaN;
    public int discontinuities = -1;
    public long startedElapsedNs;

    /** Satellites from the last status callback. */
    public int satCount, satUsed;
    public int[] svid = new int[0], type = new int[0];
    public float[] cn0 = new float[0], elev = new float[0], azim = new float[0];
    public boolean[] used = new boolean[0];

    public GnssEngine(Context c, ClockModel model, Listener listener) {
        this.lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        this.model = model;
        this.listener = listener;
    }

    public static boolean permitted(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public boolean hasGps() {
        return lm != null && lm.getAllProviders().contains(LocationManager.GPS_PROVIDER);
    }

    @SuppressLint("MissingPermission")
    public void start(Context c) {
        if (running || !permitted(c) || !hasGps()) return;
        providerOn = lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, location, Looper.getMainLooper());
            lm.registerGnssStatusCallback(status, main);
            lm.registerGnssMeasurementsCallback(measurements, main);
            running = true;
            startedElapsedNs = SystemClock.elapsedRealtimeNanos();
        } catch (RuntimeException e) {
            stop();
        }
    }

    public void stop() {
        if (lm == null) return;
        try {
            lm.removeUpdates(location);
            lm.unregisterGnssStatusCallback(status);
            lm.unregisterGnssMeasurementsCallback(measurements);
        } catch (RuntimeException ignored) {
            // not registered
        }
        running = false;
        satCount = satUsed = 0;
    }

    private final LocationListener location = new LocationListener() {
        @Override public void onLocationChanged(Location l) {
            if (l == null || l.getTime() <= 0) return;
            fix = l;
            fixElapsedNs = l.getElapsedRealtimeNanos();
            double unc = 0;
            if (Build.VERSION.SDK_INT >= 29 && l.hasElapsedRealtimeUncertaintyNanos()) {
                unc = l.getElapsedRealtimeUncertaintyNanos();
            }
            model.addFix(l.getTime(), fixElapsedNs, unc);
            listener.onGnss();
        }

        @Override public void onProviderEnabled(String p) {
            providerOn = true;
            listener.onGnss();
        }

        @Override public void onProviderDisabled(String p) {
            providerOn = false;
            listener.onGnss();
        }

        @Override public void onStatusChanged(String p, int s, Bundle b) {}
    };

    private final GnssStatus.Callback status = new GnssStatus.Callback() {
        @Override public void onFirstFix(int ttff) {
            ttffMs = ttff;
        }

        @Override public void onSatelliteStatusChanged(GnssStatus s) {
            int n = s.getSatelliteCount();
            int[] sv = new int[n], ty = new int[n];
            float[] c = new float[n], e = new float[n], a = new float[n];
            boolean[] u = new boolean[n];
            int inFix = 0;
            for (int i = 0; i < n; i++) {
                sv[i] = s.getSvid(i);
                ty[i] = s.getConstellationType(i);
                c[i] = s.getCn0DbHz(i);
                e[i] = s.getElevationDegrees(i);
                a[i] = s.getAzimuthDegrees(i);
                u[i] = s.usedInFix(i);
                if (u[i]) inFix++;
            }
            svid = sv;
            type = ty;
            cn0 = c;
            elev = e;
            azim = a;
            used = u;
            satCount = n;
            satUsed = inFix;
        }
    };

    private final GnssMeasurementsEvent.Callback measurements = new GnssMeasurementsEvent.Callback() {
        @Override public void onStatusChanged(int s) {
            if (s == STATUS_NOT_SUPPORTED) rawNote = "not supported by this receiver";
            else if (s == STATUS_LOCATION_DISABLED) rawNote = "location off";
            else if (Build.VERSION.SDK_INT >= 28 && s == STATUS_NOT_ALLOWED) rawNote = "not allowed";
        }

        @Override public void onGnssMeasurementsReceived(GnssMeasurementsEvent ev) {
            GnssClock k = ev.getClock();
            rawSeen = true;
            discontinuities = k.getHardwareClockDiscontinuityCount();
            if (!k.hasFullBiasNanos()) {
                rawNote = "no GPS time yet";
                return;
            }
            if (Build.VERSION.SDK_INT < 29 || !k.hasElapsedRealtimeNanos()) {
                rawNote = "no boot-clock stamp (Android 10+)";
                return;
            }
            double bias = k.hasBiasNanos() ? k.getBiasNanos() : 0;
            long gpsNs = k.getTimeNanos() - k.getFullBiasNanos() - Math.round(bias);
            int leap = k.hasLeapSecond() ? k.getLeapSecond() : -1;
            leapFromReceiver = leap;
            long unixNs = TimeMath.unixNanosFromGps(gpsNs, leap);
            long el = k.getElapsedRealtimeNanos();
            double unc = k.hasBiasUncertaintyNanos() ? k.getBiasUncertaintyNanos() : 1000;
            rawBiasUncNs = unc;
            if (k.hasElapsedRealtimeUncertaintyNanos()) {
                double e = k.getElapsedRealtimeUncertaintyNanos();
                unc = Math.sqrt(unc * unc + e * e);
            }
            // Only trust it once a fix this session agrees to within a second: before that the
            // receiver's time can be an unchecked estimate.
            if (fix == null || el - fixElapsedNs > 30 * TimeMath.NS_PER_S) {
                rawNote = "waiting for a fix to confirm";
                return;
            }
            long fixUnixNs = fix.getTime() * TimeMath.NS_PER_MS + (el - fixElapsedNs);
            if (Math.abs(unixNs - fixUnixNs) > TimeMath.NS_PER_S || unc > 1e6) {
                rawNote = "disagrees with fix, unused";
                rawUsable = false;
                return;
            }
            rawUsable = true;
            rawNote = "locked";
            model.addRaw(unixNs, el, unc, leap);
        }
    };
}
