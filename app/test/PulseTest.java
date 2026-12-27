package app.mywatch;

import java.util.*;

public class PulseTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    static Plan.Lift l(String move, char kind, long start, long end, int top, int reps) { Plan.Lift x = new Plan.Lift(); x.move = move; x.kind = kind; x.start = start; x.end = end; x.top = top; x.reps = reps; return x; }
    public static void main(String[] a) {
        java.time.LocalDate d = java.time.LocalDate.of(2026, 12, 27);
        check(Pulse.age(d) == 26 && Pulse.age(java.time.LocalDate.of(2026, 12, 31)) == 26 && Pulse.age(java.time.LocalDate.of(2027, 1, 1)) == 27, "age");
        check(Pulse.most(30) == 187 && Pulse.most(20) == 194, "highest");
        for (String s : List.of("Barbell squat", "Barbell bench press", "Seated cable row", "Lat pulldown", "Hip thrust", "Push-up")) check(Pulse.big(s), "big " + s);
        for (String s : List.of("Barbell curl", "Dumbbell lateral raise", "Cable triceps pushdown", "Leg press calf raise", "Straight-arm pulldown", "Plank", "Floor crunch", "Cable face pull")) check(!Pulse.big(s), "small " + s);
        for (int age = 15; age <= 80; age++) for (char k : new char[]{'w', 'c'}) for (String s : List.of("Barbell squat", "Barbell curl")) {
            Pulse.Band b = Pulse.band(s, k, age); check(b.under < b.lo && b.lo < b.hi && b.hi < b.over && b.over < Pulse.most(age), "band " + s + age);
            int last = -1, changes = 0; for (int h = 40; h < 220; h++) { int v = Pulse.level(h, s, k, age); check(v != Pulse.NONE, "always a colour"); if (v != last) changes++; last = v; }
            check(changes == 5, "red, yellow, green, yellow, red");
        }
        check(Pulse.level(-1, "Barbell squat", 'w', 30) == Pulse.NONE, "no colour without a reading");
        check(Pulse.level(130, "Barbell squat", 'w', 30) == Pulse.GOOD && Pulse.level(105, "Barbell squat", 'w', 30) == Pulse.NEAR && Pulse.level(80, "Barbell squat", 'w', 30) == Pulse.OFF && Pulse.level(105, "Barbell curl", 'w', 30) == Pulse.GOOD, "colours");
        Plan.Lift one = l("Barbell squat", 'w', 0, 40, 85, 8), two = l("Barbell squat", 'w', 130, 170, 130, 8), three = l("Barbell squat", 'w', 400, 440, 100, 8), four = l("Barbell squat", 'w', 530, 570, 95, 10), five = l("Barbell squat", 'w', 660, 700, 95, 7), six = l("Barbell squat", 'w', 790, 830, 180, 7);
        List<Plan.Lift> all = List.of(one, two, three, four, five, six);
        String[] says = {"Warm up more", "Good heart rate", "You rested 3:50", "more weight", "Push a little harder", "Rest longer"};
        for (int i = 0; i < 6; i++) check(Pulse.advice(all.get(i), all, 30, 10, 90).contains(says[i]), i + ": " + Pulse.advice(all.get(i), all, 30, 10, 90));
        System.out.println("pulse tests passed");
    }
}
