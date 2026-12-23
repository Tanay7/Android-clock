package io.github.tanay7.clock.system;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.util.SizeF;
import android.util.TypedValue;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import android.widget.TextClock;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowSystemClock;

import io.github.tanay7.clock.R;
import io.github.tanay7.clock.ui.Prefs;

/** The home-screen widget shows the four zones from the app, in both of its layouts. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
public class WidgetTest {

    private final Application app = RuntimeEnvironment.getApplication();

    private View inflate(int layout, int wDp, int hDp, String name) {
        FrameLayout parent = new FrameLayout(app);
        View v = ZonesWidget.layout(app, layout, 4).apply(app, parent);
        int w = px(wDp), h = px(hDp);
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        if (System.getenv("SCREENSHOTS") != null) {
            Bitmap b = Bitmap.createBitmap(w + px(24), h + px(24), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.drawColor(0xFF3A5A7A); // a wallpaper
            c.translate(px(12), px(12));
            v.draw(c);
            File dir = new File(System.getenv("SCREENSHOTS"));
            dir.mkdirs();
            try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
                b.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
        return v;
    }

    private int px(int dp) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, app.getResources().getDisplayMetrics()));
    }

    @Test
    public void zonesFromTheApp() {
        ShadowSystemClock.advanceBy(Duration.ofMillis(1_796_406_087_000L)); // 2026-12-04
        Prefs p = new Prefs(app);
        app.getSharedPreferences("clock", 0).edit().putString("zone2", "Australia/Sydney").putBoolean("h24", false).commit();
        for (int[] l : new int[][]{{R.layout.widget_zones, 180, 170}, {R.layout.widget_zones_row, 360, 76}}) {
            View v = inflate(l[0], l[1], l[2], l[0] == R.layout.widget_zones ? "widget-grid" : "widget-row");
            assertEquals("Kolkata", ((TextView) v.findViewById(R.id.w_city0)).getText().toString());
            assertEquals("Sydney", ((TextView) v.findViewById(R.id.w_city2)).getText().toString());
            TextClock t = v.findViewById(R.id.w_time2);
            assertEquals("Australia/Sydney", t.getTimeZone());
            assertEquals("h:mm a", t.getFormat12Hour().toString());
            assertTrue(p.zone(3).equals("America/Chicago"));
        }
    }

    /** Every size the launcher can give: two rows when there is height, else as many zones as fit. */
    @Test
    public void layoutForEverySize() {
        RemoteViews all = ZonesWidget.views(app);
        Set<RemoteViews> seen = new HashSet<>();
        for (int w = 110; w <= 900; w += 10) {
            for (int h = 40; h <= 700; h += 10) {
                RemoteViews chosen = all.getRemoteViewsToApply(app, new SizeF(w, h));
                boolean grid = chosen.getLayoutId() == R.layout.widget_zones;
                assertEquals(w + "×" + h, w >= 140 && h >= 110, grid);
                if (grid || !seen.add(chosen)) continue;
                View v = chosen.apply(app, new FrameLayout(app));
                assertEquals(w + "×" + h, w >= 270 ? View.VISIBLE : View.GONE, v.findViewById(R.id.w_zone3).getVisibility());
            }
        }
        assertEquals(2, seen.size()); // the row of two and the row of four
    }
}
