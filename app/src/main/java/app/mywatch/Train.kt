package app.mywatch

import android.annotation.SuppressLint
import android.content.Context
import android.os.*
import android.util.Log
import androidx.compose.runtime.*
import kotlin.math.max
import kotlin.math.roundToInt

/** What the Gym page shows besides a running workout. last: the sets of the latest workout with each exercise, by name. */
internal class GymData(val past: List<Plan.Past>, val ease: Int = Coach.FULL, val why: String = "") {
    val last: Map<String, List<Plan.Lift>>
    /** What the next weights are worked out from: the latest workout, unless that was one lighter day after a heavier one. */
    val base: Map<String, List<Plan.Lift>>
    init {
        val all = HashMap<String, MutableList<List<Plan.Lift>>>()
        for (p in past) for ((name, l) in p.lifts.groupBy { it.move }) all.getOrPut(name) { mutableListOf() }.add(l)
        last = all.mapValues { it.value[0] }
        base = all.mapValues { (_, v) -> Plan.base(v[0], v.getOrNull(1)) }
    }
}

/** The workout being done now. Lives outside the screen: it goes on with the phone locked, and is picked up again if Android restarts the app. Main thread only. */
@SuppressLint("StaticFieldLeak")
internal object Train {
    enum class Watch { AWAY, ASKING, ON, PAUSED, BUSY, ENDED }

    private const val TAG = "MyWatch"
    const val AFTER = 20 // seconds
    private lateinit var ctx: Context
    private val main = Handler(Looper.getMainLooper())

    var id by mutableLongStateOf(0); private set // when it started, in seconds; 0 = no workout
    var plan by mutableStateOf<Plan.Day?>(null); private set
    var at by mutableIntStateOf(0); private set // which exercise
    var kg by mutableDoubleStateOf(0.0)
    val sets = mutableStateListOf<Plan.Lift>()
    var setFrom by mutableLongStateOf(0); private set // the set being done; milliseconds, 0 = none
    var restTo by mutableLongStateOf(0); private set
    var restAll by mutableLongStateOf(1); private set
    var just by mutableStateOf<Plan.Lift?>(null); private set // the set just finished, while its count can still be changed
    var now by mutableLongStateOf(System.currentTimeMillis()); private set
    var heart by mutableIntStateOf(-1); private set
    var watch by mutableStateOf(Watch.AWAY); private set
    var open by mutableStateOf(false) // the full-screen page
    var summary by mutableStateOf<Plan.Past?>(null)

    private var watchFrom = 0L; private var heartAt = 0L; private var active = 0L // last time something was tapped
    private var sum = 0L; private var count = 0; private var top = -1 // heart over the whole workout
    private var setSum = 0; private var setCount = 0; private var setTop = -1
    var resting by mutableStateOf<Coach.Rest?>(null); private set // the heart rate this rest waits for; null = just the clock
    private var restFrom = 0L; private var byHand = false // the user moved the timer: then the clock decides
    private var goAt = 0L // when the watch said to go on
    /** The part of the warm-up or cool-down that runs now, and when it began. */
    var part by mutableIntStateOf(0); private set
    var partFrom by mutableLongStateOf(0); private set
    private var told = 0 // how many of a hold's or walk's marks were buzzed

    val move: Plan.Move? get() = plan?.moves?.getOrNull(at)
    fun done(m: Plan.Move) = sets.filter { it.slot == m.slot }
    /** A skipped warm-up isn't asked for again once the lifting has started. */
    fun left(m: Plan.Move) = done(m).size < m.sets && !(m.name == Plan.WARMUP && sets.isNotEmpty())
    val lifted: Int get() = sets.count { it.kind != Plan.WALK }
    val finished: Boolean get() = plan?.moves?.none { left(it) } == true
    private fun last(m: Plan.Move) = Live.gym?.last?.get(m.name)
    private fun base(m: Plan.Move) = Live.gym?.base?.get(m.name)
    /** After a short night the weights start lighter. */
    private fun planned(m: Plan.Move): Double { val k = Plan.weight(m, base(m)); return if (k > 0 && (Live.gym?.ease ?: 0) != Coach.FULL) Coach.lighter(k) else k }
    fun tip(m: Plan.Move): String {
        val k = Plan.weight(m, base(m)); val l = planned(m)
        return if (k > 0 && l < k) "${Live.gym?.why}, so ${Plan.kg(l)} kg instead of ${Plan.kg(k)}." else if (base(m) !== last(m)) "Back to your usual weight." else Plan.tip(m, last(m))
    }
    private val store get() = Store.get(ctx)
    private val link get() = WatchLink.get(ctx)

    val age: Int get() = Pulse.age(java.time.LocalDate.now())

    fun swaps(c: Context): Map<String, Int> = c.getSharedPreferences("gym", 0).all.filterKeys { it.startsWith("swap:") }.map { it.key.substring(5) to it.value as Int }.toMap()
    fun prefer(c: Context, m: Plan.Move) { c.getSharedPreferences("gym", 0).edit().putInt("swap:" + m.slot, m.version).apply() }

    /** The app or the notification service just started: carry on with a workout that was interrupted. */
    @JvmStatic fun wake(c: Context) {
        ctx = c.applicationContext
        if (id != 0L) return
        val name = arrayOfNulls<String>(1); val s = store.openSession(name) ?: return
        val l = store.lifts(s[0]); val lastDone = l.lastOrNull()?.end ?: s[0]
        val p = Plan.day(name[0], swaps(ctx))
        if (p == null || System.currentTimeMillis() / 1000 - lastDone > 5400) { if (l.isEmpty()) store.dropSession(s[0]) else store.endSession(s[0], lastDone, average(l), l.maxOf { it.top }); return }
        Log.i(TAG, "carrying on with a workout")
        if (Live.gym == null) Live.gym = readGym(ctx)
        plan = p; sets.clear(); sets.addAll(l); id = s[0]; watchFrom = s[1]; active = System.currentTimeMillis()
        go(nextAfter(max(0, p.moves.indexOfFirst { it.slot == l.lastOrNull()?.slot })))
        run()
    }

    private fun average(l: List<Plan.Lift>) = l.filter { it.hr > 0 }.let { if (it.isEmpty()) -1 else it.map { x -> x.hr }.average().roundToInt() }

    fun start(c: Context, day: Plan.Day) {
        ctx = c.applicationContext
        if (id != 0L) { open = true; return }
        plan = day; sets.clear(); just = null; setFrom = 0; restTo = 0; sum = 0; count = 0; top = -1; watchFrom = 0
        id = System.currentTimeMillis() / 1000; active = System.currentTimeMillis()
        store.openSession(id, day.key)
        go(0); open = true
        run()
    }

    private fun run() {
        Training.on(ctx)
        main.removeCallbacks(beat); main.post(beat)
        askWatch()
    }

    // ---- the watch: it goes into workout mode, so it measures the heart every second

    fun askWatch() {
        if (link.state() != WatchLink.State.READY) { watch = Watch.AWAY; return }
        watch = Watch.ASKING; val mine = id
        val ok = link.send(Protocol.ASK_WORKOUT) { d ->
            if (id != mine || id == 0L) return@send
            val s = Protocol.workoutState(d); Log.i(TAG, "watch workout state $s")
            if (s == Protocol.IDLE) startWatch() else watch = if (s < 0) Watch.AWAY else if (watchFrom == 0L) Watch.BUSY else if (s == Protocol.PAUSED) Watch.PAUSED else Watch.ON
        }
        if (!ok) watch = Watch.AWAY
    }

    private fun startWatch() {
        val t = System.currentTimeMillis() / 1000; val mine = id; val f = Protocol.workout(Protocol.START, t)
        link.send(f[0])
        link.send(f[1]) { d ->
            if (id != mine || id == 0L) { if (d != null) endWatch(t); return@send }
            if (d == null) watch = Watch.AWAY else { watchFrom = t; store.sessionWatch(id, t); watch = Watch.ON }
        }
    }

    private fun endWatch(from: Long) { for (f in Protocol.workout(Protocol.FINISH, from)) link.send(f) }

    @JvmStatic fun onReady() { if (id != 0L) askWatch() }
    @JvmStatic fun onWatchEnded() { if (id != 0L && (watch == Watch.ON || watch == Watch.PAUSED)) { watch = Watch.ENDED; watchFrom = 0; heart = -1; store.sessionWatch(id, 0) } }
    /** Paused or continued on the watch: it doesn't measure the heart while paused, but the workout here goes on. */
    @JvmStatic fun onPaused(s: Int) {
        if (id == 0L) return
        if (s == Protocol.PAUSED && watch == Watch.ON) { watch = Watch.PAUSED; heart = -1 } else if (s == Protocol.GOING && watch == Watch.PAUSED) watch = Watch.ON
    }
    @JvmStatic fun onHeart(hr: Int) {
        if (id == 0L || hr < 30 || hr > 240) return
        heart = hr; heartAt = System.currentTimeMillis(); sum += hr; count++; top = max(top, hr)
        if (setFrom > 0) { setSum += hr; setCount++; setTop = max(setTop, hr) }
        // the heart, and the watch after it, peak a little after the last rep: that still belongs to the set
        else just?.let { l -> if (hr > l.top && heartAt / 1000 - l.end <= AFTER) replace(l, l.kg, l.reps, hr) }
    }
    @JvmStatic fun onService() { if (id == 0L) Training.off(ctx) else tell() }

    // ---- every second

    private val beat = object : Runnable {
        override fun run() {
            if (id == 0L) return
            now = System.currentTimeMillis()
            main.postDelayed(this, 1000 - now % 1000)
            if (link.state() != WatchLink.State.READY) { watch = Watch.AWAY }
            else if (watch == Watch.ON && link.free()) for (f in Protocol.second((now / 1000 - watchFrom).toInt().coerceIn(0, 6 * 3600 - 1))) link.send(f)
            if (now - heartAt > 8000) heart = -1
            if (restTo > 0) {
                val s = ((now - restFrom) / 1000).toInt()
                if (resting == null && !byHand && s >= AFTER && watch == Watch.ON && Nudge.on(ctx, Nudge.REST)) resting = Coach.Rest((restAll / 1000).toInt(), sets.lastOrNull()?.top ?: -1, age)
                val r = resting
                if (r != null) { val v = r.now(s, if (watch == Watch.ON) heart else -1); if (v != Coach.REST) endRest(v == Coach.GO && heart in 1..r.high) } else if (restTo <= now) endRest(false)
            }
            if (goAt > 0 && now - goAt > 45_000) { goAt = 0; val m = move; if (setFrom == 0L && !finished && m != null && m.kind != Plan.WALK && Nudge.on(ctx, Nudge.REST)) { buzz(300); val s = (now - restFrom) / 1000; link.notify("Resting ${s / 60}:${"%02d".format(java.util.Locale.ROOT, s % 60)}", "\nTime for set ${done(m).size + 1} of ${m.sets}", Protocol.ICON_OTHER) } }
            val m = move
            if (setFrom > 0 && m != null && m.kind == Plan.HOLD) {
                val marks = listOf(m.lo, m.hi).distinct()
                if (told < marks.size && (now - setFrom) / 1000 >= marks[told]) { told++; buzz(if (told == marks.size) 600 else 200) }
            }
            if (setFrom > 0 && m != null && m.parts.isNotEmpty() && now - partFrom >= m.parts[part].seconds * 1000L) { buzz(if (part == m.parts.size - 1) 600 else 250); nextPart() }
            if (now - active > 90 * 60_000) { Log.i(TAG, "workout forgotten, closing it"); finish(); summary = null }
        }
    }

    private fun endRest(calm: Boolean) { restTo = 0; resting = null; goAt = now; restOver(if (calm) heart else -1) }

    private fun restOver(calm: Int) {
        val m = move ?: return
        buzz(500); tell()
        if (calm > 0 && m.kind != Plan.WALK) link.notify("Go, heart at $calm", "\nSet ${done(m).size + 1} of ${m.sets}, ${m.name}" + if (m.kind == Plan.WEIGHT) ", ${Plan.kg(kg)} kg" else "", Protocol.ICON_OTHER)
        else link.notify(if (m.kind == Plan.WALK) m.name else "Set ${done(m).size + 1} of ${m.sets}", if (m.kind == Plan.WALK) "" else m.name + if (m.kind == Plan.WEIGHT) ", ${Plan.kg(kg)} kg" else "", Protocol.ICON_OTHER)
    }

    private fun buzz(ms: Long) = ctx.getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(VibrationEffect.createOneShot(ms, 255), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))

    /** Keeps the notification in step. */
    private fun tell() {
        val m = move ?: return; val n = "set ${done(m).size + 1} of ${m.sets}"
        if (finished) Training.show(ctx, "All done", "Tap to finish your workout", id * 1000, 0, null)
        else if (setFrom > 0 && m.parts.isNotEmpty()) { val p = m.parts[part]; Training.show(ctx, p.name, p.how, 0, partFrom + p.seconds * 1000L, if (part == m.parts.size - 1) "${m.name} done" else "Next part") }
        else if (setFrom > 0) Training.show(ctx, m.name, n.replaceFirstChar { it.uppercase() }, setFrom, 0, "Set done")
        else if (restTo > 0) Training.show(ctx, "Rest", "Next: ${m.name}, $n", 0, restTo, "Start set now")
        else if (m.parts.isNotEmpty()) Training.show(ctx, "Ready: ${m.name}", m.aim(), id * 1000, 0, "Start ${m.name.lowercase()}")
        else Training.show(ctx, "Ready: ${m.name}", n.replaceFirstChar { it.uppercase() }, id * 1000, 0, "Start set")
    }

    // ---- buttons

    /** This exercise if it has sets left, otherwise the next one that has, going round. The cool-down waits until the lifting is done. */
    private fun nextAfter(i: Int): Int {
        val l = plan!!.moves; if (left(l[i])) return i
        val open = l.indices.map { (i + it) % l.size }.filter { left(l[it]) }
        return open.firstOrNull { l[it].kind != Plan.WALK } ?: open.firstOrNull() ?: i
    }
    fun skipWarmup() = go(nextAfter(1))

    fun go(i: Int) {
        if (setFrom > 0) return
        at = i; val m = move ?: return
        kg = done(m).lastOrNull { it.move == m.name }?.kg ?: planned(m).let { if (it < 0) Plan.firstWeight(m) else it }
        active = System.currentTimeMillis()
        if (id != 0L) tell()
    }

    fun swap(m: Plan.Move) {
        prefer(ctx, m)
        val p = Plan.day(plan!!.key, swaps(ctx)) ?: return
        plan = p; go(at)
    }

    /** The one button on the notification: whatever the big button on the page would do now. */
    @JvmStatic fun press() {
        if (id == 0L || System.currentTimeMillis() - active < 1000) return // the second half of a double tap
        if (setFrom == 0L) { if (!finished) startSet() } else if (move?.parts?.isNotEmpty() == true) nextPart() else doneSet()
    }

    fun startSet() {
        setFrom = System.currentTimeMillis(); now = setFrom; active = setFrom; restTo = 0; resting = null; goAt = 0; just = null; told = 0; setSum = 0; setCount = 0; setTop = -1; part = 0; partFrom = setFrom
        tell()
    }

    /** On to the next part of the warm-up or cool-down; after the last one it is done. */
    fun nextPart() {
        val m = move ?: return; if (setFrom == 0L) return
        if (part >= m.parts.size - 1) { doneSet(); return }
        part++; partFrom = System.currentTimeMillis(); now = partFrom; active = partFrom; tell()
    }

    fun cancelSet() { setFrom = 0; tell() }

    fun doneSet() {
        val m = move ?: return; val t = System.currentTimeMillis()
        if (setFrom == 0L || t - setFrom < 1000) return // the second half of a double tap
        val seconds = ((t - setFrom) / 1000).toInt()
        val l = Plan.Lift().also {
            it.start = setFrom / 1000; it.end = t / 1000; it.session = id; it.slot = m.slot; it.move = m.name; it.kind = m.kind; it.kg = if (m.kind == Plan.WEIGHT) kg else 0.0
            it.reps = when (m.kind) { Plan.HOLD -> seconds; Plan.WALK -> max(1, (seconds / 60f).roundToInt()); else -> Plan.guess(m, last(m), done(m).size, kg) }
            it.hr = if (setCount > 0) (setSum.toFloat() / setCount).roundToInt() else -1; it.top = setTop
        }
        store.putLift(l); sets.add(l); just = l; setFrom = 0; active = t
        if (!finished) {
            if (!left(m)) go(nextAfter(at))
            if (m.rest() > 0 && move?.kind != Plan.WALK) { restAll = m.rest() * 1000L; restTo = t + restAll; restFrom = t; byHand = false; resting = null; goAt = 0 }
        }
        now = t; tell()
    }

    /** Corrects a set. reps 0 removes it. */
    fun change(l: Plan.Lift, kg: Double, reps: Int) {
        val i = sets.indexOfFirst { it.start == l.start }; if (i < 0) return
        active = System.currentTimeMillis()
        if (reps > 0) replace(sets[i], kg, reps, sets[i].top) else { store.dropLift(l.start); sets.removeAt(i); if (just?.start == l.start) just = null; tell() }
    }

    private fun replace(l: Plan.Lift, kg: Double, reps: Int, top: Int) {
        val i = sets.indexOfFirst { it.start == l.start }; if (i < 0) return
        val n = Plan.Lift().also { it.session = l.session; it.start = l.start; it.end = l.end; it.slot = l.slot; it.move = l.move; it.kind = l.kind; it.hr = l.hr; it.top = top; it.kg = kg; it.reps = reps }
        store.putLift(n); sets[i] = n; if (just?.start == l.start) just = n
    }

    fun rest(more: Int) { if (restTo == 0L) return; byHand = true; resting = null; restTo = max(now + 1000, restTo + more * 1000L); restAll = max(restAll, restTo - now); tell() }
    fun skipRest() { restTo = 0; resting = null; goAt = 0; tell() }

    fun finish() {
        if (id == 0L) return
        val s = id; val last = sets.lastOrNull()
        if (last == null) store.dropSession(s)
        else {
            val end = if (System.currentTimeMillis() - active > 30 * 60_000) last.end else System.currentTimeMillis() / 1000
            val p = Plan.Past().also { it.start = s; it.end = end; it.plan = plan!!.key; it.hr = if (count > 0) (sum.toFloat() / count).roundToInt() else average(sets); it.top = max(top, sets.maxOf { x -> x.top }); it.lifts.addAll(sets) }
            store.endSession(s, end, p.hr, p.top); summary = p
        }
        if (watchFrom > 0 && link.state() == WatchLink.State.READY) endWatch(watchFrom)
        id = 0; setFrom = 0; restTo = 0; resting = null; goAt = 0; just = null; watchFrom = 0; heart = -1; watch = Watch.AWAY; open = false; sets.clear(); plan = null
        main.removeCallbacks(beat); Training.off(ctx)
        reload(ctx)
    }

    fun drop(c: Context, p: Plan.Past) { Store.get(c).dropSession(p.start); summary = null; reload(c) }

    fun reload(c: Context) { val app = c.applicationContext; worker.execute { val g = readGym(app); main.post { Live.gym = g } } }
}

internal fun readGym(c: Context): GymData {
    val p = c.getSharedPreferences("coach", 0); val now = p.getString("easeDay", "") == java.time.LocalDate.now().toString()
    return GymData(Store.get(c).sessions(System.currentTimeMillis() / 1000 - 200 * 86400), if (now) p.getInt("ease", 0) else Coach.FULL, if (now) p.getString("why", "")!! else "")
}

/** Remembers how hard to train today, for the weights on the Gym page. */
internal fun keepReady(c: Context, days: List<Body.Day>) { val r = Coach.ready(days); c.getSharedPreferences("coach", 0).edit().putString("easeDay", days.last().date.toString()).putInt("ease", r.level).putString("why", r.why).apply() }
