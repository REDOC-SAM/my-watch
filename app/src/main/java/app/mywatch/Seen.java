package app.mywatch;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/**
 * Remembers which messages already went to the watch, also after a restart. Apps send old notifications out again whenever anything changes
 * (WhatsApp does it for every open chat), and an old message must not come back over a new one. Keeps only short fingerprints, never names or text.
 */
final class Seen {
    private static final int MANY = 400;
    private final LinkedHashMap<Long, Long> at = new LinkedHashMap<>(); // fingerprint -> when it was shown

    Seen(String saved) {
        for (String s : (saved == null ? "" : saved).split(",")) { String[] p = s.split(":"); try { if (p.length == 2) at.put(Long.parseUnsignedLong(p[0], 36), Long.parseLong(p[1], 36)); } catch (NumberFormatException e) { /* a damaged entry: at worst one message shows twice */ } }
    }
    String save() { StringJoiner j = new StringJoiner(","); at.forEach((k, v) -> j.add(Long.toUnsignedString(k, 36) + ":" + Long.toString(v, 36))); return j.toString(); }

    /** A chat message with its own time: true only the first time ever. */
    boolean message(String app, String person, String text, long time, long now) { return first(app + "|" + person + "|" + text + "|" + time, now); }

    /** Any other notification: when = the time it carries. The same words again within a minute are a repeat too, whatever time they carry. */
    boolean other(String app, String title, String text, long when, long now) {
        String words = app + "|" + title + "|" + text; Long before = at.get(print(words));
        boolean soon = before != null && now - before < 60_000, fresh = first(words + "|" + when, now);
        if (soon || !fresh) return false;
        put(print(words), now);
        return true;
    }

    private boolean first(String s, long now) { long k = print(s); if (at.containsKey(k)) return false; put(k, now); return true; }
    private void put(long k, long now) { at.remove(k); at.put(k, now); while (at.size() > MANY) at.remove(at.keySet().iterator().next()); }
    private static long print(String s) {
        try { return java.nio.ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))).getLong(); } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
