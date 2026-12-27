package app.mywatch;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.telephony.TelephonyManager;
import android.util.Log;
import java.util.*;

/**
 * An incoming call, on the watch's own call screen. The red button there quiets the watch and the phone; the call itself is not touched
 * and the caller hears it ring on. The quick message button is switched off for the same reason.
 * The watch buzzes for as long as its call screen is open, also on Do Not Disturb (tried).
 * Closing the screen is what stops it, so that happens on the red button, and by itself after ten seconds.
 *
 * The phone's state (this receiver) brings the number and is certain about the end; the notification (Listener) brings the name.
 */
public class Ringing extends BroadcastReceiver {
    private static final long TOGETHER = 900, CLOSE = 10_000, PRACTICE = 30_000, LONGEST = 90_000; // milliseconds
    private static final String TAG = "MyWatch";
    private static final Handler main = new Handler(Looper.getMainLooper());

    private static final class Call { String key, saved, name = "", number = ""; boolean asked, screen, closed, hushed, practice; }
    private static Call now;  // rings at this moment
    private static Call last; // the one before
    private static long ended; // elapsed time

    /** What the My watch page shows about a practice call. */
    interface News { void say(String s); }
    static News news;

    static final String[] NEEDS = {Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_CONTACTS};
    private static boolean may(Context c, String p) { return c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }
    static boolean allowed(Context c) { for (String p : NEEDS) if (!may(c, p)) return false; return true; }

    // ---- what the phone says

    @Override public void onReceive(Context x, Intent i) {
        Context c = x.getApplicationContext();
        if (!TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(i.getAction())) return;
        String s = i.getStringExtra(TelephonyManager.EXTRA_STATE);
        if (TelephonyManager.EXTRA_STATE_RINGING.equals(s)) rings(c, null, "", number(i));
        else if (TelephonyManager.EXTRA_STATE_OFFHOOK.equals(s)) over(c, true);
        else if (TelephonyManager.EXTRA_STATE_IDLE.equals(s)) over(c, false);
    }

    @SuppressWarnings("deprecation") // the only way to get the number without being the phone app
    private static String number(Intent i) { String n = i.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER); return n == null ? "" : n; }

    /** From the notification of the phone app, or of WhatsApp, whose calls the phone's state doesn't know. */
    static void seen(Context x, String key, String who, String line) {
        if (now == null && last != null && last.key != null && app(key).equals(app(last.key)) && SystemClock.elapsedRealtime() - ended < 3000) return; // a last update of a call that is over
        rings(x.getApplicationContext(), key, who, line);
    }
    /** The same notification now shows a call that was picked up. */
    static void pickedUp(Context x, String key) { if (now != null && key.equals(now.key)) over(x.getApplicationContext(), true); }
    /** WhatsApp shows a picked-up call in another notification. */
    static void pickedUpIn(Context x, String pkg) { if (now != null && now.key != null && app(now.key).equals(pkg)) over(x.getApplicationContext(), true); }
    /** The notification went away. The phone's state normally says why, a moment later. */
    static void gone(Context x, String key) {
        Call k = now; if (k == null || !key.equals(k.key)) return;
        main.postDelayed(() -> { if (now == k && key.equals(k.key)) over(x.getApplicationContext(), false); }, 500);
    }
    /** The ringing notification turned into something else, such as "Missed voice call". */
    static void replaced(Context x, String key) { if (now != null && key.equals(now.key)) over(x.getApplicationContext(), false); }
    /** A key is user|app|number|tag|... */
    private static String app(String key) { String[] p = key.split("\\|"); return p.length > 1 ? p[1] : key; }

    private static void rings(Context c, String key, String name, String number) {
        if (!Nudge.on(c, Nudge.CALLS)) return;
        if (now != null && now.practice) over(c, false); // a real call comes first
        if (now == null) begin(c, new Call());
        Call k = now;
        if (key != null) k.key = key;
        if (!name.isEmpty()) k.name = name;
        if (!number.isEmpty() && !number.equals(k.number)) {
            k.number = number;
            String saved = saved(c, number); if (saved != null) k.saved = saved;
        }
        if (k.saved != null) k.name = k.saved;
        if (!k.name.isEmpty() && !k.number.isEmpty()) show(c, k);
    }

    private static void begin(Context c, Call k) {
        now = k; main.removeCallbacksAndMessages(null);
        if (last != null && last.hushed) { last.hushed = false; Listener.hush(false); } // every call rings by itself again
        Log.i(TAG, k.practice ? "a practice call" : "a call rings");
        main.postDelayed(() -> show(c, k), TOGETHER);
        main.postDelayed(() -> closeScreen(c, k), CLOSE);
        main.postDelayed(() -> { if (now == k) over(c, false); }, k.practice ? PRACTICE : LONGEST);
    }

    // ---- what the watch shows

    private static void show(Context c, Call k) {
        WatchLink l = WatchLink.get(c);
        if (now != k || k.asked || l.state() != WatchLink.State.READY) return; // away: again when it connects
        k.asked = true;
        byte[][] f = k.number.isEmpty() ? null : Protocol.call(true, who(k), k.number, l.maxPacket());
        if (f == null) { plain(c, k); return; }
        k.screen = true;
        l.urgent(null, Protocol.callReminder(true), Protocol.NO_QUICK_MESSAGES, f[0]);
        l.urgent(r -> { if (r == null && now == k) { Log.w(TAG, "the call screen didn't arrive"); k.screen = false; plain(c, k); } }, f[1]);
    }

    /** The name in the contact book, or null. The phone's own notification can show the name the network sends, which is the one the SIM is registered to. */
    private static String saved(Context c, String number) {
        if (!may(c, Manifest.permission.READ_CONTACTS) || !number.matches("[+*#\\d][\\d *#()-]{2,}")) return null;
        try (android.database.Cursor q = c.getContentResolver().query(android.net.Uri.withAppendedPath(android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI, android.net.Uri.encode(number)),
                new String[]{android.provider.ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null)) {
            String n = q != null && q.moveToFirst() ? q.getString(0) : null;
            Log.i(TAG, "caller in the contact book: " + (n != null));
            return n == null || n.isBlank() ? null : n.trim();
        } catch (RuntimeException e) { Log.w(TAG, "contacts: " + e.getClass().getSimpleName()); return null; }
    }

    private static String who(Call k) { String s = Smart.call(k.name).title; return k.name.isEmpty() || s.equals("Unknown number") ? k.number : s; }

    /** A hidden number, or the call screen didn't work: a normal notification with the name. */
    private static void plain(Context c, Call k) { Smart.Digest d = Smart.call(k.name.isEmpty() ? k.number : k.name); WatchLink.get(c).notify(d.title, d.body, Protocol.ICON_OTHER); }

    /** The watch has just connected. */
    static void onReady(Context c) {
        WatchLink l = WatchLink.get(c);
        if (Nudge.on(c, Nudge.CALLS)) { l.send(Protocol.callReminder(true)); l.send(Protocol.NO_QUICK_MESSAGES); } // the official app sets both its own way
        if (now != null) show(c, now);
        else if (last != null && last.screen && !last.closed) { last.closed = true; l.send(Protocol.CALL_PICKED_UP); } // it ended while the watch was away
    }

    private static void closeScreen(Context c, Call k) {
        if (now != k || !k.screen || k.closed) return;
        k.closed = true;
        WatchLink.get(c).urgent(null, Protocol.CALL_PICKED_UP);
        Log.i(TAG, "still ringing, watch quiet: call screen closed");
    }

    private static void over(Context c, boolean answered) {
        Call k = now; if (k == null) return;
        now = null; last = k; ended = SystemClock.elapsedRealtime(); main.removeCallbacksAndMessages(null);
        if (k.practice) ring(c, false);
        if (k.hushed) Listener.hush(false);
        Log.i(TAG, answered ? "the call was picked up" : "the ringing ended");
        WatchLink l = WatchLink.get(c);
        // picked up, or the caller gave up early: the same message closes the screen and with it the buzzing (tried many times)
        if (k.screen && !k.closed && l.state() == WatchLink.State.READY) { k.closed = true; l.urgent(null, Protocol.CALL_PICKED_UP); if (k.practice) say("The practice call is over."); }
    }

    // ---- what is pressed on the watch

    /** The red button: watch and phone go quiet, the call is left alone. */
    static void cut(Context x) {
        Call k = now; if (k == null || !k.screen) return;
        Log.i(TAG, "red button: watch and phone go quiet");
        closeScreen(x.getApplicationContext(), k);
        k.hushed = true; Listener.hush(true);
        if (k.practice) { say("Red button pressed: your watch and your phone should both be quiet now."); main.postDelayed(() -> { if (now == k) over(x.getApplicationContext(), false); }, 8000); }
    }

    // ---- a practice call, so nobody has to call

    static void practice(Context x) {
        Context c = x.getApplicationContext();
        if (now != null) return;
        if (WatchLink.get(c).state() != WatchLink.State.READY) { say("Your watch isn\u2019t connected."); return; }
        Call k = new Call(); k.practice = true; k.name = "Practice call"; k.number = "+910000000000";
        say("Look at your watch: a practice call. Your phone rings too. Press the red button.");
        begin(c, k); show(c, k); ring(c, true);
    }

    /** In a practice call the phone rings and vibrates like in a real one, as loud as it is set. */
    private static android.media.Ringtone tone;
    private static void ring(Context c, boolean on) {
        Vibrator v = c.getSystemService(VibratorManager.class).getDefaultVibrator();
        if (tone != null) { tone.stop(); tone = null; }
        v.cancel();
        int mode = c.getSystemService(android.media.AudioManager.class).getRingerMode();
        if (!on || mode == android.media.AudioManager.RINGER_MODE_SILENT) return;
        v.vibrate(VibrationEffect.createWaveform(new long[]{0, 800, 800}, 0), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_RINGTONE));
        if (mode != android.media.AudioManager.RINGER_MODE_NORMAL) return;
        tone = android.media.RingtoneManager.getRingtone(c, android.provider.Settings.System.DEFAULT_RINGTONE_URI);
        if (tone == null) return;
        tone.setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build());
        tone.setLooping(true); tone.play();
    }
    private static void say(String s) { if (news != null) news.say(s); }
}
