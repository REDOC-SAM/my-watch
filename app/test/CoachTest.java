package app.mywatch;

import java.time.*;
import java.util.*;

public class CoachTest {
    static final ZoneId Z = ZoneId.of("Asia/Kolkata");
    static void ok(boolean c, String m) { ProtocolTest.check(c, m); }
    static Body.Day day(String date, String bed, String wake, int asleep, int hr) {
        Body.Day d = new Body.Day(); d.date = LocalDate.parse(date);
        if (bed != null) { d.night = new Body.Sleep(); d.night.start = LocalDateTime.parse(bed).atZone(Z).toEpochSecond(); d.night.end = LocalDateTime.parse(wake).atZone(Z).toEpochSecond(); d.night.light = asleep; d.night.hr = hr; }
        return d;
    }
    static int run(Coach.Rest r, java.util.function.IntUnaryOperator hr) { for (int s = 1; ; s++) if (r.now(s, hr.applyAsInt(s)) != Coach.REST) return s; }

    public static void main(String[] a) {
        // rest: 24 years old, highest 191, so 115 is "recovered"
        Coach.Rest r = new Coach.Rest(90, 150, 24); ok(r.target == 115 && r.high == 120, "target " + r.target);
        ok(run(r, s -> 150 - s) == 60, "down to 90 at 1:00: as early as allowed");
        ok(run(new Coach.Rest(90, 150, 24), s -> 150 - s / 2) == 72, "crosses 115 at 1:10, three calm seconds later");
        ok(run(new Coach.Rest(90, 160, 24), s -> 160 - s * 45 / 120) == 107, "still high at 1:30: rests on until nearly recovered");
        ok(new Coach.Rest(90, 160, 24).now(90, 118) == Coach.GO, "nearly there at the planned time is enough");
        ok(run(new Coach.Rest(90, 170, 24), s -> 140) == 180, "never recovers: stops at twice the plan");
        ok(run(new Coach.Rest(90, 150, 24), s -> -1) == 90, "no watch: the planned time");
        ok(new Coach.Rest(60, 118, 24).target == 103 && new Coach.Rest(60, 105, 24).target == 99, "easy set: 15 under its peak, with a floor");
        // readiness
        List<Body.Day> w = new ArrayList<>(List.of(day("2027-03-04", "2027-03-04T00:45", "2027-03-04T06:32", 360, 75), day("2027-03-05", "2027-03-05T01:52", "2027-03-05T09:49", 480, 75), day("2027-03-06", "2027-03-06T03:04", "2027-03-06T12:28", 570, 75), day("2027-03-08", "2027-03-08T00:45", "2027-03-08T06:28", 340, 76)));
        Coach.Ready e = Coach.ready(w); ok(e.level == Coach.LIGHTER && e.why.equals("Short night"), "short night");
        Plan.Day push = Plan.day("push", Map.of()), pull = Plan.day("pull", Map.of());
        Smart.Digest d = Coach.brief(w.get(3), e, push, 40, 40, false, List.of());
        ok(d.toString().equals("[Slept 5 h 40 min] [\nPush, go lighter\nBench press 35 kg]"), d.toString());
        ok(Coach.brief(w.get(3), e, push, -1, -1, false, List.of()).body.equals("\nPush, go lighter\nBench press"), "first time");
        w.set(3, day("2027-03-08", "2027-03-07T23:15", "2027-03-08T06:28", 440, 76)); e = Coach.ready(w); ok(e.level == Coach.FULL, "good night");
        ok(Coach.brief(w.get(3), e, pull, 42.5, 40, false, List.of()).body.equals("\nPull today\nLat pulldown 42.5 kg"), "progress: " + Coach.brief(w.get(3), e, pull, 42.5, 40, false, List.of()).body);
        w.set(3, day("2027-03-08", "2027-03-07T23:15", "2027-03-08T06:28", 440, 82)); e = Coach.ready(w); ok(e.level == Coach.LIGHTER && e.why.contains("7 higher"), "high heart: " + e.why);
        ok(Coach.ready(w.subList(2, 4)).level == Coach.FULL, "too few nights to compare");
        w.set(3, day("2027-03-08", "2027-03-08T03:35", "2027-03-08T06:28", 185, 76)); ok(Coach.brief(w.get(3), Coach.ready(w), push, 40, 40, false, List.of()).body.equals("\nGo easy today\nVery short night"), "very short");
        ok(Coach.brief(w.get(3), e, null, -1, -1, false, List.of("pull")).body.equals("\nRest day\nPull still open"), "rest day");
        ok(Coach.brief(w.get(3), e, push, 40, 40, true, List.of()).body.equals("\nWorkout done"), "done");
        // two nights with a high heart rate say more than one
        List<Body.Day> two = new ArrayList<>(List.of(day("2027-03-04", "2027-03-04T00:45", "2027-03-04T06:32", 440, 60), day("2027-03-05", "2027-03-05T00:45", "2027-03-05T06:32", 440, 60), day("2027-03-06", "2027-03-06T00:45", "2027-03-06T06:32", 440, 60), day("2027-03-07", "2027-03-07T00:45", "2027-03-07T06:32", 440, 68), day("2027-03-08", "2027-03-08T00:45", "2027-03-08T06:32", 440, 69)));
        ok(Coach.ready(two).level == Coach.EASY && Coach.brief(two.get(4), Coach.ready(two), push, 40, 40, false, List.of()).body.equals("\nGo easy today\nHeart high for 2 nights"), "two high nights: " + Coach.ready(two).why);
        two.set(3, day("2027-03-07", "2027-03-07T00:45", "2027-03-07T06:32", 440, 61)); ok(Coach.ready(two).level == Coach.LIGHTER, "one high night");
        // every line of every brief fits the watch
        for (String k : Plan.KEYS) { Plan.Day p = Plan.day(k, Map.of()); for (int lv : new int[]{Coach.FULL, Coach.LIGHTER, Coach.EASY}) { Coach.Ready q = new Coach.Ready(); q.level = lv; q.why = "Heart high for 2 nights"; for (String l : Coach.brief(w.get(3), q, p, 102.5, 40, false, List.of()).body.split("\n")) ok(l.length() <= 23, "too long: " + l); } }
        ok(Coach.brief(day("2027-03-08", null, null, 0, 0), e, push, 40, 40, false, List.of()) == null && Coach.ready(List.of()).level == Coach.FULL, "no night, no brief");
        ok(Coach.lighter(5) == 5 && Coach.lighter(20) == 17.5 && Coach.lighter(60) == 55 && Coach.lighter(10) == 10, "lighter steps");
        // awake
        Body.Sleep n = w.get(3).night; History.Minute m = new History.Minute(); m.time = n.end + 60; m.steps = 30;
        ok(Coach.up(n, List.of(m), 0, n.end + 120) && !Coach.up(n, List.of(), 0, n.end + 3600) && !Coach.up(n, List.of(), n.end + 60, n.end + 300) && Coach.up(n, List.of(), n.end + 60, n.end + 600), "awake");
        ok(!Coach.up(n, List.of(), n.start + 60, n.end + 9000), "an unlock in the middle of the night doesn't count");
        // bedtime
        List<Body.Day> days = List.of(day("2027-03-01", "2027-03-01T02:22", "2027-03-01T06:28", 200, 70), day("2027-03-02", "2027-03-01T23:59", "2027-03-02T06:29", 400, 70), day("2027-03-04", "2027-03-04T00:45", "2027-03-04T06:32", 360, 70), day("2027-03-05", "2027-03-05T01:52", "2027-03-05T09:49", 480, 70));
        Coach.Bed b = Coach.bed(LocalDate.parse("2027-03-07"), null, null, days);
        ok(b.wake.equals(LocalDateTime.parse("2027-03-08T06:00")) && b.lights.equals(LocalDateTime.parse("2027-03-07T22:00")) && b.tell.equals(LocalDateTime.parse("2027-03-07T21:30")), "after short nights " + b.lights + " tell " + b.tell);
        b = Coach.bed(LocalDate.parse("2027-03-07"), null, null, two); ok(b.lights.equals(LocalDateTime.parse("2027-03-07T22:30")) && b.tell.equals(LocalDateTime.parse("2027-03-07T22:00")), "usual " + b.lights);
        ok(Coach.bedWords(b).toString().equals("[Bed by 10:30 pm] [\nUp at 6:00 am]"), Coach.bedWords(b).toString());
        ok(Coach.bed(LocalDate.parse("2027-03-07"), null, LocalDateTime.parse("2027-03-08T06:30"), two).wake.equals(LocalDateTime.parse("2027-03-08T05:15")) && Coach.bed(LocalDate.parse("2027-03-07"), null, LocalDateTime.parse("2027-03-08T07:45"), two).wake.getHour() == 6 && Coach.bed(LocalDate.parse("2027-03-06"), null, LocalDateTime.parse("2027-03-07T07:45"), two).wake.getMinute() == 30, "early events");
        ok(Coach.event("Weekly catch-up with everyone from the whole team", LocalTime.of(10, 30), 10).toString().equals("[In 10 min] [\nWeekly catch-up with everyone from the\u2026\n10:30 am]"), "event " + Coach.event("Weekly catch-up with everyone from the whole team", LocalTime.of(10, 30), 10));
        ok(Coach.bed(LocalDate.parse("2027-03-06"), null, null, days) == null, "Sunday is free: nothing without an alarm");
        ok(Coach.bed(LocalDate.parse("2027-03-06"), LocalDateTime.parse("2027-03-07T07:30"), null, days).wake.getHour() == 7 && Coach.bed(LocalDate.parse("2027-03-06"), LocalDateTime.parse("2027-03-07T14:30"), null, days) == null, "alarm wins; an afternoon alarm is not for waking");
        ok(Coach.bed(LocalDate.parse("2027-03-07"), LocalDateTime.parse("2027-03-08T04:00"), null, days).tell.equals(LocalDateTime.parse("2027-03-07T20:30")), "never before 8:30 pm");
        // steps, money
        ok(Coach.steps(4800, 6000, 100).toString().equals("[1,200 steps left] [\nWalk 12 min]"), "steps " + Coach.steps(4800, 6000, 100));
        ok(Coach.steps(6000, 6000, 100) == null && Coach.steps(3000, 6000, 100) == null, "not when done or far off");
        ok(Coach.paid(45000, "SWIGGY", 1800).toString().equals("[\u20b9450 paid] [\n\u20b91,800 left today\nto SWIGGY]") && Coach.paid(45000, "X", -120).body.startsWith("\n\u20b9120 over for today"), "paid");
        System.out.println("coach tests passed");
    }
}
