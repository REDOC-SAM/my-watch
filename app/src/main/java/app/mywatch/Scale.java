package app.mywatch;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.time.LocalDate;
import java.util.*;

/** Body weight typed in by the user, one per day, in its own table "weight". It never leaves the phone. */
final class Scale {
    static final double LEAST = 30, MOST = 250;
    private static SQLiteDatabase open(Context c) { SQLiteDatabase d = Store.get(c).getWritableDatabase(); d.execSQL("create table if not exists weight(date text primary key, kg real)"); return d; }

    static void put(Context c, LocalDate day, double kg) { open(c).execSQL("insert or replace into weight values(?,?)", new Object[]{day.toString(), Math.round(kg * 10) / 10.0}); }
    static void drop(Context c, LocalDate day) { open(c).execSQL("delete from weight where date=?", new Object[]{day.toString()}); }

    /** Oldest first. */
    static List<Trends.Kg> all(Context c) {
        List<Trends.Kg> out = new ArrayList<>();
        try (Cursor q = open(c).rawQuery("select date,kg from weight order by date", null)) { while (q.moveToNext()) out.add(new Trends.Kg(LocalDate.parse(q.getString(0)), q.getDouble(1))); }
        return out;
    }
}
