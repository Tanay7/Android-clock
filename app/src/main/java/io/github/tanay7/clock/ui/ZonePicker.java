package io.github.tanay7.clock.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.text.Editable;
import android.text.SpannableString;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import io.github.tanay7.clock.core.DstInfo;
import io.github.tanay7.clock.core.TimeMath;

/** Every IANA zone in the phone's tz database, searchable by name, abbreviation or offset. */
final class ZonePicker {

    interface Picked {
        void zone(String id);
    }

    private ZonePicker() {}

    /** Abbreviations found so far, by language, zone and daylight saving: looking them up is slow. */
    private static final Map<String, String> NAMES = new ConcurrentHashMap<>();
    private static final Pattern LEADING_ZERO = Pattern.compile("([+-])0");

    /** One zone: its id and offset, its abbreviation once known, and the text searched. */
    private static final class Zone {
        final String id, offset, key;
        final TimeZone tz;
        final boolean dst;
        volatile String abbreviation;
        volatile String search;

        Zone(String id, long now, String language) {
            this.id = id;
            tz = TimeZone.getTimeZone(id);
            dst = tz.inDaylightTime(new Date(now));
            offset = "UTC" + TimeMath.offset(tz.getOffset(now));
            key = language + id + dst;
            abbreviation = NAMES.getOrDefault(key, "");
            index();
        }

        /** Offsets are found with and without the leading zero: "+05:30", "+5:30". */
        void index() {
            search = (id.replace('_', ' ') + " " + offset + " " + LEADING_ZERO.matcher(offset).replaceFirst("$1") + " " + abbreviation).toLowerCase(Locale.ROOT);
        }
    }

    /** Offsets and names are those at the given time (Unix ms). */
    static AlertDialog show(Context c, Ui ui, String title, long now, Picked picked) {
        String[] ids = TimeZone.getAvailableIDs();
        Arrays.sort(ids);
        final List<Zone> all = new ArrayList<>(ids.length);
        String language = Locale.getDefault().toLanguageTag() + " ";
        for (String id : ids) all.add(new Zone(id, now, language));
        final List<Zone> shown = new ArrayList<>(all);
        LinearLayout box = ui.column();
        box.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), 0);
        EditText q = new EditText(c);
        q.setHint("Search: city, region, IST, +05:30…");
        q.setSingleLine(true);
        box.addView(q);
        ListView list = new ListView(c);
        box.addView(list, new LinearLayout.LayoutParams(Ui.MATCH, Math.min(ui.dp(420), c.getResources().getDisplayMetrics().heightPixels / 2)));
        BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View v, ViewGroup parent) {
                TextView t = v instanceof TextView ? (TextView) v : ui.text("", 15, ui.text, false);
                t.setPadding(0, ui.dp(10), 0, ui.dp(10));
                Zone z = shown.get(i);
                SpannableString s = new SpannableString(z.id.replace('_', ' ') + "\n" + z.offset + "  " + z.abbreviation);
                s.setSpan(new ForegroundColorSpan(ui.text2), z.id.length(), s.length(), 0);
                s.setSpan(new RelativeSizeSpan(0.85f), z.id.length(), s.length(), 0);
                t.setText(s);
                return t;
            }
        };
        list.setAdapter(adapter);
        Runnable filter = () -> {
            String needle = q.getText().toString().trim().toLowerCase(Locale.ROOT).replace('_', ' ').replace('\u2212', '-');
            shown.clear();
            for (Zone z : all) if (z.search.contains(needle)) shown.add(z);
            adapter.notifyDataSetChanged();
        };
        q.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable e) {
                filter.run();
            }
        });
        AlertDialog d = new AlertDialog.Builder(c).setTitle(title).setView(box).setNegativeButton("Cancel", null).create();
        list.setOnItemClickListener((p, v, i, id) -> {
            picked.zone(shown.get(i).id);
            d.dismiss();
        });
        d.show();
        // the names take a while the first time: the list is up before them
        List<Zone> unnamed = new ArrayList<>();
        for (Zone z : all) if (!NAMES.containsKey(z.key)) unnamed.add(z);
        if (unnamed.isEmpty()) return d;
        new Thread(() -> {
            for (Zone z : unnamed) {
                z.abbreviation = DstInfo.abbreviation(z.tz, z.dst);
                NAMES.put(z.key, z.abbreviation);
                z.index();
            }
            list.post(filter);
        }, "zone-names").start();
        return d;
    }
}
