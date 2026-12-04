package io.github.tanay7.clock.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.TypedArray;

import io.github.tanay7.clock.R;

/**
 * Backgrounds and accent colours, the same set as Budget Tracker (its themes.xml and accents.xml):
 * a background theme with an accent overlay applied on top.
 */
final class Appearance {

    private Appearance() {}

    /** Kraft paper with Emerald by default. */
    static final int DEFAULT_THEME = 47, DEFAULT_ACCENT = 12; // Kraft paper, Emerald

    static final int[] THEME_NAMES = {R.string.theme_system, R.string.theme_light, R.string.theme_dark,
            R.string.theme_black, R.string.theme_midnight, R.string.theme_sepia, R.string.theme_off_white,
            R.string.theme_sage, R.string.theme_mist, R.string.theme_parchment, R.string.theme_old_paper,
            R.string.theme_walnut, R.string.theme_blush, R.string.theme_peach, R.string.theme_clay,
            R.string.theme_butter, R.string.theme_moss, R.string.theme_mint, R.string.theme_seafoam,
            R.string.theme_powder_blue, R.string.theme_lavender, R.string.theme_orchid, R.string.theme_stone,
            R.string.theme_dove, R.string.theme_forest, R.string.theme_deep_sea, R.string.theme_plum,
            R.string.theme_burgundy, R.string.theme_olive_night, R.string.theme_graphite, R.string.theme_seashell,
            R.string.theme_pistachio, R.string.theme_adobe, R.string.theme_glacier, R.string.theme_periwinkle,
            R.string.theme_wisteria, R.string.theme_rose_quartz, R.string.theme_fog, R.string.theme_twilight,
            R.string.theme_pine, R.string.theme_ember, R.string.theme_aubergine, R.string.theme_storm, R.string.theme_fern,
            R.string.theme_navy,
            // 6.5: Old paper, 2, 3 and 4 shades darker
            R.string.theme_aged_paper, R.string.theme_antique_paper, R.string.theme_kraft_paper,
            // 6.6: from the tiles of a theme collection, and High contrast
            R.string.theme_rose_clay, R.string.theme_apricot, R.string.theme_celadon, R.string.theme_sea_mist, R.string.theme_khaki, R.string.theme_sage_leaf, R.string.theme_lilac, R.string.theme_dusty_rose, R.string.theme_cornflower, R.string.theme_iris, R.string.theme_high_contrast};

    private static final int[] THEME_STYLES = {0, R.style.Theme_Clock_Light, R.style.Theme_Clock_Dark,
            R.style.Theme_Clock_Black, R.style.Theme_Clock_Midnight, R.style.Theme_Clock_Sepia,
            R.style.Theme_Clock_OffWhite, R.style.Theme_Clock_Sage, R.style.Theme_Clock_Mist,
            R.style.Theme_Clock_Parchment, R.style.Theme_Clock_OldPaper, R.style.Theme_Clock_Walnut,
            R.style.Theme_Clock_Blush, R.style.Theme_Clock_Peach, R.style.Theme_Clock_Clay,
            R.style.Theme_Clock_Butter, R.style.Theme_Clock_Moss, R.style.Theme_Clock_Mint,
            R.style.Theme_Clock_Seafoam, R.style.Theme_Clock_PowderBlue, R.style.Theme_Clock_Lavender,
            R.style.Theme_Clock_Orchid, R.style.Theme_Clock_Stone, R.style.Theme_Clock_Dove,
            R.style.Theme_Clock_Forest, R.style.Theme_Clock_DeepSea, R.style.Theme_Clock_Plum,
            R.style.Theme_Clock_Burgundy, R.style.Theme_Clock_OliveNight, R.style.Theme_Clock_Graphite,
            R.style.Theme_Clock_Seashell, R.style.Theme_Clock_Pistachio, R.style.Theme_Clock_Adobe,
            R.style.Theme_Clock_Glacier, R.style.Theme_Clock_Periwinkle, R.style.Theme_Clock_Wisteria,
            R.style.Theme_Clock_RoseQuartz, R.style.Theme_Clock_Fog, R.style.Theme_Clock_Twilight,
            R.style.Theme_Clock_Pine, R.style.Theme_Clock_Ember, R.style.Theme_Clock_Aubergine,
            R.style.Theme_Clock_Storm, R.style.Theme_Clock_Fern, R.style.Theme_Clock_Navy,
            R.style.Theme_Clock_AgedPaper, R.style.Theme_Clock_AntiquePaper, R.style.Theme_Clock_KraftPaper,
            R.style.Theme_Clock_RoseClay, R.style.Theme_Clock_Apricot, R.style.Theme_Clock_Celadon, R.style.Theme_Clock_SeaMist, R.style.Theme_Clock_Khaki, R.style.Theme_Clock_SageLeaf, R.style.Theme_Clock_Lilac, R.style.Theme_Clock_DustyRose, R.style.Theme_Clock_Cornflower, R.style.Theme_Clock_Iris, R.style.Theme_Clock_HighContrast};

    private static final int[] DARK_THEMES = {2, 3, 4,
            11, 24, 25, 26, 27, 28, 29, 38, 39, 40, 41, 42, 43, 44,
            58};

    static final int[][] THEME_GROUPS = {
            {0, 1, 2, 3, 4, 5},
            {6, 7, 8, 9, 10, 45, 46, 47, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 30, 31, 32, 33, 34, 35, 36, 37, 48, 49, 50, 51, 52, 53, 54, 55, 56, 57},
            {11, 24, 25, 26, 27, 28, 29, 38, 39, 40, 41, 42, 43, 44, 58}};
    static final int[] THEME_GROUP_NAMES = {R.string.theme_group_classic, R.string.theme_group_light,
            R.string.theme_group_dark};

    /** The accent each background is designed with, or -1 to keep the chosen one. */
    static final int[] MATCHING_ACCENT = {-1, -1, -1, -1, -1, -1, 24, 22,
            23, 20, 18, 21,
            25, 20, 18, 24,
            22, 26, 23, 16,
            29, 19, 17, 1,
            26, 28, 29, 27,
            21, 27,
            // 6.3
            30, 35, 32, 38,
            39, 40, 31, 37,
            42, 27, 8, 43,
            28, 10, 9,
            // 6.5: the darker Old papers keep its coffee
            18, 18, 18,
            // 6.6: each tile's own accent (Coffee and Wine where one was already as good as the same)
            45, 45, 46, 47, 48, 18, 31, 31, 49, 50, 51};

    static final int[] ACCENT_STYLES = {R.style.Accent_Blue, R.style.Accent_Indigo, R.style.Accent_Violet,
            R.style.Accent_Purple, R.style.Accent_Pink, R.style.Accent_Rose, R.style.Accent_Red,
            R.style.Accent_Orange, R.style.Accent_Amber, R.style.Accent_Gold, R.style.Accent_Lime,
            R.style.Accent_Green, R.style.Accent_Emerald, R.style.Accent_Teal, R.style.Accent_Cyan,
            R.style.Accent_Sky, R.style.Accent_Ocean, R.style.Accent_Slate, R.style.Accent_Coffee,
            R.style.Accent_Berry, R.style.Accent_Terracotta, R.style.Accent_Ochre, R.style.Accent_Sage,
            R.style.Accent_Peacock, R.style.Accent_Ink, R.style.Accent_Rosewood, R.style.Accent_Jade,
            R.style.Accent_Coral, R.style.Accent_Lagoon, R.style.Accent_Lilac, R.style.Accent_Ruby, R.style.Accent_Wine,
            R.style.Accent_Mahogany, R.style.Accent_Cocoa, R.style.Accent_Bronze, R.style.Accent_Olive,
            R.style.Accent_Evergreen, R.style.Accent_Spruce, R.style.Accent_Cerulean, R.style.Accent_Royal,
            R.style.Accent_Grape, R.style.Accent_Amethyst, R.style.Accent_Fuchsia, R.style.Accent_Mauve,
            R.style.Accent_Onyx, R.style.Accent_NavyInk, R.style.Accent_Oxblood, R.style.Accent_Walnut, R.style.Accent_Plum, R.style.Accent_DeepIndigo, R.style.Accent_DeepPlum, R.style.Accent_SignalBlue};

    static final String[] ACCENT_NAMES = {
            "Blue", "Indigo", "Violet", "Purple", "Pink", "Rose", "Red", "Orange", "Amber", "Gold",
            "Lime", "Green", "Emerald", "Teal", "Cyan", "Sky", "Ocean", "Slate", "Coffee", "Berry",
            "Terracotta", "Ochre", "Sage", "Peacock", "Ink",
            "Rosewood", "Jade", "Coral", "Lagoon", "Lilac",
            "Ruby", "Wine", "Mahogany", "Cocoa", "Bronze", "Olive", "Evergreen", "Spruce", "Cerulean", "Royal",
            "Grape", "Amethyst", "Fuchsia", "Mauve", "Onyx",
            "Navy ink", "Oxblood", "Walnut", "Plum", "Deep indigo", "Deep plum", "Signal blue",
    };

    static int themeStyle(Context c, int theme) {
        if (theme > 0 && theme < THEME_STYLES.length) return THEME_STYLES[theme];
        return systemNight(c) ? R.style.Theme_Clock_Dark : R.style.Theme_Clock_Light;
    }

    static boolean isDark(Context c, int theme) {
        if (theme <= 0 || theme >= THEME_STYLES.length) return systemNight(c);
        for (int t : DARK_THEMES) if (t == theme) return true;
        return false;
    }

    static int accentStyle(int accent) {
        return ACCENT_STYLES[accent >= 0 && accent < ACCENT_STYLES.length ? accent : 0];
    }

    /** Applies the chosen background and accent; call before setContentView. */
    static void apply(Activity a, Prefs p) {
        a.setTheme(themeStyle(a, p.theme()));
        a.getTheme().applyStyle(accentStyle(p.accent()), true);
    }

    /** {background, text, accent} of a background theme, for the picker swatches. */
    static int[] swatch(Context c, int theme) {
        TypedArray t = c.obtainStyledAttributes(themeStyle(c, theme), new int[]{R.attr.cBg, R.attr.cText, R.attr.cPrimary});
        int[] r = {t.getColor(0, 0), t.getColor(1, 0), t.getColor(2, 0)};
        t.recycle();
        return r;
    }

    static int accentColor(Context c, int accent) {
        TypedArray t = c.obtainStyledAttributes(accentStyle(accent), new int[]{R.attr.cPrimary});
        int r = t.getColor(0, 0);
        t.recycle();
        return r;
    }

    private static boolean systemNight(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }
}
