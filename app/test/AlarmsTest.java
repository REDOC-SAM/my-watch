package app.mywatch;

import java.util.*;

/** Alarms go to the watch as one whole list, so a mistake here could wipe the others. */
public class AlarmsTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    /** What the watch answers: per alarm a byte with one bit per part, then the parts. */
    static byte[] answer(String s) { return ProtocolTest.h(s); }
    public static void main(String[] x) {
        List<Alarms.Alarm> l = Alarms.read(answer("1f aa 01 01 01 aa 02 01 3e aa 03 01 01 aa 04 02 07 1e aa 05 04 00 48 00 69 0f aa 01 01 03 aa 02 01 41 aa 03 01 00 aa 04 02 09 00"));
        check(l != null && l.equals(List.of(new Alarms.Alarm(1, Alarms.WORKDAYS, true, 7, 30, "Hi"), new Alarms.Alarm(3, 0x41, false, 9, 0, ""))), "two alarms read, one without a name: " + l);
        check(Alarms.free(l) == 2 && Alarms.room(l, 2) == 15, "a gap is filled first");
        byte[][] ours = Protocol.alarms(l); for (byte[] b : ours) check(Protocol.isAllowed(b), "allowed");
        byte[] ok = ours[0]; check(Alarms.valid(ok), "valid");
        for (int i = 0; i < ok.length; i++) { // a damaged message is refused, or is a proper list of its own (another time, day or letter)
            byte[] bad = ok.clone(); bad[i] ^= (byte) 0x80; check(!Protocol.isAllowed(bad) || Alarms.valid(bad), "damaged at " + i);
        }
        check(!Protocol.isAllowed(Arrays.copyOf(ok, ok.length - 1)) && !Protocol.isAllowed(Arrays.copyOf(ok, ok.length + 1)), "wrong length");
        check(!Protocol.isAllowed(Protocol.alarms(List.of(new Alarms.Alarm(1, 0, true, 24, 0, "")))[0]) && !Protocol.isAllowed(Protocol.alarms(List.of(new Alarms.Alarm(1, 0, true, 6, 0, "x".repeat(60))))[0]), "bad time, too long");
        check(Alarms.read(new byte[]{0x1F, (byte) 0xAA, 1}) == null && Alarms.read(null) == null && Alarms.read(new byte[0]).isEmpty(), "broken answers");
        check(Alarms.put(l, Alarms.none(1)).size() == 1 && Alarms.put(l, new Alarms.Alarm(2, 0, true, 6, 0, "")).size() == 3, "take off, add");
        check(Alarms.days(5).equals("Tue, Sun") && Alarms.days(0x3E).equals("Monday to Friday") && Alarms.days(0x41).equals("Weekends"), "days in words");
        System.out.println("alarm tests passed");
    }
}
