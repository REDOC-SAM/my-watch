package app.mywatch;

import java.util.Arrays;

/** Checks the message handling against messages the official app and the watch really exchanged. */
public class ProtocolTest {
    static byte[] h(String s) { String[] p = s.trim().split(" "); byte[] b = new byte[p.length]; for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(p[i], 16); return b; }
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    static void sends(byte[] made, String logged) { check(Arrays.equals(made, h(logged)), "must equal logged " + logged); check(Protocol.isAllowed(made), "must allow " + logged); }
    public static void main(String[] a) throws Exception {
        // commands: byte for byte what the official app sent
        sends(Protocol.ASK_BATTERY, "01 a4 aa 16"); sends(Protocol.ASK_RAISE, "01 a5 aa 06"); sends(Protocol.ASK_TIMEOUT, "01 a5 aa 09"); sends(Protocol.ASK_DND, "01 ea aa 01");
        sends(Protocol.FIND_WATCH, "01 a5 ab 04 01 01");
        sends(Protocol.setRaise(true), "01 a5 ab 01 01 01"); sends(Protocol.setRaise(false), "01 a5 ab 01 01 00");
        sends(Protocol.setTimeout(5), "01 a5 ab 08 01 05"); sends(Protocol.setTimeout(10), "01 a5 ab 08 01 0a"); sends(Protocol.setTimeout(15), "01 a5 ab 08 01 0f");
        sends(Protocol.setTimeout(30), "01 a5 ab 08 01 1e"); sends(Protocol.setTimeout(60), "01 a5 ab 08 01 3c");
        byte[] dnd = h("01 ea aa 01 08 00 00 17 00 07 00 00 00");
        sends(Protocol.setDnd(Protocol.DND_ALL_DAY, dnd), "01 ea ab 01 08 01 00 17 00 07 00 00 00");
        sends(Protocol.setDnd(Protocol.DND_SCHEDULE, dnd), "01 ea ab 01 08 00 01 17 00 07 00 00 00");
        sends(Protocol.setDnd(Protocol.DND_OFF, h("01 ea aa 01 08 01 00 17 00 07 00 00 00")), "01 ea ab 01 08 00 00 17 00 07 00 00 00");
        check(Protocol.setDnd(1, null) == null && Protocol.setDnd(1, h("01 ea aa 01")) == null, "no Do Not Disturb change before reading the schedule");
        // pressed on the watch during a workout
        String news = "01 e5 ac ac 00 ab 02 01 %s ab 03 01 01 ab 04 04 00 00 00 00 ab 05 01 1c ab 06 04 6b 31 21 e7";
        check(Protocol.workoutNews(h(String.format(news, "02"))) == Protocol.PAUSED && Protocol.workoutNews(h(String.format(news, "03"))) == Protocol.GOING && Protocol.workoutNews(h(String.format(news, "04"))) == Protocol.FINISH, "pause and go on");
        check(Protocol.workoutNews(h("01 e5 ac ac fd cb")) == -1 && Protocol.workoutNews(h("01 e5 ab ab 00")) == -1, "not workout news");

        // replies
        check(Protocol.battery(h("01 a4 aa 16 06 01 01 3c 02 01 00")) == 60, "battery");
        check(Protocol.raise(h("01 a5 aa 06 01 00")) == 0 && Protocol.raise(h("01 a5 aa 06 01 01")) == 1, "raise");
        check(Protocol.timeout(h("01 a5 aa 09 01 05")) == 5, "timeout");
        check(Protocol.dndMode(dnd) == Protocol.DND_OFF && Protocol.dndMode(h("01 ea aa 01 08 00 01 17 00 07 00 00 00")) == Protocol.DND_SCHEDULE, "dnd");
        check(Protocol.isReplyTo(Protocol.FIND_WATCH, h("01 a5 ab 04")) && !Protocol.isReplyTo(Protocol.FIND_WATCH, h("01 a5 ac 05 01 01")), "find reply");
        for (String bad : new String[]{"01", "01 a4 aa 16", "01 a4 aa 16 06 01 01", "01 a4 aa 16 03 01 01 ff", "01 a4 aa aa fd dc", "01 a5 aa 08 01 02", "01 a5 aa 06", "01 ea aa 01 08 01 01 17 00 07 00 00 00", "01 ea aa 01 08 00 00 18 00 07 00 00 00"})
            check(Protocol.battery(h(bad)) == -1 && Protocol.raise(h(bad)) == -1 && Protocol.timeout(h(bad)) == -1 && Protocol.dndMode(h(bad)) == -1, "must ignore " + bad);
        // never sendable
        for (String no : new String[]{"01 e7 ab 03 01 01", "01 e7 ab 01", "01 e7 ab 02 01 01", "01 c8 ab 03", "01 a5 ab 04 01 00", "01 a4 aa aa", "01 a5 ab 08 01 14", "01 a5 ab 01 01 02", "01 a5 ab 02 01 01",
                "01 ea ab 01 08 01 01 17 00 07 00 00 00", "01 ea ab 01 08 00 01 19 00 07 00 00 00", "01 ea ab 01 08 00 01 17 00 07 00 00", "01"})
            check(!Protocol.isAllowed(h(no)), "must block " + no);
        // notifications: rebuild one with the shape seen in the log and check every byte
        byte[][] n = Protocol.notification("Al", "Hi", 7, 244);
        String data = "01 b0 ab ab 00 ab 03 04 00 48 00 69 ab 07 04 00 41 00 6c ab 08 01 07 ab 09 01 01";
        check(Arrays.equals(n[0], h(data)), "notification bytes");
        int sum = 0; for (byte b : h(data)) sum ^= b;
        check(n[1].length == 6 && n[1][4] == (byte) 0xfd && n[1][5] == (byte) sum, "notification checksum");
        String big = "\ud83d\ude00".repeat(300);
        for (int max : new int[]{60, 100, 185, 244, 514}) for (byte[] fr : Protocol.notification(big, big, 3, max)) check(fr.length <= max && Protocol.isAllowed(fr), "fits in " + max);
        check(Protocol.isAllowed(Protocol.notification("x", "", 4, 244)[0]), "empty text");
        check(Protocol.isReplyTo(n[0], h("01 b0 ab ab 00")) && Protocol.isReplyTo(n[1], h("01 b0 ab ab fd 0c")) && !Protocol.isReplyTo(n[1], h("01 b0 ab ab 00")), "notification replies");
        for (String no : new String[]{"01 b0 ab ab", "01 b0 ab ab 00", "01 b0 ab ab 01 ab 03 01 41", "01 b0 ab ab 00 ab 03 04 00 48", "01 b0 ab ab fd", data + " 00"}) check(!Protocol.isAllowed(h(no)), "must block " + no);
        check(Protocol.second(1)[1][5] == 0x74 && Protocol.isAllowed(Protocol.second(1)[1]), "second checksum");
        for (byte[] no : new byte[][]{Protocol.workout(2, 1798370452L)[0], Protocol.workout(3, 1798370452L)[0], Protocol.workout(1, 5)[0], Protocol.second(7 * 3600)[0], h("01 e5 ab ab"), h("01 e5 ab ab 00 ab 02 01 01"), h("01 e8 ab 01 00")}) check(!Protocol.isAllowed(no), "must block a made-up workout message");
        System.out.println("protocol tests passed");
    }
}
