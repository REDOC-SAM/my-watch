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
        int above = n >= 3 && d.night.hr > 0 ? d.night.hr - Math.round((float) sum / n) : 0;
        if (slept < 240) { r.level = EASY; r.why = "Very short night"; }
        else if (slept < 345) { r.level = LIGHTER; r.why = "Short night"; }
        else if (above >= 6) { r.level = LIGHTER; r.why = "Heart was " + above + " higher than usual asleep"; }
        return r;
    }

    /** About 10 % less, on the 2.5 kg steps a gym has. Small weights stay as they are. */
    static double lighter(double kg) { return Math.round(kg * 0.9 / 2.5) * 2.5; }

    static String shortName(String move) { return move.replaceFirst("^(Seated dumbbell|Barbell|Machine|Seated|Dumbbell) ", "").toLowerCase(Locale.ROOT); }

    /** key: today's plan, null on a rest day. kg: planned weight of its first exercise, below zero when unknown. open: planned days of this week not done, on a rest day. */
    static Smart.Digest brief(Body.Day d, Ready r, Plan.Day plan, double kg, double lastKg, boolean trained, List<String> open) {
        if (d.night == null) return null;
        int naps = d.slept() - d.night.asleep(); StringBuilder s = new StringBuilder("\n");
        if (naps >= 45) s.append("Plus ").append(Body.hm(naps)).append(" in naps. ");
        if (trained) s.append("Workout already done.");
        else if (plan == null) { s.append("Rest day."); if (!open.isEmpty()) s.append(' ').append(open.get(0)).append(" is still open this week."); }
        else {
            String m = shortName(plan.first().name); double less = kg > 0 ? lighter(kg) : -1;
            s.append(plan.name).append(" today. ");
            if (r.level == FULL) s.append(kg <= 0 ? "You\u2019re rested, go for it." : kg > lastKg ? upper(m) + " " + Plan.kg(kg) + " kg, up from " + Plan.kg(lastKg) + "." : upper(m) + " at " + Plan.kg(kg) + " kg.");
            else {
                s.append(r.why).append(r.level == EASY ? ": keep it light, or just walk." : less > 0 && less < kg ? ": " + m + " at " + Plan.kg(less) + " kg, not " + Plan.kg(kg) + "." : ": go lighter on " + m + ".");
            }
        }
        return new Smart.Digest("Slept " + Body.hm(d.night.asleep()), s.toString());
    }
    private static String upper(String s) { return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    /** Awake for real: a little walking since the night ended, or the phone was unlocked and ten minutes have passed. Times in seconds. */
    static boolean up(Body.Sleep night, List<History.Minute> minutes, long unlocked, long now) {
        if (night == null || now < night.end) return false;
        int steps = 0; for (History.Minute m : minutes) if (m.time >= night.end && m.steps > 0) steps += m.steps;
        return steps >= 25 || unlocked > night.end && now - night.end >= 600;
    }

    // ---- bedtime

    static final class Bed { LocalDateTime wake, lights, tell; int hours; String why; }

    /**
     * evening: the day whose night is coming. alarm: the phone's next alarm, or null. Without an alarm it goes by this user's own usual wake-up on working
     * days, and says nothing before a free day. A week with short nights asks for up to 45 minutes more.
     */
    static Bed bed(LocalDate evening, LocalDateTime alarm, List<Body.Day> days, ZoneId zone) {
        LocalDate next = evening.plusDays(1); LocalDateTime wake = null; String why = "";
        if (alarm != null && alarm.isAfter(next.atTime(3, 0)) && alarm.isBefore(next.atTime(11, 0))) { wake = alarm; why = "Alarm at "; }
        else if (next.getDayOfWeek().getValue() <= 5) {
            List<Integer> l = new ArrayList<>();
            for (Body.Day d : days) if (d.night != null && d.date.getDayOfWeek().getValue() <= 5) { LocalTime t = Instant.ofEpochSecond(d.night.end).atZone(zone).toLocalTime(); if (t.getHour() < 9) l.add(t.getHour() * 60 + t.getMinute()); }
            if (l.size() < 2) return null;
            Collections.sort(l); int m = l.get((l.size() - 1) / 2); wake = next.atTime(m / 60, m % 60); why = "Usually up at ";
        }
        if (wake == null) return null;
        int n = 0, sum = 0; for (Body.Day d : days.subList(Math.max(0, days.size() - 7), days.size())) if (d.night != null) { n++; sum += d.night.asleep(); }
        int missing = n >= 3 ? Math.max(0, 450 - sum / n) : 0, need = 450 + Math.min(45, missing / 2);
        Bed b = new Bed(); b.wake = wake; b.lights = wake.minusMinutes(need + 15); b.tell = b.lights.minusMinutes(30); b.hours = need; b.why = why;
        LocalDateTime earliest = evening.atTime(20, 30); if (b.tell.isBefore(earliest)) b.tell = earliest;
        return b;
    }

    static Smart.Digest bedWords(Bed b) { return new Smart.Digest("Bed by " + clock(b.lights.toLocalTime()), "\n" + b.why + clock(b.wake.toLocalTime()) + ". That gives you " + Body.hm(b.hours / 5 * 5) + "."); }

    // ---- steps

    /** Null unless a walk of at most 25 minutes reaches the goal. pace: this user's own steps a minute when walking. */
    static Smart.Digest steps(int steps, int goal, int pace) {
        int left = goal - steps, min = (int) Math.ceil(left / (double) pace);
        return left <= 0 || min > 25 ? null : new Smart.Digest(rupees(left) + " steps left", "\nAbout " + Math.max(2, min) + " min of walking and today\u2019s goal is done.");
    }

    static int pace(List<History.Minute> l) { int n = 0, sum = 0; for (History.Minute m : l) if (m.steps >= 60) { n++; sum += m.steps; } return n < 20 ? 100 : Math.max(80, Math.min(125, sum / n)); }

    // ---- money

    private static String rupees(long n) { return String.format(Locale.forLanguageTag("en-IN"), "%,d", n); }

    /** The payment and what is left, on the two lines the watch shows first. */
    static Smart.Digest paid(long paise, String payee, int left) {
        String l = "\u20b9" + rupees(Math.abs(left));
        return new Smart.Digest("\u20b9" + rupees(Math.round(paise / 100.0)) + " paid", "\n" + l + (left >= 0 ? " left today" : " over for today") + "\nto " + payee);
    }

    static String clock(LocalTime t) { return String.format(Locale.ROOT, "%d:%02d %s", t.getHour() % 12 == 0 ? 12 : t.getHour() % 12, t.getMinute(), t.getHour() < 12 ? "am" : "pm"); }
}
