package app.mywatch;

import java.time.*;
import java.util.*;

/** The rules behind the smart buzzes: when a rest is over, how hard to train today, when to go to bed, when a walk still reaches the goal. No Android in here. */
final class Coach {
    static final int FULL = 0, LIGHTER = 1, EASY = 2;

    // ---- rest between sets, by heart rate

    static final int REST = 0, GO = 1, LATE = 2;

    /**
     * A rest ends when the heart has come down: to 60 % of its highest, or 15 beats under the set's peak if the set was easier. Never before two
     * thirds of the planned rest, because muscles need that time even when the heart is quick; and never past twice the plan.
     */
    static final class Rest {
        final int plan, target, high; private int calm;
        Rest(int planSeconds, int peak, int age) { int m = Pulse.most(age); plan = planSeconds; int easy = Math.round(m * 0.60f); high = easy + 5; target = peak > 0 ? Math.max(Math.round(m * 0.52f), Math.min(easy, peak - 15)) : easy; }
        int first() { return plan * 2 / 3; }
        int longest() { return plan * 2; }

        /** Asked once a second. hr below 1 = no reading: then only the planned time counts. */
        int now(int seconds, int hr) {
            calm = hr > 0 && hr <= target ? calm + 1 : 0;
            if (seconds >= longest()) return LATE;
            if (seconds >= first() && calm >= 3) return GO;
            if (seconds >= plan) return hr > high ? REST : GO;
            return REST;
        }
    }

    // ---- the morning

    static final class Ready { int level = FULL; String why = ""; }

    /** days: oldest first, today last. Compares with this user's own nights, never with other people's. */
    static Ready ready(List<Body.Day> days) {
        Ready r = new Ready(); Body.Day d = days.isEmpty() ? null : days.get(days.size() - 1);
        if (d == null || d.night == null) return r;
        int slept = d.slept(), n = 0, sum = 0;
        for (Body.Day x : days) if (x != d && x.night != null && x.night.hr > 0) { n++; sum += x.night.hr; }
        int usual = n == 0 ? 0 : Math.round((float) sum / n), above = n >= 3 && d.night.hr > 0 ? d.night.hr - usual : 0; Body.Day y = days.size() > 1 ? days.get(days.size() - 2) : null;
        boolean before = n >= 4 && y.night != null && y.night.hr > 0 && y.night.hr - usual >= 4; // two nights in a row: the body is fighting something, or tired out
        if (slept < 240) { r.level = EASY; r.why = "Very short night"; }
        else if (above >= 5 && before) { r.level = EASY; r.why = "Heart high for 2 nights"; }
        else if (slept < 345) { r.level = LIGHTER; r.why = "Short night"; }
        else if (above >= 6) { r.level = LIGHTER; r.why = "Heart was " + above + " higher than usual asleep"; }
        return r;
    }

    /** About 10 % less, on the 2.5 kg steps a gym has. Small weights stay as they are. */
    static double lighter(double kg) { return Math.round(kg * 0.9 / 2.5) * 2.5; }

    static String shortName(String move) { return move.replaceFirst("^(Seated dumbbell|Barbell|Machine|Seated|Dumbbell) ", "").toLowerCase(Locale.ROOT); }

    /** Short enough to read in one look: a title and two lines of at most 22 letters. key: today's plan, null on a rest day. kg: planned weight of its first exercise, below zero when unknown. open: days of this week not done (their keys), on a rest day. */
    static Smart.Digest brief(Body.Day d, Ready r, Plan.Day plan, double kg, double lastKg, boolean trained, List<String> open) {
        if (d.night == null) return null;
        String b;
        if (trained) b = "Workout done";
        else if (plan == null) b = "Rest day" + (open.isEmpty() ? "" : "\n" + Plan.name(open.get(0)) + " still open");
        else if (r.level == EASY) b = "Go easy today\n" + r.why;
        else {
            double use = kg > 0 && r.level == LIGHTER ? lighter(kg) : kg;
            b = (r.level == LIGHTER ? plan.name.replaceFirst(" \\+.*", "") + ", go lighter" : plan.name + (plan.name.length() > 10 ? "" : " today")) + "\n" + line(plan.first().name, use);
        }
        return new Smart.Digest("Slept " + Body.hm(d.night.asleep()), "\n" + b);
    }
    /** "Bench press 40 kg": one line on the watch. */
    static String line(String move, double kg) { String m = upper(shortName(move)); return kg > 0 ? Smart.cut(m, 14) + " " + Plan.kg(kg) + " kg" : Smart.cut(m, 22); }
    private static String upper(String s) { return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    /** Awake for real: a little walking since the night ended, or the phone was unlocked and ten minutes have passed. Times in seconds. */
    static boolean up(Body.Sleep night, List<History.Minute> minutes, long unlocked, long now) {
        if (night == null || now < night.end) return false;
        int steps = 0; for (History.Minute m : minutes) if (m.time >= night.end && m.steps > 0) steps += m.steps;
        return steps >= 25 || unlocked > night.end && now - night.end >= 600;
    }

    // ---- bedtime

    static final class Bed { LocalDateTime wake, lights, tell; int hours; }
    static final LocalTime UP = LocalTime.of(6, 0); // the gym, Monday to Friday

    /**
     * evening: the day whose night is coming. alarm: the phone's next alarm, or null. event: tomorrow's first event before eight, or null.
     * Up at six on gym days, so in bed by half past ten; by ten after a week of short nights. An alarm wins, and an early event moves everything forward.
     * Says nothing before a free day.
     */
    static Bed bed(LocalDate evening, LocalDateTime alarm, LocalDateTime event, List<Body.Day> days) {
        LocalDate next = evening.plusDays(1); LocalDateTime wake = next.getDayOfWeek().getValue() <= 5 ? next.atTime(UP) : null;
        if (event != null) { LocalDateTime e = event.minusMinutes(75); if (wake == null || e.isBefore(wake)) wake = e; }
        if (alarm != null && alarm.isAfter(next.atTime(3, 0)) && alarm.isBefore(next.atTime(11, 0))) wake = alarm;
        if (wake == null) return null;
        int n = 0, sum = 0; for (Body.Day d : days.subList(Math.max(0, days.size() - 7), days.size())) if (d.night != null) { n++; sum += d.night.asleep(); }
        Bed b = new Bed(); b.hours = n >= 3 && sum / n < 390 ? 480 : 450; b.wake = wake; b.lights = wake.minusMinutes(b.hours); b.tell = b.lights.minusMinutes(30);
        LocalDateTime earliest = evening.atTime(20, 30); if (b.tell.isBefore(earliest)) b.tell = earliest;
        return b;
    }

    static Smart.Digest bedWords(Bed b) { return new Smart.Digest("Bed by " + clock(b.lights.toLocalTime()), "\nUp at " + clock(b.wake.toLocalTime())); }

    // ---- calendar

    static Smart.Digest event(String title, LocalTime at, int minutes) { return new Smart.Digest(minutes <= 0 ? "Now" : "In " + minutes + " min", "\n" + Smart.cut(title.trim(), 40) + "\n" + clock(at)); }

    // ---- steps

    /** Null unless a walk of at most 25 minutes reaches the goal. pace: this user's own steps a minute when walking. */
    static Smart.Digest steps(int steps, int goal, int pace) {
        int left = goal - steps, min = (int) Math.ceil(left / (double) pace);
        return left <= 0 || min > 25 ? null : new Smart.Digest(rupees(left) + " steps left", "\nWalk " + Math.max(2, min) + " min");
    }

    static int pace(List<History.Minute> l) { int n = 0, sum = 0; for (History.Minute m : l) if (m.steps >= 60) { n++; sum += m.steps; } return n < 20 ? 100 : Math.max(80, Math.min(125, sum / n)); }

    // ---- money

    private static String rupees(long n) { return String.format(Locale.forLanguageTag("en-IN"), "%,d", n); }

    /** The payment and what is left, on the two lines the watch shows first. */
    static Smart.Digest paid(long paise, String payee, int left) {
        String l = "\u20b9" + rupees(Math.abs(left));
        return new Smart.Digest("\u20b9" + rupees(Math.round(paise / 100.0)) + " paid", "\n" + l + (left >= 0 ? " left today" : " over for today") + "\nto " + Smart.cut(payee, 19));
    }

    static String clock(LocalTime t) { return String.format(Locale.ROOT, "%d:%02d %s", t.getHour() % 12 == 0 ? 12 : t.getHour() % 12, t.getMinute(), t.getHour() < 12 ? "am" : "pm"); }
}
