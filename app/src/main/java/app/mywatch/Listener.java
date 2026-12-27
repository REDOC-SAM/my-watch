package app.mywatch;

import android.app.Notification;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.os.*;
import android.service.notification.*;
import android.util.Log;
import java.util.*;

/** Android calls this for every notification on the phone, once the user allows it. Nothing it says is stored or logged; Seen keeps fingerprints of what was shown. */
public class Listener extends NotificationListenerService {
    private static final String PHONE = "com.google.android.dialer", CALENDAR = "com.google.android.calendar";
    static final List<String> DEFAULT_ON = List.of(Smart.SMS, "com.whatsapp", "com.whatsapp.w4b", "com.instagram.android", "com.google.android.gm", PHONE);
    private static final Map<String, Integer> ICONS = Map.ofEntries(Map.entry(Smart.SMS, Protocol.ICON_SMS), Map.entry("com.whatsapp", Protocol.ICON_WHATSAPP), Map.entry("com.instagram.android", Protocol.ICON_INSTAGRAM),
            Map.entry("com.whatsapp.w4b", 52), Map.entry("com.google.android.gm", 19), Map.entry("org.telegram.messenger", 24), Map.entry("com.snapchat.android", 17), Map.entry("com.discord", 130),
            Map.entry("com.google.android.apps.nbu.paisa.user", 33), Map.entry("com.phonepe.app", 34), Map.entry("net.one97.paytm", 26));

    private Seen seen;
    private Seen seen() { if (seen == null) seen = new Seen(getSharedPreferences("seen", 0).getString("l", null)); return seen; }
    private void keep() { getSharedPreferences("seen", 0).edit().putString("l", seen().save()).apply(); }
    private boolean starting; // just (re)started
    private boolean catchingUp; // going through what is already on the phone: only remember it, don't show it

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("apps", 0); }

    static boolean isOn(Context c, String pkg) { return prefs(c).getBoolean("on:" + pkg, DEFAULT_ON.contains(pkg) || pkg.equals(TRACKER)); }
    static final String TRACKER = Settings.TRACKER_APP; // the spend tracker, if it is installed as an app

    private static Listener here;

    /** Android's own way for a watch app to hush a call: no ringing and vibrating for calls until it is taken back. Android also takes it back by itself if this app stops. */
    static void hush(boolean on) {
        Listener l = here; if (l == null) return;
        try { if (on) l.requestListenerHints(HINT_HOST_DISABLE_CALL_EFFECTS); else l.clearRequestedListenerHints(); Log.i("MyWatch", on ? "phone hushed for this call" : "phone rings normally again"); }
        catch (RuntimeException e) { Log.w("MyWatch", "couldn't hush the phone: " + e.getClass().getSimpleName()); }
    }

    @Override public void onListenerConnected() {
        here = this; hush(false);
        Train.wake(this); Rides.watch(this); Cloud.keepGoing(this); Nudge.begin(this); Log.i("MyWatch", "notification access on"); WatchLink.get(this).setAlways(true); catchUp(); }

    /** After a restart: what came in during the last two minutes may have been missed; everything older only counts as shown. */
    private void catchUp() {
        try {
            StatusBarNotification[] l = getActiveNotifications(); if (l == null) return;
            Arrays.sort(l, Comparator.comparingLong(StatusBarNotification::getPostTime));
            starting = true;
            for (StatusBarNotification s : l) { catchingUp = System.currentTimeMillis() - s.getPostTime() > 120_000; onNotificationPosted(s, getCurrentRanking()); }
        } catch (RuntimeException e) { Log.w("MyWatch", "couldn't look at older notifications: " + e.getClass().getSimpleName()); }
        finally { catchingUp = false; starting = false; }
    }

    @Override public void onListenerDisconnected() { if (here == this) here = null; Log.i("MyWatch", "notification access off"); WatchLink.get(this).setAlways(false); }

    @Override public void onNotificationPosted(StatusBarNotification s, RankingMap map) {
        try { handle(s, map); } catch (RuntimeException e) { Log.w("MyWatch", "skipped a notification: " + e.getClass().getSimpleName()); }
    }

    @Override public void onNotificationRemoved(StatusBarNotification s) { if (s.getPackageName().equals(PHONE) || whatsapp(s.getPackageName())) Ringing.gone(this, s.getKey()); }

    private static boolean whatsapp(String pkg) { return pkg.equals("com.whatsapp") || pkg.equals("com.whatsapp.w4b"); }

    private static boolean incoming(Notification n, String text) { return n.extras.getInt(Notification.EXTRA_CALL_TYPE, 0) == Notification.CallStyle.CALL_TYPE_INCOMING || String.valueOf(n.getChannelId()).contains("incoming_call") || text.toLowerCase(Locale.ROOT).contains("incoming"); }

    private void handle(StatusBarNotification s, RankingMap map) {
        Notification n = s.getNotification();
        String pkg = s.getPackageName();
        Bundle x = n.extras;
        boolean call = Notification.CATEGORY_CALL.equals(n.category);
        if (pkg.equals(getPackageName()) || pkg.equals("android") || pkg.equals("com.android.systemui") || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0 && !call) return; // a summary repeats what is shown already, but WhatsApp marks its calls as one too
        if (call && pkg.equals(PHONE)) {
            if (!incoming(n, str(x, Notification.EXTRA_TEXT))) { Ringing.pickedUp(this, s.getKey()); return; } // picked up
            Ringing.seen(this, s.getKey(), str(x, Notification.EXTRA_TITLE), ""); return;
        }
        if (whatsapp(pkg) && !x.containsKey(Notification.EXTRA_MESSAGES)) { // a chat message that says "Ringing..." is not a call
            int type = x.getInt(Notification.EXTRA_CALL_TYPE, 0);
            Smart.Digest c = Smart.whatsappCall(str(x, Notification.EXTRA_TITLE), str(x, Notification.EXTRA_TEXT), type, call);
            if (c != null) { // every step of a call ends here, so none of them also comes as a normal notification
                Log.i("MyWatch", "whatsapp call, type " + type + (c == Smart.NOT_RINGING ? ", not an incoming one" : ", rings"));
                if (c == Smart.NOT_RINGING) Ringing.pickedUpIn(this, pkg);
                else if (!catchingUp && isOn(this, pkg)) Ringing.seen(this, s.getKey(), c.title, c.body); // the line for the number says WhatsApp
                return;
            }
            Ringing.replaced(this, s.getKey());
            call = false; // a missed call: one normal notification
        }
        if (s.isOngoing() && !call) return;
        if (Notification.CATEGORY_TRANSPORT.equals(n.category) || Notification.CATEGORY_PROGRESS.equals(n.category) || Notification.CATEGORY_SERVICE.equals(n.category)) return;
        if (pkg.equals(Smart.SMS) && !catchingUp) bankText(x, n);
        if (pkg.equals(TRACKER) && !catchingUp) Cloud.fresh(this, true); // perhaps the weekly review is ready
        Ranking r = new Ranking();
        if (map != null && map.getRanking(s.getKey(), r) && r.getImportance() < android.app.NotificationManager.IMPORTANCE_DEFAULT) return; // silent or muted on the phone
        String app = name(x, pkg);
        SharedPreferences p = prefs(this);
        if (!app.equals(p.getString("name:" + pkg, null))) p.edit().putString("name:" + pkg, app).apply(); // so it can be switched on in the app
        if (!isOn(this, pkg) || pkg.equals(CALENDAR) && Agenda.on(this)) return; // the calendar gets its own, shorter buzz

        String title = str(x, Notification.EXTRA_TITLE), text = str(x, Notification.EXTRA_BIG_TEXT), person = "";
        if (text.isEmpty()) text = str(x, Notification.EXTRA_TEXT);
        boolean group = x.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION);
        long time = 0, now = System.currentTimeMillis(); boolean fresh = true;
        Parcelable[] raw = x.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable.class);
        if (raw != null && raw.length > 0) {
            List<Notification.MessagingStyle.Message> all = Notification.MessagingStyle.Message.getMessagesFromBundleArray(raw);
            if (!all.isEmpty()) {
                Notification.MessagingStyle.Message last = all.get(all.size() - 1);
                // every message in the chat counts as shown: when the newest is deleted, the one before it must not come back
                for (Notification.MessagingStyle.Message m : all) fresh = seen().message(pkg, m.getSenderPerson() == null ? "" : "" + m.getSenderPerson().getName(), "" + m.getText(), m.getTimestamp(), now);
                keep();
                if (last.getSenderPerson() == null) return; // the user's own reply
                if (last.getText() != null) text = last.getText().toString();
                if (last.getSenderPerson().getName() != null) person = last.getSenderPerson().getName().toString();
                time = last.getTimestamp();
            }
            String chat = str(x, Notification.EXTRA_CONVERSATION_TITLE);
            if (group && !chat.isEmpty() && !pkg.equals(Smart.INSTAGRAM)) title = chat; // on Instagram this is the user's own account
        }
        if (call && !incoming(n, text)) return;
        Smart.Digest d = Smart.digest(pkg, app, title, text, person, group);
        if (d == null) return;

        // Apps send the same notification out a lot: show each message once.
        if (time == 0) { fresh = seen().other(pkg, title, text, n.when, now); keep(); }
        if (!fresh || catchingUp || starting && time > 0 && now - time > 120_000) return; // an old message in a notification sent out again just now
        int icon = ICONS.getOrDefault(pkg, Protocol.ICON_OTHER);
        // a payment waits a few seconds for what is left to spend today, so both come in one buzz
        Payments.P pay = pkg.equals(Smart.SMS) && Nudge.on(this, Nudge.MONEY) ? Payments.read(bankName(x), text, time > 0 ? time : System.currentTimeMillis(), java.time.ZoneId.systemDefault()) : null;
        if (pay != null && pay.paise > 0 && pay.date.equals(java.time.LocalDate.now().toString())) {
            Cloud.left(this, left -> { Smart.Digest m = left == null ? d : Coach.paid(pay.paise, pay.payee, left); WatchLink.get(this).notify(m.title, m.body, icon); });
            return;
        }
        WatchLink.get(this).notify(d.title, d.body, icon);
    }

    private static String bankName(Bundle x) { String s = str(x, Notification.EXTRA_CONVERSATION_TITLE); return s.isEmpty() ? str(x, Notification.EXTRA_TITLE) : s; }

    /** Hands bank texts to the payments list. Everything else is left alone. */
    private void bankText(Bundle x, Notification n) {
        String from = bankName(x);
        if (Payments.bank(from) == null) return;
        Parcelable[] raw = x.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable.class);
        if (raw != null && raw.length > 0) for (Notification.MessagingStyle.Message m : Notification.MessagingStyle.Message.getMessagesFromBundleArray(raw)) { if (m.getText() != null) Cloud.text(this, from, m.getText().toString(), m.getTimestamp()); }
        else Cloud.text(this, from, str(x, Notification.EXTRA_BIG_TEXT).isEmpty() ? str(x, Notification.EXTRA_TEXT) : str(x, Notification.EXTRA_BIG_TEXT), n.when > 0 ? n.when : System.currentTimeMillis());
    }

    private String name(Bundle x, String pkg) {
        ApplicationInfo i = x.getParcelable("android.appInfo", ApplicationInfo.class);
        try { return (i != null ? i : getPackageManager().getApplicationInfo(pkg, 0)).loadLabel(getPackageManager()).toString(); } catch (Exception e) { return pkg; }
    }

    private static String str(Bundle x, String k) { CharSequence c = x.getCharSequence(k); return c == null ? "" : c.toString(); }
}
