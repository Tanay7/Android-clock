package io.github.tanay7.clock.ui;

import android.content.Context;
import android.content.SharedPreferences;

/** Settings, kept on the phone only. */
final class Prefs {

    static final int ZONE_DEVICE = 0, ZONE_GPS = 1, ZONE_FIXED = 2;
    static final String[] FONTS = {"Mono", "Inter (tabular)", "Condensed", "Light"};

    final SharedPreferences sp;

    Prefs(Context c) {
        sp = c.getSharedPreferences("clock", Context.MODE_PRIVATE);
    }

    int theme() { return sp.getInt("theme", Appearance.DEFAULT_THEME); }
    int accent() { return sp.getInt("accent", Appearance.DEFAULT_ACCENT); }
    int font() { return sp.getInt("font", 0); }
    boolean h24() { return sp.getBoolean("h24", true); }
    boolean millis() { return sp.getBoolean("millis", true); }
    boolean keepOn() { return sp.getBoolean("keepOn", true); }
    /** Shows the time the frame will have when it reaches the screen, one refresh later. */
    boolean displayLead() { return sp.getBoolean("lead", true); }
    int zoneMode() { return sp.getInt("zoneMode", ZONE_DEVICE); }
    String zoneId() { return sp.getString("zoneId", "UTC"); }
    String gpsZone() { return sp.getString("gpsZone", ""); }
    String world() { return sp.getString("world", "UTC,America/New_York,Europe/London,Asia/Kolkata,Asia/Tokyo"); }
    String sync() { return sp.getString("sync", ""); }
    int syncBoot() { return sp.getInt("syncBoot", -1); }

    void put(String k, int v) { sp.edit().putInt(k, v).apply(); }
    void put(String k, boolean v) { sp.edit().putBoolean(k, v).apply(); }
    void put(String k, String v) { sp.edit().putString(k, v).apply(); }

    /** Changes when anything that needs the screen rebuilt changes. */
    String signature() {
        return theme() + "/" + accent() + "/" + font();
    }
}
