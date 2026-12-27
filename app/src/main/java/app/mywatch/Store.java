package app.mywatch;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;

/** Keeps the watch's history on this phone. */
final class Store extends SQLiteOpenHelper {
    private static Store instance;
    static Store get(Context c) { if (instance == null) instance = new Store(c.getApplicationContext()); return instance; }
    private Store(Context c) { super(c, "history.db", null, 5); }

    @Override public void onCreate(SQLiteDatabase d) {
        d.execSQL("create table minute(time integer primary key, steps integer, kcal integer, metres integer, hr integer, spo2 integer)");
        d.execSQL("create table sleep(time integer, minutes integer, stage integer, primary key(time, stage))");
        onUpgrade(d, 1, 5);
    }
    @Override public void onUpgrade(SQLiteDatabase d, int a, int b) {
        if (a < 5) {
            d.execSQL("create table session(start integer primary key, end integer default 0, plan text, watch integer default 0, hr integer default -1, top integer default -1)");
            d.execSQL("create table lift(start integer primary key, session integer, end integer, slot text, move text, kind text, kg real, reps integer, hr integer, top integer)");
        }
        if (a < 4) d.execSQL("create table workout(start integer primary key, end integer, seconds integer, kcal integer, low integer, top integer, hr integer, every integer, beats blob, raw blob)");
        if (a < 3) d.execSQL("create table payment(bank text, ref text, paise integer, payee text, date text, time text, sent integer default 0, primary key(bank, ref))");
        if (a >= 2) return;
        d.execSQL("create table move(time integer, type integer, start integer, primary key(time, type, start))");
        d.execSQL("create table mark(time integer primary key, said text)");
        d.execSQL("create table info(name text primary key, value integer)");
    }

    boolean hasWorkout(Gym.Workout w) { try (Cursor c = getReadableDatabase().rawQuery("select 1 from workout where start=? and end=?", new String[]{"" + w.start, "" + w.end})) { return c.moveToFirst(); } }
    void addWorkout(Gym.Workout w) { getWritableDatabase().execSQL("insert or replace into workout values(?,?,?,?,?,?,?,?,?,?)", new Object[]{w.start, w.end, w.seconds, w.kcal, w.lowHr, w.topHr, w.hr, w.every, w.beats, w.raw}); }
    List<Gym.Workout> workouts(long from) {
        List<Gym.Workout> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("select * from workout where start>=? order by start desc", new String[]{"" + from})) {
            while (c.moveToNext()) { Gym.Workout w = new Gym.Workout(); w.start = c.getLong(0); w.end = c.getLong(1); w.seconds = c.getInt(2); w.kcal = c.getInt(3); w.lowHr = c.getInt(4); w.topHr = c.getInt(5); w.hr = c.getInt(6); w.every = c.getInt(7); w.beats = c.getBlob(8); w.raw = c.getBlob(9); out.add(w); }
        }
        return out;
    }

    // ---- workouts done with the phone. end 0: still going. watch: when the watch was told to record it.

    void openSession(long start, String plan) { getWritableDatabase().execSQL("insert into session(start,plan) values(?,?)", new Object[]{start, plan}); }
    void sessionWatch(long start, long watch) { getWritableDatabase().execSQL("update session set watch=? where start=?", new Object[]{watch, start}); }
    void endSession(long start, long end, int hr, int top) { getWritableDatabase().execSQL("update session set end=?, hr=?, top=? where start=?", new Object[]{end, hr, top, start}); }
    void dropSession(long start) { SQLiteDatabase d = getWritableDatabase(); d.beginTransaction(); try { d.execSQL("delete from lift where session=?", new Object[]{start}); d.execSQL("delete from session where start=?", new Object[]{start}); d.setTransactionSuccessful(); } finally { d.endTransaction(); } }
    void putLift(Plan.Lift l) { getWritableDatabase().execSQL("insert or replace into lift values(?,?,?,?,?,?,?,?,?,?)", new Object[]{l.start, l.session, l.end, l.slot, l.move, "" + l.kind, l.kg, l.reps, l.hr, l.top}); }
    void dropLift(long start) { getWritableDatabase().execSQL("delete from lift where start=?", new Object[]{start}); }

    /** The unfinished workout: start, watch; and its plan in plan[0]. Null if there is none. */
    long[] openSession(String[] plan) {
        try (Cursor c = getReadableDatabase().rawQuery("select start,watch,plan from session where end=0 order by start desc limit 1", null)) { if (!c.moveToFirst()) return null; plan[0] = c.getString(2); return new long[]{c.getLong(0), c.getLong(1)}; }
    }

    List<Plan.Lift> lifts(long session) { return lifts("session=" + session); }
    private List<Plan.Lift> lifts(String where) {
        List<Plan.Lift> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("select start,session,end,slot,move,kind,kg,reps,hr,top from lift where " + where + " order by start", null)) {
            while (c.moveToNext()) { Plan.Lift l = new Plan.Lift(); l.start = c.getLong(0); l.session = c.getLong(1); l.end = c.getLong(2); l.slot = c.getString(3); l.move = c.getString(4); l.kind = c.getString(5).charAt(0); l.kg = c.getDouble(6); l.reps = c.getInt(7); l.hr = c.getInt(8); l.top = c.getInt(9); out.add(l); }
        }
        return out;
    }

    /** Finished workouts, newest first. */
    List<Plan.Past> sessions(long from) {
        List<Plan.Past> out = new ArrayList<>(); Map<Long, Plan.Past> by = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("select start,end,plan,hr,top from session where end>0 and start>=? order by start desc", new String[]{"" + from})) {
            while (c.moveToNext()) { Plan.Past p = new Plan.Past(); p.start = c.getLong(0); p.end = c.getLong(1); p.plan = c.getString(2); p.hr = c.getInt(3); p.top = c.getInt(4); out.add(p); by.put(p.start, p); }
        }
        for (Plan.Lift l : lifts("session>=" + from)) if (by.containsKey(l.session)) by.get(l.session).lifts.add(l);
        return out;
    }

    void addMove(long time, int type, boolean start) { getWritableDatabase().execSQL("insert or ignore into move values(?,?,?)", new Object[]{time, type, start ? 1 : 0}); }

    /** Pairs each start with the next stop. A ride that never got a stop is cut off after two hours. */
    List<Body.Ride> rides(long from) {
        List<Body.Ride> out = new ArrayList<>(); Map<Integer, Long> open = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("select time,type,start from move where time>=? order by time, start", new String[]{"" + from})) {
            while (c.moveToNext()) {
                Long s = open.remove(c.getInt(1));
                if (s != null) out.add(new Body.Ride(s, Math.min(c.getLong(0), s + 7200)));
                if (c.getInt(2) == 1) open.put(c.getInt(1), c.getLong(0));
            }
        }
        for (long s : open.values()) out.add(new Body.Ride(s, Math.min(System.currentTimeMillis() / 1000, s + 7200)));
        return out;
    }

    void mark(long time, String said) {
        if (said == null) getWritableDatabase().execSQL("delete from mark where time=?", new Object[]{time});
        else getWritableDatabase().execSQL("insert or replace into mark values(?,?)", new Object[]{time, said});
    }

    Map<Long, String> marks() {
        Map<Long, String> out = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("select time,said from mark", null)) { while (c.moveToNext()) out.put(c.getLong(0), c.getString(1)); }
        return out;
    }

    void addPayment(Payments.P p) { getWritableDatabase().execSQL("insert or ignore into payment(bank,ref,paise,payee,date,time) values(?,?,?,?,?,?)", new Object[]{p.bank, p.ref, p.paise, p.payee, p.date, p.time}); }
    void paymentSent(Payments.P p) { getWritableDatabase().execSQL("update payment set sent=1 where bank=? and ref=?", new Object[]{p.bank, p.ref}); }
    List<Payments.P> unsentPayments() { return payments("sent=0 order by date,time limit 100"); }
    List<Payments.P> paymentsOn(String date) { return payments("date='" + date.replaceAll("[^\\d-]", "") + "' order by time desc"); }
    private List<Payments.P> payments(String where) {
        List<Payments.P> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("select bank,ref,paise,payee,date,time from payment where " + where, null)) {
            while (c.moveToNext()) { Payments.P p = new Payments.P(); p.bank = c.getString(0); p.ref = c.getString(1); p.paise = c.getLong(2); p.payee = c.getString(3); p.date = c.getString(4); p.time = c.getString(5); out.add(p); }
        }
        return out;
    }

    void synced(long time) { getWritableDatabase().execSQL("insert or replace into info values('synced',?)", new Object[]{time}); }
    long lastSync() { try (Cursor c = getReadableDatabase().rawQuery("select value from info where name='synced'", null)) { return c.moveToFirst() ? c.getLong(0) : 0; } }

    void addMinutes(List<History.Minute> l) {
        SQLiteDatabase d = getWritableDatabase();
        d.beginTransaction();
        try {
            for (History.Minute m : l) {
                ContentValues v = new ContentValues();
                v.put("time", m.time / 60 * 60); v.put("steps", m.steps); v.put("kcal", m.kcal); v.put("metres", m.metres); v.put("hr", m.hr); v.put("spo2", m.spo2);
                d.insertWithOnConflict("minute", null, v, SQLiteDatabase.CONFLICT_REPLACE);
            }
            d.setTransactionSuccessful();
        } finally { d.endTransaction(); }
    }

    /** Replaces the sleep the watch still has; older nights stay. */
    void addSleep(List<History.Stage> l) {
        if (l.isEmpty()) return;
        long first = Long.MAX_VALUE;
        for (History.Stage s : l) first = Math.min(first, s.time);
        SQLiteDatabase d = getWritableDatabase();
        d.beginTransaction();
        try {
            d.delete("sleep", "time>=?", new String[]{"" + first});
            for (History.Stage s : l) {
                ContentValues v = new ContentValues();
                v.put("time", s.time); v.put("minutes", s.minutes); v.put("stage", s.stage);
                d.insertWithOnConflict("sleep", null, v, SQLiteDatabase.CONFLICT_REPLACE);
            }
            d.setTransactionSuccessful();
        } finally { d.endTransaction(); }
    }

    List<History.Minute> minutes(long from, long to) {
        List<History.Minute> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("select time,steps,kcal,metres,hr,spo2 from minute where time>=? and time<? order by time", new String[]{"" + from, "" + to})) {
            while (c.moveToNext()) { History.Minute m = new History.Minute(); m.time = c.getLong(0); m.steps = c.getInt(1); m.kcal = c.getInt(2); m.metres = c.getInt(3); m.hr = c.getInt(4); m.spo2 = c.getInt(5); out.add(m); }
        }
        return out;
    }

    List<History.Stage> sleep(long from, long to) {
        List<History.Stage> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("select time,minutes,stage from sleep where time>=? and time<? order by time, case stage when 8 then 0 when 7 then 1 else 2 end", new String[]{"" + from, "" + to})) {
            while (c.moveToNext()) { History.Stage s = new History.Stage(); s.time = c.getLong(0); s.minutes = c.getInt(1); s.stage = c.getInt(2); out.add(s); }
        }
        return out;
    }

    long lastMinute() { try (Cursor c = getReadableDatabase().rawQuery("select max(time) from minute", null)) { return c.moveToFirst() ? c.getLong(0) : 0; } }
}
