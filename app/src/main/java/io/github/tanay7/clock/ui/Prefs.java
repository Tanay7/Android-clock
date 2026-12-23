package io.github.tanay7.clock.ui;

import android.content.Context;
import android.content.SharedPreferences;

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
    String topZone() { return sp.getString("topZone", "UTC"); }
    String gpsZone() { return sp.getString("gpsZone", ""); }
    String sync() { return sp.getString("sync", ""); }
    int syncBoot() { return sp.getInt("syncBoot", -1); }
    int tab() { return sp.getInt("tab", 0); }

    /** "America/New_York" → "New York". */
    public static String city(String id) {
        // old names the phone may still use: Asia/Calcutta → Asia/Kolkata, Asia/Saigon → Asia/Ho_Chi_Minh
        try {
            String iana = android.icu.util.TimeZone.getIanaID(id);
            if (iana != null && !iana.isEmpty() && !iana.equals("Etc/Unknown")) id = iana;
        } catch (RuntimeException | LinkageError ignored) {
            // no ICU (plain JVM)
        }
        if (id.equals("UTC") || id.startsWith("Etc/")) return id.replace("Etc/", "");
        return id.substring(id.lastIndexOf('/') + 1).replace('_', ' ');
    }

    public String zone(int slot) {
        return sp.getString("zone" + slot, DEFAULT_ZONES[slot]);
    }

    void put(String k, int v) { sp.edit().putInt(k, v).apply(); }
    void put(String k, boolean v) { sp.edit().putBoolean(k, v).apply(); }
    void put(String k, String v) { sp.edit().putString(k, v).apply(); }

    /** Changes when anything that needs the screen rebuilt changes. */
    String signature() {
        return theme() + "/" + accent() + "/" + font();
    }
}
