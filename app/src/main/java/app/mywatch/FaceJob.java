package app.mywatch;

/**
 * Puts one face file on the watch, step by step, the way the official app does. Nothing else is sent meanwhile.
 * It knows no Bluetooth: WatchLink gives it the watch's messages and sends what it asks for, so it can be tested on its own.
 */
final class FaceJob {
    interface Out { void send(byte[] frame); void progress(int percent); void done(String problem); /* null = it worked */ }

    private final byte[] file; private final int id, maxPacket; private final Out out;
    private byte[] asked;
    private int next, sent, goOns;
    private boolean sending, ready, ended, over;

    /** remove: the watch may still have an older copy; it goes first. */
    FaceJob(byte[] file, boolean remove, int maxPacket, Out out) {
        if (!Protocol.isOurFace(file)) throw new IllegalArgumentException("not our face");
        this.file = file; this.maxPacket = maxPacket; this.out = out;
        id = java.nio.ByteBuffer.wrap(file).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(0);
        asked = remove ? Protocol.removeFace(id) : Protocol.showFace(id);
    }

    void start() { put(asked); }

    /** The watch missed a piece: go back to it. It repeats the question three times a second, so one that was on its way already doesn't count. */
    private void lost(int piece) {
        long now = clock.getAsLong();
        if (!ready || piece > next || piece == lostAt && now - lostTime < 700) return;
        if (++losses > 60) { finish("Too much got lost on the way. Try again."); return; }
        lostAt = piece; lostTime = now; next = piece; sent = piece * (maxPacket - 6); ended = false; more();
    }
    private int lostAt = -1, losses; private long lostTime;
    java.util.function.LongSupplier clock = () -> System.nanoTime() / 1_000_000;
    int losses() { return losses; }

    /** True if the message belonged to this job. */
    boolean got(byte[] b) {
        if (over) return false;
        if (Protocol.faceLost(b) >= 0) { lost(Protocol.faceLost(b)); return true; }
        int a = asked == null ? -1 : Protocol.faceAnswer(asked, b), n = Protocol.faceNote(b);
        if (a >= 0) {
            if (asked[14] == 2) { asked = Protocol.showFace(id); put(asked); } // removed, or it wasn't there
            else if (a == 1) { asked = null; put(Protocol.FACE_BEGIN); }
            else finish(a == 0 ? null : "The watch refused the face (" + a + ").");
            return true;
        }
        if (n < 0) return false;
        if (n == 2 && asked == null && !ready) { ready = true; more(); }
        else if (n == 7 && ready) { goOns++; more(); }
        else if (n == 1 && ended) finish(null);
        else finish("The watch stopped the transfer (" + n + ").");
        return true;
    }

    /** The phone's radio took the last message and can take another. */
    void written() { sending = false; if (ready) more(); }

    private void more() {
        if (over || sending || ended) return;
        if (sent < file.length) {
            if (sent >= (long) Protocol.BLOCK * (goOns + 1)) return; // wait for the watch to say "go on"
            byte[] f = Protocol.facePiece(file, next++, maxPacket);
            sent += f.length - 6;
            if (next % 20 == 0 || sent == file.length) out.progress((int) (100L * sent / file.length));
            put(f);
        } else if (goOns >= file.length / Protocol.BLOCK) { ended = true; put(Protocol.FACE_END); }
    }

    private void put(byte[] f) { sending = true; out.send(f); }
    void fail(String why) { finish(why); }
    private void finish(String problem) { if (over) return; over = true; out.done(problem); }
}
