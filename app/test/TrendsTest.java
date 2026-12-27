package app.mywatch;

import java.time.*;
import java.util.*;

public class TrendsTest {
    static final ZoneId Z = ZoneId.of("Asia/Kolkata"); static final String BENCH = "Barbell bench press"; static final LocalDate T = LocalDate.parse("2027-02-28");
    static void ok(boolean c, String m) { ProtocolTest.check(c, m); }
    static long clock;

    /** "40x8,8,7": one workout with one exercise. */
    static Plan.Past did(String day, String slot, String move, char kind, String sets) {
        Plan.Past p = new Plan.Past(); p.start = LocalDate.parse(day).atTime(6, 15).atZone(Z).toEpochSecond(); p.end = p.start + 3000; p.plan = "push"; clock = p.start;
        for (String part : sets.split(" ")) { String[] x = part.split("x"); for (String r : x[x.length - 1].split(",")) { Plan.Lift l = new Plan.Lift(); l.session = p.start; l.start = clock += 100; l.end = l.start + 40; l.slot = slot; l.move = move; l.kind = kind; l.kg = x.length > 1 ? Double.parseDouble(x[0]) : 0; l.reps = Integer.parseInt(r); p.lifts.add(l); } }
        return p;
    }
    /** Weekly workouts, newest first as Store gives them; the last one on Monday 22 February. */
    static List<Plan.Past> weekly(String slot, String move, char kind, String... sets) { List<Plan.Past> l = new ArrayList<>(); for (int i = 0; i < sets.length; i++) l.add(0, did(LocalDate.parse("2027-02-22").minusWeeks(sets.length - 1 - i).toString(), slot, move, kind, sets[i])); return l; }
    static Trends.Stuck bench(Set<LocalDate> easy, String... sets) { return Trends.stuck(BENCH, Trends.points(BENCH, weekly("bench", BENCH, 'w', sets), easy, Z), T, Set.of()); }

    public static void main(String[] a) {
        // every exercise in the plan, other versions included, has a muscle
        Set<String> names = new TreeSet<>();
        for (String k : Plan.KEYS) for (Plan.Move m : Plan.day(k, Map.of()).moves) for (Plan.Move v : Plan.versions(m)) { boolean s = v.kind == 'w' || v.kind == 'b'; ok(!s || Trends.works(v.name) != null, "no muscle for " + v.name); if (s) names.add(v.name); }
        for (String s : new String[]{"Plank", "Side plank", "Hollow hold", "Incline walk"}) ok(Trends.works(s) == null, s + " is no strength set");
        double[] p = Trends.planned(Map.of()); int c = Trends.MUSCLES.length, all = 0; for (String k : Plan.KEYS.subList(0, 5)) for (Plan.Move m : Plan.day(k, Map.of()).moves) if (m.kind == 'w' || m.kind == 'b') all += m.sets;
        ok(p[c] == all, "planned sets " + p[c] + " " + all); ok(p[0] == 10 && p[4] == 3 + 13 / 2.0 && p[10] == 2 + 2 + 5, "chest " + p[0] + ", biceps " + p[4] + ", abs " + p[10]);
        ok(Trends.planned(Map.of("crunch", 1))[10] == p[10], "another version, same muscle");

        // counting a week
        List<Plan.Past> w = List.of(did("2027-02-22", "bench", BENCH, 'w', "40x8,8,7,6"), did("2027-02-24", "plank", "Plank", 's', "40,40"), did("2027-02-21", "bench", BENCH, 'w', "40x8"));
        double[] s = Trends.sets(w, Trends.monday(T), T, Z); ok(s[0] == 4 && s[5] == 2 && s[c] == 4, "this week: " + Arrays.toString(s));
        ok(Trends.weeks(w, T, Z) == 1 && Trends.weeks(List.of(), T, Z) == 0 && Trends.average(w, T, Z)[0] == 1, "one finished week, one set");
        ok(Trends.weeks(w, LocalDate.parse("2027-03-08"), Z) == 3 && Trends.average(w, LocalDate.parse("2027-03-08"), Z)[0] == 1.5, "a week off counts as nothing: 5 sets in 3 weeks");

        // progress and bests
        List<Trends.Point> l = Trends.points(BENCH, weekly("bench", BENCH, 'w', "40x8,8,7,6", "42.5x8,7 40x10", "35x12,12", "42.5x9,8"), Set.of(), Z);
        ok(l.size() == 4 && l.get(1).kg == 42.5 && l.get(1).reps == 8 && l.get(2).light && !l.get(3).light, "points"); ok(Trends.best(l) == l.get(3) && Trends.most(l).reps == 12 && Trends.most(l).kg == 35, "bests");
        ok(Trends.said(l.get(0).lifts).equals("40 kg \u00d7 8, 8, 7, 6") && Trends.said(l.get(1).lifts).equals("42.5 \u00d7 8, 42.5 \u00d7 7, 40 \u00d7 10"), "said " + Trends.said(l.get(1).lifts));
        ok(l.get(3).better(l.get(1)) && !l.get(1).better(l.get(1)), "one more rep is better");

        // stuck
        Set<LocalDate> no = Set.of(); ok(bench(no, "40x8,8,8,8", "40x8,8,8,8", "40x8,8,8,8") == null, "three workouts are too few to say");
        Trends.Stuck k = bench(no, "40x8,8,8,8", "40x8,8,8,8", "40x8,8,7,7", "40x8,8,8,8"); ok(k != null && k.to == 35 && k.advice().equals("Take one lighter week: 35 kg next time, then back to 40 kg."), "stuck: " + (k == null ? null : k.advice()));
        ok(bench(no, "40x8,8,8,8", "40x8,8,8,8", "40x8,8,7,7", "40x8,8,8,9") == null, "one more rep"); ok(bench(no, "40x8,8,8,8", "42.5x6,6,6,6", "42.5x6,6,6,6", "42.5x6,6,6,6") == null, "more weight within the last three");
        ok(bench(no, "40x8,8,8", "40x8,8,8,8", "40x8,8,8", "40x8,8,8,8") != null, "an extra set is not a gain"); ok(bench(no, "40x10,10,10,10", "40x10,10,10,10", "40x10,10,10,10", "40x10,10,10,10") == null, "all sets at the top: the plan already says 2.5 kg more");
        ok(bench(no, "40x8,8,8,8", "40x8,8,8,8", "40x8,8,8,8", "40x8,8,8,8", "35x8,8,8,8") == null, "just took the lighter one: quiet");
        k = bench(no, "40x8,8,8,8", "40x8,8,8,8", "35x8,8,8,8", "40x8,8,8,8", "40x8,8,8,8"); ok(k != null && k.to < 0 && k.other.equals("Dumbbell bench press"), "lighter didn't help: another version");
        ok(bench(no, "40x8,8,8,8", "35x8,8,8,8", "40x8,8,8,8", "40x8,8,8,8") == null, "a lighter day does not count as one of the three");
        ok(bench(Set.of(LocalDate.parse("2027-02-15"), LocalDate.parse("2027-02-08")), "40x8,8,8,8", "40x8,8,8,8", "35x8,8,8,8", "35x8,8,8,8", "40x8,8,8,8") == null, "two bad nights in a row, both lighter");
        ok(Trends.stuck(BENCH, Trends.points(BENCH, weekly("bench", BENCH, 'w', "40x8", "40x8", "40x8", "40x8"), no, Z), T.plusDays(40), Set.of()) == null, "given up weeks ago");
        String raise = "Dumbbell lateral raise"; Set<LocalDate> bad = Set.of(LocalDate.parse("2027-02-15")); List<Plan.Past> r = weekly("latraise", raise, 'w', "5x12,12,12,12", "5x12,12,12,12", "5x9,9,9,9", "5x12,12,12,12");
        ok(Trends.points(raise, r, bad, Z).get(2).light && Trends.stuck(raise, Trends.points(raise, r, bad, Z), T, Set.of()) == null, "5 kg can't go down, but the night was bad");
        k = Trends.stuck(raise, Trends.points(raise, r, no, Z), T, Set.of("Cable lateral raise")); ok(k != null && k.to < 0 && k.other.equals("Seated dumbbell lateral raise"), "too light to go lighter: " + (k == null ? null : k.other));
        ok(Trends.stuck("Plank", Trends.points("Plank", weekly("plank", "Plank", 's', "40", "40", "40", "40"), no, Z), T, Set.of()) == null, "holds are left alone");
        ok(Trends.allStuck(weekly("bench", BENCH, 'w', "40x8,8", "40x8,8", "40x8,8", "40x8,8"), no, T, Z, Map.of()).size() == 1 && Trends.allStuck(List.of(), no, T, Z, Map.of()).isEmpty(), "all of them");

        // weeks and months
        Trends.Span x = Trends.span(d -> d.isAfter(T.minusDays(5)) ? 400 : -1, T, false, false); ok(x.slots.size() == 7 && x.average == 400 && x.days() == 5 && x.before == -1 && x.slots.get(0).value == -1, "five nights, nothing before");
        x = Trends.span(d -> d.equals(T) ? 10 : d.isAfter(T.minusDays(7)) ? 6000 : 5000, T, false, true); ok(x.average == 6000 && x.before == 5000 && x.atLeast(6000) == 6 && x.slots.get(6).value == 10 && x.sum == 36010, "today is shown, not averaged");
        ok(Trends.span(d -> d.isAfter(T.minusDays(2)) ? 400 : -1, T, false, false).average == -1, "two nights are no average");
        x = Trends.span(d -> d.equals(T) ? 10 : 6000, T, true, true); ok(x.slots.size() == 4 && x.slots.get(3).value == 6000 && x.slots.get(3).n == 6 && x.slots.get(3).to.equals(T) && x.slots.get(0).from.equals(T.minusDays(27)) && x.before == 6000, "a month");
        ok(Trends.span(d -> d.isAfter(T.minusDays(9)) ? 400 : -1, T, true, false).slots.get(2).value == -1, "two nights don't make a week");
        x = Trends.trained(Set.of(T, T.minusDays(1), T.minusDays(8)), T.minusDays(20), T, false); ok(x.sum == 2 && x.before == 1, "trained");
        x = Trends.trained(Set.of(T), T.minusDays(9), T, true); ok(x.before == -1 && x.slots.get(0).value == -1 && x.slots.get(3).value == 1 && x.slots.get(2).value == 0, "before the app there is nothing, not zero");
        ok(Trends.change(400, 380, 10, false, Body::hm).equals("20 min more than the 7 days before") && Trends.change(400, 395, 10, true, Body::hm).equals("About the same as the 4 weeks before") && Trends.change(400, -1, 10, true, Body::hm).startsWith("Too few"), "change");

        // body weight
        List<Trends.Kg> g = new ArrayList<>(List.of(new Trends.Kg(T.minusDays(35), 73), new Trends.Kg(T.minusDays(28), 72.8), new Trends.Kg(T.minusDays(7), 72))); ok(Trends.weightChange(g).equals("1 kg less than on 24 Jan"), Trends.weightChange(g));
        g.add(new Trends.Kg(T, 72.4)); ok(Trends.weightChange(g).equals("About the same as on 31 Jan"), Trends.weightChange(g)); ok(Trends.weightChange(g.subList(2, 4)).isEmpty() && Trends.weightChange(List.of()).isEmpty(), "too little to say");

        // axes hold their figures and never blow up a small change
        for (double[] q : new double[][]{{40, 42.5, 10}, {5, 5, 10}, {71.8, 72.4, 4}, {20, 117.5, 10}, {8, 12, 6}, {0, 0, 6}}) { double[] y = Trends.axis(q[0], q[1], q[2]); long lines = Math.round((y[1] - y[0]) / y[2]); ok(y[0] <= q[0] && y[1] >= q[1] && y[1] - y[0] >= q[2] - 1e-9 && lines >= 2 && lines <= 5, Arrays.toString(q) + " " + Arrays.toString(y)); }
        for (int q : new int[]{0, 6000, 9400, 23000}) { int[] y = Trends.bars(q, 8000); ok(y[0] >= q && y[0] >= 8000 && y[0] / y[1] <= 5, q + " " + Arrays.toString(y)); }
        ok(Trends.range(LocalDate.parse("2027-02-08"), LocalDate.parse("2027-02-14")).equals("8 to 14 Feb") && Trends.range(LocalDate.parse("2027-01-29"), LocalDate.parse("2027-02-04")).equals("29 Jan to 4 Feb"), "dates");

        // ten weeks of minutes, a week at a time, as the page reads them
        List<History.Minute> m = new ArrayList<>(); long from = T.minusDays(7).atStartOfDay(Z).toEpochSecond(); for (int i = 0; i < 8 * 1440; i++) { History.Minute q = new History.Minute(); q.time = from + i * 60L; q.steps = i % 1440 > 420 && i % 9 < 3 ? 40 : 0; q.hr = i % 5 == 0 ? 70 : 0; m.add(q); }
        long t = System.nanoTime(); for (int i = 0; i < 10; i++) Body.days(T, 7, Z, m, List.of(), List.of(), Map.of()); t = (System.nanoTime() - t) / 1000000;
        System.out.println("trends tests passed, " + names.size() + " exercises have a muscle, ten weeks of history in " + t + " ms");
    }
}
