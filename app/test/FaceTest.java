package app.mywatch;

import java.nio.file.*;
import java.util.*;

/** Puts our own face on a pretend watch that loses pieces, and checks that nothing else may be sent. */
public class FaceTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    static byte[] h(String s) { return ProtocolTest.h(s); }
    static byte[] id(byte[] file, int id) { byte[] b = file.clone(); java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(0, id); return b; }

    /** A pretend watch that behaves like the recordings and loses one piece in a hundred: the file must still arrive whole. */
    static void lossy(byte[] file, int seed) {
        Random r = new Random(seed); long[] t = {0}; java.io.ByteArrayOutputStream got = new java.io.ByteArrayOutputStream(); ArrayDeque<byte[]> toPhone = new ArrayDeque<>(); String[] end = {"-"};
        int[] want = {0}, blocks = {0}, lost = {0}, out = {0}; long[] last = {0}; boolean[] closed = {false}, open = {false};
        FaceJob j = new FaceJob(file, false, 244, new FaceJob.Out() {
            public void send(byte[] b) {
                out[0]++; last[0] = t[0];
                if (b.length == 15) { byte[] x = b.clone(); x[14] = 1; toPhone.add(x); return; }
                if (Arrays.equals(b, Protocol.FACE_BEGIN)) { open[0] = true; toPhone.add(h("01 e3 ac 02 01 02")); return; }
                if (Arrays.equals(b, Protocol.FACE_END)) { if (want[0] == Protocol.facePieces(file, 244)) { closed[0] = true; toPhone.add(h("01 e3 ac 02 01 01")); } return; }
                if (r.nextInt(100) == 0) { lost[0]++; return; }
                if ((int) History.u(b, 4, 2) != want[0]) return; // it takes only the next one
                want[0]++; got.write(b, 6, b.length - 6);
                if (got.size() / 4096 > blocks[0]) { blocks[0]++; toPhone.add(h("01 e3 ac 02 01 07")); }
            }
            public void progress(int p) { }
            public void done(String p) { end[0] = p; }
        });
        j.clock = () -> t[0]; j.start(); long asked = 0;
        for (int i = 0; i < 2_000_000 && "-".equals(end[0]); i++) {
            t[0] += 5; j.written(); if (!toPhone.isEmpty() && i % 3 == 0) j.got(toPhone.poll());
            if (open[0] && !closed[0] && t[0] - last[0] > 300 && t[0] - asked > 300) { asked = t[0]; toPhone.add(new byte[]{1, (byte) 0xE3, (byte) 0xAC, 2, 1, 6, (byte) (want[0] >> 8), (byte) want[0]}); }
        }
        check(end[0] == null && Arrays.equals(got.toByteArray(), file) && lost[0] > 3, "a lossy line: " + end[0] + ", " + got.size() + " of " + file.length + ", lost " + lost[0]);
        System.out.println("lossy line: " + lost[0] + " pieces lost, whole file arrived, " + out[0] + " messages");
    }

    public static void main(String[] a) throws Exception {
        ProtocolTest.sends(Protocol.showFace(Protocol.OLD_FACE), "01 e3 ab 05 0a 01 11 ba 39 31 2e 30 2e 30 01"); ProtocolTest.sends(Protocol.showFace(Protocol.OLD_AOD), "01 e3 ab 05 0a 00 af 7d c9 31 2e 30 2e 30 01");
        check(Protocol.isAllowed(Protocol.removeFace(Protocol.FACE)) && Protocol.isAllowed(Protocol.removeFace(Protocol.FACE_AOD)), "may remove ours");
        for (byte[] no : new byte[][]{Protocol.removeFace(Protocol.OLD_FACE), Protocol.removeFace(Protocol.OLD_AOD), Protocol.showFace(5), Protocol.FACE_BEGIN, Protocol.FACE_END, h("01 e4 ab 01 00 00 01")}) check(!Protocol.isAllowed(no), "must block");
        // the two files inside the app
        byte[] f = Files.readAllBytes(Path.of("app/src/main/assets/face.bin")), d = Files.readAllBytes(Path.of("app/src/main/assets/face-aod.bin"));
        check(Protocol.isOurFace(f) && Protocol.isOurFace(d) && f[22] == -1 && d[22] == 1, "our files");
        byte[] bad = f.clone(); bad[5000] ^= 1; check(!Protocol.isOurFace(bad) && !Protocol.isOurFace(Arrays.copyOf(f, f.length - 1)) && !Protocol.isOurFace(id(f, 7)) && !Protocol.isOurFace(id(f, Protocol.FACE_AOD)), "damaged or foreign files are refused");
        // an older copy goes first; a problem half way stops it
        List<byte[]> s = new ArrayList<>(); String[] end = {"-"};
        FaceJob j = new FaceJob(f, true, 244, new FaceJob.Out() { public void send(byte[] x) { s.add(x); } public void progress(int p) { } public void done(String p) { end[0] = p; } });
        j.start(); byte[] r = Protocol.removeFace(Protocol.FACE); r[14] = 0; check(s.get(0)[14] == 2 && j.got(r) && s.get(1)[14] == 1, "remove, then show");
        r[14] = 1; j.got(r); j.got(h("01 e3 ac 02 01 02")); for (int i = 0; i < 100; i++) j.written();
        int n = s.size(); check(n == 3 + 18, "waits for the watch after 4 KB, sent " + n); j.got(h("01 e3 ac 02 01 04")); j.written();
        check(end[0] != null && end[0].contains("(4)") && s.size() == n && !j.got(h("01 e3 ac 02 01 07")), "stops at a problem");
        lossy(f, 1); lossy(f, 2); lossy(d, 3);
        // the two places the phone fills
        byte[][] w = Protocol.faceData(13, 98, 1798376000L);
        check(w[0][36] == 0 && w[0][37] == 98 && w[0][51] == 13, "number and picture"); int x = 0; for (byte b : w[0]) x ^= b; check(w[1].length == 6 && w[1][5] == (byte) x, "checksum");
        check(Protocol.isAllowed(w[0]) && Protocol.isAllowed(w[1]) && Protocol.isReplyTo(w[0], h("01 e0 ab ab 00")) && Protocol.isReplyTo(w[1], h("01 e0 ab ab fd 10")) && Protocol.gotWeather(h("01 e0 ab ab fd e0")), "face data goes out");
        check(!Protocol.isAllowed(Protocol.faceData(34, 5, 1798376000L)[0]) && !Protocol.isAllowed(Protocol.faceData(3, 100, 1798376000L)[0]) && !Protocol.isAllowed(h("01 e0 ab ab 00")), "nothing else as weather");
        // what the face then says: never nicer than it is, always a number the watch can hold
        for (int left = -12000; left <= 12000; left++) {
            int num = Protocol.faceNumber(left), pic = Protocol.facePicture(false, "push", left), says = Math.abs(num) * (pic / 14 == 1 ? 100 : 10); boolean over = pic % 14 == 7;
            check(over == left < 0 && (num >= 10 && num <= 99 || num <= -1 && num >= -9) && Protocol.isAllowed(Protocol.faceData(pic, num, 1798376000L)[0]), "number for " + left);
            if (Math.abs(left) >= 10 && Math.abs(left) < 9900) check(over ? says >= -left && says + left < 100 : says <= left && left - says < 100, "says " + says + " for " + left);
        }
        check(Protocol.facePicture(true, "push", -975) == 13 && Protocol.faceNumber(-975) == 98 && Protocol.faceNumber(-49) == -5 && Protocol.facePicture(false, null, 640) == 5, "examples");
        check(Protocol.facePicture(false, "lower", null) == 32 && Protocol.facePicture(true, "lower", null) == -1, "amount not known");
        for (String k : Plan.KEYS) check(Protocol.facePicture(false, k, 5) >= 0, "gym day " + k);
        System.out.println("face tests passed");
    }
}
