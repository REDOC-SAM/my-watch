package app.mywatch;

import java.time.LocalDate;
import java.util.Map;

/** Everything personal, in one place. These are made-up examples: put in your own, and don't publish them. */
final class Settings {
    /** For the heart-rate colours, which depend on age. */
    static final LocalDate BORN = LocalDate.of(2000, 1, 1);

    /** The last digits of your own accounts. Bank texts about any other account are ignored. */
    static final Map<String, String> ACCOUNTS = Map.of("icici", "1234", "hdfc", "5678", "kotak", "9012");

    /** Your own spend tracker (docs/tracker.md). Leave empty and the app never uses the internet. */
    static final String TRACKER = "";
    static final String TRACKER_KEY = "";
    static final String TRACKER_PAGE = ""; // the page the "Sort" button opens
    static final String TRACKER_APP = "";  // its package name if it is installed as an app, so its notifications reach the watch

    private Settings() { }
}
