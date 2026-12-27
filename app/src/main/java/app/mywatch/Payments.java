package app.mywatch;

import java.time.*;
import java.util.*;
import java.util.regex.*;

/** Reads a payment out of a bank text. Keeps only amount, payee, date, time, bank and reference. No Android in here, so it can be tested on the laptop. */
final class Payments {
    static final class P {
        String bank, ref, payee, date, time; long paise; // below zero = money received
        @Override public String toString() { return bank + " " + paise / 100.0 + " " + payee + " " + date + " " + time + " " + ref; }
    }

    // The ends of the user's own accounts. A text about any other account is ignored.
    private static final Map<String, String> OWN = Settings.ACCOUNTS;
    private static final Pattern SENDER = Pattern.compile("^(?:[A-Z]{2}-)?[A-Z0-9]*(ICICI|HDFC|KOTAK)[A-Z0-9]*(?:-[A-Z])?$", Pattern.CASE_INSENSITIVE);
    private static final String AMT = "(?:Rs\\.?|INR|\u20b9) ?([\\d,]+(?:\\.\\d{1,2})?)";
    // Wordings seen in real texts.
    private static final Pattern ICICI_OUT = Pattern.compile("ICICI Bank .{0,30}?Acc(?:oun)?t [X*]*(\\d{3,4}) is debited (?:for|with) " + AMT + " on (\\S+) at (\\d\\d:\\d\\d)(?::\\d\\d)? for payment to (.+?) from UPI App.*?Ref\\.? ?No\\.?:? ?(\\w{6,30})", Pattern.CASE_INSENSITIVE);
    private static final Pattern ICICI_IN = Pattern.compile("ICICI Bank .{0,30}?Acc(?:oun)?t [X*]*(\\d{3,4}) is credited with " + AMT + " on (\\S+) at (\\d\\d:\\d\\d)(?::\\d\\d)? for payment received from (.+?) via UPI App.*?Ref\\.? ?No\\.?:? ?(\\w{6,30})", Pattern.CASE_INSENSITIVE);
    // Also seen: ICICI's other wording (no time in it), money into HDFC by bank transfer, and Kotak's AutoPay (one reference for every month, so the date is added).
    private static final Pattern ICICI_OUT2 = Pattern.compile("ICICI Bank Acc(?:oun)?t [X*]*(\\d{3,4}) debited for " + AMT + " on (\\S+?); (.+?) credited\\. ?UPI: ?(\\w{6,30})", Pattern.CASE_INSENSITIVE);
    private static final Pattern HDFC_IN2 = Pattern.compile("Received! ?" + AMT + " in HDFC Bank A/?c ?[X*]*(\\d{3,4}) On (\\S+) For (?:IMPS|NEFT|RTGS|UPI) ?- ?(.+?) ?- ?(\\w{6,30})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern KOTAK_AUTO = Pattern.compile("Kotak Bank account has been successfully debited with " + AMT + " on (\\S+) for UPI AutoPay towards (.+?)\\. Refer UM no\\. ?(\\w{6,32})", Pattern.CASE_INSENSITIVE);
    // The usual wording of these banks, not yet checked against real texts.
    private static final Pattern HDFC_OUT = Pattern.compile("Sent " + AMT + " From HDFC Bank A/?C ?[X*]*(\\d{3,4}) To (.+?) On (\\S+) Ref ?(?:No\\.?)? ?(\\w{6,30})", Pattern.CASE_INSENSITIVE);
    private static final Pattern HDFC_IN = Pattern.compile(AMT + " credited to HDFC Bank A/?c ?[X*]*(\\d{3,4}) on (\\S+) from (?:VPA )?(\\S+) \\(UPI (\\w{6,30})\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern KOTAK_OUT = Pattern.compile("Sent " + AMT + " from Kotak Bank AC [X*]*(\\d{3,4}) to (\\S+) on ([\\d/-]+\\d)\\. ?UPI Ref:? ?(\\w{6,30})", Pattern.CASE_INSENSITIVE);
    private static final Pattern KOTAK_IN = Pattern.compile("Received " + AMT + " in your Kotak Bank AC [X*]*(\\d{3,4}) from (\\S+) on ([\\d/-]+\\d)\\. ?UPI Ref:? ?(\\w{6,30})", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONEY_MOVED = Pattern.compile("\\b(debited|credited|sent|received|spent|withdrawn|deducted)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern NOT_YET = Pattern.compile("\\b(otp|password|will be|due|request(ed)?|failed|declined|offer|loan|eligible|limit|mandate|reversed)\\b", Pattern.CASE_INSENSITIVE);

    /** The bank a text claims to come from, going by its sender. Anyone in the contacts, or a phone number, gives null. */
    static String bank(String sender) { Matcher m = SENDER.matcher(sender == null ? "" : sender.trim()); return m.matches() ? m.group(1).toLowerCase(Locale.ROOT) : null; }

    static P read(String sender, String text, long receivedMs, ZoneId zone) {
        String bank = bank(sender);
        if (bank == null || text == null) return null;
        String t = text.replaceAll("[\\s\\u00a0\\u202f]+", " ").trim();
        Matcher m;
        if (bank.equals("icici")) {
            if ((m = ICICI_OUT.matcher(t)).find()) return make(bank, m.group(1), m.group(2), 1, m.group(5), m.group(3), m.group(4), m.group(6), receivedMs, zone);
            if ((m = ICICI_IN.matcher(t)).find()) return make(bank, m.group(1), m.group(2), -1, m.group(5), m.group(3), m.group(4), m.group(6), receivedMs, zone);
            if ((m = ICICI_OUT2.matcher(t)).find()) return make(bank, m.group(1), m.group(2), 1, m.group(4), m.group(3), null, m.group(5), receivedMs, zone);
        } else if (bank.equals("hdfc")) {
            if ((m = HDFC_IN2.matcher(t)).find()) return make(bank, m.group(2), m.group(1), -1, m.group(4), m.group(3), null, m.group(5), receivedMs, zone);
            if ((m = HDFC_OUT.matcher(t)).find()) return make(bank, m.group(2), m.group(1), 1, m.group(3), m.group(4), null, m.group(5), receivedMs, zone);
            if ((m = HDFC_IN.matcher(t)).find()) return make(bank, m.group(2), m.group(1), -1, m.group(4), m.group(3), null, m.group(5), receivedMs, zone);
        } else {
            if ((m = KOTAK_AUTO.matcher(t)).find()) { P p = make(bank, "", m.group(1), 1, m.group(3), m.group(2), null, m.group(4), receivedMs, zone); if (p != null) p.ref += p.date.substring(2).replace("-", ""); return p; }
            if ((m = KOTAK_OUT.matcher(t)).find()) return make(bank, m.group(2), m.group(1), 1, m.group(3), m.group(4), null, m.group(5), receivedMs, zone);
            if ((m = KOTAK_IN.matcher(t)).find()) return make(bank, m.group(2), m.group(1), -1, m.group(3), m.group(4), null, m.group(5), receivedMs, zone);
        }
        return null;
    }

    /** A bank text about money that moved, which read() couldn't make sense of. Counted, so nothing goes missing quietly. */
    static boolean missed(String sender, String text) {
        return bank(sender) != null && text != null && MONEY_MOVED.matcher(text).find() && Pattern.compile(AMT, Pattern.CASE_INSENSITIVE).matcher(text).find() && !NOT_YET.matcher(text).find();
    }

    private static P make(String bank, String account, String amount, int sign, String payee, String date, String time, String ref, long receivedMs, ZoneId zone) {
        if (!OWN.get(bank).endsWith(account)) return null;
        P p = new P();
        p.bank = bank; p.ref = ref;
        p.paise = sign * Math.round(Double.parseDouble(amount.replace(",", "")) * 100);
        p.payee = payee.contains("@") ? payee.substring(0, payee.indexOf('@')) : payee.trim();
        ZonedDateTime got = Instant.ofEpochMilli(receivedMs).atZone(zone);
        LocalDate d = date(date);
        if (d == null || p.paise == 0 || p.payee.isEmpty() || d.isAfter(got.toLocalDate().plusDays(1)) || d.isBefore(got.toLocalDate().minusDays(10))) return null;
        p.date = d.toString();
        p.time = time != null ? time : d.equals(got.toLocalDate()) ? String.format(Locale.ROOT, "%02d:%02d", got.getHour(), got.getMinute()) : "12:00";
        return p;
    }

    private static final List<String> MONTHS = List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec");
    private static LocalDate date(String s) {
        Matcher m = Pattern.compile("(\\d{1,2})[-/](\\d{1,2}|[A-Za-z]{3})[-/](\\d{2}|\\d{4})").matcher(s);
        if (!m.matches()) return null;
        int month = Character.isDigit(m.group(2).charAt(0)) ? Integer.parseInt(m.group(2)) : MONTHS.indexOf(m.group(2).toLowerCase(Locale.ROOT)) + 1, year = Integer.parseInt(m.group(3));
        try { return LocalDate.of(year < 100 ? 2000 + year : year, month, Integer.parseInt(m.group(1))); } catch (DateTimeException e) { return null; }
    }
}
