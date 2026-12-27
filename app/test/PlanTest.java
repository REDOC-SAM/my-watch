package app.mywatch;

import java.time.DayOfWeek;
import java.util.*;

public class PlanTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    static Plan.Lift l(double kg, int reps) { Plan.Lift x = new Plan.Lift(); x.kind = Plan.WEIGHT; x.kg = kg; x.reps = reps; return x; }
    static Plan.Past past(java.time.LocalDate d, String plan, java.time.ZoneId z) { Plan.Past p = new Plan.Past(); p.start = d.atTime(6, 15).atZone(z).toEpochSecond(); p.plan = plan; return p; }
    public static void main(String[] a) {
        int[] sets = {17, 16, 17, 17, 16, 18}; int n = 0;
        for (String k : Plan.KEYS) {
            Plan.Day d = Plan.day(k, Map.of());
            check(d.moves.size() == 8 && d.moves.get(0).name.equals(Plan.WARMUP) && d.moves.get(7).name.equals(Plan.COOLDOWN) && d.first() == d.moves.get(1), k + " has a warm-up, six exercises and a cool-down");
            for (int i : new int[]{0, 7}) { int s = 0; Set<String> once = new HashSet<>(); for (Plan.Part p : d.moves.get(i).parts) { s += p.seconds; check(once.add(p.name) && !p.how.isEmpty() && !p.name.contains("*"), k + " part " + p.name); } check(s == d.moves.get(i).hi * 60 && s == (i == 0 ? 360 : 300), k + " part seconds " + s); }
            check(d.moves.get(0).parts.get(5).how.startsWith(d.first().name + ":"), k + " light set");
            check(d.sets() == sets[n++], k + " sets " + d.sets());
            System.out.println(k + ": " + d.sets() + " sets, " + d.seconds() / 60 + " min " + d.seconds() % 60 + " s"); check(d.minutes() == 45 && d.seconds() <= 45 * 60, k + " seconds " + d.seconds());
            Set<String> slots = new HashSet<>();
            for (Plan.Move m : d.moves) {
                check(slots.add(m.slot), "slot twice " + m.slot); check(!m.cue.isEmpty() && m.lo <= m.hi, m.name);
                if (m.kind == Plan.WALK) continue;
                List<Plan.Move> v = Plan.versions(m); Set<String> names = new HashSet<>();
                check(v.size() >= 3 && v.get(0).name.equals(m.name), "versions of " + m.name);
                for (int i = 0; i < v.size(); i++) {
                    check(names.add(v.get(i).name) && v.get(i).version == i && v.get(i).sets == m.sets, "version " + v.get(i).name);
                    Plan.Move s = Plan.day(k, Map.of(m.slot, i)).moves.get(d.moves.indexOf(m));
                    check(s.name.equals(v.get(i).name), "swap " + s.name);
                    check(Plan.versions(s).get(0).name.equals(m.name), "back from " + s.name);
                }
            }
        }
        // a missed day moves on: week of Monday 1 March 2027
        java.time.ZoneId z = java.time.ZoneId.of("Asia/Kolkata"); List<Plan.Past> past = new ArrayList<>(); java.time.LocalDate mon = java.time.LocalDate.of(2027, 3, 1);
        past.add(past(mon.minusDays(3), "lower", z)); check("push".equals(Plan.due(mon, past, z)) && "push".equals(Plan.due(mon.plusDays(1), past, z)), "last week doesn't count; Monday missed");
        past.add(past(mon.plusDays(1), "push", z)); check("push".equals(Plan.due(mon.plusDays(1), past, z)) && Plan.trained(mon.plusDays(1), past, z) && "pull".equals(Plan.due(mon.plusDays(2), past, z)), "done today stays, next is pull");
        check(Plan.due(mon.plusDays(5), past, z) == null && Plan.open(mon.plusDays(5), past, z).equals(List.of("pull", "legs", "shupper", "lower")), "the weekend is for rest");
        for (int i = 1; i < 5; i++) past.add(past(mon.plusDays(1), Plan.KEYS.get(i), z)); check(Plan.due(mon.plusDays(4), past, z) == null, "all five done: rest");
        check(Plan.usual(DayOfWeek.MONDAY).equals("push") && Plan.usual(DayOfWeek.FRIDAY).equals("lower") && Plan.usual(DayOfWeek.SUNDAY) == null, "week");
        Plan.Move bench = Plan.day("push", Map.of()).first(); check(bench.rest() == 90 && Plan.day("push", Map.of()).moves.get(4).rest() == 60, "rests"); check(Plan.day("push", Map.of("bench", 1)).moves.get(0).parts.get(5).how.startsWith("Dumbbell bench press"), "light set follows the swap"); check(Pulse.level(90, Plan.WARMUP, Plan.WALK, 23) == Pulse.NONE, "a warm-up has no colour");
        check(bench.amount().equals("4 \u00d7 6\u201310 reps"), bench.amount());
        check(Plan.weight(bench, null) == -1 && Plan.weight(bench, List.of()) == -1, "first time");
        check(Plan.weight(bench, List.of(l(40, 10), l(40, 10), l(40, 10), l(40, 10))) == 42.5, "goes up");
        check(Plan.weight(bench, List.of(l(40, 10), l(40, 10), l(40, 10), l(40, 9))) == 40, "one short stays");
        check(Plan.weight(bench, List.of(l(40, 10), l(40, 10), l(40, 10))) == 40, "a set missing stays");
        check(Plan.weight(bench, List.of(l(35, 10), l(40, 10), l(40, 10), l(40, 10))) == 40, "a lighter set stays");
        check(Plan.guess(bench, List.of(l(40, 9), l(40, 8)), 1, 40) == 8 && Plan.guess(bench, List.of(l(40, 9)), 0, 42.5) == 6 && Plan.guess(bench, null, 0, 20) == 6, "first count shown");
        check(Plan.firstWeight(bench) == 20 && Plan.kg(42.5).equals("42.5") && Plan.kg(40).equals("40") && Plan.said(l(40, 8)).equals("40 kg \u00d7 8"), "words");
        check(Plan.lifted(List.of(l(40, 10), l(42.5, 8))) == 740, "lifted");
        java.util.function.DoubleFunction<java.util.List<Plan.Lift>> one = k -> { Plan.Lift l = new Plan.Lift(); l.kg = k; return java.util.List.of(l); };
        java.util.List<Plan.Lift> h40 = one.apply(40), h35 = one.apply(35), h20 = one.apply(20);
        ProtocolTest.check(Plan.base(h35, h40) == h40 && Plan.base(h35, one.apply(35)) == h35 && Plan.base(h40, h35) == h40 && Plan.base(h20, h40) == h20 && Plan.base(h35, null) == h35, "one lighter day doesn't lower the plan");
        System.out.println("plan tests passed");
    }
}
