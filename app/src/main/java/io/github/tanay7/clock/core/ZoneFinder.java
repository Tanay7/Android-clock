package io.github.tanay7.clock.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.TimeZone;

/**
 * Offline time zone from a GPS position. {@code assets/tzgrid.bin} is the world's IANA zone borders
 * (timezone-boundary-builder, ODbL; oceans as Etc/GMT±n) rasterised to 0.05° cells (about 5.5 km),
 * each row run-length encoded: magic "TZG1", width, height, zone count, zone names (u16 length +
 * UTF-8), then per row a varint run count and (length, zone index) varint pairs.
 */
public final class ZoneFinder {

    private final byte[] g;
    private final int w, h;
    private final String[] names;
    private final boolean[] known;
    private final int[] rowAt;
    /** The last answer: fixes come every second, almost always from the same cell. */
    private int lastCell = -1;
    private Result last;

    public static final class Result {
        public final String zone;
        public final boolean ocean;

        Result(String zone) {
            this.zone = zone;
            this.ocean = zone.startsWith("Etc/");
        }
    }

    public ZoneFinder(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(600_000);
        byte[] buf = new byte[65536];
        for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
        g = b.toByteArray();
        if (g.length < 16 || g[0] != 'T' || g[1] != 'Z' || g[2] != 'G' || g[3] != '1') throw new IOException("bad grid");
        w = i32(4);
        h = i32(8);
        int count = i32(12), p = 16;
        names = new String[count];
        known = new boolean[count];
        Set<String> ids = new HashSet<>(Arrays.asList(TimeZone.getAvailableIDs()));
        for (int i = 0; i < count; i++) {
            int len = ((g[p] & 0xFF) << 8) | (g[p + 1] & 0xFF);
            names[i] = new String(g, p + 2, len, StandardCharsets.UTF_8);
            known[i] = ids.contains(names[i]);
            p += 2 + len;
        }
        rowAt = new int[h];
        int[] pos = {p};
        for (int y = 0; y < h; y++) {
            rowAt[y] = pos[0];
            int runs = varint(pos);
            for (int r = 0; r < runs * 2; r++) varint(pos);
        }
    }

    /** The zone at a position, or null if the grid has none there or it is not a position. */
    public Result find(double lat, double lon) {
        if (!(Math.abs(lat) <= 90 && Math.abs(lon) <= 360)) return null;
        int x = (int) Math.floor((lon + 180.0) / 360.0 * w), y = (int) Math.floor((90.0 - lat) / 180.0 * h);
        x = Math.floorMod(x, w);
        y = Math.max(0, Math.min(h - 1, y));
        if (lastCell == y * w + x) return last;
        last = find(x, y);
        lastCell = y * w + x;
        return last;
    }

    private Result find(int x, int y) {
        int z = cell(x, y);
        if (z >= 0 && z < names.length && known[z]) return new Result(names[z]);
        // A zone newer than this phone's tz database (or a gap): the nearest cell with a known zone
        for (int r = 1; r <= 40; r++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dx = -r; dx <= r; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    int yy = y + dy;
                    if (yy < 0 || yy >= h) continue;
                    int n = cell(Math.floorMod(x + dx, w), yy);
                    if (n >= 0 && n < names.length && known[n]) return new Result(names[n]);
                }
            }
        }
        return null;
    }

    private int cell(int x, int y) {
        int[] pos = {rowAt[y]};
        int runs = varint(pos), at = 0;
        for (int r = 0; r < runs; r++) {
            at += varint(pos);
            int z = varint(pos);
            if (x < at) return z;
        }
        return -1;
    }

    private int varint(int[] pos) {
        int v = 0, shift = 0, p = pos[0];
        while (true) {
            int b = g[p++] & 0xFF;
            v |= (b & 0x7F) << shift;
            if (b < 0x80) break;
            shift += 7;
        }
        pos[0] = p;
        return v;
    }

    private int i32(int p) {
        return ((g[p] & 0xFF) << 24) | ((g[p + 1] & 0xFF) << 16) | ((g[p + 2] & 0xFF) << 8) | (g[p + 3] & 0xFF);
    }
}
