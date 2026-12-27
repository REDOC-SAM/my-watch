package app.mywatch;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import android.util.Log;

/** Keeps a workout going while the phone is in a pocket, with a quiet notification to get back to it. */
public class Training extends Service {
    private static final int ID = 7;
    private static final String CHANNEL = "workout-buttons";
    private PowerManager.WakeLock awake;

    static void on(Context c) { try { c.startForegroundService(new Intent(c, Training.class)); } catch (RuntimeException e) { Log.w("MyWatch", "workout runs without its notification: " + e.getClass().getSimpleName()); } }
    static void off(Context c) { c.stopService(new Intent(c, Training.class)); c.getSystemService(NotificationManager.class).cancel(ID); }

    /** Shows what is happening now. until: when the rest ends; 0 = count up from since. Times in milliseconds. button: what the one button says, null = none. */
    static void show(Context c, String title, String text, long since, long until, String button) { c.getSystemService(NotificationManager.class).notify(ID, build(c, title, text, since, until, button)); }

    private static Notification build(Context c, String title, String text, long since, long until, String button) {
        NotificationManager m = c.getSystemService(NotificationManager.class);
        NotificationChannel h = new NotificationChannel(CHANNEL, "Workout", NotificationManager.IMPORTANCE_DEFAULT); // lower ones are folded away at the bottom
        h.setSound(null, null); h.enableVibration(false); h.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        m.createNotificationChannel(h); m.deleteNotificationChannel("workout");
        Notification.Builder n = new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_fitness_center_on).setContentTitle(title).setContentText(text).setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_WORKOUT)
                .setColor(0xFFFFB454).setVisibility(Notification.VISIBILITY_PUBLIC).setUsesChronometer(true).setChronometerCountDown(until > 0).setWhen(until > 0 ? until : since).setShowWhen(true)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class).putExtra("workout", true), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        if (button != null) n.addAction(new Notification.Action.Builder(null, button, PendingIntent.getService(c, 1, new Intent(c, Training.class).setAction(PRESS), PendingIntent.FLAG_IMMUTABLE)).build());
        return n.build();
    }

    private static final String PRESS = "press";
    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && PRESS.equals(i.getAction()) && awake != null) { Train.press(); return START_NOT_STICKY; }
        startForeground(ID, build(this, "Workout", "Tap to open", System.currentTimeMillis(), 0, null), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        if (awake == null) { awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mywatch:workout"); awake.acquire(4 * 3600_000L); }
        Train.onService();
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() { if (awake != null && awake.isHeld()) awake.release(); super.onDestroy(); }
    @Override public IBinder onBind(Intent i) { return null; }
}
