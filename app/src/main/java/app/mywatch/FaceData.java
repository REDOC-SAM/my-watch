package app.mywatch;

import android.content.*;
import android.os.*;
import java.time.*;

/** Keeps the gym day and the money left on the user's own watch face up to date. */
final class FaceData {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static String shown = ""; // what the watch has now
    private static Runnable later;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("face", 0); }

    /** The watch forgot or was told something else: the values go out again. */
    static void again(Context c) { shown = ""; soon(c, 3000); }
    static void soon(Context c, long wait) { if (later != null) main.removeCallbacks(later); Context a = c.getApplicationContext(); later = () -> send(a); main.postDelayed(later, wait); Widget.soon(a, wait + 500); }

    private static void send(Context c) {
        WatchLink link = WatchLink.get(c);
        if (!prefs(c).getBoolean("on", false) || link.state() != WatchLink.State.READY) return;
        if (!link.free()) { soon(c, 5000); return; }
        LocalDate today = LocalDate.now(); long from = today.atStartOfDay(ZoneId.systemDefault()).toEpochSecond();
        boolean done = !Store.get(c).workouts(from).isEmpty() || !Store.get(c).sessions(from).isEmpty();
        ZoneId z = ZoneId.systemDefault(); String key = Plan.due(today, Store.get(c).sessions(Plan.monday(today).atStartOfDay(z).toEpochSecond()), z); Integer left = Cloud.leftToday(c);
        if (left == null) Cloud.fresh(c, false); // a new day: asks, and comes back here when the answer is in
        int picture = Protocol.facePicture(done, key, left), number = Protocol.faceNumber(left);
        if (picture < 0) return; // comes back here when the amount is in
        String now = picture + " " + number;
        if (now.equals(shown)) return;
        shown = now;
        for (byte[] f : Protocol.faceData(picture, number, System.currentTimeMillis() / 1000)) link.send(f);
    }
}
