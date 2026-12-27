package app.mywatch;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.util.Log;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/**
 * The only class that uses the internet. It talks to one address, the user's own tracker service, and sends two things:
 * payments (amount, payee, date, time, bank, reference) and one summary per day of sleep, activity and gym sets. It gets back what is left to spend
 * today, the weekly review and, for the Trends page, what was spent per day.
 * Message texts, OTPs, chats and minute-by-minute history never leave the phone.
 */
final class Cloud {
    private static final String WHERE = Settings.TRACKER;
    private static final int WORDINGS = 2; // raise when Payments learns a new wording
    private static final long EVERY = 30 * 60 * 1000;
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static volatile boolean waiting;
    static Runnable onDone; // the open screen, if any

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("cloud", 0); }
    static boolean canReadTexts(Context c) { return c.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED; }

    /** Every half hour while the notification access is on, watch or no watch. */
    static void keepGoing(Context c) { if (again != null) main.removeCallbacks(again); again = () -> keepGoing(c); main.postDelayed(again, EVERY); send(c); }
    private static Runnable again;

    /** A bank text just arrived. */
    static void text(Context c, String sender, String text, long time) {
        if (Payments.bank(sender) == null) return;
        Payments.P p = Payments.read(sender, text, time, ZoneId.systemDefault());
        if (p != null) { Store.get(c).addPayment(p); send(c); }
        else if (canReadTexts(c)) send(c);
    }

    interface Left { void got(Integer rupees); }
    private static final List<Left> asked = new ArrayList<>(); // main thread only

    /** Sends the payment that just came in and answers with what is left today; null if that takes over 12 seconds or fails. */
    static void left(Context c, Left l) {
        boolean[] done = {false};
        Left once = v -> { if (!done[0]) { done[0] = true; l.got(v); } };
        asked.add(once); want = true;
        main.postDelayed(() -> { asked.remove(once); once.got(null); }, 12000);
        send(c);
    }
    private static volatile boolean want; // ask for today's amount and the review with the next message

    /** The app was opened: refreshes both, but not more than every three minutes. now: the tracker just notified, so something changed. */
    static void fresh(Context c, boolean now) { if (now || System.currentTimeMillis() - prefs(c).getLong("askedAt", 0) > 180_000) want = true; send(c); }

    /** Rupees left today, or null when it isn't known for today. */
    static Integer leftToday(Context c) { SharedPreferences p = prefs(c); return LocalDate.now().toString().equals(p.getString("leftDate", "")) ? (Integer) p.getInt("left", 0) : null; }

    static void send(Context c) {
        if (waiting) return;
        waiting = true;
        Context app = c.getApplicationContext();
        worker.execute(() -> {
            waiting = false;
            String problem;
            try { readTexts(app); problem = sendNow(app); }
            catch (IOException e) { problem = "No internet just now. It will try again by itself."; }
            catch (Exception e) { problem = "Something went wrong (" + e.getClass().getSimpleName() + ")."; }
            SharedPreferences.Editor e = prefs(app).edit().putString("problem", problem);
            if (problem == null) e.putLong("sent", System.currentTimeMillis());
            e.apply();
            Log.i("MyWatch", problem == null ? "tracker up to date" : "tracker: " + problem);
            boolean asking = want; // still wanted: that try failed, or a payment came in meanwhile
            main.post(() -> { if (!asking && !asked.isEmpty()) { List<Left> l = new ArrayList<>(asked); asked.clear(); Integer v = leftToday(app); for (Left x : l) x.got(v); } FaceData.soon(app, 500); if (onDone != null) onDone.run(); });
        });
    }

    /** Looks through texts from the three banks only, from three days back the first time, so none is missed while the phone was off. */
    private static void readTexts(Context c) {
        if (!canReadTexts(c)) return;
        SharedPreferences p = prefs(c);
        if (p.getInt("wordings", 1) < WORDINGS) p.edit().putInt("wordings", WORDINGS).putLong("read", 0).putInt("missed", 0).apply(); // learned new ones: look at the last days again
        long now = System.currentTimeMillis(), from = Math.max(p.getLong("read", 0) - 3600_000, now - 3 * 86400_000L);
        int missed = 0; long newest = p.getLong("read", 0);
        try (Cursor q = c.getContentResolver().query(Uri.parse("content://sms/inbox"), new String[]{"address", "body", "date"},
                "date>=? and (address like '%ICICI%' or address like '%HDFC%' or address like '%KOTAK%')", new String[]{"" + from}, "date")) {
            while (q != null && q.moveToNext()) {
                Payments.P pay = Payments.read(q.getString(0), q.getString(1), q.getLong(2), ZoneId.systemDefault());
                if (pay != null) Store.get(c).addPayment(pay);
                else if (q.getLong(2) > p.getLong("read", 0) && Payments.missed(q.getString(0), q.getString(1))) missed++;
                newest = Math.max(newest, q.getLong(2));
            }
        }
        p.edit().putLong("read", newest).putInt("missed", p.getInt("missed", 0) + missed).apply();
    }

    private static String sendNow(Context c) throws Exception {
        if (WHERE.isEmpty()) { want = false; return null; } // no tracker set up: nothing leaves the phone
        JSONObject body = new JSONObject(); JSONArray pays = new JSONArray(), days = new JSONArray();
        List<Payments.P> unsent = Store.get(c).unsentPayments();
        for (Payments.P p : unsent) pays.put(new JSONObject().put("ref", p.ref).put("amount", p.paise / 100.0).put("payee", p.payee).put("date", p.date).put("time", p.time).put("bank", p.bank));
        SharedPreferences pr = prefs(c); SharedPreferences.Editor sent = pr.edit();
        for (JSONObject d : days(c)) { String k = "day3:" + d.getString("date"), s = d.toString(); if (!s.equals(pr.getString(k, null))) { days.put(d); sent.putString(k, s); } }
        boolean ask = want;
        if (pays.length() == 0 && days.length() == 0 && !ask) return null;
        want = false;
        if (ask) body.put("today", true).put("review", true);
        body.put("payments", pays).put("days", days);
        HttpsURLConnection h = (HttpsURLConnection) new URL(WHERE).openConnection();
        try {
            h.setConnectTimeout(15000); h.setReadTimeout(20000); h.setInstanceFollowRedirects(false); h.setRequestMethod("POST"); h.setDoOutput(true);
            h.setRequestProperty("Authorization", "Bearer " + Settings.TRACKER_KEY); h.setRequestProperty("Content-Type", "application/json");
            byte[] b = body.toString().getBytes(StandardCharsets.UTF_8); h.setFixedLengthStreamingMode(b.length);
            try (OutputStream o = h.getOutputStream()) { o.write(b); }
            int code = h.getResponseCode();
            if (code != 200) want |= ask;
            if (code != 200) return code == 401 ? "The tracker didn't accept this phone. Check the key in Settings.java." : "The tracker isn't answering (" + code + "). It will try again by itself.";
            if (ask) {
                JSONObject a = new JSONObject(new String(h.getInputStream().readNBytes(100_000), StandardCharsets.UTF_8)), today = a.optJSONObject("today"), review = a.optJSONObject("review");
                sent.putLong("askedAt", System.currentTimeMillis());
                if (today == null) sent.remove("leftDate"); // better nothing than an old amount
                else sent.putString("leftDate", today.getString("date")).putInt("left", today.getInt("left")).putInt("budget", today.getInt("budget"));
                if (review != null) sent.putString("reviewText", review.toString());
            }
        } catch (IOException e) { want |= ask; throw e; } finally { h.disconnect(); }
        for (Payments.P p : unsent) Store.get(c).paymentSent(p);
        sent.apply();
        return null;
    }

    /** Reads something from the tracker, for the Trends page; sends nothing but the key. Null when the tracker has no such answer (yet). Not on the main thread. */
    static String get(String what) throws IOException {
        if (WHERE.isEmpty()) return null;
        HttpsURLConnection h = (HttpsURLConnection) new URL(WHERE + what).openConnection();
        try {
            h.setConnectTimeout(15000); h.setReadTimeout(20000); h.setInstanceFollowRedirects(false); h.setRequestProperty("Authorization", "Bearer " + Settings.TRACKER_KEY);
            return h.getResponseCode() == 200 ? new String(h.getInputStream().readNBytes(100_000), StandardCharsets.UTF_8) : null;
        } finally { h.disconnect(); }
    }

    private static List<JSONObject> days(Context c) throws JSONException {
        ZoneId z = ZoneId.systemDefault(); LocalDate today = LocalDate.now(); Store s = Store.get(c); List<JSONObject> out = new ArrayList<>();
        long from = today.minusDays(8).atStartOfDay(z).toEpochSecond(), to = System.currentTimeMillis() / 1000 + 60;
        List<Body.Day> all = Body.days(today, 7, z, s.minutes(from, to), s.sleep(from, to), s.rides(from), s.marks());
        Gym.place(all, s.workouts(from), z); List<Plan.Past> done = s.sessions(from);
        for (Body.Day d : all) {
            JSONObject o = new JSONObject().put("date", d.date.toString()).put("steps", d.steps - d.rideSteps).put("rideSteps", d.rideSteps).put("walkMin", d.walkMinutes);
            if (d.restHr > 0) o.put("restHeartRate", d.restHr);
            if (d.night != null) { JSONObject n = span(d.night, z).put("deepMin", d.night.deep).put("dreamingMin", d.night.rem).put("lightMin", d.night.light).put("awakeMin", d.night.awake); if (d.night.hr > 0) n.put("heartRate", d.night.hr); o.put("night", n); }
            JSONArray naps = new JSONArray(), work = new JSONArray();
            for (Body.Sleep n : d.naps) if (!n.dismissed) naps.put(span(n, z));
            for (Gym.Workout w : d.workouts) { JSONObject o2 = new JSONObject().put("from", time(w.start, z)).put("to", time(w.end, z)).put("recorded", true).put("sport", Gym.sport(w)).put("min", Math.round(w.seconds / 60f)).put("kcal", w.kcal); if (w.hr > 0) o2.put("heartRate", w.hr); if (w.topHr > 0) o2.put("topHeartRate", w.topHr); work.put(o2); }
            for (Body.Stretch w : d.stretches) if (w.kind == Body.WORKOUT) work.put(new JSONObject().put("from", time(w.start, z)).put("to", time(w.end, z)).put("topHeartRate", w.topHr));
            JSONArray gym = new JSONArray();
            for (Plan.Past p : done) if (Instant.ofEpochSecond(p.start).atZone(z).toLocalDate().equals(d.date)) gym.put(gym(p, z));
            if (d.night == null && d.steps == 0 && naps.length() == 0 && work.length() == 0 && gym.length() == 0) continue;
            out.add(o.put("naps", naps).put("workouts", work).put("gym", gym));
        }
        return out;
    }

    /** One workout from the Gym page, set by set. */
    private static JSONObject gym(Plan.Past p, ZoneId z) throws JSONException {
        JSONArray sets = new JSONArray(); long before = 0; int age = Pulse.age(LocalDate.now());
        for (Plan.Lift l : p.lifts) {
            JSONObject o = new JSONObject().put("move", l.move).put("kind", l.kind == Plan.WEIGHT ? "weight" : l.kind == Plan.HOLD ? "seconds" : l.kind == Plan.WALK ? "minutes" : "reps").put("count", l.reps);
            if (l.kind == Plan.WEIGHT) o.put("kg", l.kg);
            if (l.top > 0) { o.put("topHeartRate", l.top); int v = Pulse.level(l.top, l.move, l.kind, age); if (v != Pulse.NONE) o.put("color", v == Pulse.GOOD ? "green" : v == Pulse.NEAR ? "yellow" : "red"); }
            if (before > 0) o.put("restBeforeSec", l.start - before);
            before = l.end; sets.put(o);
        }
        JSONObject o = new JSONObject().put("plan", Plan.name(p.plan)).put("from", time(p.start, z)).put("to", time(p.end, z)).put("sets", sets);
        if (p.hr > 0) o.put("heartRate", p.hr); if (p.top > 0) o.put("topHeartRate", p.top);
        return o;
    }

    private static JSONObject span(Body.Sleep s, ZoneId z) throws JSONException { return new JSONObject().put("from", time(s.start, z)).put("to", time(s.end, z)).put("asleepMin", s.asleep()); }
    private static String time(long t, ZoneId z) { LocalTime l = Instant.ofEpochSecond(t).atZone(z).toLocalTime(); return String.format(Locale.ROOT, "%02d:%02d", l.getHour(), l.getMinute()); }
}
