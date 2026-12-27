package app.mywatch;

import android.Manifest;
import android.app.NotificationManager;
import android.bluetooth.BluetoothDevice;
import android.companion.*;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.os.*;
import android.widget.Toast;
import java.util.*;

public class MainActivity extends androidx.activity.ComponentActivity implements WatchLink.Listener {
    private static final long REREAD_EVERY = 5 * 60 * 1000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WatchLink link;
    static final int TODAY = 0, SLEEP = 1, ACTIVITY = 2, WATCH = 3, GYM = 4, TRENDS = 5;
    private static final Live live = Live.INSTANCE; // what the pages show
    private byte[] dndReply; // last Do Not Disturb state read from the watch, schedule included
    private boolean wantConnected = true;
    private int sample;
    private final Runnable reread = new Runnable() {
        @Override public void run() { link.send(Protocol.ASK_BATTERY); readSettings(); main.postDelayed(this, REREAD_EVERY); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        link = WatchLink.get(this);
        live.setBattery(getSharedPreferences("live", 0).getInt("battery", -1));
        Train.wake(this);
        openWorkout(getIntent());
        AppKt.start(this);
        Rides.watch(this);
    }

    // ---- the Gym page

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); openWorkout(i); }
    private void openWorkout(Intent i) { if (i.getBooleanExtra("workout", false)) Train.INSTANCE.setOpen(true); }

    void startWorkout(Plan.Day d) {
        Train.INSTANCE.start(this, d);
        // the workout also works without it; Android itself stops asking after a second no
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 5);
    }

    /** Only while the workout page is showing: the screen stays on, and the page is there without unlocking the phone. */
    void duringWorkout(boolean on) {
        setShowWhenLocked(on);
        if (on) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    // ---- buttons on the Watch page

    void findWatch() { if (link.send(Protocol.FIND_WATCH)) { live.setNote("Calling your watch\u2026"); live.setCalling(true); } }

    /** Both faces, one after the other: the one you see and its always-on twin. */
    void putFace() {
        if (!sendFace("face.bin", 0, () -> sendFace("face-aod.bin", 50, () -> { FaceData.prefs(this).edit().putBoolean("on", true).apply(); FaceData.again(this); live.setFaceNote("Your face is on the watch."); }))) live.setFaceNote("The watch is busy. Try again in a moment.");
    }
    private boolean sendFace(String name, int from, Runnable then) {
        byte[] file; android.content.SharedPreferences p = getSharedPreferences("face", 0);
        try (java.io.InputStream i = getAssets().open(name)) { file = i.readAllBytes(); } catch (java.io.IOException e) { return false; }
        boolean ok = link.sendFace(file, p.getBoolean(name, false), new WatchLink.FaceNews() {
            @Override public void progress(int percent) { live.setFaceSent(from + percent / 2); }
            @Override public void done(String problem) {
                if (problem == null) { p.edit().putBoolean(name, true).apply(); main.postDelayed(() -> { live.setFaceSent(-1); then.run(); }, 1500); }
                else { live.setFaceSent(-1); live.setFaceNote(problem.contains("(4)") ? "Another app was talking to the watch. Close Crossbeats completely, then try again." : problem); }
            }
        });
        if (ok) { live.setFaceSent(from); live.setFaceNote("Sending, about a minute. Keep the watch close."); }
        else if (from > 0) live.setFaceNote("The always-on half is still missing. Tap again in a moment.");
        return ok;
    }
    void oldFace() { if (link.send(Protocol.showFace(Protocol.OLD_FACE)) && link.send(Protocol.showFace(Protocol.OLD_AOD))) { FaceData.prefs(this).edit().putBoolean("on", false).apply(); live.setFaceNote("Your old face is back."); } }

    void connectOrNot() { wantConnected = link.state() == WatchLink.State.OFF; if (wantConnected) start(); else link.disconnect(); }
    void setRaise(boolean on) { change(Protocol.setRaise(on), Protocol.ASK_RAISE); }
    void setTimeout(int i) { change(Protocol.setTimeout(Protocol.TIMEOUTS[i]), Protocol.ASK_TIMEOUT); }
    void setDnd(int i) { change(Protocol.setDnd(i, dndReply), Protocol.ASK_DND); }
    void setApp(String pkg, boolean on) { Listener.prefs(this).edit().putBoolean("on:" + pkg, on).apply(); showSmart(); }
    void setCalls(boolean on) { Nudge.set(this, Nudge.CALLS, on); link.send(Protocol.callReminder(on)); if (on && !Ringing.allowed(this)) askCalls(); }
    void askCalls() { requestPermissions(Ringing.NEEDS, 7); }
    void practiceCall() { Ringing.practice(this); }
    void askTexts() { requestPermissions(new String[]{Manifest.permission.READ_SMS}, 4); }
    void sortPayments() {
        try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Settings.TRACKER_PAGE))); }
        catch (android.content.ActivityNotFoundException e) { Toast.makeText(this, "Open your spend tracker to sort them.", Toast.LENGTH_LONG).show(); }
    }

    // when Android restarts this screen, the old copy stops after the new one started: it must only remove its own
    private final Runnable bodyDone = this::showBody, payDone = () -> { showPayments(); AppKt.load(this); };

    private final Ringing.News callNews = s -> live.setCallNote(s);
    @Override protected void onStart() { super.onStart(); Ringing.news = callNews; Sync.onDone = bodyDone; Cloud.onDone = payDone; Cloud.fresh(this, false); showPayments(); link.setScreen(this); showBody(); Sync.ifOld(this, link); if (wantConnected) start(); }
    @Override protected void onResume() { super.onResume(); showSmart(); live.setCallsAllowed(Ringing.allowed(this)); }
    @Override protected void onStop() { super.onStop(); if (Ringing.news == callNews) Ringing.news = null; if (Sync.onDone == bodyDone) Sync.onDone = null; if (Cloud.onDone == payDone) Cloud.onDone = null; main.removeCallbacks(reread); link.screenClosed(this); }

    private void start() {
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) link.connect();
        else requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
    }

    /** The user moved to another page. */
    void opened(int page) { if (page == WATCH) { showSmart(); showPayments(); } }

    void readWatch() { Sync.now(this, link); live.setSyncing(Sync.running()); }

    private void showBody() { live.setSyncing(Sync.running()); AppKt.load(this); }

    private void showPayments() {
        boolean can = Cloud.canReadTexts(this); android.content.SharedPreferences p = Cloud.prefs(this);
        List<Payments.P> l = Store.get(this).paymentsOn(java.time.LocalDate.now().toString()); long out = 0; int n = 0;
        for (Payments.P x : l) if (x.paise > 0) { out += x.paise; n++; }
        String s = n == 0 ? "No payments today yet." : n + (n == 1 ? " payment" : " payments") + " today, \u20b9" + String.format(Locale.ENGLISH, "%,d", Math.round(out / 100.0)) + ".";
        long sent = p.getLong("sent", 0); String problem = p.getString("problem", null); int missed = p.getInt("missed", 0);
        s += "\n" + (Settings.TRACKER.isEmpty() ? "No tracker is set up, so they stay on this phone." : problem != null ? problem : sent == 0 ? "Not sent to your tracker yet." : "Your tracker is up to date (" + android.text.format.DateUtils.getRelativeTimeSpanString(sent, System.currentTimeMillis(), 60000) + ").");
        if (missed > 0) s += "\n" + missed + (missed == 1 ? " bank text" : " bank texts") + " about money I couldn\u2019t read.";
        if (!can) s += "\nAllow bank texts so none is missed while your phone is off.";
        live.setPayNote(s); live.setCanReadTexts(can);
    }

    void askCalendar() { requestPermissions(new String[]{Manifest.permission.READ_CALENDAR}, 6); }
    void askRides() { requestPermissions(new String[]{Manifest.permission.ACTIVITY_RECOGNITION}, 3); }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (r.length == 0 || code == 5) return;
        if (code == 4) {
            if (r[0] != PackageManager.PERMISSION_GRANTED) Toast.makeText(this, "Allow \u201cSMS\u201d for My Watch in Settings to catch every payment.", Toast.LENGTH_LONG).show();
            Cloud.send(this); showPayments();
            return;
        }
        if (code == 7) {
            live.setCallsAllowed(Ringing.allowed(this));
            if (!Ringing.allowed(this)) Toast.makeText(this, "Allow \u201cPhone\u201d, \u201cCall logs\u201d and \u201cContacts\u201d for My Watch in Settings to see calls on your watch.", Toast.LENGTH_LONG).show();
            return;
        }
        if (code == 6) {
            if (r[0] == PackageManager.PERMISSION_GRANTED) { live.setCalendar(true); Nudge.begin(this); }
            else Toast.makeText(this, "Allow \u201cCalendar\u201d for My Watch in Settings to get a buzz before events.", Toast.LENGTH_LONG).show();
            return;
        }
        if (code == 3) {
            if (r[0] == PackageManager.PERMISSION_GRANTED) Rides.watch(this);
            else Toast.makeText(this, "Allow \u201cPhysical activity\u201d for My Watch in Settings to notice rides.", Toast.LENGTH_LONG).show();
            showBody();
            return;
        }
        if (r[0] == PackageManager.PERMISSION_GRANTED) link.connect();
        else { wantConnected = false; onState(WatchLink.State.OFF, "Allow \u201cNearby devices\u201d for My Watch in Settings, then tap Connect."); }
    }

    private void readSettings() { link.send(Protocol.ASK_RAISE); link.send(Protocol.ASK_TIMEOUT); link.send(Protocol.ASK_DND); }

    /** Changes a setting, then reads it back: the screen only ever shows what the watch says. */
    private void change(byte[] set, byte[] readBack) { live.setNote(""); if (link.send(set)) link.send(readBack); }

    @Override public void onState(WatchLink.State s, String problem) {
        main.removeCallbacks(reread);
        boolean ready = s == WatchLink.State.READY;
        live.setStatus(problem != null ? problem : ready ? "Connected" : s == WatchLink.State.CONNECTING ? "Connecting\u2026" : "Not connected");
        live.setReady(ready); live.setSyncing(Sync.running());
        live.setConnectText(s == WatchLink.State.OFF ? "Connect" : s == WatchLink.State.CONNECTING ? "Cancel" : "Disconnect");
        live.setCalling(false);
        live.setNote("");
        showSmart();
        if (ready) { link.send(Protocol.ASK_BATTERY); readSettings(); main.postDelayed(reread, REREAD_EVERY); return; }
        dndReply = null;
        live.setRaise(-1); live.setTimeout(-1); live.setDnd(-1);
        live.setDndNote("");
    }

    @Override public void onReply(byte[] b) {
        if (Protocol.battery(b) >= 0) { live.setBattery(Protocol.battery(b)); getSharedPreferences("live", 0).edit().putInt("battery", Protocol.battery(b)).apply(); }
        if (Protocol.raise(b) >= 0) live.setRaise(Protocol.raise(b));
        for (int i = 0; i < Protocol.TIMEOUTS.length; i++) if (Protocol.timeout(b) == Protocol.TIMEOUTS[i]) live.setTimeout(i);
        if (Protocol.dndMode(b) >= 0) {
            dndReply = b;
            live.setDnd(Protocol.dndMode(b));
            live.setDndNote("Schedule: " + clock(b[7], b[8]) + " to " + clock(b[9], b[10]) + ". While it\u2019s active, the watch won\u2019t vibrate, show alerts or wake when raised.");
        }
        if (Protocol.isReplyTo(Protocol.FIND_WATCH, b)) { live.setNote("The watch got it. It should be buzzing."); live.setCalling(false); }
    }

    // ---- smart notifications

    private boolean accessOn() { return getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(new ComponentName(this, Listener.class)); }

    private boolean isWatchApp() { return !getSystemService(CompanionDeviceManager.class).getMyAssociations().isEmpty(); }

    /** Walks through setup one step at a time, then offers a test. */
    private void showSmart() {
        boolean access = accessOn(), companion = isWatchApp();
        live.setSmartNote(!access ? "Step 1 of 2: let My Watch read your notifications. They stay on this phone."
                : !companion ? "Step 2 of 2: make My Watch your watch\u2019s app, so Android doesn\u2019t hide OTPs from it."
                : "OTPs show the code first; other messages are shortened.");
        live.setSmartButton(!access ? "Allow notification access" : !companion ? "Set as watch app" : "Send a test");
        live.setSmartDone(access && companion);
        List<App> apps = new ArrayList<>();
        if (access) {
            TreeMap<String, String> names = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (Map.Entry<String, ?> e : Listener.prefs(this).getAll().entrySet()) if (e.getKey().startsWith("name:")) names.put(e.getValue() + "\n" + e.getKey().substring(5), e.getKey().substring(5));
            for (String p : Listener.DEFAULT_ON) try { names.put(getPackageManager().getApplicationInfo(p, 0).loadLabel(getPackageManager()) + "\n" + p, p); } catch (PackageManager.NameNotFoundException e) { /* not installed */ }
            for (Map.Entry<String, String> e : names.entrySet()) apps.add(new App(e.getKey().substring(0, e.getKey().indexOf('\n')), e.getValue(), Listener.isOn(this, e.getValue())));
        }
        live.setApps(apps);
    }

    void smartStep() {
        boolean access = accessOn(), companion = isWatchApp();
        if (!access) startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, new ComponentName(this, Listener.class).flattenToString()));
        else if (!companion) becomeWatchApp();
        else {
            String[][] samples = {
                    {"bank OTP", Smart.SMS, "VM-HDFCBK-S", "Dear Customer, for your online transaction of Rs. 2,499.00 at AMAZON on HDFC Bank Card ending 4821, the One Time Password is 739204. It is valid for 10 minutes. Do not share this with anyone.", ""},
                    {"payment", Smart.SMS, "VM-HDFCBK-S", "Sent Rs.450.00 From HDFC Bank A/C *1234 To SWIGGY On 27/12/26 Ref 612345678901 Not You? Call 18002586161", ""},
                    {"WhatsApp message", "com.whatsapp", "Rahul Sharma", "are you coming tonight?", "Rahul Sharma"}};
            String[] t = samples[sample++ % samples.length];
            Smart.Digest d = Smart.digest(t[1], "", t[2], t[3], t[4], false);
            link.notify(d.title, d.body, t[1].equals(Smart.SMS) ? Protocol.ICON_SMS : Protocol.ICON_WHATSAPP);
            live.setSmartNote("Sent a pretend " + t[0] + ". Tap again for a different kind.");
        }
    }

    /** Android asks the user to confirm. */
    private void becomeWatchApp() {
        BluetoothDevice d = checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED ? WatchLink.watch(this) : null;
        if (d == null) { live.setSmartNote("Connect the watch first."); return; }
        AssociationRequest q = new AssociationRequest.Builder().setDeviceProfile(AssociationRequest.DEVICE_PROFILE_WATCH).setSingleDevice(true)
                .addDeviceFilter(new BluetoothDeviceFilter.Builder().setAddress(d.getAddress()).build()).build();
        live.setSmartNote("Looking for the watch\u2026");
        getSystemService(CompanionDeviceManager.class).associate(q, getMainExecutor(), new CompanionDeviceManager.Callback() {
            @Override public void onAssociationPending(IntentSender i) { try { startIntentSenderForResult(i, 2, null, 0, 0, 0); } catch (IntentSender.SendIntentException e) { live.setSmartNote("Android couldn\u2019t open the question. Try again."); } }
            @Override public void onAssociationCreated(AssociationInfo a) { android.util.Log.i("MyWatch", "set as watch app"); showSmart(); }
            @Override public void onFailure(CharSequence e) { android.util.Log.w("MyWatch", "not set as watch app: " + e); live.setSmartNote("That didn\u2019t finish (" + e + "). Try again."); }
        });
    }

    @Override public void onNoReply(byte[] command) {
        live.setNote("The watch didn\u2019t answer. Try again.");
        live.setCalling(false);
    }

    private String clock(int h, int m) {
        Calendar c = Calendar.getInstance(); c.set(Calendar.HOUR_OF_DAY, h); c.set(Calendar.MINUTE, m);
        return android.text.format.DateFormat.getTimeFormat(this).format(c.getTime());
    }
}
