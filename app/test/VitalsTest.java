package app.mywatch;

import java.nio.file.*;
import java.util.*;

/** Reads a made-up day of stress, and any recordings given as files. Prints counts only. */
public class VitalsTest {
    static void check(boolean ok, String what) { ProtocolTest.check(ok, what); }

    public static void main(String[] a) throws Exception {
        long from = 0x6b3007a8L, to = 0x6b30ab9dL; String seen = "01 e1 aa 02 08 6b 30 07 a8 6b 30 ab 9d";
        ProtocolTest.sends(Protocol.askStress(from, to), seen);
        for (String no : new String[]{seen + " 00", "01 e1 ab 02 08 6b 30 07 a8 6b 30 ab 9d", "01 e1 aa 01 08 6b 30 07 a8 6b 30 ab 9d", "01 e1 aa 03 08 6b 30 07 a8 6b 30 ab 9d", "01 e1 aa 02 08 6b 30 ab 9d 6b 30 07 a8", "01 e1 aa 02 08 6b 2e 07 a8 6b 30 ab 9d", "01 e1 aa 02"})
            check(!Protocol.isAllowed(ProtocolTest.h(no)), "must block " + no);

        byte[] d = new byte[8 + 144]; d[0] = 5; d[1] = (byte) 0xA0; System.arraycopy(ProtocolTest.h("6b 30 07 a8 00 0a"), 0, d, 2, 6); d[8] = 40; d[10] = 60;
        List<Vitals.Reading> l = Vitals.stress(d, from, to);
        check(l.size() == 2 && l.get(0).time == from && l.get(1).time == from + 1200 && l.get(1).value == 60, "every ten minutes");
        check(Vitals.stress(Arrays.copyOf(d, 151), from, to) == null && Vitals.stress(d, from + 3 * 86400, to + 3 * 86400) == null && Vitals.stress(new byte[0], from, to).isEmpty(), "cut short, wrong day, empty");
        d[9] = 101; check(Vitals.stress(d, from, to) == null, "over 100");

        // sums: too few readings, too few days, then lower, within and higher
        List<Vitals.Reading> all = new ArrayList<>(); List<long[]> days = new ArrayList<>(); long day = 86400, base = 1_800_000_000L;
        for (int i = 1; i <= 6; i++) { days.add(new long[]{base - i * day, base - i * day + 7200}); for (int k = 0; k < 12; k++) all.add(new Vitals.Reading(base - i * day + k * 600, 48 + i % 3)); }
        for (int k = 0; k < 11; k++) all.add(new Vitals.Reading(base + k * 600, 60));
        Vitals.Sum s = Vitals.sum(all, base, base + 7200, days, 1800);
        check(s.average == -1 && s.count == 11 && Vitals.words(s).startsWith("Only 11 readings"), "too few readings");
        all.add(new Vitals.Reading(base + 6600, 60));
        s = Vitals.sum(all, base, base + 7200, days.subList(0, 4), 1800);
        check(s.average == 60 && s.usualLow == -1 && s.line.equals(List.of(60, 60, 60, 60)) && Vitals.words(s).startsWith("Too few days"), "too few days");
        s = Vitals.sum(all, base, base + 7200, days, 1800); check(Vitals.words(s).equals("Higher than your usual 47 to 51."), "higher: " + Vitals.words(s));
        s = Vitals.sum(all, base - day, base - day + 7200, days, 1800); check(Vitals.words(s).startsWith("Within"), "within");
        check(Vitals.sum(all, base + day, base + 2 * day, days, 1800).count == 0, "nothing");

        int answers = 0, most = 0, pushes = 0; Map<Long, Integer> got = new HashMap<>(), said = new HashMap<>();
        for (String file : a) {
            if (!Files.exists(Path.of(file))) continue;
            byte[] ask = null; List<byte[]> pieces = new ArrayList<>();
            for (String line : Files.readAllLines(Path.of(file))) {
                int i = line.indexOf(") 01 c6 ac 02 05 ");
                if (i > 0) { byte[] b = ProtocolTest.h(line.substring(i + 2)); said.put(History.u(b, 5, 4) / 600 * 600, b[9] & 255); continue; }
                i = line.indexOf(") 01 e1 aa 02");
                if (i < 0) continue;
                byte[] b = ProtocolTest.h(line.substring(i + 2));
                if (line.contains("phone->watch")) { ask = b; pieces.clear(); check(Protocol.isAllowed(b) && Protocol.inPieces(b), "allowed"); continue; }
                if (ask == null) continue;
                if (!Protocol.lastPiece(ask, b)) { pieces.add(b); continue; }
                byte[] whole = Protocol.whole(ask, pieces, b); check(whole != null, "checksum");
                List<Vitals.Reading> r = Vitals.stress(whole, History.u(ask, 5, 4), History.u(ask, 9, 4)); check(r != null && r.size() > 20, "stress");
                for (Vitals.Reading x : r) { check((x.time - History.u(ask, 5, 4)) % 600 == 0, "every ten minutes"); got.put(x.time, x.value); }
                answers++; most = Math.max(most, r.size()); ask = null;
            }
        }
        // the watch also says each new value by itself; where both exist they must be the same number
        for (long t : said.keySet()) if (got.containsKey(t)) { check(got.get(t).equals(said.get(t)), "same value both ways"); pushes++; }
        System.out.println("vitals tests passed: " + answers + " stress answers, up to " + most + " readings, " + pushes + " matched what the watch said by itself");
    }
}
