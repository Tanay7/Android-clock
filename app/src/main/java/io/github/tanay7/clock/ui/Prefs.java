package io.github.tanay7.clock.ui;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.TimeZone;

/** Settings, kept on the phone only. */
public final class Prefs {

    /** What the top card shows: UTC, the phone's zone, the zone at the GPS position or a chosen one. */
    static final int TOP_UTC = 0, TOP_DEVICE = 1, TOP_GPS = 2, TOP_FIXED = 3;
    static final String[] FONTS = {"Inter", "Mono", "Condensed", "Light"};
    /** The four zones on the Clock screen and the home-screen widget. */
    static final String[] DEFAULT_ZONES = {"Asia/Kolkata", "Europe/Dublin", "America/Denver", "America/Chicago"};

    final SharedPreferences sp;

    public Prefs(Context c) {
        sp = c.getSharedPreferences("clock", Context.MODE_PRIVATE);
    }

    int theme() { return sp.getInt("theme", Appearance.DEFAULT_THEME); }
    int accent() { return sp.getInt("accent", Appearance.DEFAULT_ACCENT); }
    int font() { return sp.getInt("font", 0); }
    public boolean h24() { return sp.getBoolean("h24", false); }
    boolean millis() { return sp.getBoolean("millis", true); }
    boolean keepOn() { return sp.getBoolean("keepOn", true); }
    /** Shows the time each frame will have when it reaches the screen. */
    boolean displayLead() { return sp.getBoolean("lead", true); }
    /** Asks for the display's highest refresh rate: shorter frames, so the time seen is closer. */
    boolean maxHz() { return sp.getBoolean("maxHz", true); }
    int topMode() { return sp.getInt("topMode", TOP_UTC); }
    String topZone() { return known(sp.getString("topZone", "UTC"), "UTC"); }
    /** The zone at the last GPS position, "" before the first. */
    String gpsZone() { return known(sp.getString("gpsZone", ""), ""); }
    String sync() { return sp.getString("sync", ""); }
    int syncBoot() { return sp.getInt("syncBoot", -1); }
    int tab() { return sp.getInt("tab", 0); }
    /** Whether the location permission has been asked for. */
    boolean asked() { return sp.getBoolean("asked", false); }

    /**
     * "America/New_York" → "New York"; "Etc/GMT+9", which is nine hours behind UTC, → "UTC−9". (A bare
     * "GMT+09:00" is nine hours ahead and stays as it is.)
     */
    public static String city(String id) {
        // old names the phone may still use: Asia/Calcutta → Asia/Kolkata, Asia/Saigon → Asia/Ho_Chi_Minh
        try {
            String iana = android.icu.util.TimeZone.getIanaID(id);
            if (iana != null && !iana.isEmpty() && !iana.equals("Etc/Unknown")) id = iana;
        } catch (RuntimeException | LinkageError ignored) {
            // no ICU (plain JVM)
        }
        if (id.startsWith("Etc/GMT+")) return "UTC\u2212" + id.substring(8);
        if (id.startsWith("Etc/GMT-")) return "UTC+" + id.substring(8);
        return id.substring(id.lastIndexOf('/') + 1).replace('_', ' ');
    }

    public String zone(int slot) {
        return known(sp.getString("zone" + slot, DEFAULT_ZONES[slot]), DEFAULT_ZONES[slot]);
    }

    /** The id, or the other when this phone does not know it (it would silently show GMT). */
    private static String known(String id, String other) {
        return TimeZone.getTimeZone(id).getID().equals(id) ? id : other;
    }

    void put(String k, int v) { sp.edit().putInt(k, v).apply(); }
    void put(String k, boolean v) { sp.edit().putBoolean(k, v).apply(); }
    void put(String k, String v) { sp.edit().putString(k, v).apply(); }
}
