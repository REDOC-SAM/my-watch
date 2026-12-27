package app.mywatch;

import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.graphics.Color;
import android.os.*;
import android.util.Log;
import android.view.View;
import android.widget.RemoteViews;
import java.time.*;
import java.util.*;

/** The home screen widget: steps, today's gym day and what is left to spend. Updated whenever the app learns something new; it never wakes the phone by itself. */
public class Widget extends AppWidgetProvider {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Runnable later;

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) { soon(c, 0); }

    static void soon(Context x, long wait) {
        Context c = x.getApplicationContext();
        if (AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, Widget.class)).length == 0) return;
        if (later != null) main.removeCallbacks(later);
        later = () -> AppKt.getWorker().execute(() -> { try { draw(c); } catch (RuntimeException e) { Log.w("MyWatch", "widget not drawn: " + e); } });
        main.postDelayed(later, wait);
    }

    private static void draw(Context c) {
        ZoneId z = ZoneId.systemDefault(); LocalDate today = LocalDate.now(); long now = System.currentTimeMillis() / 1000, midnight = today.atStartOfDay(z).toEpochSecond(); Store s = Store.get(c);
        Body.Day d = Body.days(today, 1, z, s.minutes(midnight, now + 60), List.of(), s.rides(midnight), s.marks()).get(0); int steps = d.steps - d.rideSteps;
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setTextViewText(R.id.steps, String.format(Locale.ENGLISH, "%,d", steps)); v.setTextViewText(R.id.steps_note, steps >= AppKt.GOAL ? "goal reached" : "steps");
        v.setProgressBar(R.id.bar, AppKt.GOAL, Math.min(steps, AppKt.GOAL), false);
        List<Plan.Past> past = s.sessions(Plan.monday(today).atStartOfDay(z).toEpochSecond()); String key = Plan.due(today, past, z); boolean done = Plan.trained(today, past, z);
        v.setTextViewText(R.id.gym, key == null ? "Rest" : Plan.name(key)); v.setTextViewText(R.id.gym_note, done ? "gym, done" : "gym"); v.setTextColor(R.id.gym, Color.parseColor(done ? "#4FD39A" : "#FFB454"));
        Integer left = Cloud.leftToday(c);
        v.setTextViewText(R.id.money, left == null ? "\u2013" : "\u20b9" + String.format(Locale.ENGLISH, "%,d", Math.abs(left))); v.setTextViewText(R.id.money_note, left != null && left < 0 ? "over today" : "left today");
        v.setTextColor(R.id.money, Color.parseColor(left == null ? "#A9B2B4" : left < 0 ? "#FF7A6E" : "#4FD39A"));
        v.setOnClickPendingIntent(R.id.widget, PendingIntent.getActivity(c, 9, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE));
        AppWidgetManager.getInstance(c).updateAppWidget(new ComponentName(c, Widget.class), v);
    }
}
