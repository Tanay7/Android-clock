package io.github.tanay7.clock.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Choreographer;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;
import java.util.function.LongSupplier;

import io.github.tanay7.clock.R;
import io.github.tanay7.clock.core.ClockModel;
import io.github.tanay7.clock.core.DstInfo;
import io.github.tanay7.clock.core.TimeMath;
import io.github.tanay7.clock.core.ZoneFinder;
import io.github.tanay7.clock.gnss.GnssEngine;
import io.github.tanay7.clock.system.ZonesWidget;

/**
 * Clock and Precision screens. Phones get a bottom navigation bar; wider windows (tablets, unfolded
 * foldables, landscape, desktop windows) get a navigation rail and two columns.
 */
public final class MainActivity extends Activity implements GnssEngine.Listener {

    private static final long MS = TimeMath.NS_PER_MS;
    private static final String[] TABS = {"Clock", "Precision"};
    private static final int[] TAB_ICONS = {R.drawable.ic_clock, R.drawable.ic_gps};
    private static volatile ZoneFinder finder;
    /** The phone's own wall clock in Unix nanoseconds (tests replace it). */
    static LongSupplier wallNs = MainActivity::phoneClock;

    Prefs prefs;
    Ui ui;
    GnssEngine engine;
    ClockModel model;
    private int bootCount, tab = -1;
    private ClockPage clock;
    private PrecisionPage precision;
    private FrameLayout pageFrame;
    private final List<View> navItems = new ArrayList<>();
    private OnBackInvokedCallback back;
    private AlertDialog dialog;

    // the current instant, shared with the pages
    boolean h24, showMs, lead;
    long el, utcNs, utcMs, sysOff, leadNs;
    double unc = Double.NaN;
    int src;
    /** Why the satellites cannot be read, or null. */
    String problem;
    TimeZone home = TimeZone.getDefault();
    private String homeId;
    DstInfo dst;
    ZoneFinder.Result gpsZone;

    private boolean framing;
    private long lastNow, lastTickMs, lastSecond = Long.MIN_VALUE;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Choreographer.VsyncCallback vsync = this::onVsync;
    private final Runnable nextFrame = () -> {
        if (framing) Choreographer.getInstance().postVsyncCallback(vsync);
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = new Prefs(this);
        Appearance.apply(this, prefs);
        ui = new Ui(this, prefs.font());
        engine = GnssEngine.get(this);
        model = engine.model;
        bootCount = Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        if (!model.synced() && bootCount >= 0 && bootCount == prefs.syncBoot() && !prefs.sync().isEmpty()) {
            model.restore(prefs.sync(), SystemClock.elapsedRealtimeNanos());
        }
        resolveHome();
        dst = new DstInfo(home.getID(), Math.floorDiv(wallNs.getAsLong(), MS));
        build();
        if (finder == null) {
            new Thread(() -> {
                try (InputStream in = getAssets().open("tzgrid.bin")) {
                    finder = new ZoneFinder(in);
                    runOnUiThread(this::onGnss);
                } catch (Exception ignored) {
                    // no offline map: the GPS zone stays off
                }
            }, "tzgrid").start();
        }
        if (saved == null && !prefs.asked() && engine.hasGps() && !GnssEngine.permitted(this)) askPermission();
    }

    @Override protected void onStart() {
        super.onStart();
        applyPrefs();
        resolveHome();
        clock.loadZones();
        engine.listener(this);
        engine.start();
        framing = true;
        Choreographer.getInstance().postVsyncCallback(vsync);
    }

    @Override protected void onStop() {
        super.onStop();
        framing = false;
        Choreographer.getInstance().removeVsyncCallback(vsync);
        handler.removeCallbacks(nextFrame);
        engine.listener(null);
        if (!isChangingConfigurations()) engine.stop(); // keep tracking through a rotation or resize
        prefs.put("sync", model.save());
        prefs.put("syncBoot", bootCount);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (dialog != null) dialog.dismiss();
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (results.length > 0) prefs.put("asked", true); // none: the question was cancelled
        if (framing) engine.start();
        refresh();
    }

    private void applyPrefs() {
        h24 = prefs.h24();
        showMs = prefs.millis();
        lead = prefs.displayLead();
        if (prefs.keepOn()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        int mode = prefs.maxHz() ? fastestMode() : 0;
        if (lp.preferredDisplayModeId != mode) {
            lp.preferredDisplayModeId = mode;
            getWindow().setAttributes(lp);
        }
    }

    /** The window's display, or null when there is none yet. */
    Display display() {
        try {
            return getDisplay();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The display mode with the highest refresh rate at the current resolution (e.g. 120 Hz). */
    private int fastestMode() {
        Display d = display();
        if (d == null) return 0;
        Display.Mode best = d.getMode();
        for (Display.Mode m : d.getSupportedModes()) {
            if (m.getPhysicalWidth() == best.getPhysicalWidth() && m.getPhysicalHeight() == best.getPhysicalHeight()
                    && m.getRefreshRate() > best.getRefreshRate()) best = m;
        }
        return best.getModeId();
    }

    // ------------------------------------------------------------------ layout

    private void build() {
        boolean wide = Ui.widthDp(this) >= 600;
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(ui.bg);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        frame.addView(body);
        LinearLayout main = ui.column();

        LinearLayout bar = ui.row();
        bar.setPadding(ui.dp(20), 0, ui.dp(8), 0);
        bar.setMinimumHeight(ui.dp(60));
        TextView title = ui.text(getString(R.string.app_name), 22, ui.text, true);
        bar.addView(title, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        ImageButton gear = new ImageButton(this);
        gear.setImageResource(R.drawable.ic_settings);
        gear.setImageTintList(ColorStateList.valueOf(ui.text));
        gear.setBackgroundResource(R.drawable.bg_drawer_item);
        gear.setContentDescription("Settings");
        gear.setOnClickListener(v -> settings());
        bar.addView(gear, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        main.addView(bar, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));

        pageFrame = new FrameLayout(this);
        main.addView(pageFrame, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        // two columns need the room for them, which large text takes away
        boolean columns = Ui.widthDp(this) >= 600 * Math.max(1, getResources().getConfiguration().fontScale);
        clock = new ClockPage(this, ui, columns);
        precision = new PrecisionPage(this, ui, columns);

        View nav = wide ? rail() : bottomNav();
        if (wide) {
            body.addView(nav, new LinearLayout.LayoutParams(Ui.WRAP, Ui.MATCH));
            body.addView(main, new LinearLayout.LayoutParams(0, Ui.MATCH, 1));
        } else {
            body.addView(main, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
            body.addView(nav, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        }
        setContentView(frame);

        // edge to edge (always on from Android 15): keep content clear of bars and cutouts
        final int navTop = nav.getPaddingTop(), navBottom = nav.getPaddingBottom();
        frame.setOnApplyWindowInsetsListener((v, in) -> {
            Insets b = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            bar.setPadding(ui.dp(20), b.top, ui.dp(8) + (wide ? b.right : 0), 0);
            if (wide) {
                nav.setPadding(b.left, navTop + b.top, 0, b.bottom);
                main.setPadding(0, 0, b.right, 0);
                clock.view.setPadding(0, 0, 0, b.bottom);
                precision.view.setPadding(0, 0, 0, b.bottom);
            } else {
                body.setPadding(b.left, 0, b.right, 0);
                nav.setPadding(0, navTop, 0, navBottom + b.bottom);
            }
            return in;
        });
        frame.requestApplyInsets();
        show(Math.max(0, Math.min(1, prefs.tab())));
    }

    private View bottomNav() {
        LinearLayout bar = ui.row();
        bar.setBackgroundColor(getColor(R.color.nav_bar));
        bar.setPadding(0, ui.dp(6), 0, ui.dp(6));
        bar.setElevation(ui.dp(3));
        for (int i = 0; i < TABS.length; i++) bar.addView(navItem(i), new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        return bar;
    }

    private View rail() {
        LinearLayout r = ui.column();
        r.setBackgroundColor(getColor(R.color.nav_bar));
        r.setGravity(Gravity.CENTER_HORIZONTAL);
        r.setPadding(0, ui.dp(72), 0, 0);
        r.setMinimumWidth(ui.dp(88));
        for (int i = 0; i < TABS.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(80), Ui.WRAP);
            lp.bottomMargin = ui.dp(10);
            r.addView(navItem(i), lp);
        }
        return r;
    }

    private View navItem(int i) {
        LinearLayout item = ui.column();
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        item.setPadding(0, ui.dp(4), 0, ui.dp(4));
        FrameLayout box = new FrameLayout(this);
        View pill = new View(this);
        pill.setBackgroundResource(R.drawable.bg_nav_indicator);
        box.addView(pill, new FrameLayout.LayoutParams(ui.dp(60), ui.dp(32), Gravity.CENTER));
        ImageView icon = new ImageView(this);
        icon.setImageResource(TAB_ICONS[i]);
        box.addView(icon, new FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.CENTER));
        item.addView(box, new LinearLayout.LayoutParams(ui.dp(64), ui.dp(32)));
        TextView label = ui.text(TABS[i], 12, ui.text2, true);
        label.setGravity(Gravity.CENTER);
        label.setPadding(0, ui.dp(4), 0, 0);
        item.addView(label, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        item.setMinimumHeight(ui.dp(56));
        item.setBackgroundResource(R.drawable.bg_drawer_item);
        item.setContentDescription(TABS[i]);
        item.setOnClickListener(v -> {
            if (tab == i) ((ScrollView) pageFrame.getChildAt(0)).smoothScrollTo(0, 0);
            else show(i);
        });
        navItems.add(item);
        return item;
    }

    ClockPage clockPage() {
        return clock;
    }

    void show(int i) {
        tab = i;
        prefs.put("tab", i);
        pageFrame.removeAllViews();
        View v = i == 0 ? clock.view : precision.view;
        pageFrame.addView(v, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        for (int k = 0; k < navItems.size(); k++) {
            LinearLayout item = (LinearLayout) navItems.get(k);
            boolean on = k == i;
            FrameLayout box = (FrameLayout) item.getChildAt(0);
            box.getChildAt(0).setSelected(on);
            ((ImageView) box.getChildAt(1)).setImageTintList(ColorStateList.valueOf(getColor(on ? R.color.on_primary_container : R.color.text2)));
            ((TextView) item.getChildAt(1)).setTextColor(on ? ui.text : ui.text2);
            item.setSelected(on);
        }
        // predictive back: from Precision, back goes to Clock first
        OnBackInvokedDispatcher d = getOnBackInvokedDispatcher();
        if (back != null) d.unregisterOnBackInvokedCallback(back);
        back = null;
        if (i != 0) {
            back = () -> show(0);
            d.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
        }
        refresh();
    }

    // ------------------------------------------------------------------ every frame

    private static long phoneClock() {
        Instant t = Instant.now();
        return t.getEpochSecond() * TimeMath.NS_PER_S + t.getNano();
    }

    /**
     * Times each frame for the moment it is expected on screen (the display's presentation time),
     * so the digits are right when they are seen, not when they were drawn.
     */
    private void onVsync(Choreographer.FrameData fd) {
        if (!framing) return;
        long now = SystemClock.elapsedRealtimeNanos();
        long at = now;
        if (lead) {
            try {
                long present = fd.getPreferredFrameTimeline().getExpectedPresentationTimeNanos();
                present += SystemClock.elapsedRealtimeNanos() - System.nanoTime(); // monotonic → boot clock
                at = shownAt(now, present, framePeriodNs(fd));
            } catch (RuntimeException ignored) {
                // no frame timeline: draw for now
            }
        }
        frame(at, now);
        // a clock that does not move (tests) would spin here: wait a frame's time instead
        if (now == lastNow) handler.postDelayed(nextFrame, 16);
        else Choreographer.getInstance().postVsyncCallback(vsync);
        lastNow = now;
    }

    /**
     * The moment to draw: the middle of the frame's time on screen, which halves the average error of
     * what is seen; now, if the display's time makes no sense.
     */
    static long shownAt(long now, long present, long period) {
        long middle = present + period / 2;
        return middle > now && middle - now < 250 * MS ? middle : now;
    }

    /** How long one frame stays on screen: the spacing of the display's next frame times. */
    private long framePeriodNs(Choreographer.FrameData fd) {
        Choreographer.FrameTimeline[] t = fd.getFrameTimelines();
        if (t != null && t.length >= 2) {
            long p = t[1].getExpectedPresentationTimeNanos() - t[0].getExpectedPresentationTimeNanos();
            if (p > MS && p < 100 * MS) return p;
        }
        Display d = display();
        float hz = d == null ? 60 : d.getRefreshRate();
        return Math.round(1e9 / (hz > 1 ? hz : 60));
    }

    void frame(long at, long now) {
        el = at;
        leadNs = at - now;
        if (!model.synced()) readPhoneClock();
        utcNs = model.utcNanos(el, sysOff);
        utcMs = Math.floorDiv(utcNs, MS);
        // the rest first, so that everything changes in the same frame as the digits
        long s = Math.floorDiv(utcMs, 1000);
        if (s != lastSecond) {
            lastSecond = s;
            second();
        } else if (tab == 1 && Math.abs(utcMs - lastTickMs) >= 100) {
            tick();
        }
        if (tab == 0) clock.frame(utcMs + dst.offsetMs);
        else precision.frame();
    }

    /** The phone's clock against the boot clock. */
    private void readPhoneClock() {
        sysOff = wallNs.getAsLong() - SystemClock.elapsedRealtimeNanos();
    }

    /** Updates everything at the next frame. */
    private void refresh() {
        lastSecond = Long.MIN_VALUE;
    }

    /** As each second begins. */
    private void second() {
        problem = findProblem();
        if (!topId().equals(homeId)) resolveHome(); // the phone may have changed its time zone
        if (!dst.covers(home.getID(), utcMs)) dst = new DstInfo(home.getID(), utcMs);
        read();
        if (tab == 0) {
            clock.second();
        } else {
            precision.tick();
            precision.second();
        }
    }

    /** Ten times a second, for the Precision page. */
    private void tick() {
        read();
        precision.tick();
    }

    private void read() {
        lastTickMs = utcMs;
        readPhoneClock();
        src = model.source(el);
        unc = model.uncertaintyNs(el);
    }

    int srcColor() {
        if (problem != null) return ui.bad;
        return src >= ClockModel.SRC_GNSS_FIX ? ui.good : src == ClockModel.SRC_RESTORED ? ui.warn : ui.bad;
    }

    private String findProblem() {
        if (!engine.hasGps()) return "This device has no GPS receiver, so the time shown is the phone's own clock.";
        if (!GnssEngine.permitted(this)) return "Allow precise location so the clock can read time from the satellites. Nothing leaves your phone: the app has no internet access.";
        if (engine.running && !engine.providerOn) return "Location is off. Turn it on to read time from the satellites.";
        return null;
    }

    String problemShort() {
        if (!engine.hasGps()) return "no GPS receiver";
        if (!GnssEngine.permitted(this)) return "precise location not allowed";
        return "location is off";
    }

    String problemAction() {
        if (!engine.hasGps()) return "";
        return !GnssEngine.permitted(this) ? "Allow precise location" : "Open location settings";
    }

    void fixSource() {
        if (!engine.hasGps()) return;
        if (GnssEngine.permitted(this)) {
            if (!engine.providerOn) open(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        } else if (prefs.asked() && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)) {
            // refused for good: Android no longer shows the question, only the app's settings can allow it
            open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
        } else {
            askPermission();
        }
    }

    private void open(Intent settings) {
        try {
            startActivity(settings);
        } catch (RuntimeException ignored) {
            // no such settings screen
        }
    }

    private void askPermission() {
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
    }

    // ------------------------------------------------------------------ zones

    @Override public void onGnss() {
        // the first sync, or location switched off or on: show it at once
        if (Double.isNaN(unc) || problem != null || !engine.providerOn) refresh();
        if (engine.fix == null || finder == null) return;
        ZoneFinder.Result r = finder.find(engine.fix.getLatitude(), engine.fix.getLongitude());
        if (r == null) return;
        gpsZone = r;
        if (!r.zone.equals(prefs.gpsZone())) {
            prefs.put("gpsZone", r.zone);
            if (prefs.topMode() == Prefs.TOP_GPS) resolveHome();
        }
    }

    /** The zone of the top card now. Until the first position, the GPS zone is the phone's. */
    private String topId() {
        int mode = prefs.topMode();
        if (mode == Prefs.TOP_FIXED) return prefs.topZone();
        if (mode == Prefs.TOP_GPS && !prefs.gpsZone().isEmpty()) return prefs.gpsZone();
        return mode == Prefs.TOP_DEVICE || mode == Prefs.TOP_GPS ? TimeZone.getDefault().getID() : "UTC";
    }

    void resolveHome() {
        homeId = topId();
        home = TimeZone.getTimeZone(homeId);
        refresh();
    }

    void pickZone(int slot) {
        dialog = ZonePicker.show(this, ui, "Time zone " + (slot + 1), utcMs, id -> {
            prefs.put("zone" + slot, id);
            clock.loadZones();
            ZonesWidget.updateAll(this);
            refresh();
        });
    }

    void topZone() {
        String device = TimeZone.getDefault().getID();
        String gps = prefs.gpsZone().isEmpty() ? "after the first fix" : prefs.gpsZone();
        String[] items = {"UTC", "Phone's time zone (" + device + ")", "From GPS position, offline (" + gps + ")", "Choose a time zone…"};
        dialog = new AlertDialog.Builder(this).setTitle("Top card").setSingleChoiceItems(items, prefs.topMode(), (d, which) -> {
            d.dismiss();
            if (which == Prefs.TOP_FIXED) {
                dialog = ZonePicker.show(this, ui, "Top card", utcMs, id -> {
                    prefs.put("topMode", Prefs.TOP_FIXED);
                    prefs.put("topZone", id);
                    resolveHome();
                });
            } else {
                prefs.put("topMode", which);
                resolveHome();
            }
        }).show();
    }

    // ------------------------------------------------------------------ settings

    private void settings() {
        String[] items = {
                "Background: " + getString(Appearance.THEME_NAMES[clamp(prefs.theme(), Appearance.THEME_NAMES.length)]),
                "Accent colour: " + Appearance.ACCENT_NAMES[clamp(prefs.accent(), Appearance.ACCENT_NAMES.length)],
                "Font for the time: " + Prefs.FONTS[clamp(prefs.font(), Prefs.FONTS.length)],
                "Top card: " + home.getID(),
                "24-hour clock: " + onOff(prefs.h24()),
                "Show milliseconds: " + onOff(prefs.millis()),
                "Keep the screen on: " + onOff(prefs.keepOn()),
                "Correct for display delay: " + onOff(prefs.displayLead()),
                "Highest refresh rate: " + onOff(prefs.maxHz()),
                "Forget the sync and drift",
                "How precise is it?"};
        dialog = new AlertDialog.Builder(this).setTitle("Settings").setItems(items, (d, which) -> {
            switch (which) {
                case 0: themes(); break;
                case 1: accents(); break;
                case 2:
                    dialog = new AlertDialog.Builder(this).setTitle("Font for the time").setSingleChoiceItems(Prefs.FONTS, prefs.font(), (dd, f) -> {
                        dd.dismiss();
                        prefs.put("font", f);
                        recreate();
                    }).show();
                    break;
                case 3: topZone(); break;
                case 4:
                    toggle("h24", !prefs.h24());
                    ZonesWidget.updateAll(this);
                    break;
                case 5: toggle("millis", !prefs.millis()); break;
                case 6: toggle("keepOn", !prefs.keepOn()); break;
                case 7: toggle("lead", !prefs.displayLead()); break;
                case 8: toggle("maxHz", !prefs.maxHz()); break;
                case 9:
                    model.reset();
                    prefs.put("sync", "");
                    refresh();
                    break;
                default: about();
            }
        }).show();
    }

    private void toggle(String key, boolean v) {
        prefs.put(key, v);
        applyPrefs();
        refresh();
        settings();
    }

    private static String onOff(boolean b) {
        return b ? "on" : "off";
    }

    private static int clamp(int v, int n) {
        return v >= 0 && v < n ? v : 0;
    }

    private void themes() {
        final List<Integer> order = new ArrayList<>();
        List<CharSequence> labels = new ArrayList<>();
        for (int g = 0; g < Appearance.THEME_GROUPS.length; g++) {
            for (int t : Appearance.THEME_GROUPS[g]) {
                int[] s = Appearance.swatch(this, t);
                SpannableString l = new SpannableString("██ ●  " + getString(Appearance.THEME_NAMES[t])
                        + (t == prefs.theme() ? "  ✓" : "") + "   · " + getString(Appearance.THEME_GROUP_NAMES[g]));
                l.setSpan(new ForegroundColorSpan(s[0] | 0xFF000000), 0, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                l.setSpan(new ForegroundColorSpan(s[1] | 0xFF000000), 3, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (t == prefs.theme()) l.setSpan(new StyleSpan(Typeface.BOLD), 0, l.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                order.add(t);
                labels.add(l);
            }
        }
        dialog = new AlertDialog.Builder(this).setTitle("Background").setItems(labels.toArray(new CharSequence[0]), (d, which) -> {
            int t = order.get(which);
            prefs.put("theme", t);
            if (Appearance.MATCHING_ACCENT[t] >= 0) prefs.put("accent", Appearance.MATCHING_ACCENT[t]);
            recreate();
        }).show();
    }

    private void accents() {
        CharSequence[] labels = new CharSequence[Appearance.ACCENT_NAMES.length];
        for (int i = 0; i < labels.length; i++) {
            SpannableString l = new SpannableString("●  " + Appearance.ACCENT_NAMES[i] + (i == prefs.accent() ? "  ✓" : ""));
            l.setSpan(new ForegroundColorSpan(Appearance.accentColor(this, i) | 0xFF000000), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            labels[i] = l;
        }
        dialog = new AlertDialog.Builder(this).setTitle("Accent colour").setItems(labels, (d, which) -> {
            prefs.put("accent", which);
            recreate();
        }).show();
    }

    private void about() {
        TextView t = ui.text("", 14, ui.text, false);
        t.setPadding(ui.dp(24), ui.dp(12), ui.dp(24), 0);
        t.setLineSpacing(0, 1.2f);
        t.setText("The time comes only from the satellites; until the first fix the phone's own clock is shown, marked as not synced. "
                + "The app has no internet access.\n\n"
                + "• GPS raw clock (receivers that share raw measurements): GPS time = TimeNanos − (FullBiasNanos + BiasNanos), "
                + "stamped with the phone's boot clock and filtered (a Kalman filter that follows the offset and "
                + "the rate of the phone's clock, and measures the readings' noise itself).\n\n"
                + "• GPS fix: each fix's satellite time (1 ms steps) with its boot-clock stamp; the least-delayed of "
                + "the last 60 is used. If the phone does not say how good that stamp is, ± 10 ms or more is shown.\n\n"
                + "• The ± figure comes from what the receiver reports and the noise seen. A constant delay inside the phone "
                + "cannot be measured without another reference.\n\n"
                + "• Holdover: between fixes, and with no signal until the phone restarts, the clock runs on the boot clock, "
                + "corrected for the crystal's drift measured against the satellites. The ± figure grows with time.\n\n"
                + "• Each frame shows the time of the middle of its moment on screen, at the display's highest refresh rate.\n\n"
                + "• Leap seconds come from the receiver when it reports them, otherwise from the built-in IERS table. "
                + "Time zones and daylight saving come from the phone's own time-zone database; the zone at your position "
                + "comes from a built-in map of zone borders.\n\n"
                + "• The home-screen widget shows the phone's own clock (widgets cannot read the satellites).");
        ScrollView s = new ScrollView(this);
        s.addView(t);
        dialog = new AlertDialog.Builder(this).setTitle("How precise is it?").setView(s).setPositiveButton("OK", null).show();
    }
}
