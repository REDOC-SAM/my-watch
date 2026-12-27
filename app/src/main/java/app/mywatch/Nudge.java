package app.mywatch;

import android.app.*;
import android.content.*;
import android.os.*;
import android.util.Log;
import java.time.*;
import java.util.*;

/**
 * Sends the smart buzzes: the morning brief, the bedtime nudge and the evening steps. The rules are in Coach. Each comes at most once a day.
 * Wakes itself with a single alarm at a time, which costs next to nothing, and looks right away when the phone is unlocked in the morning.
 */
public class Nudge extends BroadcastReceiver {
    static final String REST = "rest", BRIEF = "brief", BED = "bed", STEPS = "steps", MONEY = "money";
    private static final String TAG = "MyWatch";
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static BroadcastReceiver unlock;
    private static long looked; // elapsed time of the last look right after an unlock

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("coach", 0); }
    static boolean on(Context c, String what) { return prefs(c).getBoolean("on:" + what, true); }
    static void set(Context c, String what, boolean on) { prefs(c).edit().putBoolean("on:" + what, on).apply(); plan(c); }
    private static boolean sent(Context c, String what) { return LocalDate.now().toString().equals(prefs(c).getString("sent:" + what, "")); }

    /** Called when the notification service starts, which is whenever the phone starts too. */
    static void begin(Context x) {
        Context c = x.getApplicationContext();
        if (unlock == null) {
            unlock = new BroadcastReceiver() { @Override public void onReceive(Context y, Intent i) {
                prefs(c).edit().putLong("unlocked", System.currentTimeMillis() / 1000).apply();
                int h = LocalTime.now().getHour();
                if (h >= 4 && h < 13 && !sent(c, BRIEF) && SystemClock.elapsedRealtime() - looked > 60_000) { looked = SystemClock.elapsedRealtime(); check(c, null); }
            } };
            c.registerReceiver(unlock, new IntentFilter(Intent.ACTION_USER_PRESENT));
        }
        plan(c);
    }

    @Override public void onReceive(Context c, Intent i) {
        PendingResult r = goAsync(); boolean[] done = {false};
        Runnable end = () -> { if (!done[0]) { done[0] = true; r.finish(); } };
        main.postDelayed(end, 9000); // Android allows about ten seconds
        check(c.getApplicationContext(), end);
    }

    /** Sets the next look. Often while something may be due, otherwise only when the next one starts. */
    static void plan(Context c) {
        LocalDateTime now = LocalDateTime.now(), next = null; LocalDate d = now.toLocalDate(); int h = now.getHour();
        List<LocalDateTime> l = new ArrayList<>();
        l.add(d.atTime(4, 0));
        if (h < 4) l.add(now.plusMinutes(20)); // through the night: learns when the watch reports sleep, for the smart alarm
        else if (h < 13 && !sent(c, BRIEF)) l.add(now.plusMinutes(h < 10 ? 5 : 10));
        l.add(d.plusDays(1).atTime(0, 10));
        if (on(c, STEPS) && !sent(c, STEPS)) l.add(h >= 20 && now.toLocalTime().isBefore(LocalTime.of(21, 30)) ? now.plusMinutes(15) : d.atTime(20, 0));
        if (on(c, BED) && !sent(c, BED)) { l.add(d.atTime(20, 15)); String at = prefs(c).getString("bedAt", ""); if (at.startsWith(d.toString())) l.add(LocalDateTime.parse(at)); }
        for (LocalDateTime t : l) if (t.isAfter(now) && (next == null || t.isBefore(next))) next = t;
        PendingIntent p = PendingIntent.getBroadcast(c, 8, new Intent(c, Nudge.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        c.getSystemService(AlarmManager.class).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), p);
    }

    /** Reads the watch first, so the numbers are fresh, then decides. */
    private static void check(Context c, Runnable end) {
        WatchLink link = WatchLink.get(c);
        Runnable decide = () -> { try { decide(c, link); } catch (RuntimeException e) { Log.w(TAG, "smart buzz skipped: " + e); } plan(c); FaceData.soon(c, 500); if (end != null) end.run(); };
        if (link.state() != WatchLink.State.READY || Train.INSTANCE.getId() != 0) { decide.run(); return; }
        Sync.then(decide); Sync.now(c, link);
    }

    private static void decide(Context c, WatchLink link) {
        ZoneId z = ZoneId.systemDefault(); LocalDateTime now = LocalDateTime.now(); LocalDate today = now.toLocalDate(); int h = now.getHour(); long t = System.currentTimeMillis() / 1000;
        Store s = Store.get(c); long from = today.minusDays(15).atStartOfDay(z).toEpochSecond();
        List<History.Minute> minutes = s.minutes(from, t + 60); List<History.Stage> stages = s.sleep(from, t + 60);
        if (h < 13) { History.Stage last = stages.isEmpty() ? null : stages.get(stages.size() - 1); Log.i(TAG, "night check: " + stages.size() + " sleep pieces, newest " + (last == null ? "none" : (t - last.time) / 60 + " min old, kind " + last.stage)); study(c, now, stages, t); }
        boolean ready = link.state() == WatchLink.State.READY; // a buzz that can't arrive now waits for the next look
        List<Body.Day> days = Body.days(today, 14, z, minutes, stages, s.rides(from), s.marks()); Body.Day d = days.get(days.size() - 1);
        TrainKt.keepReady(c, days);
        if (h >= 4 && h < 13 && !sent(c, BRIEF) && d.night != null && Coach.up(d.night, minutes, prefs(c).getLong("unlocked", 0), t)) {
            Smart.Digest m = brief(c, days);
            if (m != null && (ready || !on(c, BRIEF))) {
                prefs(c).edit().putString("sent:" + BRIEF, today.toString()).putString("brief", m.title + m.body).apply();
                if (on(c, BRIEF)) buzz(link, BRIEF, m);
            }
        }
        if (on(c, STEPS) && ready && !sent(c, STEPS) && h >= 20 && now.toLocalTime().isBefore(LocalTime.of(21, 35)) && t - s.lastSync() < 1200) {
            Smart.Digest m = Coach.steps(d.steps - d.rideSteps, AppKt.GOAL, Coach.pace(minutes));
            if (m != null) { mark(c, STEPS); buzz(link, STEPS, m); }
        }
        if (on(c, BED) && !sent(c, BED) && h >= 20) {
            AlarmManager.AlarmClockInfo a = c.getSystemService(AlarmManager.class).getNextAlarmClock();
            Coach.Bed b = Coach.bed(today, a == null ? null : Instant.ofEpochMilli(a.getTriggerTime()).atZone(z).toLocalDateTime(), days, z);
            if (b == null) prefs(c).edit().remove("bedAt").apply();
            else if (now.isBefore(b.tell)) prefs(c).edit().putString("bedAt", b.tell.withSecond(0).withNano(0).toString()).apply();
            else if (ready && now.isBefore(b.tell.plusMinutes(60))) { mark(c, BED); buzz(link, BED, Coach.bedWords(b)); }
        }
    }

    /** What the brief says today; also used by the Today page. Null without a night. */
    static Smart.Digest brief(Context c, List<Body.Day> days) {
        Body.Day d = days.get(days.size() - 1); LocalDate today = d.date; ZoneId z = ZoneId.systemDefault();
        Coach.Ready r = Coach.ready(days); GymData g = TrainKt.readGym(c);
        String key = Plan.usual(today.getDayOfWeek()); Plan.Day p = key == null ? null : Plan.day(key, Train.INSTANCE.swaps(c));
        double kg = -1, before = -1;
        if (p != null) { List<Plan.Lift> l = g.getBase().get(p.first().name); kg = Plan.weight(p.first(), l); before = Plan.heaviest(l); }
        LocalDate monday = today.minusDays(today.getDayOfWeek().getValue() - 1); Set<String> did = new HashSet<>(); boolean trained = false;
        for (Plan.Past x : g.getPast()) { LocalDate day = Instant.ofEpochSecond(x.start).atZone(z).toLocalDate(); if (!day.isBefore(monday)) did.add(x.plan); trained |= day.equals(today); }
        List<String> open = new ArrayList<>(); if (key == null && !did.isEmpty()) for (int i = 0; i < 5; i++) if (!did.contains(Plan.KEYS.get(i))) open.add(Plan.name(Plan.KEYS.get(i)));
        return Coach.brief(d, r, p, kg, before, trained, open);
    }

    private static void mark(Context c, String what) { prefs(c).edit().putString("sent:" + what, LocalDate.now().toString()).apply(); }
    private static void buzz(WatchLink link, String what, Smart.Digest m) { Log.i(TAG, "smart buzz: " + what); link.notify(m.title, m.body, Protocol.ICON_OTHER); }

    /** One line per look at night: does the watch say anything about a sleep that is still going on? Decides whether a light-sleep alarm can work. Numbers only. */
    private static void study(Context c, LocalDateTime now, List<History.Stage> l, long t) {
        long newest = 0, start = 0; int kind = 0; for (History.Stage s : l) { if (s.time >= newest) { newest = s.time; kind = s.stage; } if (s.stage == History.START) start = s.time; }
        SharedPreferences p = prefs(c); String old = p.getString("study", "");
        String line = now.toLocalDate() + " " + now.toLocalTime().withSecond(0).withNano(0) + " pieces " + l.size() + " newest " + (newest == 0 ? -1 : (t - newest) / 60) + "min kind " + kind + " started " + (start == 0 ? -1 : (t - start) / 60) + "min";
        String all = old + line + "\n"; if (all.length() > 12000) all = all.substring(all.length() - 12000);
        p.edit().putString("study", all).apply();
    }
}
