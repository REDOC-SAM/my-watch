package app.mywatch;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.util.Log;
import com.google.android.gms.location.*;
import java.util.*;

/** Asks the phone to say when you start and stop riding, so those minutes don't count as steps. No location is used. */
public class Rides extends BroadcastReceiver {
    private static final int[] RIDING = {DetectedActivity.IN_VEHICLE, DetectedActivity.ON_BICYCLE};

    static boolean allowed(Context c) { return c.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED; }

    @SuppressLint("MissingPermission")
    static void watch(Context c) {
        if (!allowed(c)) return;
        List<ActivityTransition> l = new ArrayList<>();
        for (int t : RIDING) for (int e : new int[]{ActivityTransition.ACTIVITY_TRANSITION_ENTER, ActivityTransition.ACTIVITY_TRANSITION_EXIT})
            l.add(new ActivityTransition.Builder().setActivityType(t).setActivityTransition(e).build());
        PendingIntent p = PendingIntent.getBroadcast(c, 7, new Intent(c, Rides.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
        ActivityRecognition.getClient(c).requestActivityTransitionUpdates(new ActivityTransitionRequest(l), p)
                .addOnSuccessListener(v -> Log.i("MyWatch", "ride detection on"))
                .addOnFailureListener(e -> Log.w("MyWatch", "ride detection failed: " + e));
    }

    @Override public void onReceive(Context c, Intent i) {
        if (!ActivityTransitionResult.hasResult(i)) return;
        for (ActivityTransitionEvent e : ActivityTransitionResult.extractResult(i).getTransitionEvents()) {
            long at = (System.currentTimeMillis() - SystemClock.elapsedRealtime() + e.getElapsedRealTimeNanos() / 1_000_000) / 1000;
            boolean start = e.getTransitionType() == ActivityTransition.ACTIVITY_TRANSITION_ENTER;
            Log.i("MyWatch", (start ? "ride started" : "ride ended") + " type " + e.getActivityType());
            Store.get(c).addMove(at, e.getActivityType(), start);
        }
    }
}
