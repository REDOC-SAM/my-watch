package app.mywatch;

import java.time.*;
import java.util.*;

/** Runs the sleep and activity rules over a made-up week. */
public class BodyTest {
    static final ZoneId Z = ZoneId.of("Asia/Kolkata");
    static final List<History.Minute> minutes = new ArrayList<>();
    static final List<History.Stage> stages = new ArrayList<>();
    static long at(LocalDate d, int h, int m) { return d.atTime(h, m).atZone(Z).toEpochSecond(); }
    static void minute(long t, int steps, int hr) { History.Minute m = new History.Minute(); m.time = t; if (steps > 0) { m.steps = steps; m.metres = steps * 3 / 4; m.kcal = steps / 25; } m.hr = hr; minutes.add(m); }
    static void stage(long t, int kind, int length) { History.Stage s = new History.Stage(); s.time = t; s.stage = kind; s.minutes = length; stages.add(s); }
    /** Asleep for this many minutes: a quarter deep, a quarter dreaming, the rest light. */
    static void sleep(long t, int length) {
        stage(t, History.START, 0); int q = length / 4;
        stage(t, History.LIGHT, length - 2 * q); stage(t + 60L * (length - 2 * q), History.DEEP, q); stage(t + 60L * (length - q), History.REM, q); stage(t + 60L * length, History.END, 0);
        for (int i = 0; i < length; i += 5) minute(t + 60L * i, 0, 60);
    }

    public static void main(String[] a) {
        LocalDate last = LocalDate.of(2027, 3, 7);
        for (int i = 6; i >= 0; i--) {
            LocalDate d = last.minusDays(i);
            if (i == 4) { for (int k = 0; k < 30; k++) minute(at(d, 18, k), 100, 95); continue; } // the watch lay on the table that night
            sleep(at(d, 0, 30), 200); sleep(at(d, 4, 20), 160); // one night in two pieces, half an hour apart
            for (int k = 0; k < 240; k += 5) minute(at(d, 9, 0) + 60L * k, 0, 80);
            if (i == 0) sleep(at(d, 14, 0), 60); // a nap, by its heart rate
            for (int k = 0; k < 30; k++) minute(at(d, 18, k), 100, i == 1 ? 130 : 95);
        }
        minutes.sort(Comparator.comparingLong(m -> m.time));
        List<Body.Day> w = Body.days(last, 7, Z, minutes, stages, List.of(), Map.of()); Body.Day d = w.get(6);
        ProtocolTest.check(d.night.asleep() == 360 && d.night.awake == 30 && d.night.deep == 90 && d.night.hr == 60, "two pieces make one night");
        ProtocolTest.check(d.naps.size() == 1 && d.naps.get(0).sure && d.slept() == 420, "a nap the heart rate agrees with");
        ProtocolTest.check(w.get(2).night == null && w.get(2).watchOff && w.get(2).steps == 3000, "watch off for a night");
        ProtocolTest.check(d.steps == 3000 && d.walkMinutes == 30 && d.stretches.size() == 1 && d.stretches.get(0).kind == Body.WALK, "a walk");
        ProtocolTest.check(w.get(5).stretches.get(0).kind == Body.WORKOUT, "a high heart rate for a while is a workout");
        // the phone noticed a ride; the user has the last word
        long s = d.stretches.get(0).start; List<Body.Ride> ride = List.of(new Body.Ride(s, s + 30 * 60));
        Body.Day r = Body.days(last, 7, Z, minutes, stages, ride, Map.of()).get(6);
        ProtocolTest.check(r.rideSteps == 3000 && r.steps == 3000 && r.stretches.get(0).kind == Body.RIDE && Arrays.stream(r.hours).sum() == 0, "a ride isn't walking");
        for (Body.Day x : Body.days(last, 7, Z, minutes, stages, List.of(new Body.Ride(s + 120, s + 180)), Map.of())) ProtocolTest.check(Arrays.stream(x.hours).sum() == x.steps - x.rideSteps, "hours add up on " + x.date);
        ProtocolTest.check(Body.days(last, 7, Z, minutes, stages, ride, Map.of(s, "walk")).get(6).rideSteps == 0, "the user's word wins");
        ProtocolTest.check(Body.days(last, 7, Z, minutes, stages, List.of(), Map.of(d.naps.get(0).start, "awake")).get(6).slept() == 360, "a dismissed nap doesn't count");
        System.out.println("body tests passed");
    }
}
