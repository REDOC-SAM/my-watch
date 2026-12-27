package app.mywatch;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.CalendarContract.Instances;
import java.time.*;
import java.util.*;

/** What is in the phone's calendar. Only reads, and nothing leaves the phone: it is used for a buzz before an event and for an earlier bedtime. */
final class Agenda {
    static final int BEFORE = 10; // minutes
    static final class Event { final long start; final String title; Event(long start, String title) { this.start = start; this.title = title; } } // start in milliseconds

    static boolean allowed(Context c) { return c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED; }
    static boolean on(Context c) { return allowed(c) && Nudge.on(c, Nudge.EVENTS); }

    /** Events that start in this time, first one first. Without whole days, cancelled and declined ones, and calendars that are switched off. */
    static List<Event> starting(Context c, long from, long to) {
        List<Event> out = new ArrayList<>();
        if (!allowed(c)) return out;
        try (Cursor q = Instances.query(c.getContentResolver(), new String[]{Instances.BEGIN, Instances.TITLE, Instances.ALL_DAY, Instances.STATUS, Instances.SELF_ATTENDEE_STATUS, Instances.VISIBLE}, from, to)) {
            while (q != null && q.moveToNext()) {
                long at = q.getLong(0); String t = q.getString(1);
                if (at < from || at >= to || q.getInt(2) == 1 || !q.isNull(3) && q.getInt(3) == Instances.STATUS_CANCELED || q.getInt(4) == android.provider.CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED || q.getInt(5) == 0) continue;
                out.add(new Event(at, t == null || t.isBlank() ? "Event" : t));
            }
        }
        out.sort(Comparator.comparingLong(e -> e.start));
        return out;
    }

    /** The first event tomorrow morning, or null: only one before eight matters for going to bed. */
    static LocalDateTime early(Context c, LocalDate day, ZoneId z) {
        List<Event> l = starting(c, day.atTime(3, 0).atZone(z).toInstant().toEpochMilli(), day.atTime(8, 0).atZone(z).toInstant().toEpochMilli());
        return l.isEmpty() ? null : Instant.ofEpochMilli(l.get(0).start).atZone(z).toLocalDateTime();
    }
}
