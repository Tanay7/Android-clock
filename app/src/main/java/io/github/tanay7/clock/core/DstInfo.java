package io.github.tanay7.clock.core;

import java.time.Instant;
import java.time.ZoneId;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneRules;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Daylight saving state of a zone at an instant, from the phone's own tz database (offline, the
 * full IANA history and future rules).
 */
public final class DstInfo {

    /** The zone's short name, or "" when it has none (only a GMT offset). */
    public final String zoneId, abbreviation;

    /**
     * "IST", "MST", "GMT"… in the phone's language, else in US English; "" where both only have an
     * offset like "GMT+05:30", which the UTC offset shown next to it already says.
     */
    public static String abbreviation(TimeZone z, boolean dst) {
        for (Locale l : new Locale[]{Locale.getDefault(), Locale.US}) {
            String s = z.getDisplayName(dst, TimeZone.SHORT, l);
            if (s != null && !s.isEmpty() && !s.matches("(GMT|UTC)[+\\-\u2212].*")) return s;
        }
        return "";
    }
    public final boolean inDst;
    public final long atMs;
    public final long offsetMs, standardMs, savingMs;
    /** Next and previous offset changes, or null; their instants and offsets before / after. */
    public final Long nextMs, prevMs;
    public final long nextBeforeMs, nextAfterMs, prevBeforeMs, prevAfterMs;

    public DstInfo(String id, long unixMs) {
        ZoneRules rules = ZoneId.of(id).getRules();
        Instant now = Instant.ofEpochMilli(unixMs);
        zoneId = id;
        atMs = unixMs;
        offsetMs = rules.getOffset(now).getTotalSeconds() * 1000L;
        standardMs = rules.getStandardOffset(now).getTotalSeconds() * 1000L;
        savingMs = rules.getDaylightSavings(now).getSeconds() * 1000L;
        inDst = rules.isDaylightSavings(now);
        abbreviation = abbreviation(TimeZone.getTimeZone(id), inDst);
        ZoneOffsetTransition n = rules.nextTransition(now), p = rules.previousTransition(now);
        nextMs = n == null ? null : n.getInstant().toEpochMilli();
        nextBeforeMs = n == null ? 0 : n.getOffsetBefore().getTotalSeconds() * 1000L;
        nextAfterMs = n == null ? 0 : n.getOffsetAfter().getTotalSeconds() * 1000L;
        prevMs = p == null ? null : p.getInstant().toEpochMilli();
        prevBeforeMs = p == null ? 0 : p.getOffsetBefore().getTotalSeconds() * 1000L;
        prevAfterMs = p == null ? 0 : p.getOffsetAfter().getTotalSeconds() * 1000L;
    }

    /** Whether the zone uses daylight saving at all in the years around this instant. */
    public boolean observesDst() {
        return inDst || (nextMs != null && nextAfterMs != nextBeforeMs && nextMs - atMs < 400 * TimeMath.MS_PER_DAY);
    }
}
