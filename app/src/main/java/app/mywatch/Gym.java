package app.mywatch;

import java.io.ByteArrayOutputStream;
import java.util.*;

/** Reads workouts recorded on the watch. Checked against what Crossbeats showed for a real one. No Android in here. */
final class Gym {
    /** times in seconds. hr: one reading every "every" seconds, 0 = none. raw: the watch's own summary, kept so more can be read from it later. */
    static final class Workout {
        long start, end;
        int id, pages, seconds, kcal, lowHr = -1, topHr = -1, hr = -1, every = 5;
        byte[] beats = {}, raw = {};
    }

    private static final int START = 3, END = 4, KCAL = 5, SECONDS = 8, LOW = 11, TOP = 12;

    /** How many (2), then for each: id (2), pages of detail (2), four more bytes. Null if anything doesn't add up. */
    static List<Workout> list(byte[] d) {
        List<Workout> out = new ArrayList<>();
        if (d.length < 2) return d.length == 0 ? out : null;
        int n = (int) History.u(d, 0, 2);
        if (n == 0) return out;
        if (d.length != 2 + 8 * n) return null;
        for (int i = 2; i < d.length; i += 8) {
            Workout w = new Workout();
            w.id = (int) History.u(d, i, 2); w.pages = (int) History.u(d, i + 2, 2);
            if (w.pages > 400) return null;
            out.add(w);
        }
        return out;
    }

    /** Tag, length, value, tag, length, value... Fills in w. False if it isn't that workout or anything doesn't add up. */
    static boolean summary(byte[] d, Workout w) {
        Map<Integer, Long> v = new HashMap<>();
        for (int i = 0; i < d.length; ) {
            int n = i + 1 < d.length ? d[i + 1] & 255 : 0;
            if (n < 1 || n > 8 || i + 2 + n > d.length) return false;
            v.put(d[i] & 255, History.u(d, i + 2, n));
            i += 2 + n;
        }
        for (int k : new int[]{1, START, END, SECONDS}) if (!v.containsKey(k)) return false;
        w.start = v.get(START); w.end = v.get(END); w.seconds = v.get(SECONDS).intValue();
        w.kcal = v.getOrDefault(KCAL, 0L).intValue();
        w.lowHr = heart(v.get(LOW)); w.topHr = heart(v.get(TOP));
        w.raw = d;
        return v.get(1) == w.id && w.start > 1_700_000_000L && w.end >= w.start && w.end - w.start < 2 * 86400 && w.seconds >= 0 && w.seconds <= w.end - w.start + 60;
    }

    /** Only sports whose number was matched to its name in Crossbeats. Read from raw, so naming one later also names old workouts. */
    static String sport(Workout w) {
        for (int i = 0; i + 2 < w.raw.length; i += 2 + (w.raw[i + 1] & 255)) if (w.raw[i] == 0x13 && w.raw[i + 1] == 1)
            switch (w.raw[i + 2] & 255) { case 26: return "Indoor walk"; case 28: return "Strength"; case 134: return "Spinning"; default: return "Workout"; }
        return "Workout";
    }

    private static int heart(Long v) { return v == null || v < 30 || v > 240 ? -1 : v.intValue(); }

    /** One page of readings: id (2), page (2), seconds between readings (1), start (4), then readings, each starting with a byte that says what is in it. */
    static byte[] beats(byte[] d, Workout w, int page) {
        if (d.length < 9 || History.u(d, 0, 2) != w.id || History.u(d, 2, 2) != page || d[4] < 1 || History.u(d, 5, 4) != w.start) return null;
        w.every = d[4];
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (int i = 9; i < d.length; ) {
            int has = d[i++] & 255, more = 0, hr = 0;
            if ((has & 0x80) != 0) { if (i >= d.length) return null; more = d[i++] & 255; }
            if ((has & 0x70) != 0 || (more & ~0x10) != 0) return null; // something this watch hasn't sent before: don't guess
            for (int bit : new int[]{1, 2, 4, 8}) if ((has & bit) != 0) { if (i >= d.length) return null; if (bit == 8) hr = d[i] & 255; i++; }
            if ((more & 0x10) != 0) i += 2;
            if (i > d.length) return null;
            o.write(heart((long) hr) < 0 ? 0 : hr);
        }
        return o.toByteArray();
    }

    /** All pages together: keeps the readings and works out the average, as Crossbeats does. */
    static void finish(Workout w, byte[] all) {
        w.beats = all;
        int n = 0, sum = 0;
        for (byte b : all) if (b != 0) { n++; sum += b & 255; }
        if (n > 0) w.hr = Math.round((float) sum / n);
    }

    /** Puts each workout on its day, and drops the walks and guessed workouts that were really this one. */
    static void place(List<Body.Day> days, List<Workout> all, java.time.ZoneId z) {
        for (Body.Day d : days) {
            long from = d.date.atStartOfDay(z).toEpochSecond(), to = d.date.plusDays(1).atStartOfDay(z).toEpochSecond();
            for (Workout w : all) if (w.start >= from && w.start < to) {
                d.workouts.add(w);
                d.stretches.removeIf(s -> s.kind != Body.RIDE && !s.marked && 2 * (Math.min(s.end + 60, w.end) - Math.max(s.start, w.start)) > s.end + 60 - s.start);
            }
        }
    }

    static String length(int seconds) { return seconds < 600 ? seconds / 60 + " min " + seconds % 60 + " s" : Body.hm(Math.round(seconds / 60f)); }
}
