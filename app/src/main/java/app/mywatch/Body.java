package app.mywatch;

import java.time.*;
import java.util.*;

/** Turns the watch's raw history into sleep, naps, walks, rides and workouts. No Android in here, so it can be tested on the laptop. */
final class Body {
    static final int WALK = 0, WORKOUT = 1, RIDE = 2;

    static final class Sleep {
        long start, end;
        int deep, light, rem, awake, hr = -1;
        boolean nap, dismissed, sure = true; // dismissed: the user said they were awake. sure: heart rate agrees it was sleep
        int asleep() { return deep + light + rem; }
    }

    static final class Stretch { long start, end; int steps, metres, kcal, topHr = -1, kind; boolean marked; }

    /** Riding, as noticed by the phone. */
    static final class Ride { final long start, end; Ride(long s, long e) { start = s; end = e; } }

    static final class Day {
        LocalDate date;
        Sleep night;
        final List<Sleep> naps = new ArrayList<>(); // since 3 pm the day before
        final List<Stretch> stretches = new ArrayList<>();
        final List<Gym.Workout> workouts = new ArrayList<>(); // recorded on the watch
        int steps, rideSteps, walkMinutes, restHr = -1;
        final int[] hours = new int[24]; // steps in each hour, without the bike: together they are steps - rideSteps
        boolean watchOff; // nothing at all was recorded that night
        int slept() { int n = night == null ? 0 : night.asleep(); for (Sleep s : naps) if (!s.dismissed) n += s.asleep(); return n; }
    }

    /** marks: start time -> what the user said about that nap ("awake") or stretch ("ride", "walk"). */
    static List<Day> days(LocalDate last, int count, ZoneId zone, List<History.Minute> minutes, List<History.Stage> stages, List<Ride> rides, Map<Long, String> marks) {
        List<Sleep> sleeps = sleeps(stages, minutes);
        List<Day> out = new ArrayList<>();
        for (int i = count - 1; i >= 0; i--) {
            Day d = new Day();
            d.date = last.minusDays(i);
            long midnight = d.date.atStartOfDay(zone).toEpochSecond(), next = d.date.plusDays(1).atStartOfDay(zone).toEpochSecond();
            long from = d.date.minusDays(1).atTime(15, 0).atZone(zone).toEpochSecond(), to = d.date.atTime(15, 0).atZone(zone).toEpochSecond();
            for (Sleep s : sleeps) if (s.start >= from && s.start < to) {
                d.naps.add(s);
                if (s.end > midnight && s.end < to && (d.night == null || s.asleep() > d.night.asleep()) && s.asleep() >= 120) d.night = s;
            }
            d.naps.remove(d.night);
            for (Sleep s : d.naps) { s.nap = true; s.dismissed = "awake".equals(marks.get(s.start)); }
            boolean any = false;
            List<Integer> hrs = new ArrayList<>();
            for (History.Minute m : minutes) {
                if (m.time >= midnight + 1800 && m.time < midnight + 5 * 3600 + 1800) any = true;
                if (m.time >= midnight && m.time < next && m.hr > 0) hrs.add(m.hr);
            }
            d.watchOff = d.night == null && !any;
            Collections.sort(hrs);
            if (hrs.size() >= 20) d.restHr = hrs.get(hrs.size() / 20); // the calmest twentieth of the day
            stretches(d, midnight, next, minutes, rides, marks);
            out.add(d);
        }
        judge(out, minutes);
        return out;
    }

    /** The watch splits one sleep into pieces. Joins pieces less than 75 minutes apart unless you walked in between. */
    static List<Sleep> sleeps(List<History.Stage> stages, List<History.Minute> minutes) {
        List<Sleep> out = new ArrayList<>();
        Sleep cur = null;
        for (History.Stage s : stages) {
            if (s.stage == History.START) {
                Sleep prev = out.isEmpty() ? null : out.get(out.size() - 1);
                if (prev != null && s.time - prev.end <= 75 * 60 && steps(minutes, prev.end, s.time) < 150) { cur = prev; cur.awake += (s.time - prev.end) / 60; }
                else { cur = new Sleep(); cur.start = cur.end = s.time; out.add(cur); }
            } else if (cur != null && s.stage == History.END) { cur.end = Math.max(cur.end, s.time); cur = null; }
            else if (cur != null) {
                cur.end = Math.max(cur.end, s.time + 60L * s.minutes);
                if (s.stage == History.DEEP) cur.deep += s.minutes; else if (s.stage == History.REM) cur.rem += s.minutes;
                else if (s.stage == History.AWAKE) cur.awake += s.minutes; else cur.light += s.minutes;
            }
        }
        for (Sleep s : out) s.hr = averageHr(minutes, s.start, s.end);
        return out;
    }

    private static int steps(List<History.Minute> l, long a, long b) { int n = 0; for (History.Minute m : l) if (m.time >= a && m.time <= b && m.steps > 0) n += m.steps; return n; }

    private static int averageHr(List<History.Minute> l, long a, long b) { int n = 0, sum = 0; for (History.Minute m : l) if (m.time >= a && m.time <= b && m.hr > 0) { n++; sum += m.hr; } return n < 3 ? -1 : Math.round((float) sum / n); }

    /** A nap counts as sure when heart rate was nearer to your nights than to your sitting-awake level. */
    private static void judge(List<Day> days, List<History.Minute> minutes) {
        int n = 0, sum = 0, an = 0, asum = 0;
        List<Sleep> all = new ArrayList<>();
        for (Day d : days) { if (d.night != null) { all.add(d.night); if (d.night.hr > 0) { n++; sum += d.night.hr; } } all.addAll(d.naps); }
        for (History.Minute m : minutes) {
            if (m.hr <= 0 || m.steps > 0) continue;
            boolean asleep = false;
            for (Sleep s : all) asleep |= m.time >= s.start && m.time <= s.end;
            if (!asleep) { an++; asum += m.hr; }
        }
        for (Day d : days) for (Sleep s : d.naps) s.sure = n > 0 && an > 20 && s.hr > 0 && s.asleep() >= 30 && s.hr <= (sum / n + asum / an) / 2;
    }

    private static void stretches(Day d, long from, long to, List<History.Minute> minutes, List<Ride> rides, Map<Long, String> marks) {
        Stretch cur = null; int fast = 0;
        List<Stretch> all = new ArrayList<>();
        Map<Stretch, Integer> riding = new HashMap<>(), high = new HashMap<>();
        for (History.Minute m : minutes) {
            if (m.time < from || m.time >= to) continue;
            if (m.steps > 0) {
                d.steps += m.steps;
                if (cur == null || m.time - cur.end > 180) { cur = new Stretch(); cur.start = m.time; all.add(cur); }
                cur.end = m.time; cur.steps += m.steps; cur.metres += Math.max(0, m.metres); cur.kcal += Math.max(0, m.kcal);
                for (Ride r : rides) if (m.time + 59 >= r.start && m.time <= r.end) { riding.merge(cur, m.steps, Integer::sum); break; }
            }
            if (cur != null && m.hr > 0 && m.time - cur.end <= 180) { cur.topHr = Math.max(cur.topHr, m.hr); if (m.hr >= 110) high.merge(cur, 1, Integer::sum); }
        }
        for (Stretch s : all) {
            String said = marks.get(s.start);
            s.marked = said != null;
            int auto = riding.getOrDefault(s, 0);
            if ("ride".equals(said) || said == null && auto * 2 > s.steps) s.kind = RIDE;
            else if (s.topHr >= 125 && high.getOrDefault(s, 0) >= 4) s.kind = WORKOUT;
            d.rideSteps += s.kind == RIDE ? s.steps : said == null ? auto : 0;
            if ((s.end - s.start) / 60 + 1 >= 5 && s.steps >= 150 || s.kind == RIDE && s.steps >= 30) d.stretches.add(s);
            if (s.kind == RIDE) continue;
            for (History.Minute m : minutes) if (m.time >= s.start && m.time <= s.end && m.steps > 0) {
                if (m.steps >= 60) d.walkMinutes++;
                boolean rode = false;
                if (said == null) for (Ride r : rides) rode |= m.time + 59 >= r.start && m.time <= r.end;
                if (!rode) d.hours[(int) Math.min(23, (m.time - from) / 3600)] += m.steps;
            }
        }
    }

    // ---- words

    static String hm(int min) { return min < 60 ? min + " min" : min / 60 + " h" + (min % 60 == 0 ? "" : " " + min % 60 + " min"); }

    /** One honest line about a night. */
    static String verdict(Day d) {
        if (d.night == null) return d.watchOff ? "Nothing recorded. The watch was probably off your wrist." : "No night sleep recorded.";
        int n = d.night.asleep(), all = d.slept();
        String s = n < 300 ? "Very short night." : n < 360 ? "Short night." : n < 420 ? "A little short." : n <= 570 ? "Good length." : "Long sleep.";
        if (n < 420 && all >= 420) return s + " With naps you reached " + hm(all) + ", but one unbroken night rests you better.";
        return n < 420 ? s + " Aim for at least 7 hours." : s;
    }

    /** What the week as a whole says, most important first. */
    static List<String> week(List<Day> days, ZoneId zone) {
        List<String> out = new ArrayList<>();
        List<Integer> beds = new ArrayList<>(), wakes = new ArrayList<>(); int sum = 0, shortNights = 0;
        for (Day d : days) if (d.night != null) {
            long noon = d.date.minusDays(1).atTime(12, 0).atZone(zone).toEpochSecond();
            beds.add((int) (d.night.start - noon) / 60); wakes.add((int) (d.night.end - noon) / 60);
            sum += d.night.asleep(); if (d.night.asleep() < 420) shortNights++;
        }
        int n = beds.size();
        if (n < 3) { out.add("Wear the watch for a few more nights and your pattern will show here."); return out; }
        out.add("Average night: " + hm(sum / n) + ". " + (shortNights == 0 ? "None were under 7 hours." : shortNights + " of " + n + " were under 7 hours."));
        Collections.sort(beds); Collections.sort(wakes);
        int swing = beds.get(n - 1) - beds.get(0);
        out.add("Bedtime moved between " + clock(beds.get(0)) + " and " + clock(beds.get(n - 1)) + (swing > 120 ? ". That swing is the main thing to fix." : ". That\u2019s nicely steady."));
        out.add("Wake-up moved between " + clock(wakes.get(0)) + " and " + clock(wakes.get(n - 1)) + ".");
        return out;
    }

    private static String clock(int minutesAfterNoon) { int m = (minutesAfterNoon + 720) % 1440; return String.format(Locale.ROOT, "%d:%02d %s", m / 60 % 12 == 0 ? 12 : m / 60 % 12, m % 60, m < 720 ? "AM" : "PM"); }
}
