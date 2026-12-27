package app.mywatch;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;
import java.time.*;
import java.util.*;

/** Fetches stress from the watch and keeps it on this phone, in its own table. */
final class VitalsStore {
    private static boolean made;
    private static SQLiteDatabase db(Context c) {
        SQLiteDatabase d = Store.get(c).getWritableDatabase();
        if (!made) { d.execSQL("create table if not exists stress(time integer primary key, value integer)"); made = true; }
        return d;
    }

    static List<Vitals.Reading> stress(Context c, long from, long to) {
        List<Vitals.Reading> out = new ArrayList<>();
        try (Cursor q = db(c).rawQuery("select time,value from stress where time>=? and time<? order by time", new String[]{"" + from, "" + to})) { while (q.moveToNext()) out.add(new Vitals.Reading(q.getLong(0), q.getInt(1))); }
        return out;
    }

    private static void add(Context c, List<Vitals.Reading> l) {
        SQLiteDatabase d = db(c); d.beginTransaction();
        try { for (Vitals.Reading r : l) d.execSQL("insert or replace into stress values(?,?)", new Object[]{r.time, r.value}); d.setTransactionSuccessful(); } finally { d.endTransaction(); }
    }

    /** Asks for today's stress, from midnight like the official app, then goes on with the rest of the sync whatever happened. */
    static void fetch(Context c, WatchLink link, long to, Runnable then) {
        long from = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toEpochSecond();
        boolean ok = link.send(Protocol.askStress(from, to), d -> {
            List<Vitals.Reading> l = d == null ? null : Vitals.stress(d, from, to);
            if (l == null) Log.w("MyWatch", "stress didn't arrive whole");
            else { add(c, l); Log.i("MyWatch", "stress readings today: " + l.size()); }
            then.run();
        });
        if (!ok) then.run();
    }
}
