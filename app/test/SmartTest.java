package app.mywatch;

public class SmartTest {
    static int bad;
    static void t(String pkg, String title, String text, String person, boolean group, String wantTitle, String wantBody) {
        Smart.Digest d = Smart.digest(pkg, "App", title, text, person, group);
        String got = d == null ? "null" : d.toString(), want = wantTitle == null ? "null" : "[" + wantTitle + "] [" + wantBody + "]";
        if (!got.equals(want)) { bad++; System.out.println("WANT " + want + "\n GOT " + got + "\n     " + text); }
    }
    static void sms(String from, String text, String a, String b) { t(Smart.SMS, from, text, "", false, a, b); }
    static void whatsappCalls() {
        String[][] in = { // title, text, type, who, line
            {"Asha", "Incoming voice call", "1", "Asha", "WhatsApp voice call"}, {"Asha", "Incoming video call", "0", "Asha", "WhatsApp video call"}, {"Incoming voice call", "Asha", "1", "Asha", "WhatsApp voice call"},
            {"WhatsApp", "x", "1", "WhatsApp", "WhatsApp call"}, {"Incoming video call from Asha", "", "0", "Asha", "WhatsApp video call"}, {"Family", "Incoming group video call", "1", "Family", "WhatsApp video call"}};
        for (String[] c : in) for (boolean call : new boolean[]{true, false}) {
            Smart.Digest d = Smart.whatsappCall(c[0], c[1], Integer.parseInt(c[2]), call);
            if (d == null || !d.title.equals(c[3]) || !d.body.equals(c[4]) || d.body.length() > 20) throw new AssertionError("incoming: " + c[0] + " / " + c[1] + " -> " + d);
        }
        for (String s : new String[]{"Calling\u2026", "Ringing\u2026", "Ringing...", "Calling", "Connecting\u2026", "Reconnecting\u2026", "Ongoing voice call", "Ongoing video call", "Outgoing voice call", "Call in progress"})
            for (int type = 0; type < 3; type++) for (boolean call : new boolean[]{true, false})
                if (Smart.whatsappCall("Asha", s, type, call) != Smart.NOT_RINGING || Smart.whatsappCall(s, "Asha", type, call) != Smart.NOT_RINGING) throw new AssertionError("must stay silent: " + s + " " + type);
        if (Smart.whatsappCall("Asha", "Incoming voice call", 2, true) != Smart.NOT_RINGING) throw new AssertionError("picked up");
        if (Smart.whatsappCall("Asha", "05:12", 0, true) != Smart.NOT_RINGING) throw new AssertionError("a running call");
        for (String s : new String[]{"Missed voice call", "2 missed video calls", "Hello, call me", "Backup in progress"}) if (Smart.whatsappCall("Asha", s, 0, false) != null) throw new AssertionError("not a running call: " + s);
        if (Smart.whatsappCall("Asha", "Missed voice call", 0, true) != null) throw new AssertionError("missed");
    }
    public static void main(String[] x) {
        whatsappCalls();
        String W = "com.whatsapp", I = "com.instagram.android", R = "\u20b9", D = " \u00b7 ";
        // the case this was made for: the code is on line 3 or later
        sms("VM-HDFCBK-S", "Dear Customer, for your online transaction of Rs. 2,499.00 at AMAZON PAY INDIA on HDFC Bank Card ending 4821, the One Time Password is 739204. It is valid for 10 minutes. Do not share this with anyone.", "HDFC Bank OTP", "\n739 204" + "\nfor " + R + "2,499");
        sms("AX-ICICIT-S", "482913 is OTP for txn of INR 450.00 at Swiggy on ICICI Bank Card XX1234. OTP valid for 8 mins. Pls do not share with anyone.", "ICICI Bank OTP", "\n482 913" + "\nfor " + R + "450");
        sms("JD-SBIOTP-S", "OTP for online purchase of Rs 1200 at FLIPKART thru State Bank Debit Card 5678 is 904417. Do not share this with anyone.", "SBI OTP", "\n904 417" + "\nfor " + R + "1200");
        sms("VK-ZOMATO-S", "Your Zomato verification code is 5521. Never share it.", "Zomato OTP", "\n5521");
        sms("Google", "G-481920 is your Google verification code.", "Google OTP", "\nG-481920");
        sms("AD-UIDAI-G", "OTP for Aadhaar (XX8841) is 118274 (valid for 10 mins). To update Aadhaar, upload documents on myaadhaar.uidai.gov.in or call 1947", "UIDAI OTP", "\n118 274");
        sms("VM-INSTAG-S", "123 456 is your Instagram code. Don't share it.", "INSTAG OTP", "\n123 456");
        sms("BZ-IRCTCi-S", "Use code FLAT50 to get 50% off on your order above Rs 499", "BZ-IRCTCi-S", " Use code FLAT50 to get 50% off on your order above Rs 499");
        sms("VM-HDFCBK-S", "Never share your OTP, PIN or CVV with anyone. HDFC Bank never asks for it. Call 18002586161", "HDFC Bank", " Never share your OTP, PIN or CVV with anyone. HDFC Bank never asks for it. Call 18002586161");
        sms("+919812345678", "Your parcel is at Sector 5, Park Road, pin code 110001. Call 9812345678", "+919812345678", " Your parcel is at Sector 5, Park Road, pin code 110001. Call 9812345678");
        t(W, "Zepto", "394021 is your verification code. For your security, do not share this code.", "Zepto", false, "Zepto OTP", "\n394 021");
        // money
        sms("VM-HDFCBK-S", "Sent Rs.450.00 From HDFC Bank A/C *1234 To SWIGGY On 27/12/26 Ref 612345678901 Not You? Call 18002586161", R + "450 sent", "\nto SWIGGY, HDFC Bank");
        sms("AX-ICICIB-S", "ICICI Bank Acct XX123 debited for Rs 1,250.50 on 27-Dec-26; ZEPTO credited. UPI:612345678901. Call 18002662 for dispute.", R + "1,250.50 debited", "\nto ZEPTO, ICICI Bank");
        sms("JD-SBIUPI-S", "Dear UPI user A/C X1234 debited by 80.0 on date 27Dec26 trf to RAMESH KUMAR Refno 612345", "SBI", " Dear UPI user A/C X1234 debited by 80.0 on date 27Dec26 trf to RAMESH KUMAR Refno 612345");
        sms("VM-AXISBK-S", "INR 50,000.00 credited to A/c no. XX9921 on 27-12-26. Avl Bal INR 82,114.20", R + "50,000 credited", "\nAxis Bank");
        sms("VM-HDFCBK-S", "Your credit card bill of Rs 12,000 is due on 5 Jan. Rs 9,000 paid so far.", "HDFC Bank", " Your credit card bill of Rs 12,000 is due on 5 Jan. Rs 9,000 paid so far.");
        // chats
        t(W, "Rahul Sharma", "are you coming tonight?", "Rahul Sharma", false, "Rahul Sharma", " are you coming tonight?");
        t(W, "Gym Bros", "leg day at 7", "Aman Verma", true, "Aman (Gym Bros)", " leg day at 7");
        t(W, "Dev", "Check this https://www.youtube.com/watch?v=abc123 for the demo", "Dev", false, "Dev", " Check this [link] for the demo");
        t(W, "Dev", "the door code is 4521", "Dev", false, "Dev", " the door code is 4521");
        t(W, "Mom", "I paid Rs 500 to Ramesh", "Mom", false, "Mom", " I paid Rs 500 to Ramesh");
        t(I, "my_account", "rahul_k: are you coming tonight?", "", false, "rahul_k", " are you coming tonight?");
        // Instagram as seen on the phone: title "own account: Sender"
        t(I, "my_account: Asha Verma", "Yo", "Asha Verma", false, "Asha Verma", " Yo");
        t(I, "my_account: Asha Verma", "Sent a post to you", "Asha Verma", false, "Asha Verma", " [Post]");
        t(I, "my_account: Asha Verma", "Sent a reel by some.creator_01", "asha_v", false, "Asha Verma", " [Reel]");
        t(I, "my_account: Asha Verma", "Sent you a voice message", "Asha Verma", false, "Asha Verma", " [Voice]");
        t(I, "my_account: Asha Verma", "sent 3 photos", "Asha Verma", false, "Asha Verma", " [3 photos]");
        t(I, "my_account: Asha Verma", "Reacted \u2764\ufe0f to your message", "Asha Verma", false, "Asha Verma", " [<3 on your message]");
        t(W, "Dev", "\u2764\ufe0f\u2764\ufe0f", "Dev", false, "Dev", " <3");
        t(W, "Dev", "love it\ud83d\udc99 thanks", "Dev", false, "Dev", " love it <3 thanks");
        t(W, "Dev", "\ud83d\ude02\ud83d\ude02\ud83d\ude02", "Dev", false, "Dev", " [laughing]");
        t(W, "Dev", "\ud83d\udc4d\ud83c\udffd", "Dev", false, "Dev", " [thumbs up]");
        t(W, "Dev", "\ud83e\udd8a", "Dev", false, "Dev", " [emoji]");
        t(W, "Dev", "ok \ud83d\udc4d see you \u2764\ufe0f", "Dev", false, "Dev", " ok see you <3");
        t(W, "Mom \u2764\ufe0f", "\ud83d\udcf7 Photo", "Mom \u2764\ufe0f", false, "Mom", " Photo");
        t(W, "Dev", "\u0915\u0939\u093e\u0901 \u0939\u094b?", "Dev", false, "Dev", " \u0915\u0939\u093e\u0901 \u0939\u094b?");
        t(I, "my_account: Asha Verma", "I sent a post to you yesterday, seen it?", "Asha Verma", false, "Asha Verma", " I sent a post to you yesterday, seen it?");
        t(I, "my_account: Venkatanarasimha Rao", "hello", "V", false, "Venkatanarasimha", " hello");
        t(I, "my_account: Trip Plan", "Sent a post", "Asha Verma", true, "Asha (Trip Plan)", " [Post]");
        t(I, "my_account", "rahul_k liked your photo.", "", false, "rahul_k", " liked your photo.");
        t(I, "Asha Verma", "Yo", "Asha Verma", false, "Asha Verma", " Yo");
        t(W, "WhatsApp", "5 new messages", "", false, null, null);
        t(W, "WhatsApp", "12 messages from 3 chats", "", false, null, null);
        t(W, "", "", "", false, null, null);
        if (!Smart.cut("abcdef", 4).equals("abc\u2026") || Smart.cut("ab\ud83d\ude00cd", 4).contains("\ud83d")) { bad++; System.out.println("cut"); }
        for (String[] c : new String[][]{{"Asha \u2764\ufe0f", "Asha"}, {"", "Unknown number"}, {"Incoming call", "Unknown number"}, {"+91 98765 43210", "+91 98765 43210"}, {"Venkatanarasimha Rao Office", "Venkatanarasimha Ra\u2026"}}) { Smart.Digest d = Smart.call(c[0]); if (!d.title.equals(c[1]) || !d.body.equals("\nis calling")) { bad++; System.out.println("call: " + c[0] + " -> " + d); } }
        byte[][] n = Protocol.notification("HDFC Bank OTP", "\n739 204", 3, 244);
        if (n[0][8] != 0 || n[0][9] != 0x0a) { bad++; System.out.println("the line break must reach the watch"); }
        if (bad > 0) throw new AssertionError(bad + " smart text tests failed");
        System.out.println("smart text tests passed");
    }
}
