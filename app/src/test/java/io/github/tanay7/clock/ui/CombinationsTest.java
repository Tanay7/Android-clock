package io.github.tanay7.clock.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.res.TypedArray;
import android.view.ContextThemeWrapper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import io.github.tanay7.clock.R;

/** Settings and colours in every combination. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CombinationsTest extends Phone {

    /** Every combination of the settings that change what is drawn, each opened and drawn on both pages. */
    @Test
    @Config(qualifiers = "w360dp-h640dp-port-hdpi")
    public void everyCombinationOfSettings() {
        allowLocation();
        int n = 0;
        for (int font = 0; font < Prefs.FONTS.length; font++) {
            for (int mode = Prefs.TOP_UTC; mode <= Prefs.TOP_FIXED; mode++) {
                for (int bits = 0; bits < 32; bits++) {
                    Prefs p = new Prefs(app);
                    p.put("font", font);
                    p.put("topMode", mode);
                    p.put("topZone", "Asia/Kathmandu");
                    p.put("h24", (bits & 1) != 0);
                    p.put("millis", (bits & 2) != 0);
                    p.put("lead", (bits & 4) != 0);
                    p.put("maxHz", (bits & 8) != 0);
                    p.put("keepOn", (bits & 16) != 0);
                    p.put("theme", n % Appearance.THEME_NAMES.length);
                    p.put("accent", n % Appearance.ACCENT_NAMES.length);
                    MainActivity a = open();
                    sky(1);
                    MonkeyTest.consistent(a, errorNs(a));
                    assertEquals(new String[]{"UTC", "America/Los_Angeles", "America/Los_Angeles", "Asia/Kathmandu"}[mode], a.home.getID());
                    if ((bits & 4) == 0) assertEquals(0, a.leadNs);
                    if (bits < 8) ScreensTest.draw(a); // the last two do not change the picture
                    a.show(1);
                    run(30);
                    if (bits < 8) ScreensTest.draw(a);
                    a.show(0);
                    ctl.close();
                    ctl = null;
                    n++;
                }
            }
        }
        assertEquals(512, n);
    }

    /** All 59 backgrounds with all 52 accents (3068): every colour is there and the text can be read. */
    @Test
    public void everyBackgroundWithEveryAccent() {
        int[] attrs = {R.attr.cBg, R.attr.cSurface, R.attr.cText, R.attr.cText2, R.attr.cOnPrimary, R.attr.cHeroStart, R.attr.cHeroEnd, R.attr.cPrimary};
        double least = 99, leastHero = 99;
        String worst = "", worstHero = "";
        for (int t = 0; t < Appearance.THEME_NAMES.length; t++) {
            for (int k = 0; k < Appearance.ACCENT_NAMES.length; k++) {
                Context c = new ContextThemeWrapper(app, Appearance.themeStyle(app, t));
                c.getTheme().applyStyle(Appearance.accentStyle(k), true);
                TypedArray a = c.obtainStyledAttributes(attrs);
                int[] v = new int[attrs.length];
                for (int i = 0; i < v.length; i++) {
                    assertTrue(t + "/" + k + " has no colour " + i, a.hasValue(i));
                    v[i] = a.getColor(i, 0);
                }
                a.recycle();
                String name = app.getString(Appearance.THEME_NAMES[t]) + " + " + Appearance.ACCENT_NAMES[k];
                double text = Math.min(Math.min(contrast(v[2], v[0]), contrast(v[2], v[1])), Math.min(contrast(v[3], v[0]), contrast(v[3], v[1])));
                double hero = Math.min(contrast(v[4], v[5]), contrast(v[4], v[6]));
                if (text < least) worst = name;
                if (hero < leastHero) worstHero = name;
                least = Math.min(least, text);
                leastHero = Math.min(leastHero, hero);
            }
        }
        if (System.getenv("VERBOSE") != null) System.out.println("CONTRAST text " + least + " " + worst + ", hero " + leastHero + " " + worstHero);
        assertTrue("text " + least + " " + worst, least >= 4.5);
        assertTrue("top card " + leastHero + " " + worstHero, leastHero >= 3);
    }

    /** WCAG contrast ratio. */
    private static double contrast(int a, int b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    private static double luminance(int c) {
        double l = 0;
        double[] w = {0.2126, 0.7152, 0.0722};
        for (int i = 0; i < 3; i++) {
            double v = ((c >> (16 - 8 * i)) & 0xFF) / 255.0;
            l += w[i] * (v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
        }
        return l;
    }
}
