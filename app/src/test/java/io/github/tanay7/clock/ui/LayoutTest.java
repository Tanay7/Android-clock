package io.github.tanay7.clock.ui;

import static org.junit.Assert.assertTrue;

import android.text.Layout;
import android.view.View;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.GraphicsMode;

/** No text is cut off: every text of both screens, on every size of screen, of text and in several languages. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LayoutTest extends Phone {

    private static final String[] SIZES = {"w320dp-h480dp-port-mdpi", "w360dp-h640dp-port-hdpi", "w411dp-h891dp-port-xxhdpi",
            "w600dp-h960dp-port-hdpi", "w673dp-h841dp-port-xhdpi", "w891dp-h411dp-land-xxhdpi", "w1280dp-h800dp-land-xhdpi"};

    @Test
    public void english() {
        nothingIsCutOff("en-rUS");
    }

    @Test
    public void german() {
        nothingIsCutOff("de");
    }

    @Test
    public void arabic() {
        nothingIsCutOff("ar-ldrtl");
    }

    @Test
    public void hindi() {
        nothingIsCutOff("hi");
    }

    private void nothingIsCutOff(String language) {
        allowLocation();
        Set<String> cut = new TreeSet<>();
        for (String size : SIZES) {
            for (float font : new float[]{0.85f, 1, 1.3f, 2}) {
                RuntimeEnvironment.setQualifiers(language + "-" + size);
                RuntimeEnvironment.setFontScale(font);
                Prefs p = new Prefs(app);
                p.put("h24", font == 1.3f);
                // the longest names, offsets and differences there are
                p.put("topMode", font == 1 ? Prefs.TOP_UTC : Prefs.TOP_FIXED);
                p.put("topZone", "America/Argentina/Buenos_Aires");
                p.put("zone1", "Pacific/Chatham");
                p.put("zone2", "Australia/Lord_Howe");
                MainActivity a = open();
                sky();
                for (int page = 0; page < 2; page++) {
                    a.show(page);
                    run(20);
                    run(20);
                    for (TextView t : texts(a.getWindow().getDecorView(), new ArrayList<>())) {
                        String why = cutOff(a, t);
                        if (why != null) cut.add(size + " text ×" + font + ": \"" + t.getText() + "\" " + why);
                    }
                }
                ctl.close();
                ctl = null;
            }
        }
        List<String> some = new ArrayList<>(cut);
        assertTrue(cut.size() + " cut off:\n" + String.join("\n", some.subList(0, Math.min(25, some.size()))), cut.isEmpty());
    }

    private static String cutOff(MainActivity a, TextView t) {
        for (Object p = t; p instanceof View; p = ((View) p).getParent()) if (((View) p).getVisibility() != View.VISIBLE) return null;
        if (t.length() == 0) return null;
        for (TextView[] card : a.clockPage().cards) if (card[0] == t) return null; // long city names end in "…"
        Layout l = t.getLayout();
        if (l == null) return "is not laid out";
        int w = t.getWidth() - t.getCompoundPaddingLeft() - t.getCompoundPaddingRight();
        int h = t.getHeight() - t.getCompoundPaddingTop() - t.getCompoundPaddingBottom();
        for (int i = 0; i < l.getLineCount(); i++) {
            if (l.getLineMax(i) > w + 1) return "is " + Math.round(l.getLineMax(i)) + " wide in " + w; // spaces at the end do not count
            if (l.getEllipsisCount(i) > 0) return "ends in …";
        }
        if (l.getHeight() > h + 1) return "is " + l.getHeight() + " high in " + h;
        return null;
    }
}
