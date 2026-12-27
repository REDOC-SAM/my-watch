package app.mywatch;

import java.nio.file.*;
import java.util.*;

/** The questions for stored history, and one page of an answer. */
public class HistoryTest {
    public static void main(String[] a) throws Exception {
        String from = "01 c6 aa 01 0a 6b 30 07 a8 6b 30 ab 94 00 00";
        ProtocolTest.sends(Protocol.askMinutes(0x6b3007a8L, 0x6b30ab94L, 0), from);
        ProtocolTest.sends(Protocol.countMinutes(0x6b3007a8L, 0x6b30ab94L), "01 c5 aa 04 08 6b 30 07 a8 6b 30 ab 94");
        ProtocolTest.check(Protocol.pages(ProtocolTest.h("01 c5 aa 04 01 04")) == 4, "pages");
        for (String no : new String[]{from + " 00", "01 c6 aa 01 0a 6b 30 ab 94 6b 30 07 a8 00 00", "01 c6 aa 02 0a 6b 30 07 a8 6b 30 ab 94 00 00", "01 c6 ab 01 0a 6b 30 07 a8 6b 30 ab 94 00 00", "01 c8 aa 04 08 6b 30 07 a8 6b 30 ab 94"})
            ProtocolTest.check(!Protocol.isAllowed(ProtocolTest.h(no)), "must block " + no);
        // a page whose day began before the time asked for
        byte[] page = ProtocolTest.h("00 00 6b 26 cd 28 03 3f 07 28 04 00 1e");
        List<History.Minute> one = History.minutes(page, 0, 0x6b278c2cL, 0x6b30c6b6L);
        ProtocolTest.check(one.size() == 1 && one.get(0).time == 0x6b26cd28L + 831 * 60 && one.get(0).steps == 40 && one.get(0).metres == 30, "page starts at midnight");
        ProtocolTest.check(History.minutes(page, 1, 0x6b278c2cL, 0x6b30c6b6L) == null && History.minutes(page, 0, 0x6b2f0000L, 0x6b30c6b6L) == null, "wrong page or day");
        System.out.println("history tests passed");
    }
}
