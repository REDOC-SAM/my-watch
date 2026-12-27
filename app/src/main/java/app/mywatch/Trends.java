package app.mywatch;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.ToIntFunction;

/** The rules behind the Trends page: progress per exercise, sets per muscle, averages and what changed. Careful by design: too little data gives no answer. No Android in here. */
final class Trends {

    // ---- one exercise over time

    /** One workout with this exercise. kg: its heaviest weight. reps: the most in one set at that weight (without weights: in any set; for a hold, seconds). */
    static final class Point {
        final long at; final LocalDate day; final char kind; final List<Plan.Lift> lifts; final double kg; final int reps; boolean light;
        private final int[] each; // reps of every set at the heaviest weight, best first
        Point(long at, LocalDate day, List<Plan.Lift> l) {
            this.at = at; this.day = day; lifts = l; kind = l.get(0).kind; kg = Plan.heaviest(l);
            each = l.stream().filter(x -> kind != Plan.WEIGHT || x.kg == kg).map(x -> x.reps).sorted(Comparator.reverseOrder()).mapToInt(x -> x).toArray(); reps = each[0];
        }
        double value() { return kind == Plan.WEIGHT ? kg : reps; }
        /** More weight, or more reps at the same weight. Only as many sets as both have are compared, so an extra or a skipped set changes nothing. */
        boolean better(Point o) {
            if (kind == Plan.WEIGHT && kg != o.kg) return kg > o.kg;
            int a = 0, b = 0; for (int i = 0; i < Math.min(each.length, o.each.length); i++) { a += each[i]; b += o.each[i]; }
            return reps > o.reps || a > b;
        }
    }

    /** Every workout with this exercise, oldest first. easy: mornings on which the app itself asked for lighter weights. */
    static List<Point> points(String move, List<Plan.Past> past, Set<LocalDate> easy, ZoneId z) {
        List<Point> out = new ArrayList<>();
        for (Plan.Past p : past) { List<Plan.Lift> l = new ArrayList<>(); for (Plan.Lift x : p.lifts) if (x.move.equals(move) && x.reps > 0) l.add(x); if (!l.isEmpty()) out.add(new Point(p.start, Instant.ofEpochSecond(p.start).atZone(z).toLocalDate(), l)); }
        out.sort(Comparator.comparingLong(p -> p.at));
        Plan.Move m = find(move); Point usual = null; boolean before = false;
        for (Point p : out) {
            if (usual != null && p.kind == Plan.WEIGHT && usual.kg > 0 && !p.better(usual)) {
                double planned = m == null ? usual.kg : Plan.weight(m, usual.lifts);
                boolean asked = easy.contains(p.day) && (p.kg < usual.kg || p.kg <= Coach.lighter(planned)); // small weights can't go down 10 %, but the night was just as bad
                p.light = asked || !before && p.kg < usual.kg && p.kg >= usual.kg * 0.8; // one lighter day chosen by hand, the same rule as Plan.base
            }
            before = p.light; if (!p.light) usual = p;
        }
        return out;
    }

    /** The heaviest, with the most reps; the first time it was reached. */
    static Point best(List<Point> l) { Point b = null; for (Point p : l) if (b == null || p.value() > b.value() || p.value() == b.value() && p.reps > b.reps) b = p; return b; }

    /** The set with the most reps, the heavier one if there are two. */
    static Plan.Lift most(List<Point> l) { Plan.Lift b = null; for (Point p : l) for (Plan.Lift x : p.lifts) if (b == null || x.reps > b.reps || x.reps == b.reps && x.kg > b.kg) b = x; return b; }

    /** "40 kg × 8, 8, 7", or one after another when the weight changed. */
    static String said(List<Plan.Lift> l) {
        boolean w = l.get(0).kind == Plan.WEIGHT, same = true; StringJoiner reps = new StringJoiner(", "), all = new StringJoiner(", ");
        for (Plan.Lift x : l) { same &= x.kg == l.get(0).kg; reps.add("" + x.reps); all.add(Plan.kg(x.kg) + " \u00d7 " + x.reps); }
        return w ? same ? Plan.kg(l.get(0).kg) + " kg \u00d7 " + reps : all.toString() : reps + (l.get(0).kind == Plan.HOLD ? " sec" : " reps");
    }

    /** The exercise with this name, planned ones first. */
    static Plan.Move find(String name) {
        for (String k : Plan.KEYS) for (Plan.Move m : Plan.day(k, Map.of()).moves) if (m.name.equals(name)) return m;
        for (String k : Plan.KEYS) for (Plan.Move m : Plan.day(k, Map.of()).moves) for (Plan.Move v : Plan.versions(m)) if (v.name.equals(name)) return v;
        return null;
    }

    // ---- stuck

    static final int WORKOUTS = 3;

    /** No gain for three workouts, and the one thing to change. to: the lighter weight, or -1 when another version is the better idea. */
    static final class Stuck {
        String move, other = ""; double from, to = -1;
        String line() { return to >= 0 ? "Stuck: go lighter once, " + Plan.kg(to) + " kg" : "Stuck: try another version"; }
        String advice() { return to >= 0 ? "Take one lighter week: " + Plan.kg(to) + " kg next time, then back to " + Plan.kg(from) + " kg." : "Do another version for a few weeks: " + other + "."; }
    }

    /**
     * Null unless none of the last three normal workouts beat the ones before them, so it needs four. Lighter days are left out, a break of weeks is not
     * "stuck", and neither is someone whose next step is simply 2.5 kg more. A lighter week comes first; if there was one already, another version.
     */
    static Stuck stuck(String move, List<Point> l, LocalDate today, Set<String> planned) {
        List<Point> n = new ArrayList<>(); for (Point p : l) if (!p.light) n.add(p);
        if (n.size() <= WORKOUTS || l.get(l.size() - 1).light) return null;
        List<Point> w = n.subList(n.size() - 1 - WORKOUTS, n.size()); Point first = w.get(0), last = w.get(WORKOUTS);
        if (last.kind != Plan.WEIGHT && last.kind != Plan.BODY || first.day.plusDays(70).isBefore(last.day) || last.day.plusDays(28).isBefore(today)) return null;
        for (int i = 1; i <= WORKOUTS; i++) { boolean gain = true; for (int j = 0; j < i; j++) gain &= w.get(i).better(w.get(j)); if (gain) return null; }
        Plan.Move m = find(move); if (m == null || Plan.weight(m, last.lifts) > last.kg) return null;
        Stuck s = new Stuck(); s.move = move; s.from = last.kg;
        boolean rested = false; for (Point p : l) rested |= p.light && !p.day.plusDays(60).isBefore(last.day);
        double less = Coach.lighter(last.kg); if (last.kind == Plan.WEIGHT && !rested && less > 0 && less < last.kg) { s.to = less; return s; }
        String any = null; String slot = last.lifts.get(0).slot;
        for (String k : Plan.KEYS) for (Plan.Move b : Plan.day(k, Map.of()).moves) if (b.slot.equals(slot)) for (Plan.Move v : Plan.versions(b)) if (!v.name.equals(move)) { if (any == null) any = v.name; if (s.other.isEmpty() && !planned.contains(v.name)) s.other = v.name; }
        if (s.other.isEmpty()) { if (any == null) return null; s.other = any; }
        return s;
    }

    /** By name, for every exercise in these workouts. */
    static Map<String, Stuck> allStuck(List<Plan.Past> past, Set<LocalDate> easy, LocalDate today, ZoneId z, Map<String, Integer> swaps) {
        Set<String> names = new LinkedHashSet<>(), planned = new HashSet<>(); Map<String, Stuck> out = new LinkedHashMap<>();
        for (Plan.Past p : past) for (Plan.Lift x : p.lifts) names.add(x.move);
        for (String k : week()) for (Plan.Move m : Plan.day(k, swaps).moves) planned.add(m.name);
        for (String n : names) { List<Point> l = points(n, past, easy, z); if (l.isEmpty()) continue; Stuck s = stuck(n, l, today, planned); if (s != null) out.put(n, s); }
        return out;
    }

    /** Days on which the app asked for lighter weights: the same check it did that morning, with the two weeks before it. */
    static Set<LocalDate> easy(List<Body.Day> days) { Set<LocalDate> out = new HashSet<>(); for (int i = 0; i < days.size(); i++) if (Coach.ready(days.subList(Math.max(0, i - 13), i + 1)).level != Coach.FULL) out.add(days.get(i).date); return out; }

    // ---- sets per muscle

    static final String[] MUSCLES = {"Chest", "Back", "Shoulders", "Rear shoulders", "Biceps", "Triceps", "Quads", "Hamstrings", "Glutes", "Calves", "Abs"};
    private static final int CHEST = 0, BACK = 1, SHOULDERS = 2, REAR = 3, BICEPS = 4, TRICEPS = 5, QUADS = 6, HAMSTRINGS = 7, GLUTES = 8, CALVES = 9, ABS = 10;
    private static final Map<String, int[]> WORKS = new HashMap<>();
    private static void works(int main, int second, String... names) { for (String n : names) WORKS.put(n, new int[]{main, second}); }
    static {
        works(CHEST, TRICEPS, "Barbell bench press", "Dumbbell bench press", "Machine chest press", "Push-up");
        works(CHEST, SHOULDERS, "Incline dumbbell press", "Incline barbell press"); works(CHEST, -1, "Cable chest fly");
        works(BACK, BICEPS, "Lat pulldown", "Close-grip lat pulldown", "Seated cable row", "One-arm dumbbell row", "Seated machine row", "Chest-supported dumbbell row", "Cable one-arm row", "Chest-supported row", "T-bar row"); works(BACK, -1, "Straight-arm pulldown");
        works(SHOULDERS, TRICEPS, "Seated dumbbell shoulder press", "Machine shoulder press", "Arnold press"); works(SHOULDERS, -1, "Dumbbell lateral raise", "Seated dumbbell lateral raise", "Cable lateral raise", "Leaning lateral raise");
        works(REAR, BACK, "Cable face pull", "Band pull-apart"); works(REAR, -1, "Reverse machine fly", "Reverse pec deck", "Dumbbell rear delt fly");
        works(BICEPS, -1, "Dumbbell curl", "Barbell curl", "Hammer curl", "Cable curl");
        works(TRICEPS, CHEST, "Close-grip bench press"); works(TRICEPS, -1, "Cable triceps pushdown", "Overhead rope extension");
        works(QUADS, GLUTES, "Barbell squat", "Goblet squat", "Leg press", "Hack squat", "Smith machine squat", "Dumbbell lunge", "Split squat", "Step-up"); works(QUADS, -1, "Leg extension", "Sissy squat", "Spanish squat");
        works(HAMSTRINGS, GLUTES, "Romanian deadlift"); works(HAMSTRINGS, -1, "Lying leg curl", "Seated leg curl", "Nordic curl");
        works(GLUTES, HAMSTRINGS, "Hip thrust", "Glute bridge", "Cable pull-through");
        works(CALVES, -1, "Standing calf raise", "Seated calf raise", "Leg press calf raise");
        works(ABS, -1, "Floor crunch", "Kneeling cable crunch", "Dead bug", "Dead bug with band", "Bird dog", "Lying leg raise", "Hanging knee raise", "Reverse crunch");
    }
    /** Main muscle and the second one, -1 if there is none; null when the exercise isn't known. */
    static int[] works(String move) { return WORKS.get(move); }
    private static boolean strength(char kind) { return kind == Plan.WEIGHT || kind == Plan.BODY; }
    private static void add(double[] out, String move, int sets) { int[] w = works(move); out[MUSCLES.length] += sets; if (w == null) return; out[w[0]] += sets; if (w[1] >= 0) out[w[1]] += sets / 2.0; }

    /** The plan from Monday to Friday. */
    static List<String> week() { List<String> l = new ArrayList<>(); for (DayOfWeek d : DayOfWeek.values()) if (Plan.usual(d) != null) l.add(Plan.usual(d)); return l; }

    /** Sets per muscle in the user's own planned week; the last number is all sets together. */
    static double[] planned(Map<String, Integer> swaps) { double[] out = new double[MUSCLES.length + 1]; for (String k : week()) for (Plan.Move m : Plan.day(k, swaps).moves) if (strength(m.kind)) add(out, m.name, m.sets); return out; }

    /** Sets done from one day up to and including another. */
    static double[] sets(List<Plan.Past> past, LocalDate from, LocalDate to, ZoneId z) {
        double[] out = new double[MUSCLES.length + 1];
        for (Plan.Past p : past) { LocalDate d = Instant.ofEpochSecond(p.start).atZone(z).toLocalDate(); if (!d.isBefore(from) && !d.isAfter(to)) for (Plan.Lift x : p.lifts) if (strength(x.kind)) add(out, x.move, 1); }
        return out;
    }

    static LocalDate monday(LocalDate d) { return d.minusDays(d.getDayOfWeek().getValue() - 1); }

    /** How many finished weeks, up to four, there are since the week of the first workout. */
    static int weeks(List<Plan.Past> past, LocalDate today, ZoneId z) {
        long first = Long.MAX_VALUE; for (Plan.Past p : past) first = Math.min(first, p.start); if (first == Long.MAX_VALUE) return 0;
        return (int) Math.min(4, java.time.temporal.ChronoUnit.WEEKS.between(monday(Instant.ofEpochSecond(first).atZone(z).toLocalDate()), monday(today)));
    }

    /** Average per finished week; a week without training counts as nothing done. */
    static double[] average(List<Plan.Past> past, LocalDate today, ZoneId z) {
        int n = weeks(past, today, z); LocalDate m = monday(today); double[] a = sets(past, m.minusWeeks(n), m.minusDays(1), z);
        for (int i = 0; i < a.length; i++) a[i] = n == 0 ? 0 : Math.round(a[i] / n * 2) / 2.0;
        return a;
    }

    // ---- a week by day, a month by week

    /** One bar: a day, or seven days. value: -1 where there is nothing; n: days it is made of. */
    static final class Slot { LocalDate from, to; int value = -1, n; }

    /** average and before: the average day of this period and of the one before it, -1 with too few days. sum: everything in this period, today included. */
    static final class Span {
        final List<Slot> slots = new ArrayList<>(); final List<Integer> values = new ArrayList<>(); int average = -1, before = -1, sum; boolean month;
        int days() { return values.size(); }
        int atLeast(int goal) { int n = 0; for (int v : values) if (v >= goal) n++; return n; }
    }

    /** of: the figure of a day, below zero = nothing recorded. whole: today isn't over yet, so it is shown but not averaged. */
    static Span span(ToIntFunction<LocalDate> of, LocalDate today, boolean month, boolean whole) {
        Span s = new Span(); s.month = month; int all = month ? 28 : 7, each = month ? 7 : 1, few = month ? 10 : 3; List<Integer> old = new ArrayList<>();
        for (int i = all - each; i >= 0; i -= each) {
            Slot b = new Slot(); b.to = today.minusDays(i); b.from = b.to.minusDays(each - 1); int sum = 0;
            for (LocalDate d = b.from; !d.isAfter(b.to); d = d.plusDays(1)) { int v = of.applyAsInt(d); if (v < 0) continue; s.sum += v; if (month && whole && d.equals(today)) continue; b.n++; sum += v; if (!whole || !d.equals(today)) s.values.add(v); }
            if (b.n >= (month ? 3 : 1)) b.value = Math.round((float) sum / b.n);
            s.slots.add(b);
        }
        for (int i = all; i < 2 * all; i++) { int v = of.applyAsInt(today.minusDays(i)); if (v >= 0) old.add(v); }
        if (s.values.size() >= 3) s.average = mean(s.values);
        if (s.values.size() >= few && old.size() >= few) s.before = mean(old);
        return s;
    }
    private static int mean(List<Integer> l) { long n = 0; for (int v : l) n += v; return Math.round((float) n / l.size()); }

    /** Days with a workout. value -1: before anything was recorded. average isn't used; sum and before are numbers of days. */
    static Span trained(Set<LocalDate> on, LocalDate since, LocalDate today, boolean month) {
        Span s = new Span(); s.month = month; int all = month ? 28 : 7, each = month ? 7 : 1;
        for (int i = all - each; i >= 0; i -= each) {
            Slot b = new Slot(); b.to = today.minusDays(i); b.from = b.to.minusDays(each - 1);
            for (LocalDate d = b.from; !d.isAfter(b.to); d = d.plusDays(1)) if (since != null && !d.isBefore(since)) { b.n++; b.value = Math.max(0, b.value) + (on.contains(d) ? 1 : 0); }
            if (b.value > 0) s.sum += b.value; s.slots.add(b);
        }
        if (since != null && !since.isAfter(today.minusDays(2L * all - 1))) { s.before = 0; for (int i = all; i < 2 * all; i++) if (on.contains(today.minusDays(i))) s.before++; }
        return s;
    }

    /** "20 min more than the 7 days before." amount: how to say a difference. same: differences up to this are nothing. */
    static String change(int now, int before, int same, boolean month, java.util.function.IntFunction<String> amount) {
        String then = month ? "the 4 weeks before" : "the 7 days before";
        return now < 0 || before < 0 ? "Too few earlier days to compare with yet" : now == before ? "The same as " + then : Math.abs(now - before) <= same ? "About the same as " + then : amount.apply(Math.abs(now - before)) + (now > before ? " more than " : " less than ") + then;
    }

    // ---- body weight

    static final class Kg { final LocalDate day; final double kg; Kg(LocalDate d, double k) { day = d; kg = k; } }

    /** Oldest first. Weight moves by half a kilo within a day, so it takes three entries over two weeks before anything is said. */
    static String weightChange(List<Kg> l) {
        if (l.size() < 3 || l.get(0).day.plusDays(14).isAfter(l.get(l.size() - 1).day)) return "";
        Kg now = l.get(l.size() - 1), old = l.get(0); for (Kg k : l) if (!k.day.isAfter(now.day.minusDays(28))) old = k;
        double d = Math.round((now.kg - old.kg) * 10) / 10.0; String then = nice(old.day);
        return Math.abs(d) < 0.5 ? "About the same as on " + then : Plan.kg(Math.abs(d)) + " kg " + (d > 0 ? "more" : "less") + " than on " + then;
    }

    // ---- axes

    /** Lines for a chart: the lowest, the highest, and the step between them. A small change never fills the whole height: span is the least it covers. */
    static double[] axis(double lo, double hi, double span) {
        double room = Math.max(span, (hi - lo) * 1.15), step = nice(room / 3), mid = (lo + hi) / 2, a = Math.max(0, Math.floor((mid - room / 2) / step) * step), b = a;
        while (b < hi || b - a < room) b += step;
        return new double[]{a, b, step};
    }
    /** From zero up, with at most four lines above it. */
    static int[] bars(int most, int least) { int step = (int) Math.max(1, nice(Math.max(most, least) / 4.0)), hi = step; while (hi < Math.max(most, least)) hi += step; return new int[]{hi, step}; }
    private static double nice(double s) { double p = Math.pow(10, Math.floor(Math.log10(s))); for (double k : new double[]{1, 2, 2.5, 5, 10}) if (k * p >= s - 1e-9) return k * p; return 10 * p; }

    static String nice(LocalDate d) { return d.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)); }
    /** "8 to 14 Dec" or "29 Nov to 5 Dec". */
    static String range(LocalDate a, LocalDate b) { return (a.getMonth() == b.getMonth() ? "" + a.getDayOfMonth() : nice(a)) + " to " + nice(b); }
}
