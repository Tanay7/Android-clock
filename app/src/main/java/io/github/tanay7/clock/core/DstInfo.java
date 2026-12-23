package io.github.tanay7.clock.core;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneRules;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Pattern;

/** Daylight saving state of a zone at an instant, from the phone's own tz database (offline). */
public final class DstInfo {

    /** "GMT+05:30" in any script: real abbreviations have no digits. */
    private static final Pattern OFFSET_NAME = Pattern.compile("\\p{Nd}");

    public final String zoneId;
    /** The zone's short name, or "" when it has none (only a GMT offset). */
    public final String abbreviation;
    public final boolean inDst;
    public final long atMs;
    public final long offsetMs, standardMs, savingMs;
    /** Next and previous offset changes, or null; their offsets before and after. */
    public final Long nextMs, prevMs;
    public final long nextBeforeMs, nextAfterMs, prevBeforeMs, prevAfterMs;
    /** Whether daylight saving is on after the next change. */
    public final boolean nextInDst;

    public DstInfo(String id, long unixMs) {
        ZoneRules rules = zone(id).getRules();
        Instant now = Instant.ofEpochMilli(unixMs);
        zoneId = id;
        atMs = unixMs;
        offsetMs = rules.getOffset(now).getTotalSeconds() * 1000L;
        standardMs = rules.getStandardOffset(now).getTotalSeconds() * 1000L;
        savingMs = rules.getDaylightSavings(now).getSeconds() * 1000L;
        inDst = rules.isDaylightSavings(now);
        abbreviation = abbreviation(TimeZone.getTimeZone(id), inDst);
        ZoneOffsetTransition n = rules.nextTransition(now), p = rules.previousTransition(now.plusMillis(1));
        nextMs = n == null ? null : n.getInstant().toEpochMilli();
        nextBeforeMs = n == null ? 0 : n.getOffsetBefore().getTotalSeconds() * 1000L;
        nextAfterMs = n == null ? 0 : n.getOffsetAfter().getTotalSeconds() * 1000L;
        nextInDst = n != null && rules.isDaylightSavings(n.getInstant());
        prevMs = p == null ? null : p.getInstant().toEpochMilli();
        prevBeforeMs = p == null ? 0 : p.getOffsetBefore().getTotalSeconds() * 1000L;
        prevAfterMs = p == null ? 0 : p.getOffsetAfter().getTotalSeconds() * 1000L;
    }

    /** java.time does not know every id that TimeZone does ("EST", "HST", "IST"…). */
    private static ZoneId zone(String id) {
        try {
            return ZoneId.of(id);
        } catch (DateTimeException e) {
            return TimeZone.getTimeZone(id).toZoneId();
        }
    }

    /**
     * "IST", "MST", "GMT"… in the phone's language, else in US English; "" where both only have an
     * offset like "GMT+05:30", which the UTC offset shown next to it already says.
     */
    public static String abbreviation(TimeZone z, boolean dst) {
        for (Locale l : new Locale[]{Locale.getDefault(), Locale.US}) {
            String s = z.getDisplayName(dst, TimeZone.SHORT, l);
            if (s != null && !s.isEmpty() && !OFFSET_NAME.matcher(s).find()) return s;
        }
        return "";
    }

    /** Whether this still describes the zone at another instant (no offset change in between). */
    public boolean covers(String id, long unixMs) {
        return zoneId.equals(id) && (nextMs == null || unixMs < nextMs) && (prevMs == null || unixMs >= prevMs)
                && Math.abs(unixMs - atMs) < TimeMath.MS_PER_DAY;
    }

    /** Whether the zone uses daylight saving: it is on, or the next change, within 400 days, turns it on. */
    public boolean observesDst() {
        return inDst || (nextInDst && nextMs - atMs < 400 * TimeMath.MS_PER_DAY);
    }
}
