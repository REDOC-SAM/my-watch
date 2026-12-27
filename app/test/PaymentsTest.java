package app.mywatch;

import java.time.*;

public class PaymentsTest {
    static final ZoneId Z = ZoneId.of("Asia/Kolkata");
    static String r(String from, String text, String got) { Payments.P p = Payments.read(from, text, LocalDateTime.parse(got).atZone(Z).toInstant().toEpochMilli(), Z); return p == null ? "none" : p.toString(); }
    static void is(String from, String text, String want) { String g = r(from, text, "2026-12-25T18:05:00"); ProtocolTest.check(g.equals(want), "wanted " + want + " but got " + g); }
    public static void main(String[] a) {
        String I = "AX-ICICIT-S";
        // real wordings, with made-up names and numbers
        is(I, "ICICI Bank Savings Account XX234 is debited for Rs 260.00 on 24-Dec-26 at 11:25:41 for payment to Sample Person from UPI App. UPI Ref. No.: 600000000001. Call 18002662 for dispute.", "icici 260.0 Sample Person 2026-12-24 11:25 600000000001");
        is(I, "ICICI Bank Savings Account XX234 is credited with Rs 170.00 on 24-Dec-26 at 11:25:48 for payment received from EXAMPLE FRIEND S  via UPI App. UPI Ref. No.: 600000000002.", "icici -170.0 EXAMPLE FRIEND S 2026-12-24 11:25 600000000002");
        is(I, "ICICI Bank Savings Account XX234 is debited for Rs 45.00 on 24-Dec-26 at 12:30:22 for payment to sampleshop6  from UPI App. UPI Ref. No.: 600000000003. Call 18002662 for dispute.", "icici 45.0 sampleshop6 2026-12-24 12:30 600000000003");
        is(I, "ICICI Bank Savings Account XX234 is debited for Rs 1,180.50 on 25-Dec-26 at 10:15:19 for payment to Sample Store Late from UPI App. UPI Ref. No.: 600000000004. Call 18002662 for dispute.", "icici 1180.5 Sample Store Late 2026-12-25 10:15 600000000004");
        // usual wording of the other two (to be checked against real ones)
        is("VM-HDFCBK-S", "Sent Rs.260.00\nFrom HDFC Bank A/C *5678\nTo Samplemart\nOn 24/12/26\nRef 600000000005\nNot You?\nCall 18002586161", "hdfc 260.0 Samplemart 2026-12-24 12:00 600000000005");
        is("AD-HDFCBK-S", "Credit Alert!\nRs.170.00 credited to HDFC Bank A/c XX5678 on 25-12-26 from VPA someone@okaxis (UPI 600000000006)", "hdfc -170.0 someone 2026-12-25 18:05 600000000006");
        is("VK-KOTAKB-S", "Sent Rs.20.00 from Kotak Bank AC X9012 to shop@ybl on 25-12-26.UPI Ref 600000000007. Not you, https://kotak.com/x", "kotak 20.0 shop 2026-12-25 18:05 600000000007");
        is("VK-KOTAKB-S", "Received Rs.400.00 in your Kotak Bank AC X9012 from a.b@okicici on 25-12-26.UPI Ref:600000000008.", "kotak -400.0 a.b 2026-12-25 18:05 600000000008");
        // more wordings, made-up names and numbers
        is(I, "ICICI Bank Acct XX234 debited for Rs 230.00 on 25-Dec-26; SAMPLE TEA STALL credited. UPI:600000000009. Call 18002662 for dispute. SMS BLOCK 234 to 9000000000.", "icici 230.0 SAMPLE TEA STALL 2026-12-25 18:05 600000000009");
        is("AX-KOTAKB-S", "Your Kotak Bank account has been successfully debited with Rs. 499.00 on 25-12-26 for UPI AutoPay towards Google Play. Refer UM no. 0123456789abcdef0123456789abcdef. Regards, Kotak Bank", "kotak 499.0 Google Play 2026-12-25 18:05 0123456789abcdef0123456789abcdef261225");
        is("JD-HDFCBK-S", "Received!\nINR 3,000.00 in HDFC Bank A/c xx5678\nOn 25-12-26\nFor IMPS -SAMPLE COMPANY P- 600000000010\nAvl bal INR 9,000.00", "hdfc -3000.0 SAMPLE COMPANY P 2026-12-25 18:05 600000000010");
        is(I, "ICICI Bank Acct XX777 debited for Rs 230.00 on 25-Dec-26; SAMPLE credited. UPI:600000000009.", "none");
        // never
        String real = "ICICI Bank Savings Account XX234 is debited for Rs 260.00 on 24-Dec-26 at 11:25:41 for payment to Sample Person from UPI App. UPI Ref. No.: 600000000001.";
        for (String s : new String[]{"+919812345678", "Icici Uncle", "Friend", "AX-AXISBK-S", "", null}) is(s, real, "none");
        is(I, real.replace("XX234", "XX777"), "none"); is(I, real.replace("24-Dec-26", "24-Dec-24"), "none"); is(I, real.replace("Rs 260.00", "Rs 0.00"), "none");
        String otp = "123456 is the OTP for Rs 500.00 to be debited at AMAZON on ICICI Bank Card XX234. Do not share.";
        is(I, otp, "none");
        ProtocolTest.check(!Payments.missed(I, otp) && !Payments.missed("Friend", "I sent Rs 500") && !Payments.missed(I, "Your loan of Rs 5,00,000 can be credited today"), "not payments");
        ProtocolTest.check(Payments.missed(I, "Your ICICI Bank Account XX234 has been debited with Rs 500.00 on 24-Dec-26. Info: ATM cash."), "an unknown wording is counted");
        System.out.println("payment tests passed");
    }
}
