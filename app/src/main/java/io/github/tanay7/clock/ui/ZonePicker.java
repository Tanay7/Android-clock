package io.github.tanay7.clock.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import io.github.tanay7.clock.core.TimeMath;

/** Every IANA zone in the phone's tz database, searchable by name, abbreviation or offset. */
final class ZonePicker {

    interface Picked {
        void zone(String id);
    }

    private ZonePicker() {}

    static void show(Context c, Ui hud, String title, Picked picked) {
        long now = System.currentTimeMillis();
        String[] ids = TimeZone.getAvailableIDs();
        Arrays.sort(ids);
        final List<String[]> all = new ArrayList<>(ids.length); // id, offset, abbreviation, search text
        for (String id : ids) {
            TimeZone tz = TimeZone.getTimeZone(id);
            boolean dst = tz.inDaylightTime(new java.util.Date(now));
            String off = "UTC" + TimeMath.offset(tz.getOffset(now)), ab = io.github.tanay7.clock.core.DstInfo.abbreviation(tz, dst);
            all.add(new String[]{id, off, ab, (id + " " + off + " " + ab).toLowerCase(Locale.ROOT).replace('_', ' ')});
        }
        final List<String[]> shown = new ArrayList<>(all);
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(hud.dp(16), hud.dp(8), hud.dp(16), 0);
        EditText q = new EditText(c);
        q.setHint("Search: city, region, IST, +05:30…");
        q.setSingleLine(true);
        
        box.addView(q);
        ListView list = new ListView(c);
        box.addView(list, new LinearLayout.LayoutParams(-1, Math.min(hud.dp(420), c.getResources().getDisplayMetrics().heightPixels / 2)));
        BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View v, ViewGroup parent) {
                TextView t = v instanceof TextView ? (TextView) v : hud.text("", 15, hud.text, false);
                t.setPadding(0, hud.dp(10), 0, hud.dp(10));
                String[] z = shown.get(i);
                String[] z2 = z;
                android.text.SpannableString s = new android.text.SpannableString(z2[0].replace('_', ' ') + "\n" + z2[1] + "  " + z2[2]);
                int nl = s.toString().indexOf('\n');
                s.setSpan(new android.text.style.ForegroundColorSpan(hud.text2), nl, s.length(), 0);
                s.setSpan(new android.text.style.RelativeSizeSpan(0.85f), nl, s.length(), 0);
                t.setText(s);
                return t;
            }
        };
        list.setAdapter(adapter);
        q.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable e) {
                String needle = e.toString().trim().toLowerCase(Locale.ROOT).replace('_', ' ');
                shown.clear();
                for (String[] z : all) if (needle.isEmpty() || z[3].contains(needle)) shown.add(z);
                adapter.notifyDataSetChanged();
            }
        });
        AlertDialog d = new AlertDialog.Builder(c).setTitle(title).setView(box).setNegativeButton("Cancel", null).create();
        list.setOnItemClickListener((p, v, i, id) -> {
            picked.zone(shown.get(i)[0]);
            d.dismiss();
        });
        d.show();
    }
}
