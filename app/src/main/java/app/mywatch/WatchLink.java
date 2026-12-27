package app.mywatch;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.util.Log;
import java.util.*;

/** The one Bluetooth connection to the watch, shared by the screen and the notification service. Everything here runs on the main thread. */
@SuppressLint("MissingPermission")
final class WatchLink {
    enum State { OFF, CONNECTING, READY }

    interface Listener {
        void onState(State s, String problem);
        /** A message from the watch that answers one of this app's commands (or the official app asking the same thing). */
        void onReply(byte[] reply);
        /** The watch didn't answer this command. */
        void onNoReply(byte[] command);
    }

    /** The full answer to a history request, or null if it didn't arrive. */
    interface Answer { void got(byte[] data); }

    private static final class Note { final String title, body; final int icon; final long at = SystemClock.elapsedRealtime(); Note(String t, String b, int i) { title = t; body = b; icon = i; } }

    private static final String TAG = "MyWatch";
    private static final UUID SERVICE = uuid("56ff"), WRITE = uuid("34f1"), NOTIFY = uuid("34f2"), CCCD = uuid("2902");
    @SuppressLint("StaticFieldLeak") private static WatchLink instance;

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Listener screen;
    private boolean always, paused; // always: stay connected for notifications. paused: the user tapped Disconnect.
    private int retries;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writeTo;
    private int maxPacket;
    private State state = State.OFF;
    private String problem;
    private final ArrayDeque<byte[]> queue = new ArrayDeque<>();
    private final ArrayDeque<Note> held = new ArrayDeque<>(); // arrived while the watch was away
    private byte[] waiting; // sent, not answered yet
    private boolean retried;
    private final IdentityHashMap<byte[], Answer> answers = new IdentityHashMap<>(); // history requests still open
    private final List<byte[]> pieces = new ArrayList<>();
    private final Runnable noReply = this::gaveUp, again = () -> open(true);
    private final Runnable tooSlow = () -> fail("The watch didn't answer. Keep it close and try again.");

    static WatchLink get(Context c) { if (instance == null) instance = new WatchLink(c.getApplicationContext()); return instance; }

    private WatchLink(Context c) {
        ctx = c;
        ctx.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent i) {
                int s = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0);
                if (s == BluetoothAdapter.STATE_ON && always && !paused) { retries = 0; open(true); }
                if (s == BluetoothAdapter.STATE_TURNING_OFF && state != State.OFF) fail("Bluetooth is off.");
            }
        }, new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED));
    }

    State state() { return state; }

    /** Connected with nothing left to send: the only time a workout's every-second message may go out. */
    boolean free() { return state == State.READY && waiting == null && queue.isEmpty() && job == null; }

    void setScreen(Listener l) { screen = l; if (l != null) l.onState(state, problem); }

    /** On while notification access is granted: reconnects by itself whenever the watch comes back. */
    void setAlways(boolean on) {
        always = on;
        if (on && !paused) open(true);
        if (!on && screen == null) stop();
    }

    void connect() { paused = false; retries = 0; if (state == State.OFF) open(false); }

    void disconnect() { paused = true; stop(); }

    /** The screen closed: hang up unless notifications need the connection. */
    void screenClosed(Listener which) { if (screen != which) return; screen = null; if (!always) stop(); }

    private void stop() { main.removeCallbacks(again); close(); set(State.OFF, null); }

    /** patient: let Android wait for the watch to come into range, however long that takes. */
    private void open(boolean patient) {
        main.removeCallbacks(again);
        if (state != State.OFF) return;
        if (ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return;
        BluetoothAdapter a = ctx.getSystemService(BluetoothManager.class).getAdapter();
        if (a == null || !a.isEnabled()) { set(State.OFF, "Bluetooth is off. Turn it on and try again."); return; }
        BluetoothDevice watch = watch(ctx);
        if (watch == null) { set(State.OFF, "No Armour Pro is paired with this phone."); return; }
        set(State.CONNECTING, null);
        if (!patient) main.postDelayed(tooSlow, 15000);
        // Joins the link the official app already has, or opens one if there is none.
        gatt = watch.connectGatt(ctx, patient, callback, BluetoothDevice.TRANSPORT_LE);
        if (gatt == null) fail("Couldn't start the connection. Try again.");
    }

    static BluetoothDevice watch(Context c) {
        BluetoothAdapter a = c.getSystemService(BluetoothManager.class).getAdapter();
        if (a != null) for (BluetoothDevice d : a.getBondedDevices()) if (d.getName() != null && d.getName().startsWith("CB-Armour")) return d;
        return null;
    }

    /** Shows a notification on the watch. If the watch is away, keeps the latest few for two minutes. */
    void notify(String title, String body, int icon) {
        if (state != State.READY) { held.add(new Note(title, body, icon)); while (held.size() > 5) held.poll(); return; }
        for (byte[] f : Protocol.notification(title, body, icon, maxPacket)) send(f);
    }

    /** Sends one command at a time, in order, each after the previous one was answered. */
    boolean send(byte[] frame) {
        if (writeTo == null || frame == null || !Protocol.isAllowed(frame)) return false;
        queue.add(frame);
        next();
        return true;
    }

    /** For a call: goes out before everything that waits, but never between the two halves of another message. The answer is for the last one. */
    void urgent(Answer a, byte[]... frames) {
        if (writeTo == null) { if (a != null) a.got(null); return; }
        for (byte[] f : frames) if (!Protocol.isAllowed(f)) { if (a != null) a.got(null); return; }
        List<byte[]> first = new ArrayList<>();
        while (!queue.isEmpty() && (hurry > 0 || Protocol.isClosing(queue.peek()))) { first.add(queue.poll()); if (hurry > 0) hurry--; }
        hurry = first.size() + frames.length;
        if (a != null) answers.put(frames[frames.length - 1], a);
        first.addAll(List.of(frames));
        for (int i = first.size() - 1; i >= 0; i--) queue.addFirst(first.get(i));
        next();
    }
    private int hurry; // how many at the front of the queue are urgent

    int maxPacket() { return maxPacket; }

    /** Whether this message fits in one packet on this connection. */
    boolean fits(byte[] frame) { return frame.length <= maxPacket; }

    boolean send(byte[] frame, Answer a) {
        if (writeTo == null || !Protocol.isAllowed(frame)) return false;
        answers.put(frame, a);
        return send(frame);
    }

    private void next() {
        if (job != null || waiting != null || gatt == null || writeTo == null || queue.isEmpty()) return;
        waiting = queue.poll(); if (hurry > 0) hurry--;
        pieces.clear();
        int r = gatt.writeCharacteristic(writeTo, waiting, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
        if (!Protocol.isSecond(waiting)) Log.i(TAG, "sent " + safe(waiting) + " result " + r);
        main.postDelayed(noReply, r == BluetoothStatusCodes.SUCCESS ? 3000 : 300);
    }

    // ---- a watch face: takes the line for itself for half a minute; everything else waits its turn
    interface FaceNews { void progress(int percent); void done(String problem); }
    private FaceJob job;
    private final Runnable jobSlow = () -> { if (job != null) job.fail("The watch went quiet. Try again."); };

    /** False if the watch is busy or away. */
    boolean sendFace(byte[] file, boolean remove, FaceNews news) {
        if (!free() || maxPacket < 100 || !Protocol.isOurFace(file)) return false;
        job = new FaceJob(file, remove, maxPacket, new FaceJob.Out() {
            @Override public void send(byte[] f) { raw(f, 0); }
            @Override public void progress(int percent) { news.progress(percent); }
            @Override public void done(String problem) {
                Log.i(TAG, "face: " + (problem == null ? "on the watch" : problem) + (job != null && job.losses() > 0 ? " (sent again " + job.losses() + " times)" : ""));
                main.removeCallbacks(jobSlow); job = null; news.done(problem); next();
            }
        });
        main.postDelayed(jobSlow, 15000);
        job.start();
        return true;
    }

    /** Hands one message to the radio; when it is still busy, tries again shortly. */
    private void raw(byte[] f, int tries) {
        if (job == null || gatt == null || writeTo == null) return;
        int r = gatt.writeCharacteristic(writeTo, f, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
        if (r == BluetoothStatusCodes.SUCCESS) { if (f.length <= 15) Log.i(TAG, "sent " + safe(f)); return; }
        if (tries < 100) main.postDelayed(() -> raw(f, tries + 1), 20); else job.fail("The phone's Bluetooth is busy. Try again.");
    }

    private void gaveUp() {
        byte[] c = waiting;
        waiting = null;
        if (c != null && Protocol.isSecond(c)) { next(); return; } // the next second brings a new one
        if (c != null && !retried && c != Protocol.FIND_WATCH) { // now and then a message gets lost: try once more
            Log.w(TAG, "no reply, retrying");
            queue.addFirst(c); if (hurry > 0 || Protocol.isCall(c)) hurry++;
            retried = true;
            next();
            return;
        }
        retried = false;
        Answer a = c == null ? null : answers.remove(c);
        if (c != null) { Log.w(TAG, "no reply to " + safe(c)); if (a != null) a.got(null); else if (screen != null) screen.onNoReply(c); }
        next();
    }

    private void close() {
        main.removeCallbacks(tooSlow);
        main.removeCallbacks(noReply);
        if (job != null) job.fail("The connection dropped. Try again.");
        writeTo = null; waiting = null; retried = false; queue.clear(); hurry = 0;
        if (gatt != null) { gatt.disconnect(); gatt.close(); gatt = null; }
        List<Answer> open = new ArrayList<>(answers.values());
        answers.clear();
        for (Answer a : open) a.got(null);
    }

    private void fail(String why) {
        Log.w(TAG, why);
        close();
        set(State.OFF, why);
        if (always && !paused) main.postDelayed(again, Math.min(60000, 3000L << Math.min(retries++, 5)));
    }

    private void set(State s, String why) { state = s; problem = why; if (screen != null) screen.onState(s, why); }

    private void ready() {
        main.removeCallbacks(tooSlow);
        retries = 0;
        set(State.READY, null);
        setClock();
        long now = SystemClock.elapsedRealtime();
        for (Note n; (n = held.poll()) != null; ) if (now - n.at < 120000) notify(n.title, n.body, n.icon);
        Ringing.onReady(ctx);
        Train.onReady();
        FaceData.again(ctx);
        Sync.start(ctx, this);
    }

    private long clockAt; // elapsed time
    /** The watch's clock drifts a little; the official app corrected it at every connection. Twice a day is plenty, and only while nothing else is waiting. */
    void setClock() {
        if (!free() || clockAt > 0 && SystemClock.elapsedRealtime() - clockAt < 12 * 3600_000L || java.time.ZonedDateTime.now().getOffset().getTotalSeconds() != Protocol.CLOCK_ZONE) return;
        if (send(Protocol.clock(System.currentTimeMillis() / 1000))) clockAt = SystemClock.elapsedRealtime();
    }

    /** Runs on the main thread, and only if the event belongs to the current connection. */
    private void on(BluetoothGatt g, Runnable r) { main.post(() -> { if (g == gatt) r.run(); }); }

    private final BluetoothGattCallback callback = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int now) {
            Log.i(TAG, "connection state " + now + " status " + status);
            on(g, () -> {
                if (now == BluetoothProfile.STATE_CONNECTED) {
                    main.removeCallbacks(tooSlow); main.postDelayed(tooSlow, 15000);
                    maxPacket = 20;
                    if (!g.requestMtu(247) && !g.discoverServices()) fail("Couldn't read the watch's services.");
                } else if (now == BluetoothProfile.STATE_DISCONNECTED)
                    fail(state == State.READY ? "The watch disconnected." : "Couldn't connect. Keep the watch close and try again.");
            });
        }

        @Override public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            Log.i(TAG, "packet size " + mtu + " status " + status);
            on(g, () -> {
                if (status == BluetoothGatt.GATT_SUCCESS) maxPacket = mtu - 3;
                if (writeTo == null && !g.discoverServices()) fail("Couldn't read the watch's services.");
            });
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            on(g, () -> {
                BluetoothGattService s = g.getService(SERVICE);
                BluetoothGattCharacteristic w = s == null ? null : s.getCharacteristic(WRITE), n = s == null ? null : s.getCharacteristic(NOTIFY);
                BluetoothGattDescriptor d = n == null ? null : n.getDescriptor(CCCD);
                if (w == null || d == null) { fail("This watch doesn't have the expected Bluetooth channel."); return; }
                writeTo = w;
                g.setCharacteristicNotification(n, true);
                if (g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) != BluetoothStatusCodes.SUCCESS)
                    fail("Couldn't listen to the watch. Try again.");
            });
        }

        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            on(g, () -> {
                if (status != BluetoothGatt.GATT_SUCCESS) fail("Couldn't listen to the watch. Try again.");
                else if (!send(Protocol.ASK_BATTERY)) fail("Couldn't talk to the watch. Try again.");
            });
        }

        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) { on(g, () -> { if (job != null) job.written(); }); }

        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] v) {
            on(g, () -> {
                if (job != null && job.got(v)) { if (job != null) { main.removeCallbacks(jobSlow); main.postDelayed(jobSlow, 15000); } return; }
                if (Protocol.workoutEnded(v)) { Log.i(TAG, "a workout just ended"); Train.onWatchEnded(); Sync.soon(ctx, WatchLink.this); return; }
                if (Protocol.workoutNews(v) >= 0) { Log.i(TAG, "workout on the watch: " + Protocol.workoutNews(v)); Train.onPaused(Protocol.workoutNews(v)); return; }
                if (Protocol.liveHeart(v) >= 0) { Train.onHeart(Protocol.liveHeart(v)); return; }
                if (Protocol.cutCall(v)) { Log.i(TAG, "red button on the watch"); Ringing.cut(ctx); return; }
                Answer a = waiting == null ? null : answers.get(waiting);
                if (a != null) {
                    if (!Protocol.isReplyTo(waiting, v)) return;
                    main.removeCallbacks(noReply);
                    byte[] data = v;
                    if (Protocol.inPieces(waiting)) {
                        if (!Protocol.lastPiece(waiting, v)) { pieces.add(v); main.postDelayed(noReply, 3000); return; }
                        data = Protocol.whole(waiting, pieces, v);
                        if (data == null) { gaveUp(); return; } // asks once more
                    }
                    answers.remove(waiting);
                    waiting = null; retried = false;
                    a.got(data);
                    next();
                    return;
                }
                boolean mine = waiting != null && Protocol.isReplyTo(waiting, v);
                boolean known = Protocol.battery(v) >= 0 || Protocol.raise(v) >= 0 || Protocol.timeout(v) >= 0 || Protocol.dndMode(v) >= 0;
                if (!mine && Protocol.gotWeather(v)) FaceData.again(ctx); // the official app sent the real weather
                if (!mine && !known) return; // the official app's traffic arrives here too: ignore it, never log it
                boolean second = mine && Protocol.isSecond(waiting);
                if (!second) Log.i(TAG, "got " + safe(v));
                if (mine) { main.removeCallbacks(noReply); waiting = null; retried = false; }
                if (second) { next(); return; }
                if (state == State.CONNECTING && Protocol.battery(v) >= 0) ready(); // connected only counts once the watch has answered
                if (screen != null) screen.onReply(v);
                next();
            });
        }
    };

    private static UUID uuid(String s) { return UUID.fromString("0000" + s + "-0000-1000-8000-00805f9b34fb"); }

    /** For the log: never shows what a notification says. */
    private static String safe(byte[] b) {
        if (Protocol.isNotification(b) && b.length > 6) return "notification, " + b.length + " bytes";
        if (Protocol.isCall(b) && b.length > 6) return "call, " + b.length + " bytes";
        if (b.length > 6 && b[1] == (byte) 0xC7) return "alarms, " + b.length + " bytes";
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x ", x));
        return s.toString().trim();
    }
}
