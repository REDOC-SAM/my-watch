package app.mywatch;

/** The mistake this was made for: a message came back hours later, because the app had restarted in between and WhatsApp sent the old chat out again. */
public class SeenTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    public static void main(String[] a) {
        long t = 1_800_000_000_000L, min = 60_000; String w = "com.whatsapp";
        Seen s = new Seen(null);
        check(s.message(w, "A", "\u2764", t, t + 500), "new message shows");
        check(!s.message(w, "A", "\u2764", t, t + 3000), "sent out again: no");
        s = new Seen(s.save()); // restarted
        check(!s.message(w, "A", "\u2764", t, t + 146 * min), "sent out again after a restart: no");
        check(s.message(w, "B", "hello", t + 146 * min, t + 146 * min), "someone else's new message shows");
        check(s.message(w, "A", "\u2764", t + 150 * min, t + 150 * min), "the same heart sent again by the person shows");
        check(s.message(w, "A", "late", t + 10 * min, t + 160 * min), "a message that arrives late still shows");
        check(s.message(w, "A", "one", t + 170 * min, t + 170 * min) && s.message(w, "A", "two", t + 170 * min, t + 170 * min), "two in the same second both show");
        check(s.other("mail", "X", "hi", t, t) && !s.other("mail", "X", "hi", t, t + 90 * min), "old mail sent out again: no");
        check(!s.other("mail", "X", "hi", t + 5000, t + 5000) , "same words within a minute: no");
        check(s.other("mail", "X", "hi", t + 30 * min, t + 30 * min), "same words later, with a new time: yes");
        for (int i = 0; i < 1000; i++) s.message(w, "C", "m" + i, t + i, t);
        check(s.save().split(",").length == 400 && s.save().length() < 12000, "keeps the latest 400");
        check(!s.save().contains("m9") || !s.save().contains("|"), "no text kept"); check(new Seen("x:,::,!!:3,").save().isEmpty(), "damaged memory");
        System.out.println("seen tests passed");
    }
}
