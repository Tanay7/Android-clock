package io.github.tanay7.clock.gnss;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.GnssCapabilities;
import android.location.GnssClock;
import android.location.GnssMeasurementRequest;
import android.location.GnssMeasurementsEvent;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.location.LocationRequest;
import android.os.SystemClock;

import java.util.concurrent.Executor;

import io.github.tanay7.clock.core.ClockModel;
import io.github.tanay7.clock.core.TimeMath;

/**
 * Reads time from the GNSS receiver only: no network, no NTP, no assistance servers asked for.
 *
 * <ol>
 * <li>Raw GNSS clock (receivers that share raw measurements): GPS time = TimeNanos − (FullBiasNanos +
 * BiasNanos), stamped with the boot clock.</li>
 * <li>Position fixes: the GNSS time of each fix (millisecond resolution) and its boot-clock stamp,
 * filtered for reporting delay in {@link ClockModel}.</li>
 * </ol>
 *
 * One per process, so the sync and its filters survive rotation, resizing and window changes.
 */
public final class GnssEngine {

    private static GnssEngine instance;

    public static synchronized GnssEngine get(Context c) {
        if (instance == null) instance = new GnssEngine(c.getApplicationContext());
        return instance;
    }

    /** Tests only: forget the engine (and its sync). */
    public static synchronized void reset() {
        if (instance != null) instance.stop();
        instance = null;
    }

    public interface Listener {
        void onGnss();
    }

    public static final String[] CONSTELLATIONS = {"Other", "GPS", "SBAS", "GLONASS", "QZSS", "BeiDou", "Galileo", "NavIC"};

    /**
     * Receiver times before 2026 are wrong: the app is newer. (Old firmware can report a date 1024
     * weeks early, when the GPS week number rolls over.)
     */
    private static final long EARLIEST_MS = 1_767_225_600_000L;

    private final Context app;
    private final LocationManager lm;
    private final Executor main;
    private final boolean gps;
    public final ClockModel model = new ClockModel();
    private Listener listener = () -> {};

    public boolean running, providerOn, rawUsable;
    public String rawNote = "waiting";
    public Location fix;
    public long fixElapsedNs;
    public int ttffMs = -1;
    public double rawUncNs = Double.NaN;
    public long startedElapsedNs;

    /** Whether a fix has come since the receiver was started. */
    public boolean fixedSinceStart() {
        return fix != null && fixElapsedNs >= startedElapsedNs;
    }

    /** Satellites from the last status callback. */
    public int satCount, satUsed;
    public int[] svid = new int[0], type = new int[0];
    public float[] cn0 = new float[0], elev = new float[0], azim = new float[0];
    public boolean[] used = new boolean[0];

    private GnssEngine(Context app) {
        this.app = app;
        this.lm = (LocationManager) app.getSystemService(Context.LOCATION_SERVICE);
        this.main = app.getMainExecutor();
        this.gps = lm != null && lm.getAllProviders().contains(LocationManager.GPS_PROVIDER);
    }

    public void listener(Listener l) {
        listener = l == null ? () -> {} : l;
    }

    public static boolean permitted(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public boolean hasGps() {
        return gps;
    }

    @SuppressLint("MissingPermission")
    public void start() {
        if (running || !gps || !permitted(app)) return;
        ttffMs = -1;
        awaitRaw();
        providerOn = lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
        try {
            // the receiver's last fix (from any app) gives a time at once, as holdover from that moment
            Location last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (last != null && plausible(last)) {
                model.seed(last.getTime(), last.getElapsedRealtimeNanos(), stampUncertainty(last), SystemClock.elapsedRealtimeNanos());
            }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, new LocationRequest.Builder(1000)
                    .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).setMinUpdateIntervalMillis(1000).build(),
                    main, location);
            lm.registerGnssStatusCallback(main, status);
            // full tracking: no duty cycling, so the receiver clock is measured every epoch
            try {
                lm.registerGnssMeasurementsCallback(new GnssMeasurementRequest.Builder().setFullTracking(true)
                        .setIntervalMillis(1000).build(), main, measurements);
            } catch (RuntimeException e) {
                lm.registerGnssMeasurementsCallback(main, measurements);
            }
            running = true;
            startedElapsedNs = SystemClock.elapsedRealtimeNanos();
        } catch (RuntimeException e) {
            stop();
        }
    }

    public void stop() {
        if (lm == null) return;
        for (Runnable off : new Runnable[]{() -> lm.removeUpdates(location), () -> lm.unregisterGnssStatusCallback(status),
                () -> lm.unregisterGnssMeasurementsCallback(measurements)}) {
            try {
                off.run();
            } catch (RuntimeException ignored) {
                // not registered
            }
        }
        running = false;
        lost("stopped");
    }

    /** No satellites and no raw clock, for the reason given. */
    private void lost(String why) {
        satCount = satUsed = 0;
        noRaw(why);
    }

    private void awaitRaw() {
        boolean supported = true;
        try {
            GnssCapabilities c = lm.getGnssCapabilities();
            supported = c == null || c.hasMeasurements();
        } catch (RuntimeException ignored) {
            // not known: wait for a reading
        }
        noRaw(supported ? "waiting" : "not supported by this receiver");
    }

    private void noRaw(String why) {
        rawUsable = false;
        rawNote = why;
    }

    /** A real satellite time with a boot-clock stamp that is not in the future. */
    private static boolean plausible(Location l) {
        return l.getTime() >= EARLIEST_MS && !l.isMock() && stampOk(l.getElapsedRealtimeNanos());
    }

    private static boolean stampOk(long elapsedNs) {
        return elapsedNs > 0 && elapsedNs < SystemClock.elapsedRealtimeNanos() + TimeMath.NS_PER_S;
    }

    /** The uncertainty of a fix's boot-clock stamp, 0 when not reported. */
    private static double stampUncertainty(Location l) {
        return l.hasElapsedRealtimeUncertaintyNanos() ? l.getElapsedRealtimeUncertaintyNanos() : 0;
    }

    private final LocationListener location = new LocationListener() {
        @Override public void onLocationChanged(Location l) {
            if (l == null || !plausible(l)) return;
            fix = l;
            fixElapsedNs = l.getElapsedRealtimeNanos();
            model.addFix(l.getTime(), fixElapsedNs, stampUncertainty(l));
            listener.onGnss();
        }

        @Override public void onProviderEnabled(String p) {
            providerOn = true;
            awaitRaw();
            listener.onGnss();
        }

        @Override public void onProviderDisabled(String p) {
            providerOn = false;
            lost("location off");
            listener.onGnss();
        }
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
        @Override public void onGnssMeasurementsReceived(GnssMeasurementsEvent ev) {
            GnssClock k = ev.getClock();
            if (!k.hasFullBiasNanos()) {
                noRaw("no GPS time yet");
                return;
            }
            if (!k.hasElapsedRealtimeNanos() || !stampOk(k.getElapsedRealtimeNanos())) {
                noRaw("no boot-clock stamp");
                return;
            }
            long el = k.getElapsedRealtimeNanos();
            double bias = k.hasBiasNanos() ? k.getBiasNanos() : 0;
            long gpsNs = k.getTimeNanos() - k.getFullBiasNanos() - Math.round(bias);
            double unc = k.hasBiasUncertaintyNanos() ? k.getBiasUncertaintyNanos() : 1000;
            if (k.hasElapsedRealtimeUncertaintyNanos()) unc = Math.hypot(unc, k.getElapsedRealtimeUncertaintyNanos());
            // Only trust it while a recent fix agrees: before that the receiver's time can be an
            // unchecked estimate, or its leap seconds wrong.
            if (fix == null || el - fixElapsedNs > 30 * TimeMath.NS_PER_S) {
                noRaw("waiting for a fix to confirm");
                return;
            }
            int receiver = k.hasLeapSecond() ? k.getLeapSecond() : -1;
            int leap = TimeMath.agreeingLeap(gpsNs, receiver, fix.getTime() * TimeMath.NS_PER_MS + (el - fixElapsedNs));
            if (leap < 0) {
                noRaw("disagrees with fix, unused");
                return;
            }
            if (!(unc <= 1e6)) { // also when it is not a number
                noRaw("too uncertain, unused");
                return;
            }
            rawUsable = true;
            rawNote = "locked";
            rawUncNs = unc;
            model.addRaw(TimeMath.unixNanosFromGps(gpsNs, leap), el, unc, leap == receiver ? receiver : -1);
            listener.onGnss();
        }
    };
}
