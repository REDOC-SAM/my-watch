package app.mywatch;

import java.util.*;
import java.util.regex.*;

/**
 * The watch shows title and body joined as "title:body" in small text, about 22 characters a line and two lines before opening it.
 * So a title reads well with a colon after it, and a body that starts with a line break puts the important part on its own line.
 *
 * Turns a phone notification into the few words that matter on a small screen. Plain text rules, runs only on the phone. */
final class Smart {
    static final class Digest {
        final String title, body;
        Digest(String t, String b) { title = t; body = b; }
        @Override public String toString() { return "[" + title + "] [" + body + "]"; }
    }

    static final String INSTAGRAM = "com.instagram.android";
    static final String SMS = "com.google.android.apps.messaging";
    private static final int CI = Pattern.CASE_INSENSITIVE;

    /** person = who wrote it when known (chats), group = chat has several people. Returns null for notifications with nothing to say. */
    static Digest digest(String pkg, String app, String title, String text, String person, boolean group) {
        Digest d = shorten(pkg, app, title, text, person, group);
        if (d == null) return null;
        String t = drawable(d.title).replace("<3", "").trim(), b = d.body.startsWith("\n") ? d.body : " " + drawable(d.body);
        return new Digest(t.isEmpty() ? app : t, b);
    }

    private static Digest shorten(String pkg, String app, String title, String text, String person, boolean group) {
        title = clean(title); text = clean(text); person = clean(person);
        if (text.isEmpty() && title.isEmpty()) return null;
        if (NOISE.matcher(text).find() || NOISE.matcher(title).matches()) return null;
        boolean sms = SMS.equals(pkg), insta = INSTAGRAM.equals(pkg);
        if (insta) title = title.replaceFirst("^[\\w.]{2,30}: (?=.)", ""); // Instagram writes "your_account: Sender"
        String from = brand(title.isEmpty() ? app : title);
        String code = otp(text, !sms && !person.isEmpty());
        if (code != null) {
            String amount = amount(text, null);
            return new Digest(cut(from, 16) + " OTP", "\n" + spaced(code) + (amount == null ? "" : "\nfor " + amount));
        }
        if (sms || person.isEmpty()) {
            Digest m = money(text, from);
            if (m != null) return m;
        }
        text = LINK.matcher(text).replaceAll("[link]");
        text = kind(text);
        if (group && !person.isEmpty() && !person.equals(title)) return new Digest(first(person) + " (" + cut(from, 14) + ")", " " + strip(text, person));
        Matcher ig = INSTA.matcher(text);
        if (insta && ig.matches()) return new Digest(ig.group(1), " " + kind(ig.group(2)));
        Matcher act = ACTIVITY.matcher(text);
        if (insta && person.isEmpty() && act.matches()) return new Digest(act.group(1), " " + act.group(2));
        return new Digest(person.isEmpty() ? from : shortName(from), " " + strip(text, title));
    }

    /** Who is calling. A name that says nothing counts as unknown. */
    static Digest call(String who) { who = drawable(clean(who)).replace("<3", "").trim(); return new Digest(who.isEmpty() || who.equalsIgnoreCase("incoming call") ? "Unknown number" : cut(who, 20), "\nis calling"); }

    // ---- WhatsApp calls. Its notification changes with every step: calling and ringing (you call someone), incoming, connecting, ongoing.

    static final Digest NOT_RINGING = new Digest("", "");
    private static final Pattern WA_IN = Pattern.compile("^incoming\\b.{0,20}?\\bcall\\b(?: from)?[:\\s]*", CI), WA_STEP = Pattern.compile("^(calling|ringing|connecting|reconnecting|dialing|dialling|on hold|call in progress|(ongoing|outgoing)\\b.*\\bcall)\\b", CI);

    /** Null: not about a call going on (also a missed one). NOT_RINGING: a call, but not one coming in. Otherwise who is calling, and what to show below. type: Android's own, 1 = incoming, 2 = ongoing. */
    static Digest whatsappCall(String title, String text, int type, boolean call) {
        title = clean(title).trim(); text = clean(text).trim();
        if ((title + " " + text).toLowerCase(Locale.ROOT).contains("missed")) return null;
        boolean step = WA_STEP.matcher(text).find() || WA_STEP.matcher(title).find();
        Matcher a = WA_IN.matcher(text), b = WA_IN.matcher(title); boolean inText = a.find(), inTitle = b.find();
        if (!step && type != 2 && (inText || inTitle || type == 1)) {
            String who = inTitle ? title.substring(b.end()) : title;
            if (inTitle && who.isEmpty()) who = inText ? text.substring(a.end()) : text;
            String all = (title + " " + text).toLowerCase(Locale.ROOT);
            return new Digest(who.trim(), all.contains("video") ? "WhatsApp video call" : all.contains("voice") ? "WhatsApp voice call" : "WhatsApp call");
        }
        return step || call || type != 0 ? NOT_RINGING : null;
    }

    // ---- emoji: this watch shows them as blanks

    private static final String[][] EMOJI = {{"laughing", "\ud83d\ude02\ud83e\udd23\ud83d\ude06\ud83d\ude05\ud83d\ude39"}, {"smile", "\ud83d\ude42\ud83d\ude0a\ud83d\ude00\ud83d\ude03\ud83d\ude04\ud83d\ude01\u263a"}, {"<3", "\u2764\u2665\ud83e\udde1\ud83d\udc9b\ud83d\udc9a\ud83d\udc99\ud83d\udc9c\ud83d\udda4\ud83d\udc95\ud83d\udc96"},
            {"love", "\ud83d\ude0d\ud83e\udd70\ud83d\ude18"}, {"crying", "\ud83d\ude2d\ud83d\ude22"}, {"thumbs up", "\ud83d\udc4d"}, {"thumbs down", "\ud83d\udc4e"}, {"thanks", "\ud83d\ude4f"}, {"fire", "\ud83d\udd25"}, {"party", "\ud83c\udf89\ud83e\udd73"},
            {"100", "\ud83d\udcaf"}, {"clapping", "\ud83d\udc4f"}, {"angry", "\ud83d\ude21\ud83d\ude20"}, {"skull", "\ud83d\udc80"}, {"eyes", "\ud83d\udc40"}, {"ok", "\ud83d\udc4c"}, {"strong", "\ud83d\udcaa"}, {"cool", "\ud83d\ude0e"}, {"thinking", "\ud83e\udd14"}};

    private static boolean isEmoji(int c) { return c >= 0x1F000 || c >= 0x2600 && c <= 0x27BF || c >= 0x2B00 && c <= 0x2BFF || c >= 0x2190 && c <= 0x23FF || c >= 0x25A0 && c <= 0x25FF || c == 0xFE0F || c == 0x20E3; }

    /** Drops emoji from text; if there was nothing else, says what they were: "[laughing]". */
    private static String drawable(String s) {
        StringBuilder text = new StringBuilder();
        Set<String> names = new LinkedHashSet<>();
        boolean any = false;
        for (int i = 0, c; i < s.length(); i += Character.charCount(c)) {
            c = s.codePointAt(i);
            if (!isEmoji(c)) { text.appendCodePoint(c); continue; }
            any = true;
            if (EMOJI[2][1].indexOf(c) >= 0) { if (!text.toString().endsWith("<3 ")) text.append(text.length() == 0 || text.toString().endsWith(" ") ? "<3 " : " <3 "); continue; }
            for (String[] e : EMOJI) if (e[1].indexOf(c) >= 0) names.add(e[0]);
        }
        String t = text.toString().replaceAll(" +", " ").trim();
        return !t.isEmpty() || !any ? t : names.isEmpty() ? "[emoji]" : "[" + String.join(", ", names) + "]";
    }

    // ---- OTP

    private static final Pattern STRONG = Pattern.compile("\\b(otp|one[- ]?time[- ]?(password|passcode|pin|code)|passcode|(verification|security|log-?in|sign-?in|authentication|authorization|auth|access|confirmation|2fa)[- ](code|pin)|verify)\\b", CI);
    private static final Pattern WEAK = Pattern.compile("(?<!promo |coupon |discount |offer |pin |zip |qr |referral |invite |area |dress |use )\\bcode\\b(?! (of conduct|review))", CI);
    private static final Pattern CODE = Pattern.compile("(?<![\\w.,/*+-])(G-\\d{4,8}|\\d{3}[- ]\\d{3}|\\d{4,8}|(?=[A-Z]*\\d)(?=\\d*[A-Z])[A-Z0-9]{5,8})(?![\\w/*-]|[.,:]\\d| \\d)");
    private static final Pattern NOT_BEFORE = Pattern.compile("(rs\\.?|inr|\u20b9|\\$|a/c|ac|acct|account|card|ending|ending (with|in)|x+|order|ref|txn|transaction|id|call|toll.?free|helpline|flight|train|pnr|sms|to|jan|feb|mar|apr|may|june?|july?|aug|sept?|oct|nov|dec)[a-z]*\\.?\\s*(no\\.?|number|id)?\\s*[:#.]?\\s*$", CI);
    private static final Pattern NOT_AFTER = Pattern.compile("^\\s*(min(ute)?s?|h(ou)?rs?|sec(ond)?s?|days?|/-|rs\\b|points|off\\b|%)", CI);

    /** The code in the text, or null. Chats from people need a clear word like "OTP", so "the code is in repo 1234" isn't mistaken for one. */
    static String otp(String text, boolean chat) {
        List<Integer> keys = new ArrayList<>();
        for (Matcher m = STRONG.matcher(text); m.find(); ) keys.add((m.start() + m.end()) / 2);
        if (!chat) for (Matcher m = WEAK.matcher(text); m.find(); ) keys.add((m.start() + m.end()) / 2);
        String best = null; int bestScore = 90;
        for (Matcher m = CODE.matcher(text); m.find(); ) {
            String before = text.substring(Math.max(0, m.start() - 28), m.start());
            if (NOT_BEFORE.matcher(before).find() && !before.matches("(?i).*\\b(otp|code|pin|password)\\b.{0,12}$")) continue;
            if (NOT_AFTER.matcher(text.substring(m.end())).find()) continue;
            for (int k : keys) {
                int score = Math.abs((m.start() + m.end()) / 2 - k);
                if (before.matches("(?i).*(\\bis|:|-)\\s*$") || text.substring(m.end()).matches("(?i)^\\s+is\\b.*")) score -= 30;
                if (score < bestScore) { bestScore = score; best = m.group(1); }
            }
        }
        return best;
    }

    /** 739204 -> "739 204": easier to read and remember. */
    private static String spaced(String c) {
        return c.matches("\\d{6}") ? c.substring(0, 3) + " " + c.substring(3) : c.matches("\\d{8}") ? c.substring(0, 4) + " " + c.substring(4) : c;
    }

    // ---- money

    private static final Pattern AMOUNT = Pattern.compile("(?:\\brs\\.?|\\binr|\u20b9)\\s*([\\d,]*\\d(?:\\.\\d{1,2})?)", CI);
    private static final Pattern MOVED = Pattern.compile("\\b(debited|credited|spent|paid|received|withdrawn|sent)\\b", CI);
    private static final Pattern NOT_MOVED = Pattern.compile("\\b(will be|due|request(ed|ing)?|loan|offer|eligible|pre-?approved|win|cashback up|failed|declined|get)\\b", CI);
    private static final Pattern PLACE = Pattern.compile("(?:\\b(at|to|towards|from|by)|;)\\s+(?!your|a/c|ac |acct|avoid|block|report|upi|hdfc|icici|sbi|axis|kotak|the |rs|inr)([A-Za-z][\\w&.*'@-]*(?: (?!on |via |upi|ref|avl|bal|has |credited|debited|not |from |to )[A-Z][\\w&*'-]*){0,2})", CI);

    private static Digest money(String text, String from) {
        Matcher v = MOVED.matcher(text);
        if (!v.find() || NOT_MOVED.matcher(text).find()) return null;
        String amount = amount(text, v);
        if (amount == null) return null;
        String verb = v.group(1).toLowerCase(Locale.ROOT), place = null;
        boolean in = verb.equals("credited") || verb.equals("received");
        for (Matcher p = PLACE.matcher(text); p.find() && place == null; ) {
            String w = p.group(1) == null ? "" : p.group(1).toLowerCase(Locale.ROOT);
            boolean source = w.equals("from") || w.equals("by");
            if (in == source || w.isEmpty() && !in) place = (in ? "from " : w.equals("at") ? "at " : "to ") + p.group(2).replaceAll("[.\\s]+$", "");
        }
        return new Digest(amount + " " + verb, "\n" + (place == null ? from : place + ", " + from));
    }

    /** The amount closest to the verb, never the balance or limit. */
    private static String amount(String text, Matcher verb) {
        String best = null; int d = Integer.MAX_VALUE;
        for (Matcher m = AMOUNT.matcher(text); m.find(); ) {
            if (text.substring(Math.max(0, m.start() - 22), m.start()).matches("(?i).*\\b(bal|balance|limit|lmt)\\b.*")) continue;
            int far = verb == null ? m.start() : Math.abs(m.start() - verb.start());
            if (far < d) { d = far; best = "\u20b9" + m.group(1).replaceAll("\\.00?$", ""); }
        }
        return best;
    }

    // ---- everything else

    private static final Pattern NOISE = Pattern.compile("^(\\d+ (new |unread )?messages?( from \\d+ (chats|conversations))?|checking for new messages.*|.*web is currently active.*|backup in progress.*|.*is displaying over other apps.*|.*running in the background.*)$", CI);
    private static final Pattern LINK = Pattern.compile("\\bhttps?://\\S+|\\bwww\\.\\S+", CI);
    private static final Pattern INSTA = Pattern.compile("^([\\w.]{2,30}): (.+)$");
    private static final Pattern ACTIVITY = Pattern.compile("^([\\w.]{2,30}) ((?:liked|commented|started|mentioned|tagged|replied|reacted|requested|accepted|shared|posted|added)\\b.*)$");
    private static final Pattern SENT = Pattern.compile("^(?:sent|shared)(?: you)? (?:an?|(\\d+)) (posts?|reels?|story|stories|photos?|videos?|voice messages?|links?|profile|gifs?|stickers?|attachments?|location|note)\\b(?: (?:by|from) .{1,40}?)?(?: (?:to|with) you)?\\.?$", CI);
    private static final Pattern REACTED = Pattern.compile("^reacted (\\S{1,8}) to your (message|story|note|photo|video|reel|post)\\.?$", CI);
    private static final Pattern DLT = Pattern.compile("^[A-Z]{2}-([A-Z0-9]{3,9})(-[A-Z])?$");
    private static final Map<String, String> BANKS = new LinkedHashMap<>();
    static {
        String[] b = {"HDFC", "HDFC Bank", "ICICI", "ICICI Bank", "SBI", "SBI", "AXIS", "Axis Bank", "KOTAK", "Kotak", "PNB", "PNB", "IDFC", "IDFC Bank", "YESB", "Yes Bank", "INDUS", "IndusInd", "PAYTM", "Paytm", "AMAZON", "Amazon", "FLPKRT", "Flipkart", "SWIGGY", "Swiggy", "ZOMATO", "Zomato"};
        for (int i = 0; i < b.length; i += 2) BANKS.put(b[i], b[i + 1]);
    }

    /** "VM-HDFCBK-S" -> "HDFC Bank". Other names stay as they are. */
    static String brand(String sender) {
        Matcher m = DLT.matcher(sender);
        if (!m.matches()) return sender;
        for (Map.Entry<String, String> e : BANKS.entrySet()) if (m.group(1).contains(e.getKey())) return e.getValue();
        return m.group(1);
    }

    /** "Sent a post to you" -> "[Post]". Anything the person really wrote stays as it is. */
    private static String kind(String t) {
        Matcher m = SENT.matcher(t);
        if (m.matches()) {
            String w = m.group(2).toLowerCase(Locale.ROOT);
            if (m.group(1) != null) return "[" + m.group(1) + " " + w + "]";
            return "[" + (w.equals("gif") ? "GIF" : w.startsWith("voice") ? "Voice" : Character.toUpperCase(w.charAt(0)) + w.substring(1)) + "]";
        }
        m = REACTED.matcher(t);
        if (!m.matches()) return t;
        String e = drawable(m.group(1));
        return "[" + (e.startsWith("[") ? e.substring(1, e.length() - 1) : e) + " on your " + m.group(2) + "]";
    }

    /** Full name if it's short enough to leave room for the message, otherwise the first name. */
    private static String shortName(String n) { return n.length() <= 14 || n.matches("[+\\d ]+") ? n : first(n); }

    private static String first(String name) { int i = name.indexOf(' '); return i > 1 ? name.substring(0, i) : name; }

    private static String strip(String text, String name) { return !name.isEmpty() && text.startsWith(name + ": ") ? text.substring(name.length() + 2) : text; }

    private static String clean(String s) { return s == null ? "" : s.replaceAll("[\\u200b-\\u200f\\u202a-\\u202e\\u2060-\\u2069\\ufeff]", "").replaceAll("[\\s\\u00a0\\u202f]+", " ").trim(); }

    /** Cuts to n characters without splitting an emoji. */
    static String cut(String s, int n) {
        if (s.length() <= n) return s;
        int e = Math.max(0, n - 1);
        if (e > 0 && Character.isHighSurrogate(s.charAt(e - 1))) e--;
        return s.substring(0, e).replaceAll("\\s+$", "") + "\u2026";
    }
}
