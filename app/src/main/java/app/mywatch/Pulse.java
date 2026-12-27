package app.mywatch;

import java.util.Locale;

/**
 * Colours a set by its heart rate. A rough guide, not a medical one: no study gives an exact best heart rate for lifting, and a watch
 * reads lifting less well than walking. So the green band is wide, and big movements get a higher one than small ones. No Android in here.
 */
final class Pulse {
    static final int NONE = 0, GOOD = 1, NEAR = 2, OFF = 3;

    /** Beats a minute: green from lo to hi, yellow a little outside it. */
    static final class Band { final int lo, hi, under, over; Band(int max, int lo, int hi, int under, int over) { this.lo = of(max, lo); this.hi = of(max, hi); this.under = of(max, under); this.over = of(max, over); } private static int of(int max, int p) { return Math.round(max * p / 100f); } }

    static int age(java.time.LocalDate day) { return java.time.Period.between(Settings.BORN, day).getYears(); }

    /** Highest heart rate to expect at this age (the common 208 minus 0.7 per year). */
    static int most(int age) { return Math.round(208 - 0.7f * age); }

    static boolean big(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.matches(".*(squat|deadlift|press|row|pulldown|lunge|thrust|push-up|step-up).*") && !n.matches(".*(straight-arm|calf).*");
    }

    static Band band(String move, char kind, int age) {
        int m = most(age);
        return kind == Plan.WALK ? new Band(m, 60, 76, 54, 84) : big(move) ? new Band(m, 60, 85, 53, 92) : new Band(m, 50, 77, 45, 86);
    }

    static int level(int hr, String move, char kind, int age) {
        if (hr <= 0 || move.equals(Plan.WARMUP) || move.equals(Plan.COOLDOWN)) return NONE; // those are meant to be easy
        Band b = band(move, kind, age);
        return hr >= b.lo && hr <= b.hi ? GOOD : hr >= b.under && hr <= b.over ? NEAR : OFF;
    }

    /** What to do about it. all: the workout's sets in order; the set's own place in it says how long the rest before it was. */
    static String advice(Plan.Lift l, java.util.List<Plan.Lift> all, int age, int top, int rest) {
        int v = level(l.top, l.move, l.kind, age);
        if (v == NONE) return "";
        if (v == GOOD) return "Good heart rate for this";
        Band b = band(l.move, l.kind, age);
        if (l.top > b.hi) return (v == OFF ? "Too high" : "A bit high") + (l.kind == Plan.WALK ? ". Slow down a little" : ". Rest longer before the next set");
        String low = v == OFF ? "Too low" : "A bit low";
        if (l.kind == Plan.WALK) return low + ". Walk faster or steeper";
        Plan.Lift before = null; int n = 0;
        for (Plan.Lift x : all) if (x.start < l.start) { before = x; n++; }
        long gap = before == null ? 0 : l.start - before.end;
        if (gap > rest + 45) return low + ". You rested " + gap / 60 + ":" + String.format(Locale.ROOT, "%02d", gap % 60) + ", start sooner next time";
        if (n < 2) return low + ". Warm up more before you start";
        if (l.kind == Plan.WEIGHT && l.reps >= top) return low + ". You had more in you, try more weight";
        return low + ". Push a little harder or rest less";
    }
}
