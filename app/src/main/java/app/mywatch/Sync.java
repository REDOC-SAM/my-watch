package app.mywatch;

import android.content.Context;
import android.os.*;
import android.util.Log;
import java.util.*;

/** Copies new history from the watch to this phone. Only reads; nothing on the watch changes. */
final class Sync {
    private static final long EVERY = 30 * 60 * 1000, WEEK = 7 * 86400;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static boolean running;
    private static Context context;
    private static long lastDone;
    static Runnable onDone; // the open screen, if any

    private static final List<Runnable> waiting = new ArrayList<>();
    /** Runs once when the sync now going on, or the next one, ends, however it ends. */
    static void then(Runnable r) { waiting.add(r); }

    static boolean running() { return running; }

    /** Called when the watch connects, and again every half hour while it stays connected. */
    static void start(Context c, WatchLink link) {
        main.removeCallbacksAndMessages(null);
        main.postDelayed(() -> start(c, link), EVERY);
        now(c, link);
    }

    static void ifOld(Context c, WatchLink link) { if (SystemClock.elapsedRealtime() - lastDone > 5 * 60 * 1000 || lastDone == 0) now(c, link); }

    static void now(Context c, WatchLink link) {
        if (running || link.state() != WatchLink.State.READY) return;
        running = true; context = c.getApplicationContext();
        long to = System.currentTimeMillis() / 1000, last = Store.get(c).lastMinute();
        long from = Math.max(to - WEEK, last - 3 * 3600) / 60 * 60;
        boolean ok = link.send(Protocol.countMinutes(from, to), r -> {
            int pages = r == null ? -1 : Protocol.pages(r);
            if (pages < 0 || pages > 400) { finish("couldn't count pages"); return; }
            page(c, link, from, to, 0, pages);
        });
        if (!ok) finish("couldn't start");
    }

    private static void page(Context c, WatchLink link, long from, long to, int n, int pages) {
        if (n >= pages) { sleep(c, link, to); return; }
        boolean ok = link.send(Protocol.askMinutes(from, to, n), d -> {
            List<History.Minute> l = d == null ? null : History.minutes(d, n, from, to);
            if (l == null) { finish("page " + n + " of " + pages + " didn't arrive whole"); return; }
            Store.get(c).addMinutes(l);
            page(c, link, from, to, n + 1, pages);
        });
        if (!ok) finish("connection lost");
    }

    private static void sleep(Context c, WatchLink link, long to) {
        boolean ok = link.send(Protocol.askSleep(to - WEEK - 86400, to), d -> {
            List<History.Stage> l = d == null ? null : History.sleep(d);
            if (l == null) { finish("sleep didn't arrive whole"); return; }
            Store.get(c).addSleep(l);
            lastDone = SystemClock.elapsedRealtime();
            Store.get(c).synced(to);
            VitalsStore.fetch(c, link, to, () -> workouts(c, link, to));
        });
        if (!ok) finish("connection lost");
    }

    /** A workout just ended: fetch it now instead of at the next half hour. */
    static void soon(Context c, WatchLink link) { main.postDelayed(() -> { if (running) soon(c, link); else now(c, link); }, 4000); }

    /** Workouts recorded on the watch. If this part fails, the rest of the history still counts; it tries again next time. */
    private static void workouts(Context c, WatchLink link, long to) {
        boolean ok = link.send(Protocol.askWorkouts(to - WEEK, to), d -> {
            List<Gym.Workout> l = d == null ? null : Gym.list(d);
            if (l == null) { noWorkouts("the list didn't arrive whole"); return; }
            workout(c, link, l, 0);
        });
        if (!ok) noWorkouts("connection lost");
    }

    private static void workout(Context c, WatchLink link, List<Gym.Workout> l, int n) {
        if (n >= l.size()) { Log.i("MyWatch", "workouts on the watch: " + l.size()); finish(null); return; }
        Gym.Workout w = l.get(n);
        boolean ok = link.send(Protocol.askWorkout(w.id), d -> {
            if (d == null || !Gym.summary(d, w)) { noWorkouts("a summary didn't arrive whole"); return; }
            if (Store.get(c).hasWorkout(w)) workout(c, link, l, n + 1);
            else beats(c, link, l, n, 0, new java.io.ByteArrayOutputStream());
        });
        if (!ok) noWorkouts("connection lost");
    }

    private static void beats(Context c, WatchLink link, List<Gym.Workout> l, int n, int page, java.io.ByteArrayOutputStream all) {
        Gym.Workout w = l.get(n);
        if (page >= w.pages) { Gym.finish(w, all.toByteArray()); Store.get(c).addWorkout(w); workout(c, link, l, n + 1); return; }
        boolean ok = link.send(Protocol.askBeats(w.id, page), d -> {
            byte[] p = d == null ? null : Gym.beats(d, w, page);
            if (p == null) { noWorkouts("readings didn't arrive whole"); return; }
            all.writeBytes(p);
            beats(c, link, l, n, page + 1, all);
        });
        if (!ok) noWorkouts("connection lost");
    }

    private static void noWorkouts(String why) { Log.w("MyWatch", "workouts not read: " + why); finish(null); }

    private static void finish(String problem) {
        running = false;
        Log.i("MyWatch", problem == null ? "history synced" : "history not finished: " + problem);
        if (problem == null && context != null) { Cloud.send(context); WatchLink.get(context).setClock(); Widget.soon(context, 1000); }
        List<Runnable> l = new ArrayList<>(waiting); waiting.clear(); for (Runnable r : l) r.run();
        if (onDone != null) onDone.run();
    }
}
