package app.mywatch;

import java.util.*;

/** Stress and blood oxygen: reads them, and sums them up against the wearer's own usual. No Android in here, so it can be tested on the laptop. */
final class Vitals {
    /**
     * Off on purpose. The stored readings were spread evenly over a few values, asleep or walking, with no link from one to the next.
     * Until they can be checked against a proper meter, the app shows nothing rather than something it can't stand behind.
     */
    static final boolean SHOW_OXYGEN = false;

    static final int FEW = 12, DAYS = 5; // readings needed for an average (two hours), and days needed for "usual"

    static final class Reading { final long time; final int value; Reading(long t, int v) { time = t; value = v; } }

    /** One day of stress: minutes in a day (2), its midnight (4), minutes per value (2), then the values; 0 = none. Null if anything doesn't add up. */
    static List<Reading> stress(byte[] d, long from, long to) {
        List<Reading> out = new ArrayList<>();
        if (d.length == 0) return out;
        if (d.length < 8 || History.u(d, 0, 2) != 1440) return null;
        long start = History.u(d, 2, 4); int every = (int) History.u(d, 6, 2);
        if (start < from - 86400 || start > to || every < 1 || every > 60 || 1440 % every != 0 || d.length != 8 + 1440 / every) return null;
        for (int i = 8; i < d.length; i++) {
            int v = d[i] & 255;
            if (v > 100) return null;
            if (v > 0) out.add(new Reading(start + 60L * every * (i - 8), v));
        }
        return out;
    }

    /** A stretch of time in one look. usualLow is -1 until there are enough other days to compare with. */
    static final class Sum { int count, average = -1, low = -1, high = -1, usualLow = -1, usualHigh = -1; List<Integer> line = new ArrayList<>(); }

    /** others: the same stretch on other days, each {from, to}. step: seconds per point of the line; -1 in the line = nothing recorded. */
    static Sum sum(List<Reading> all, long from, long to, List<long[]> others, int step) {
        Sum s = new Sum(); List<Reading> l = between(all, from, to);
        s.count = l.size();
        for (long t = from; t < to; t += step) { List<Reading> p = between(l, t, t + step); s.line.add(p.isEmpty() ? -1 : average(p)); }
        if (s.count < FEW) return s;
        s.average = average(l); s.low = 999;
        for (Reading r : l) { s.low = Math.min(s.low, r.value); s.high = Math.max(s.high, r.value); }
        List<Integer> usual = new ArrayList<>();
        for (long[] o : others) { List<Reading> p = between(all, o[0], o[1]); if (p.size() >= FEW) usual.add(average(p)); }
        if (usual.size() < DAYS) return s;
        Collections.sort(usual);
        int cut = usual.size() >= 8 ? 1 : 0; // with many days, one odd day each way doesn't count as usual
        s.usualLow = usual.get(cut) - 1; s.usualHigh = usual.get(usual.size() - 1 - cut) + 1;
        return s;
    }

    static String words(Sum s) {
        if (s.average < 0) return "Only " + s.count + (s.count == 1 ? " reading" : " readings") + ", too few to say anything.";
        if (s.usualLow < 0) return "Too few days yet to know what is usual for you.";
        String usual = s.usualLow + " to " + s.usualHigh;
        return s.average < s.usualLow ? "Lower than your usual " + usual + "." : s.average > s.usualHigh ? "Higher than your usual " + usual + "." : "Within your usual " + usual + ".";
    }

    private static List<Reading> between(List<Reading> all, long from, long to) { List<Reading> l = new ArrayList<>(); for (Reading r : all) if (r.time >= from && r.time < to) l.add(r); return l; }
    private static int average(List<Reading> l) { long n = 0; for (Reading r : l) n += r.value; return (int) Math.round(n / (double) l.size()); }
}
