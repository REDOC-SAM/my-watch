package app.mywatch;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * The only commands this app can send. Each one was seen going from the official app
 * to this watch in a Bluetooth log. Anything else is refused by isAllowed().
 */
final class Protocol {
    static final byte[] ASK_BATTERY = f(0x01, 0xA4, 0xAA, 0x16);
    static final byte[] ASK_RAISE = f(0x01, 0xA5, 0xAA, 0x06);
    static final byte[] ASK_TIMEOUT = f(0x01, 0xA5, 0xAA, 0x09);
    static final byte[] ASK_DND = f(0x01, 0xEA, 0xAA, 0x01);
    static final byte[] FIND_WATCH = f(0x01, 0xA5, 0xAB, 0x04, 0x01, 0x01);

    static final int[] TIMEOUTS = {5, 10, 15, 30, 60}; // the list the watch itself reports
    static final int DND_OFF = 0, DND_SCHEDULE = 1, DND_ALL_DAY = 2;

    static byte[] setRaise(boolean on) { return f(0x01, 0xA5, 0xAB, 0x01, 0x01, on ? 1 : 0); }

    static byte[] setTimeout(int seconds) { return f(0x01, 0xA5, 0xAB, 0x08, 0x01, seconds); }

    /** Changes only the mode. The schedule and the last two values are copied from what the watch last reported. */
    static byte[] setDnd(int mode, byte[] lastReply) {
        if (dndMode(lastReply) < 0) return null;
        byte[] b = Arrays.copyOf(lastReply, 13);
        b[2] = (byte) 0xAB;
        b[5] = (byte) (mode == DND_ALL_DAY ? 1 : 0);
        b[6] = (byte) (mode == DND_SCHEDULE ? 1 : 0);
        return b;
    }

    /** Sets the watch's clock, byte for byte as the official app does when it connects. Only ever seen for India (5.50 hours ahead), so only there. */
    static byte[] clock(long now) { return java.nio.ByteBuffer.allocate(12).put(CLOCK).putInt((int) now).put(f(0x10, 0x02, 0x85, 0x32)).array(); }
    private static final byte[] CLOCK = f(0x01, 0xA3, 0x01, 0x04);
    static final int CLOCK_ZONE = 19800; // seconds ahead of UTC
    private static boolean validClock(byte[] b) { return b.length == 12 && startsWith(b, CLOCK) && History.u(b, 4, 4) > 1_700_000_000L && Arrays.equals(b, clock(History.u(b, 4, 4))); }

    // Notification, exactly as the official app sent one: header, text (tag 3), title (7), app icon (8), vibrate (9); then a closing frame with a checksum.
    static final int ICON_SMS = 3, ICON_OTHER = 4, ICON_WHATSAPP = 7, ICON_INSTAGRAM = 13; // numbers from the official app's own table

    /** Two frames to send in order. The text is cut so everything fits in one packet of maxPacket bytes. */
    static byte[][] notification(String title, String body, int icon, int maxPacket) {
        int chars = Math.min((maxPacket - 19) / 2, 125);
        title = Smart.cut(title, Math.min(28, chars / 2));
        body = Smart.cut(body.isEmpty() ? " " : body, chars - title.length());
        byte[] t = title.getBytes(StandardCharsets.UTF_16BE), x = body.getBytes(StandardCharsets.UTF_16BE);
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        o.writeBytes(f(0x01, 0xB0, 0xAB, 0xAB, 0x00, 0xAB, 0x03, x.length)); o.writeBytes(x);
        o.writeBytes(f(0xAB, 0x07, t.length)); o.writeBytes(t);
        o.writeBytes(f(0xAB, 0x08, 0x01, icon, 0xAB, 0x09, 0x01, 0x01));
        byte[] data = o.toByteArray();
        int sum = 0; for (byte b : data) sum ^= b;
        return new byte[][]{data, f(0x01, 0xB0, 0xAB, 0xAB, 0xFD, sum & 255)};
    }

    // ---- incoming calls: name and number, then a closing frame with a checksum. The tags say whether it starts (1, 2) or ends (3, 4).

    /** Lets the watch show calls at all. The official app sends one of these every time it connects. */
    static byte[] callReminder(boolean on) { return f(0x01, 0xB2, 0xAB, 0x01, 0x01, on ? 1 : 0); }

    /** No quick message button on the call screen. The official app sends this with 01 whenever it connects; 00 is its off. */
    static final byte[] NO_QUICK_MESSAGES = f(0x01, 0xC0, 0xAB, 0x09, 0x01, 0x00);

    /** Closes the call screen: the call was picked up on the phone. Not in the log; learned from how the official app handles it. */
    static final byte[] CALL_PICKED_UP = f(0x01, 0xC0, 0xAB, 0x05, 0x01, 0x01);

    private static final byte[] CALL = f(0x01, 0xC0, 0xAB, 0xAB), CUT = f(0x01, 0xC0, 0xAC, 0x03, 0x01, 0x01);

    /** Two frames, or null if it can't be shown. The official app also cuts names at 40 and numbers at 20 characters. */
    static byte[][] call(boolean starts, String name, String number, int maxPacket) {
        number = number.length() > 20 ? number.substring(0, 20) : number;
        int room = (maxPacket - 11 - 2 * number.length()) / 2;
        name = name.isEmpty() || room < 1 ? "" : Smart.cut(name, Math.min(40, room));
        if (name.isEmpty() || number.isEmpty()) return null;
        byte[] a = name.getBytes(StandardCharsets.UTF_16BE), b = number.getBytes(StandardCharsets.UTF_16BE);
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        o.writeBytes(CALL); o.write(0);
        o.writeBytes(f(0xAB, starts ? 1 : 3, a.length)); o.writeBytes(a);
        o.writeBytes(f(0xAB, starts ? 2 : 4, b.length)); o.writeBytes(b);
        return closed(o.toByteArray());
    }

    /** The second half of a message: must directly follow the first. */
    static boolean isClosing(byte[] b) { return b.length == 6 && b[4] == (byte) 0xFD; }

    static boolean isCall(byte[] b) { return startsWith(b, CALL); }

    private static boolean validCall(byte[] b) {
        if (b.length == 6 && b[4] == (byte) 0xFD) return true;
        if (b.length < 8 || b[4] != 0 || b[6] != 1 && b[6] != 3) return false;
        int i = 5;
        for (int k = 0; k < 2; k++) {
            if (i + 3 > b.length || b[i] != (byte) 0xAB || b[i + 1] != b[6] + k) return false;
            int n = b[i + 2] & 255; if (n == 0 || n % 2 != 0 || n > (k == 0 ? 80 : 40)) return false;
            if (k == 0 && i + 3 + n > b.length) return false;
            i += 3 + n;
            if (k == 0 && i + 1 >= b.length) return false;
        }
        return i == b.length;
    }

    /** The red button on the watch's call screen. */
    static boolean cutCall(byte[] b) { return Arrays.equals(b, CUT); }

    static boolean isNotification(byte[] b) { return startsWith(b, f(0x01, 0xB0, 0xAB, 0xAB)); }

    private static boolean validNotification(byte[] b) {
        if (b.length == 6 && b[4] == (byte) 0xFD) return true;
        int i = 5;
        if (b.length < 8 || b[4] != 0) return false;
        for (int tag : new int[]{3, 7, 8, 9}) {
            if (i + 3 > b.length || b[i] != (byte) 0xAB || b[i + 1] != tag) return false;
            int n = b[i + 2] & 255;
            if (n == 0 || tag > 7 && n != 1) return false;
            i += 3 + n;
        }
        return i == b.length;
    }

    // ---- stored history, read only. Same requests the official app sends when it syncs.
    private static final byte[] COUNT = f(0x01, 0xC5, 0xAA, 0x04, 0x08), MINUTES = f(0x01, 0xC6, 0xAA, 0x01, 0x0A), SLEEP = f(0x01, 0xC6, 0xAA, 0x04, 0x08);
    private static final byte[] WORKOUTS = f(0x01, 0xE8, 0xAA, 0x01, 0x08), WORKOUT = f(0x01, 0xE8, 0xAA, 0x02, 0x02), BEATS = f(0x01, 0xE8, 0xAA, 0x03, 0x05);

    private static final byte[] STRESS = f(0x01, 0xE1, 0xAA, 0x02, 0x08); // today's stress, from midnight until now
    static byte[] askStress(long from, long to) { return join(STRESS, from, to, -1); }
    /** Never more than the one day the official app asks for. */
    private static boolean validStress(byte[] b) { return b.length == 13 && startsWith(b, STRESS) && History.u(b, 5, 4) > 1_700_000_000L && History.u(b, 5, 4) < History.u(b, 9, 4) && History.u(b, 9, 4) - History.u(b, 5, 4) <= 86400; }

    static final byte[] ASK_ALARMS = f(0x01, 0xC7, 0xAA, 0xAA); // the watch's own alarms (seen, rules in Alarms.java)
    private static final byte[] ALARMS = f(0x01, 0xC7, 0xAB, 0xAB);
    static byte[][] alarms(java.util.List<Alarms.Alarm> l) { return closed(Alarms.message(l)); }
    private static boolean validAlarms(byte[] b) { return startsWith(b, ALARMS) && (b.length == 6 && b[4] == (byte) 0xFD || b.length > 6 && b[4] == 0 && Alarms.valid(b)); }

    static byte[] countMinutes(long from, long to) { return join(COUNT, from, to, -1); }
    static byte[] askMinutes(long from, long to, int page) { return join(MINUTES, from, to, page); }
    static byte[] askSleep(long from, long to) { return join(SLEEP, from, to, -1); }

    // workouts recorded on the watch: which ones, then one's summary, then its readings page by page
    static byte[] askWorkouts(long from, long to) { return join(WORKOUTS, from, to, -1); }
    static byte[] askWorkout(int id) { return java.nio.ByteBuffer.allocate(7).put(WORKOUT).putShort((short) id).array(); }
    static byte[] askBeats(int id, int page) { return java.nio.ByteBuffer.allocate(10).put(BEATS).putShort((short) id).putShort((short) page).array(); }

    /** The watch says by itself that a workout just ended. */
    static boolean workoutEnded(byte[] b) { return b.length == 6 && startsWith(b, f(0x01, 0xE8, 0xAC, 0x01, 0xFD)); }

    // ---- a strength workout run from the phone, exactly as the official app does it: ask, start, one message a second, end.
    static final byte[] ASK_WORKOUT = f(0x01, 0xE5, 0xAA, 0xAA);
    static final int START = 1, PAUSED = 2, GOING = 3, FINISH = 4, IDLE = 7; // the phone only ever sends START and FINISH
    private static final byte[] WORKOUT_DO = f(0x01, 0xE5, 0xAB, 0xAB), TICK = f(0x01, 0xE8, 0xAB, 0x01);
    private static final String DO = "01e5abab00ab0201SSab030101ab040400000000ab05011cab060400000000ab070f010300000002030000000303000000ab080100ab0904TTTTTTTTab0a0100ab0b0100";
    private static final String SECOND = "01e8ab01000104TTTTTTTT020400000000030400000000040100050200000601000701000802000009020000"
            + "0a0200000b0200000c01000d01000e01000f01001002000011020000130100140200001501001602000017020000180200001901001a01001b01001c01001d01001e01001f0100200100210100220100000000";

    /** START or FINISH; both carry the time it started. Two frames, like a notification. */
    static byte[][] workout(int state, long start) { return closed(hex(DO.replace("SS", String.format("%02x", state)).replace("TTTTTTTT", String.format("%08x", start)))); }
    /** Tells the watch how long the workout has been going. It answers with the heart rate. */
    static byte[][] second(int seconds) { return closed(hex(SECOND.replace("TTTTTTTT", String.format("%08x", seconds)))); }
    static boolean isSecond(byte[] b) { return startsWith(b, TICK); }

    private static byte[][] closed(byte[] data) { int sum = 0; for (byte b : data) sum ^= b; return new byte[][]{data, f(data[0], data[1], data[2], data[3], 0xFD, sum & 255)}; }
    private static byte[] hex(String s) { byte[] b = new byte[s.length() / 2]; for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16); return b; }

    private static boolean validWorkout(byte[] b) {
        if (!startsWith(b, WORKOUT_DO) && !startsWith(b, TICK)) return false;
        if (b.length == 6) return b[4] == (byte) 0xFD;
        if (startsWith(b, TICK)) return b.length == SECOND.length() / 2 && History.u(b, 7, 4) < 6 * 3600 && Arrays.equals(b, second((int) History.u(b, 7, 4))[0]);
        if (b.length != DO.length() / 2 || b[8] != START && b[8] != FINISH) return false;
        long t = History.u(b, DO.indexOf('T') / 2, 4);
        return t > 1_700_000_000L && Arrays.equals(b, workout(b[8], t)[0]);
    }

    /** From the answer to ASK_WORKOUT: IDLE when the watch is not in a workout. -1 = not understood. */
    static int workoutState(byte[] d) {
        for (int i = 0; d != null && i + 3 < d.length && d[i] == (byte) 0xAB; i += 3 + (d[i + 2] & 255)) if (d[i + 1] == 2 && d[i + 2] == 1) return d[i + 3] & 255;
        return -1;
    }

    /** What the watch says by itself when a workout is paused, goes on or ends there; -1 = this is another message. */
    static int workoutNews(byte[] b) { return b.length > 8 && startsWith(b, f(0x01, 0xE5, 0xAC, 0xAC, 0x00, 0xAB, 0x02, 0x01)) ? b[8] & 255 : -1; }

    /** Heart rate the watch sends every second during a workout; 0 = none yet, -1 = this is another message. */
    static int liveHeart(byte[] b) { return b.length > 13 && startsWith(b, f(0x01, 0xE8, 0xAC, 0x02, 0x00, 0x01, 0x04)) && b[11] == 2 && b[12] == 1 ? b[13] & 255 : -1; }

    private static byte[] join(byte[] head, long from, long to, int page) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(head.length + (page < 0 ? 8 : 10)).put(head).putInt((int) from).putInt((int) to);
        if (page >= 0) b.putShort((short) page);
        return b.array();
    }

    private static boolean validHistory(byte[] b) {
        boolean shape = b.length == 13 && (startsWith(b, COUNT) || startsWith(b, SLEEP) || startsWith(b, WORKOUTS)) || b.length == 15 && startsWith(b, MINUTES);
        return shape && History.u(b, 5, 4) > 1_700_000_000L && History.u(b, 5, 4) < History.u(b, 9, 4);
    }

    static int pages(byte[] b) { return b.length >= 6 && startsWith(b, f(0x01, 0xC5, 0xAA, 0x04)) && (b[4] == 1 || b[4] == 2) && b.length == 5 + b[4] ? (int) History.u(b, 5, b[4]) : -1; }

    /** Answers that come in several packets: numbered pieces, then a closing packet with a checksum. */
    static boolean inPieces(byte[] command) { return startsWith(command, MINUTES) || startsWith(command, STRESS) || startsWith(command, ASK_ALARMS) || startsWith(command, ASK_WORKOUT) || numberSize(command) == 2; }
    private static int numberSize(byte[] command) { return startsWith(command, SLEEP) || startsWith(command, WORKOUTS) || startsWith(command, WORKOUT) || startsWith(command, BEATS) ? 2 : 1; }
    static boolean lastPiece(byte[] command, byte[] b) { return numberSize(command) == 2 ? b.length == 7 && b[4] == (byte) 0xFD && b[5] == (byte) 0xFD : b.length == 6 && b[4] == (byte) 0xFD; }

    /** The pieces joined, or null if one is missing, out of order or damaged. */
    static byte[] whole(byte[] command, java.util.List<byte[]> pieces, byte[] last) {
        int n = numberSize(command), sum = 0, i = 0;
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        for (byte[] p : pieces) {
            if (p.length < 4 + n || History.u(p, 4, n) != i++) return null;
            for (byte x : p) sum ^= x;
            o.write(p, 4 + n, p.length - 4 - n);
        }
        return (byte) sum == last[last.length - 1] ? o.toByteArray() : null;
    }

    // ---- the user's own watch face and its always-on twin, sent exactly as the official app sends one
    static final int FACE = 17999001, FACE_AOD = 11599001, OLD_FACE = 17939001, OLD_AOD = 11501001; // ours, and the two that were on the watch before
    static final byte[] FACE_BEGIN = f(0x01, 0xE3, 0xAB, 0x03, 0x01, 0x01), FACE_END = f(0x01, 0xE3, 0xAB, 0x04, 0x01, 0x01);
    private static final byte[] FACE_DO = f(0x01, 0xE3, 0xAB, 0x05, 0x0A), FACE_DATA = f(0x01, 0xE4, 0xAB, 0x01);
    static final int BLOCK = 4096; // the watch says "go on" after every so many bytes

    private static byte[] face(int id, int what) { return java.nio.ByteBuffer.allocate(15).put(FACE_DO).putInt(id).put("1.0.0".getBytes(StandardCharsets.US_ASCII)).put((byte) what).array(); }
    /** Shows this face. The watch answers 0 when it has it, 1 when it wants the file. */
    static byte[] showFace(int id) { return face(id, 1); }
    /** Takes one of our own two faces off the watch, to make place for a newer one. */
    static byte[] removeFace(int id) { return face(id, 2); }
    private static boolean validFace(byte[] b) {
        for (int id : new int[]{FACE, FACE_AOD, OLD_FACE, OLD_AOD}) if (Arrays.equals(b, showFace(id))) return true;
        return Arrays.equals(b, removeFace(FACE)) || Arrays.equals(b, removeFace(FACE_AOD));
    }
    /** The watch's answer to showFace or removeFace, or -1 if this is something else. */
    static int faceAnswer(byte[] command, byte[] b) { return b.length == 15 && command.length == 15 && Arrays.equals(Arrays.copyOf(b, 14), Arrays.copyOf(command, 14)) ? b[14] & 255 : -1; }
    /** While a file goes over: 2 ready, 7 go on, 1 finished, anything else is a problem. -1 = another message. */
    static int faceNote(byte[] b) { return b.length == 6 && startsWith(b, f(0x01, 0xE3, 0xAC, 0x02, 0x01)) ? b[5] & 255 : -1; }

    /** A piece got lost on the way: the watch asks again and again for everything from this one on. -1 = another message. */
    static int faceLost(byte[] b) { return b.length == 8 && startsWith(b, f(0x01, 0xE3, 0xAC, 0x02, 0x01, 0x06)) ? (int) History.u(b, 6, 2) : -1; }

    /** Only a whole, undamaged file with one of our own two numbers may go to the watch. */
    static boolean isOurFace(byte[] file) {
        if (file == null || file.length < 48 || file.length > 679936) return false;
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(file).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        java.util.zip.CRC32 c = new java.util.zip.CRC32(); c.update(file, 24, file.length - 24);
        int id = b.getInt(0);
        return (id == FACE && file[22] == -1 || id == FACE_AOD && file[22] == 1) && b.getInt(4) == file.length - 24 && b.getInt(8) == (int) c.getValue() && b.getShort(12) == 466 && b.getShort(14) == 466;
    }
    static int facePieces(byte[] file, int maxPacket) { return (file.length + maxPacket - 7) / (maxPacket - 6); }
    static byte[] facePiece(byte[] file, int i, int maxPacket) {
        int from = i * (maxPacket - 6), n = Math.min(maxPacket - 6, file.length - from);
        return java.nio.ByteBuffer.allocate(6 + n).put(FACE_DATA).putShort((short) i).put(file, from, n).array();
    }

    // ---- the two places on our face that the phone fills: they are the watch's weather picture and temperature
    private static final byte[] WEATHER = f(0x01, 0xE0, 0xAB, 0xAB);
    private static final String SKY = "01e0abab00ab020100ab04020000ab0510004d0079002000570061007400630068ab0602NNNNab0702NNNNab0802NNNNab0901PPab0a0100ab0b04TTTTTTTTab0c020000ab0f020000";
    /** The face's pictures (face/make.py): gym word, 7 further for "over", 14 further when the number counts hundreds, 28 further when the amount isn't known. -1: no picture for that. */
    static int facePicture(boolean done, String key, Integer left) {
        int day = done ? 6 : key == null ? 5 : key.equals("shabs") ? 3 : java.util.List.of("push", "pull", "legs", "shupper", "lower").indexOf(key);
        if (day < 0 || left == null && done) return -1;
        return day + (left == null ? 28 : (left < 0 ? 7 : 0) + (tens(left) > 99 ? 14 : 0));
    }
    /** Rupees in tens, at least 1. Never nicer than it is: "over" is rounded up, "left" down. */
    private static int tens(int left) { return Math.max(1, left < 0 ? (int) ((9L - left) / 10) : left / 10); }
    /** The watch keeps this in one signed byte and shows two digits: tens, or hundreds from 1,000 on. One digit goes out with a minus, whose place is plain black. */
    static int faceNumber(Integer left) {
        if (left == null) return 10;
        int n = tens(left);
        if (n > 99) n = Math.min(99, left < 0 ? (n + 9) / 10 : n / 10);
        return n < 10 ? -n : n;
    }
    /** picture: which of the face's 34 pictures; number: what stands where the temperature would be. Two frames, like a notification. */
    static byte[][] faceData(int picture, int number, long time) { return closed(hex(SKY.replace("NNNN", String.format("%04x", number & 0xFFFF)).replace("PP", String.format("%02x", picture)).replace("TTTTTTTT", String.format("%08x", time)))); }
    private static boolean validFaceData(byte[] b) {
        if (!startsWith(b, WEATHER)) return false;
        if (b.length == 6) return b[4] == (byte) 0xFD;
        int n = SKY.indexOf("NNNN") / 2, p = SKY.indexOf("PP") / 2, t = SKY.indexOf('T') / 2;
        if (b.length != SKY.length() / 2) return false;
        long number = (short) History.u(b, n, 2), picture = b[p] & 255, time = History.u(b, t, 4);
        return number > -10 && number < 100 && picture < 34 && time > 1_700_000_000L && Arrays.equals(b, faceData((int) picture, (int) number, time)[0]);
    }
    /** The watch confirms weather. When we didn't send any, the official app just did. */
    static boolean gotWeather(byte[] b) { return b.length == 6 && startsWith(b, WEATHER) && b[4] == (byte) 0xFD; }

    static boolean isAllowed(byte[] b) {
        if (validFace(b) || validFaceData(b) || validClock(b)) return true;
        if (Arrays.equals(b, ASK_ALARMS) || validAlarms(b)) return true;
        if (validStress(b) || validHistory(b) || b.length == 7 && startsWith(b, WORKOUT) || b.length == 10 && startsWith(b, BEATS) && b[9] == 0) return true;
        if (isNotification(b)) return validNotification(b);
        if (validWorkout(b)) return true;
        if (isCall(b)) return validCall(b);
        for (byte[] a : new byte[][]{ASK_BATTERY, ASK_RAISE, ASK_TIMEOUT, ASK_DND, ASK_WORKOUT, FIND_WATCH, CALL_PICKED_UP, NO_QUICK_MESSAGES, callReminder(true), callReminder(false), setRaise(true), setRaise(false)})
            if (Arrays.equals(a, b)) return true;
        for (int t : TIMEOUTS) if (Arrays.equals(setTimeout(t), b)) return true;
        return b.length == 13 && startsWith(b, f(0x01, 0xEA, 0xAB, 0x01, 0x08)) && validDnd(b);
    }

    /** Every reply repeats the first four bytes of its command. */
    static boolean isReplyTo(byte[] command, byte[] b) { return startsWith(b, Arrays.copyOf(command, isNotification(command) || isCall(command) || startsWith(command, WORKOUT_DO) || startsWith(command, TICK) || startsWith(command, WEATHER) || startsWith(command, ALARMS) ? 5 : 4)); }

    /** Battery percent, or -1 if this is not a valid battery reply: header, length, then (tag, length, value)... tag 1 = percent. */
    static int battery(byte[] b) {
        if (!startsWith(b, ASK_BATTERY) || b.length < 5) return -1;
        int end = 5 + (b[4] & 255);
        if (end > b.length) return -1;
        for (int i = 5; i + 2 <= end; i += 2 + (b[i + 1] & 255))
            if (b[i] == 1 && b[i + 1] == 1 && i + 2 < end) return b[i + 2] >= 0 && b[i + 2] <= 100 ? b[i + 2] : -1;
        return -1;
    }

    /** 1 on, 0 off, -1 not a raise-to-wake reply. */
    static int raise(byte[] b) { int v = single(b, ASK_RAISE); return v == 0 || v == 1 ? v : -1; }

    /** Seconds, or -1 if this is not a screen timeout reply. */
    static int timeout(byte[] b) { int v = single(b, ASK_TIMEOUT); return v > 0 ? v : -1; }

    /** One of the DND_ modes, or -1 if this is not a valid Do Not Disturb reply. */
    static int dndMode(byte[] b) {
        if (b == null || b.length != 13 || !startsWith(b, ASK_DND) || b[4] != 8 || !validDnd(b)) return -1;
        return b[5] == 1 ? DND_ALL_DAY : b[6] == 1 ? DND_SCHEDULE : DND_OFF;
    }

    // [5] all day, [6] scheduled, [7][8] from, [9][10] to, [11][12] two more switches (0 on this watch)
    private static boolean validDnd(byte[] b) {
        return bit(b[5]) && bit(b[6]) && b[5] + b[6] < 2 && time(b[7], b[8]) && time(b[9], b[10]) && bit(b[11]) && bit(b[12]);
    }

    private static boolean bit(byte v) { return v == 0 || v == 1; }

    private static boolean time(byte h, byte m) { return h >= 0 && h < 24 && m >= 0 && m < 60; }

    private static int single(byte[] b, byte[] ask) { return b.length == 6 && b[4] == 1 && startsWith(b, ask) ? b[5] & 255 : -1; }

    private static boolean startsWith(byte[] b, byte[] p) { return b.length >= p.length && Arrays.equals(Arrays.copyOf(b, p.length), p); }

    private static byte[] f(int... v) { byte[] b = new byte[v.length]; for (int i = 0; i < v.length; i++) b[i] = (byte) v[i]; return b; }
}
