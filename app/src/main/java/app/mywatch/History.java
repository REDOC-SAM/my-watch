package app.mywatch;

import java.util.ArrayList;
import java.util.List;

/** Reads the watch's own stored history: minute data (steps, heart rate, blood oxygen) and sleep stages. */
final class History {
    /** One minute as stored by the watch. -1 = nothing recorded. time is in seconds. */
    static final class Minute { long time; int steps = -1, kcal = -1, metres = -1, hr = -1, spo2 = -1; }

    /** stage: 1 deep, 2 light, 3 awake, 4 REM, 7 fell asleep, 8 woke up. */
    static final class Stage { long time; int minutes, stage; }

    static final int DEEP = 1, LIGHT = 2, AWAKE = 3, REM = 4, START = 7, END = 8;

    // bytes used by each field, in bit order (bits 8, 16 and 24 only say "one more byte follows")
    private static int size(int bit) {
        switch (bit) {
            case 1: case 2: case 4: case 5: case 6: case 7: case 9: case 10: case 12: case 13: return 1;
            default: return 2;
        }
    }

    /** A page: page number (2), midnight of its day (4), then records counted in minutes from there. Null if anything doesn't add up. */
    static List<Minute> minutes(byte[] d, int page, long from, long to) {
        if (d.length < 6 || u(d, 0, 2) != page) return null;
        long day = u(d, 2, 4);
        if (day < from - 86400 || day > to) return null;
        List<Minute> out = new ArrayList<>();
        int i = 6;
        while (i < d.length) {
            if (i + 3 > d.length) return null;
            Minute m = new Minute();
            m.time = day + 60 * u(d, i, 2);
            i += 2;
            List<Integer> bits = new ArrayList<>();
            for (int n = 0, b = 0x80; (b & 0x80) != 0; n++) {
                if (i >= d.length || n == 4) return null;
                b = d[i++] & 255;
                for (int k = 0; k < 7; k++) if ((b >> k & 1) != 0) bits.add(n * 8 + k + 1);
            }
            for (int bit : bits) {
                int z = size(bit);
                if (i + z > d.length) return null;
                int v = (int) u(d, i, z);
                i += z;
                if (bit == 1) m.steps = v; else if (bit == 2) m.kcal = v; else if (bit == 3) m.metres = v; else if (bit == 9) m.spo2 = v;
                else if (bit == 12 || (bit == 5 || bit == 7) && m.hr < 0) m.hr = v; // the average if there is one
            }
            out.add(m);
        }
        return out;
    }

    /** Two bytes, then 7 bytes per stage: start (4), minutes (2), stage (1). Null if anything doesn't add up. */
    static List<Stage> sleep(byte[] d) {
        List<Stage> out = new ArrayList<>();
        if (d.length < 2) return out;
        if ((d.length - 2) % 7 != 0) return null;
        for (int i = 2; i < d.length; i += 7) {
            Stage s = new Stage();
            s.time = u(d, i, 4); s.minutes = (int) u(d, i + 4, 2); s.stage = d[i + 6];
            if (s.stage < 1 || s.stage > 8 || s.minutes > 1440) return null;
            out.add(s);
        }
        return out;
    }

    static long u(byte[] b, int at, int n) { long v = 0; for (int i = 0; i < n; i++) v = v << 8 | b[at + i] & 255; return v; }
}
