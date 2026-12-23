package io.github.tanay7.clock.system;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;

import java.util.HashMap;
import java.util.Map;

import io.github.tanay7.clock.R;
import io.github.tanay7.clock.ui.MainActivity;
import io.github.tanay7.clock.ui.Prefs;

/**
 * Home-screen widget with the four time zones chosen on the Clock screen. Each time is a TextClock
 * set to its zone, so the launcher keeps it ticking (daylight saving included) with no updates from
 * the app. A 2×2 grid when there is height; on a short widget one row, of four when it is wide enough
 * and of the first two when not. The launcher picks the layout for its size, also while resizing.
 */
public final class ZonesWidget extends AppWidgetProvider {

    private static final int[] CITY = {R.id.w_city0, R.id.w_city1, R.id.w_city2, R.id.w_city3};
    private static final int[] TIME = {R.id.w_time0, R.id.w_time1, R.id.w_time2, R.id.w_time3};
    private static final int[] INFO = {R.id.w_info0, R.id.w_info1, R.id.w_info2, R.id.w_info3};

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        m.updateAppWidget(ids, views(c));
    }

    /** After the zones or the 12/24-hour setting change. */
    public static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;
        int[] ids = m.getAppWidgetIds(new ComponentName(c, ZonesWidget.class));
        if (ids != null && ids.length > 0) m.updateAppWidget(ids, views(c));
    }

    static RemoteViews views(Context c) {
        Map<SizeF, RemoteViews> sizes = new HashMap<>();
        // of those that fit, the launcher takes the one nearest in size: the wide grid is listed too, so
        // that a wide, tall widget is nearer to it than to the row
        sizes.put(new SizeF(110, 40), layout(c, R.layout.widget_zones_row, 2));
        sizes.put(new SizeF(270, 40), layout(c, R.layout.widget_zones_row, 4));
        sizes.put(new SizeF(140, 110), layout(c, R.layout.widget_zones, 4));
        sizes.put(new SizeF(270, 110), layout(c, R.layout.widget_zones, 4));
        return new RemoteViews(sizes);
    }

    static RemoteViews layout(Context c, int res, int columns) {
        Prefs prefs = new Prefs(c);
        String time = prefs.h24() ? "HH:mm" : "h:mm a";
        RemoteViews v = new RemoteViews(c.getPackageName(), res);
        for (int i = 0; i < 4; i++) {
            String zone = prefs.zone(i);
            v.setTextViewText(CITY[i], Prefs.city(zone));
            for (int id : new int[]{TIME[i], INFO[i]}) v.setString(id, "setTimeZone", zone);
            // the same pattern for both, so the app's 12/24-hour choice wins over the phone's
            v.setCharSequence(TIME[i], "setFormat24Hour", time);
            v.setCharSequence(TIME[i], "setFormat12Hour", time);
            v.setCharSequence(INFO[i], "setFormat24Hour", "EEE · z");
            v.setCharSequence(INFO[i], "setFormat12Hour", "EEE · z");
        }
        if (columns == 2) {
            v.setViewVisibility(R.id.w_zone2, View.GONE);
            v.setViewVisibility(R.id.w_zone3, View.GONE);
        }
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(c, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        return v;
    }
}
