package app.mywatch

import android.content.Context
import android.os.*
import android.util.Log
import androidx.compose.runtime.*
import java.time.*
import java.util.concurrent.Executors
import org.json.JSONObject

/** Everything the Trends page draws, worked out away from the screen. days: oldest first, today last. since: the first day with anything recorded. */
internal class TrendsData(
    val today: LocalDate, val past: List<Plan.Past>, val easy: Set<LocalDate>, val stuck: Map<String, Trends.Stuck>, val swaps: Map<String, Int>,
    val days: Map<LocalDate, Body.Day>, val trained: Set<LocalDate>, val since: LocalDate?, val weights: List<Trends.Kg>, val spent: Spent?)

/** What was spent per day, from the sorted tracker. unsorted: payments that aren't in it yet, -1 = not known. */
internal class Spent(val all: Map<LocalDate, Int>, val usual: Map<LocalDate, Int>, val unsorted: Int)

/** Loads it when the Trends or Gym page is open; nothing runs for the other pages. */
internal object Trend {
    private const val DAYS = 70; private const val WEEK = 7
    var data by mutableStateOf<TrendsData?>(null); private set
    private val main = Handler(Looper.getMainLooper()); private val queue = Executors.newSingleThreadExecutor()
    private var waiting = false // main thread only
    private val done = HashMap<Pair<LocalDate, Int>, List<Body.Day>>() // weeks that can't change any more; used by the queue only

    /** money: also ask the tracker, which the Gym page doesn't need. */
    fun load(c: Context, money: Boolean) {
        if (waiting) return
        waiting = true; val app = c.applicationContext
        queue.execute {
            main.post { waiting = false }
            fun show() { runCatching { read(app) }.onSuccess { main.post { data = it } }.onFailure { Log.w("MyWatch", "trends not worked out: $it") } }
            show()
            if (money && askSpent(app)) show()
        }
    }

    private fun read(c: Context): TrendsData {
        val z = ZoneId.systemDefault(); val today = LocalDate.now(); val s = Store.get(c)
        val past = s.sessions(0); val days = days(s, today, z); val swaps = Train.swaps(c)
        fun day(t: Long) = Instant.ofEpochSecond(t).atZone(z).toLocalDate()
        // a day counts once, however it was recorded; a recording of a few minutes is a try-out, not a workout
        val trained = past.filter { p -> p.lifts.any { it.kind != Plan.WALK } }.map { day(it.start) }.toSet() + s.workouts(0).filter { it.seconds >= 600 }.map { day(it.start) }
        val easy = Trends.easy(days)
        return TrendsData(today, past, easy, Trends.allStuck(past, easy, today, z, swaps), swaps, days.associateBy { it.date }, trained,
            listOfNotNull(days.firstOrNull { it.steps > 0 || it.night != null }?.date, trained.minOrNull()).minOrNull(), Scale.all(c), spent(c, today))
    }

    /** Ten weeks, one at a time: adding up all minutes in one go would take seconds. */
    private fun days(s: Store, today: LocalDate, z: ZoneId): List<Body.Day> {
        val marks = s.marks(); val out = ArrayList<Body.Day>()
        for (i in DAYS / WEEK - 1 downTo 0) {
            val last = today.minusDays(i * 7L); val key = last to marks.hashCode()
            out += done[key] ?: run {
                val from = last.minusDays(WEEK.toLong()).atStartOfDay(z).toEpochSecond(); val to = last.plusDays(1).atStartOfDay(z).toEpochSecond()
                Body.days(last, WEEK, z, s.minutes(from, to), s.sleep(from, to), s.rides(from), marks)
            }.also { if (i >= 2) done[key] = it } // the watch can still fill in its last week
        }
        return out
    }

    // ---- spending. The tracker's answer is kept, so the page has it without internet; it is never shown when it is old.

    private fun spent(c: Context, today: LocalDate): Spent? = runCatching {
        val o = JSONObject(Cloud.prefs(c).getString("spending", null) ?: return null)
        if (LocalDate.parse(o.getString("to")) < today.minusDays(1)) return null
        val l = o.getJSONArray("days"); val rows = (0 until l.length()).map { l.getJSONObject(it) }
        Spent(rows.associate { LocalDate.parse(it.getString("date")) to it.getInt("all") }, rows.associate { LocalDate.parse(it.getString("date")) to it.getInt("usual") }, o.optInt("unsorted", -1))
    }.getOrNull()

    /** True when there is something new to show. Asks at most every ten minutes. */
    private fun askSpent(c: Context): Boolean {
        val p = Cloud.prefs(c); val now = System.currentTimeMillis()
        if (now - p.getLong("spendingAsked", 0) in 0..600_000) return false
        val o = runCatching { val a = Cloud.get("/spending?days=56"); p.edit().putLong("spendingAsked", now).apply(); a?.let { JSONObject(it).getJSONObject("spending") } }
            .onFailure { Log.i("MyWatch", "spending not available: ${it.javaClass.simpleName}") }.getOrNull() ?: return false
        p.edit().putString("spending", o.toString()).apply()
        return true
    }
}
