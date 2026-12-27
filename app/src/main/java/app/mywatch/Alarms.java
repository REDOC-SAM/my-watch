package app.mywatch;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** The watch's own alarms: five places, always sent as one whole list, exactly as the official app does. No Android in here. */
final class Alarms {
    static final int PLACES = 5, ONCE = 0, WORKDAYS = 0x3E, ALL = 0x7F; // days: one bit per day, Sunday lowest (seen with Sunday + Tuesday = 5)
    static final int NAME = 15; // the longest name seen on the watch

    static final class Alarm {
        final int place, days, hour, minute; final boolean on; final String name;
        Alarm(int place, int days, boolean on, int hour, int minute, String name) { this.place = place; this.days = days; this.on = on; this.hour = hour; this.minute = minute; this.name = name; }
        Alarm with(boolean on) { return new Alarm(place, days, on, hour, minute, name); }
        boolean empty() { return days == 0 && !on && hour == 0 && minute == 0 && name.isEmpty(); }
        @Override public boolean equals(Object o) { return o instanceof Alarm a && a.place == place && a.days == days && a.on == on && a.hour == hour && a.minute == minute && a.name.equals(name); }
        @Override public int hashCode() { return place * 10000 + hour * 60 + minute; }
        @Override public String toString() { return place + " " + hour + ":" + minute + " days " + days + (on ? " on " : " off ") + name; }
    }
    static Alarm none(int place) { return new Alarm(place, 0, false, 0, 0, ""); }

    /** The watch's answer to ASK: per alarm a byte with one bit per part, then the parts (AA, tag, length, value). Without a name the fifth part is missing. Null if anything doesn't add up: then nothing may be written. */
    static List<Alarm> read(byte[] d) {
        if (d == null) return null;
        List<Alarm> out = new ArrayList<>(); int i = 0, last = 0;
        while (i < d.length) {
            int parts = d[i++]; if (parts != 0x1F && parts != 0x0F) return null;
            byte[][] v = new byte[6][]; v[5] = new byte[0];
            for (int k = 1; k <= (parts == 0x1F ? 5 : 4); k++) {
                if (i + 3 > d.length || d[i] != (byte) 0xAA || d[i + 1] != k || i + 3 + (d[i + 2] & 255) > d.length) return null;
                v[k] = Arrays.copyOfRange(d, i + 3, i + 3 + (d[i + 2] & 255)); i += 3 + v[k].length;
            }
            if (v[1].length != 1 || v[2].length != 1 || v[3].length != 1 || v[4].length != 2 || v[5].length % 2 != 0) return null;
            Alarm a = new Alarm(v[1][0], v[2][0], v[3][0] == 1, v[4][0], v[4][1], new String(v[5], StandardCharsets.UTF_16BE));
            if (a.place <= last || !fine(a) || v[3][0] != 0 && v[3][0] != 1) return null;
            last = a.place;
            if (!a.empty()) out.add(a);
        }
        return out;
    }
    private static boolean fine(Alarm a) { return a.place >= 1 && a.place <= PLACES && a.days >= 0 && a.days < 128 && a.hour >= 0 && a.hour < 24 && a.minute >= 0 && a.minute < 60; }

    /** The whole list as the message for the watch; places not in the list go out empty, which is how the official app deletes one. */
    static byte[] message(List<Alarm> l) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.writeBytes(new byte[]{1, (byte) 0xC7, (byte) 0xAB, (byte) 0xAB, 0});
        for (int p = 1; p <= PLACES; p++) {
            Alarm a = none(p); for (Alarm x : l) if (x.place == p) a = x;
            byte[] n = a.name.getBytes(StandardCharsets.UTF_16BE);
            o.writeBytes(new byte[]{(byte) 0xAB, 1, 2, (byte) p, (byte) p, (byte) 0xAB, 2, 2, (byte) p, (byte) a.days, (byte) 0xAB, 3, 2, (byte) p, (byte) (a.on ? 1 : 0),
                (byte) 0xAB, 4, 3, (byte) p, (byte) a.hour, (byte) a.minute, (byte) 0xAB, 5, (byte) (n.length + 1), (byte) p});
            o.writeBytes(n);
        }
        return o.toByteArray();
    }

    /** Only a message this class would build itself, and only one that fits in a single packet: longer ones were never seen. */
    static boolean valid(byte[] b) {
        if (b.length > 244) return false;
        List<Alarm> l = new ArrayList<>();
        for (int i = 5, p = 1; p <= PLACES; p++) {
            if (i + 25 > b.length) return false;
            int n = (b[i + 23] & 255) - 1; if (n < 0 || n % 2 != 0 || i + 25 + n > b.length) return false;
            Alarm a = new Alarm(p, b[i + 9], b[i + 14] == 1, b[i + 19], b[i + 20], new String(b, i + 25, n, StandardCharsets.UTF_16BE));
            if (!fine(a)) return false;
            l.add(a); i += 25 + n;
        }
        return Arrays.equals(b, message(l));
    }

    /** How long this place's name may be, given the other names. */
    static int room(List<Alarm> l, int place) { int n = 57; for (Alarm a : l) if (a.place != place) n -= a.name.length(); return Math.max(0, Math.min(NAME, n)); }
    /** The first empty place, or 0 when all five are taken. */
    static int free(List<Alarm> l) { for (int p = 1; p <= PLACES; p++) { boolean taken = false; for (Alarm a : l) if (a.place == p) taken = true; if (!taken) return p; } return 0; }
    /** The list with this place changed; an empty alarm takes it off. */
    static List<Alarm> put(List<Alarm> l, Alarm a) {
        TreeMap<Integer, Alarm> m = new TreeMap<>(); for (Alarm x : l) m.put(x.place, x);
        if (a.empty()) m.remove(a.place); else m.put(a.place, a);
        return new ArrayList<>(m.values());
    }

    static final String[] DAYS = {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};
    static String days(int d) {
        if (d == ONCE) return "Once"; if (d == WORKDAYS) return "Monday to Friday"; if (d == ALL) return "Every day"; if (d == 0x41) return "Weekends";
        StringJoiner j = new StringJoiner(", "); for (int i = 1; i <= 7; i++) if ((d >> i % 7 & 1) != 0) j.add(DAYS[i % 7]);
        return j.toString();
    }
}
