package app.mywatch

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.*
import kotlinx.coroutines.launch

/** The last seven days for the Sleep and Activity pages. stages and hearts belong to the night of the same day. */
internal class Week(val days: List<Body.Day>, val stages: List<List<Block>>, val hearts: List<List<Int>>, val ridesAllowed: Boolean)

/** One piece of a night. lane: 0 awake, 1 dreaming, 2 light, 3 deep. */
internal class Block(val from: Long, val to: Long, val lane: Int)

internal fun blocks(n: Body.Sleep?, stages: List<History.Stage>): List<Block> {
    if (n == null) return emptyList()
    val out = ArrayList<Block>(); var at = n.start
    for (s in stages) {
        if (s.time < n.start || s.time >= n.end || s.stage == History.START || s.stage == History.END) continue
        if (s.time - at >= 60) out += Block(at, s.time, 0) // the watch thought the night was over, then it went on
        val end = s.time + 60L * s.minutes
        out += Block(s.time, end, when (s.stage) { History.AWAKE -> 0; History.REM -> 1; History.DEEP -> 3; else -> 2 })
        at = max(at, end)
    }
    return out
}

/** Heart rate through the night in steps of ten minutes; -1 where there is none. */
internal fun heartAsleep(n: Body.Sleep?, minutes: List<History.Minute>): List<Int> {
    if (n == null) return emptyList()
    val l = minutes.filter { it.hr > 0 && it.time >= n.start && it.time <= n.end }.groupBy { ((it.time - n.start) / 600).toInt() }
    return (0..((n.end - n.start) / 600).toInt()).map { i -> l[i]?.map { it.hr }?.average()?.roundToInt() ?: -1 }
}

/** 0 to 1 each time key changes: charts draw themselves in when a page or day opens. */
@Composable internal fun grown(key: Any?, ms: Int = 500, wait: Int = 60): Float {
    if (!moves()) return 1f
    val p = remember(key) { Animatable(0f) }
    LaunchedEffect(key, Live.entered) { if (Live.entered) p.animateTo(1f, tween(ms, wait, FastOutSlowInEasing)) }
    return p.value
}

private fun DateOf(d: LocalDate, pattern: String) = d.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))

// ---- parts both pages use

/** Title, day picker and content. Everything below the picker belongs to the chosen day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun DayPage(a: MainActivity, pad: PaddingValues, title: String, under: (Body.Day, Boolean) -> String, ring: Color, share: (Body.Day) -> Float, spoken: (Body.Day) -> String,
                                content: @Composable ColumnScope.(Week, Int, (Int) -> Unit) -> Unit) {
    val today = LocalDate.now()
    var chosen by rememberSaveable(today.toString()) { mutableIntStateOf(6) }
    val scroll = rememberScrollState(); val scope = rememberCoroutineScope(); val w = Live.week
    PullToRefreshBox(Live.syncing, { a.readWatch() }, Modifier.fillMaxSize().background(Bg).padding(top = pad.calculateTopPadding())) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = pad.calculateBottomPadding() + 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.padding(top = 12.dp, start = 4.dp)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                if (w != null) Text(under(w.days[chosen], chosen == 6), color = Dim, style = MaterialTheme.typography.bodyMedium)
            }
            if (w == null) return@Column
            Row(Modifier.fillMaxWidth()) { w.days.forEachIndexed { i, d -> DayButton(d, i == chosen, ring, share(d), spoken(d), Modifier.weight(1f)) { chosen = i } } }
            content(w, chosen) { chosen = it; scope.launch { if (moves()) scroll.animateScrollTo(0) else scroll.scrollTo(0) } }
            val t = Live.today
            Text(if (Live.syncing) "Reading your watch…" else if (t == null || t.syncedAt == 0L) "Not read from the watch yet" else "Read from your watch ${ago(t.syncedAt)}. Pull down to read it again.", Modifier.fillMaxWidth().padding(4.dp), color = Dim, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable private fun DayButton(d: Body.Day, on: Boolean, ring: Color, share: Float, spoken: String, m: Modifier, pick: () -> Unit) {
    val back by animateColorAsState(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, label = "day")
    val fill by animateFloatAsState(share.coerceIn(0f, 1f), if (moves()) spring(1f, 200f) else snap(), label = "share")
    val said = DateOf(d.date, "EEEE d MMMM") + ", " + spoken
    Column(m.clip(RoundedCornerShape(20.dp)).background(back).selectable(on, role = Role.Tab, onClick = pick).semantics { contentDescription = said }.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(DateOf(d.date, "EEE"), Modifier.clearAndSetSemantics { }, color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else Dim, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        Box(Modifier.size(36.dp).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val s = 3.dp.toPx(); val at = Offset(s / 2, s / 2); val box = Size(size.width - s, size.height - s)
                drawArc(if (on) Color(0xFF7A5420) else Raised, 0f, 360f, false, at, box, style = Stroke(s))
                if (fill > 0.01f) drawArc(ring, -90f, 360f * fill, false, at, box, style = Stroke(s, cap = StrokeCap.Round))
            }
            Text("${d.date.dayOfMonth}", color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else Ink, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable internal fun Panel(m: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Surface(m.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = Card) { Column(Modifier.padding(18.dp), content = content) }

@Composable internal fun Quiet(s: String, m: Modifier = Modifier) = Text(s, m, color = Dim, style = MaterialTheme.typography.bodyMedium)

@Composable internal fun Gap(h: Int) = Spacer(Modifier.height(h.dp))

/** One bar, from bottom (0) to top (1). */
private class Bar(val from: Float, val to: Float, val color: Color)

/** Seven days side by side; tap one to open it. ticks: height and name. */
@Composable private fun WeekBars(days: List<Body.Day>, chosen: Int, pick: (Int) -> Unit, ticks: List<Pair<Float, String>>, goal: Float?, fromBottom: Boolean, spoken: (Body.Day) -> String, bars: (Body.Day) -> List<Bar>) {
    val grow = grown(Unit, 600, 120); val m = rememberTextMeasurer(); val small = MaterialTheme.typography.labelMedium.copy(color = Dim)
    Row(Modifier.fillMaxWidth().height(196.dp)) {
        val names = remember(ticks) { ticks.map { m.measure(it.second, small) } }
        val wide = with(androidx.compose.ui.platform.LocalDensity.current) { (names.maxOfOrNull { it.size.width } ?: 0).toDp() + 8.dp }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Canvas(Modifier.fillMaxSize().padding(bottom = 32.dp, top = 8.dp)) {
                val left = wide.toPx(); val col = (size.width - left) / days.size; val w = min(20.dp.toPx(), col * 0.5f)
                drawRoundRect(Raised, Offset(left + col * chosen + 2.dp.toPx(), -8.dp.toPx()), Size(col - 4.dp.toPx(), size.height + 38.dp.toPx()), CornerRadius(14.dp.toPx()))
                ticks.forEachIndexed { i, t ->
                    val y = size.height * (1 - t.first)
                    drawLine(Color(0xFF333A40), Offset(left, y), Offset(size.width, y), 1.dp.toPx())
                    drawText(names[i], topLeft = Offset(0f, y - names[i].size.height / 2f))
                }
                days.forEachIndexed { i, d ->
                    val x = left + col * (i + 0.5f) - w / 2; val l = bars(d)
                    l.forEachIndexed { n, b ->
                        val mid = if (fromBottom) 0f else (b.from + b.to) / 2
                        val lo = mid + (b.from - mid) * grow; val hi = mid + (b.to - mid) * grow
                        val gap = if (fromBottom && n > 0) 2.dp.toPx() else 0f
                        val h = max(size.height * (hi - lo) - gap, if (b.to > b.from && grow > 0) 3.dp.toPx() else 0f)
                        val r = CornerRadius(min(5.dp.toPx(), h / 2)); val flat = if (fromBottom) CornerRadius.Zero else r; val top = if (fromBottom && n < l.size - 1) CornerRadius.Zero else r
                        val y = size.height * (1 - lo) - gap - h
                        drawPath(Path().apply { addRoundRect(RoundRect(Rect(x, y, x + w, y + h), top, top, flat, flat)) }, b.color, alpha = if (i == chosen) 1f else 0.62f)
                    }
                }
                if (goal != null) { val y = size.height * (1 - goal); drawLine(Amber, Offset(left, y), Offset(size.width, y), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()))) }
            }
            Row(Modifier.fillMaxSize().padding(start = wide)) {
                days.forEachIndexed { i, d ->
                    val said = DateOf(d.date, "EEEE") + ", " + spoken(d)
                    Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp)).selectable(i == chosen, role = Role.Tab) { pick(i) }.semantics { contentDescription = said }, contentAlignment = Alignment.BottomCenter) {
                        Text(DateOf(d.date, "EEE"), Modifier.padding(bottom = 8.dp).clearAndSetSemantics { }, color = if (i == chosen) Ink else Dim, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun Legend(vararg l: Pair<Color, String>) = FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    for ((c, s) in l) Row(verticalAlignment = Alignment.CenterVertically) { Box(if (c == Amber) Modifier.size(14.dp, 2.dp).background(c) else Modifier.size(8.dp).background(c, CircleShape)); Quiet("  $s") }
}

/** Something that happened, with an optional button to correct it. */
@Composable private fun Entry(icon: Int, tint: Color, title: String, detail: String, action: String? = null, act: () -> Unit = {}, more: @Composable () -> Unit = {}) = Panel {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(44.dp).background(Raised, CircleShape), contentAlignment = Alignment.Center) { Icon(painterResource(icon), null, Modifier.size(24.dp), tint = tint) }
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium); Quiet(detail) }
        if (action != null) FilledTonalButton(act, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 16.dp), colors = ButtonDefaults.filledTonalButtonColors(containerColor = Raised, contentColor = Ink)) { Text(action, maxLines = 1) }
    }
    more()
}

@Composable internal fun Fact(name: String, value: String, note: String = "") = Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) { Quiet(name, Modifier.weight(1f)); Text(value, style = MaterialTheme.typography.titleMedium) }
    if (note.isNotEmpty()) Quiet(note)
}

/** Remembers what the user said about a nap, walk or ride, then works the day out again. */
private fun mark(a: MainActivity, time: Long, said: String?) { val c = a.applicationContext; worker.execute { Store.get(c).mark(time, said) }; load(a) }

@Composable private fun rolled(v: Int): Int { val n by animateIntAsState(v, if (moves()) tween(450, easing = FastOutSlowInEasing) else snap(), label = "number"); return n }

// ---- sleep

private val LANES = listOf("Awake" to Orange, "Dreaming" to Teal, "Light" to Sky, "Deep" to Deep)

@Composable internal fun SleepPage(a: MainActivity, pad: PaddingValues) = DayPage(a, pad, "Sleep", { d, today -> if (today) "Last night" else "The night before " + DateOf(d.date, "EEEE, d MMMM") },
    Sky, { (it.night?.asleep() ?: 0) / 420f }, { if (it.night == null) "no night recorded" else Body.hm(it.night.asleep()) + " asleep" }) { w, i, pick ->
    val d = w.days[i]; val n = d.night
    Panel {
        Title(R.drawable.ic_bedtime, Sky, "Asleep", if (n == null) "" else "${clock(n.start)} – ${clock(n.end)}")
        Text(if (n == null) "–" else Body.hm(rolled(n.asleep())), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.displayMedium)
        Text(Body.verdict(d), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium)
        if (n != null && w.stages[i].isNotEmpty()) { Gap(18); Night(n, w.stages[i]); Gap(10); Quiet("Deep and dreaming are the watch’s estimates.") }
    }
    if (n != null && n.hr > 0) Panel {
        val low = w.hearts[i].filter { it > 0 }.minOrNull()
        Title(R.drawable.ic_favorite, Rose, "Heart rate asleep", if (low != null) "lowest $low" else "")
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Bottom) { Text("${rolled(n.hr)}", style = MaterialTheme.typography.headlineLarge); Quiet(" bpm on average", Modifier.padding(bottom = 4.dp)) }
        Line(w.hearts[i], Rose, Modifier.padding(top = 12.dp), 56.dp, grown(i))
        Row(Modifier.padding(top = 6.dp)) { Quiet(clock(n.start), Modifier.weight(1f)); Quiet(clock(n.end)) }
    }
    if (n != null) VitalsNight(i, n.start, n.end)
    for (s in d.naps) Entry(R.drawable.ic_bedtime, if (s.dismissed) Dim else Orange, if (s.dismissed) "Not sleep" else "Nap, " + Body.hm(s.asleep()),
        "${clock(s.start)} – ${clock(s.end)}" + if (s.dismissed || s.hr < 0) "" else if (s.sure) "\nHeart rate looks like sleep" else "\nNot sure this was sleep",
        if (s.dismissed) "I slept" else "I was awake", { mark(a, s.start, if (s.dismissed) null else "awake") })
    SleepWeek(w, i, pick)
}

/** The night from left to right, each kind of sleep on its own line. */
@Composable private fun Night(n: Body.Sleep, l: List<Block>) {
    val grow = grown(n.start, 650); val total = listOf(n.awake, n.rem, n.light, n.deep)
    val said = LANES.mapIndexed { i, x -> x.first + " " + Body.hm(total[i]) }.joinToString(", ")
    Row(Modifier.semantics(true) { contentDescription = said }) {
        Column(Modifier.width(96.dp).clearAndSetSemantics { }) {
            LANES.forEachIndexed { i, x -> Column(Modifier.height(44.dp), verticalArrangement = Arrangement.Center) { Text(x.first, style = MaterialTheme.typography.labelLarge); Text(Body.hm(total[i]), color = Dim, style = MaterialTheme.typography.labelMedium) } }
        }
        Column(Modifier.weight(1f)) {
            Canvas(Modifier.fillMaxWidth().height(176.dp)) {
                val lane = size.height / 4; val bar = 22.dp.toPx(); val span = (n.end - n.start).toFloat()
                for (i in 0..3) drawRoundRect(Raised, Offset(0f, lane * i + (lane - bar) / 2), Size(size.width, bar), CornerRadius(6.dp.toPx()), alpha = 0.55f)
                clip(size.width * grow) {
                    l.forEachIndexed { i, b ->
                        val x = size.width * (b.from - n.start) / span; val e = size.width * min(1f, (b.to - n.start) / span)
                        if (i > 0) { val p = l[i - 1].lane; if (p != b.lane) drawLine(Color(0xFF5A646A), Offset(x, lane * (min(p, b.lane) + 0.5f) + bar / 2), Offset(x, lane * (max(p, b.lane) + 0.5f) - bar / 2), 1.dp.toPx()) }
                        val w = max(e - x, 2.dp.toPx())
                        drawRoundRect(LANES[b.lane].second, Offset(x, lane * b.lane + (lane - bar) / 2), Size(w, bar), CornerRadius(min(5.dp.toPx(), w / 2)))
                    }
                }
            }
            Row { Text(clock(n.start), Modifier.weight(1f), color = Dim, style = MaterialTheme.typography.labelMedium); Text(clock(n.end), color = Dim, style = MaterialTheme.typography.labelMedium) }
        }
    }
}

private inline fun DrawScope.clip(right: Float, draw: DrawScope.() -> Unit) { drawContext.canvas.save(); drawContext.canvas.clipRect(0f, 0f, right, size.height); draw(); drawContext.canvas.restore() }

@Composable private fun SleepWeek(w: Week, i: Int, pick: (Int) -> Unit) = Panel {
    val z = ZoneId.systemDefault()
    fun hour(d: Body.Day, t: Long) = (t - d.date.minusDays(1).atTime(15, 0).atZone(z).toEpochSecond()) / 3600f // hours after 3 pm the day before
    val nights = w.days.filter { it.night != null }
    Title(R.drawable.ic_bar_chart, Blue, "Your week")
    val shown = w.days.flatMap { d -> (listOfNotNull(d.night) + d.naps.filter { !it.dismissed }).flatMap { listOf(hour(d, it.start), min(24f, hour(d, it.end))) } }
    if (shown.isNotEmpty()) {
        val lo = floor(shown.min() / 3) * 3; val hi = ceil(shown.max() / 3) * 3; val step = if (hi - lo > 12) 6 else 3
        fun up(h: Float) = 1 - (min(24f, h) - lo) / (hi - lo)
        val ticks = (0..24 step 3).filter { it >= lo && it <= hi && (it + 3) % step == 0 }.map { val h = (15 + it) % 24; up(it.toFloat()) to "${if (h % 12 == 0) 12 else h % 12} ${if (h < 12) "am" else "pm"}" }
        Gap(14)
        WeekBars(w.days, i, pick, ticks, null, false, { if (it.slept() == 0) "nothing recorded" else Body.hm(it.slept()) + " with naps" }) { d ->
            d.naps.filter { !it.dismissed }.map { Bar(up(hour(d, it.end)), up(hour(d, it.start)), Orange) } + listOfNotNull(d.night).map { Bar(up(hour(d, it.end)), up(hour(d, it.start)), Blue) }
        }
        if (w.days.any { d -> d.naps.any { !it.dismissed } }) Legend(Blue to "Night", Orange to "Nap") else Legend(Blue to "Night")
    }
    if (nights.size < 3) { Gap(12); Quiet("Wear the watch for a few more nights and your pattern will show here."); return@Panel }
    val short = nights.count { it.night.asleep() < 420 }
    val beds = nights.sortedBy { hour(it, it.night.start) }; val wakes = nights.sortedBy { hour(it, it.night.end) }
    val swing = ((hour(beds.last(), beds.last().night.start) - hour(beds.first(), beds.first().night.start)) * 60).roundToInt()
    Fact("Average night", Body.hm(nights.sumOf { it.night.asleep() } / nights.size), if (short == 0) "None were under 7 hours" else "$short of ${nights.size} were under 7 hours")
    Fact("Bedtime", clock(beds.first().night.start) + " – " + clock(beds.last().night.start), if (swing > 120) "That swing of ${Body.hm(swing)} is the main thing to fix" else "Nicely steady")
    Fact("Wake-up", clock(wakes.first().night.end) + " – " + clock(wakes.last().night.end))
}

// ---- activity

private fun walked(d: Body.Day) = d.steps - d.rideSteps

@Composable internal fun ActivityPage(a: MainActivity, pad: PaddingValues) = DayPage(a, pad, "Activity", { d, today -> if (today) "Today" else DateOf(d.date, "EEEE, d MMMM") },
    Amber, { walked(it) / GOAL.toFloat() }, { "${walked(it)} steps" }) { w, i, pick ->
    val d = w.days[i]; val n = walked(d); val today = i == 6
    Panel {
        Title(R.drawable.ic_directions_walk, Amber, "Steps", if (n >= GOAL) "Goal reached" else "${number(GOAL - n)} ${if (today) "to go" else "short"}")
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Bottom) { Text(number(rolled(n)), style = MaterialTheme.typography.displayMedium); Quiet("  of ${number(GOAL)}", Modifier.padding(bottom = 8.dp)) }
        val share by animateFloatAsState((n / GOAL.toFloat()).coerceIn(0f, 1f), if (moves()) spring(0.9f, 160f) else snap(), label = "goal")
        Canvas(Modifier.padding(top = 10.dp).fillMaxWidth().height(12.dp).clip(CircleShape)) { drawRect(Raised); if (share > 0.001f) drawRoundRect(Amber, size = Size(max(size.width * share.coerceAtMost(1f), size.height), size.height), cornerRadius = CornerRadius(size.height / 2)) }
        if (n > 0) { Gap(20); Hours(d) }
        if (d.rideSteps > 0) { Gap(10); Quiet("${number(d.rideSteps)} more were counted on the bike and left out") }
    }
    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel(Modifier.weight(1f).fillMaxHeight()) { Title(R.drawable.ic_schedule, Teal, "Walking"); Text(Body.hm(rolled(d.walkMinutes)), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.headlineSmall); Quiet("at a proper pace") }
        Panel(Modifier.weight(1f).fillMaxHeight()) { Title(R.drawable.ic_favorite, Rose, "Resting"); Text(if (d.restHr > 0) "about ${rolled(d.restHr)}" else "–", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.headlineSmall); Quiet("heart beats a minute") }
    }
    VitalsDay(i)
    if (!w.ridesAllowed) Panel { Title(R.drawable.ic_directions_bike, Orange, "Bike rides"); Gap(6); Quiet("Let your phone notice rides, so they don’t count as steps. No location is used."); Gap(12); Button({ a.askRides() }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Notice my bike rides") } }
    for (x in d.workouts) Entry(R.drawable.ic_fitness_center, Amber, Gym.sport(x), "${clock(x.start)} – ${clock(x.end)}") {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
            for ((v, name) in listOfNotNull(Gym.length(x.seconds) to "long", "${x.kcal}" to "kcal", if (x.hr > 0) "${x.hr}" to "average bpm" else null, if (x.topHr > 0) "${x.topHr}" to "highest" else null))
                Column(Modifier.weight(if (name == "long") 1.4f else 1f)) { Text(v, style = MaterialTheme.typography.titleMedium, maxLines = 1); Text(name, color = Dim, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
        }
        if (x.beats.count { it.toInt() != 0 } > 5) Line(x.beats.map { if (it.toInt() == 0) -1 else it.toInt() and 255 }, Amber, Modifier.padding(top = 14.dp), 56.dp, grown(x.start))
    }
    for (s in d.stretches.sortedWith(compareBy<Body.Stretch> { it.kind != Body.WORKOUT }.thenByDescending { it.start })) {
        val ride = s.kind == Body.RIDE
        Entry(if (ride) R.drawable.ic_directions_bike else if (s.kind == Body.WORKOUT) R.drawable.ic_directions_run else R.drawable.ic_directions_walk, if (ride) Orange else if (s.kind == Body.WORKOUT) Amber else Blue,
            if (ride) "On the bike" else if (s.kind == Body.WORKOUT) "Workout" else "Walk", "${clock(s.start)} – ${clock(s.end)}\n${number(s.steps)} steps" + if (s.topHr > 0) ", heart up to ${s.topHr}" else "",
            if (ride) "I walked" else "On bike", { mark(a, s.start, if (s.marked) null else if (ride) "walk" else "ride") })
    }
    StepsWeek(w, i, pick)
}

/** Steps in each hour of the day. */
@Composable private fun Hours(d: Body.Day) {
    val grow = grown(d.date, 550); val top = max(d.hours.max(), 200); val best = d.hours.indices.maxBy { d.hours[it] }
    fun name(h: Int) = "${if (h % 12 == 0) 12 else h % 12} ${if (h % 24 < 12) "am" else "pm"}"
    Canvas(Modifier.fillMaxWidth().height(84.dp).semantics { contentDescription = "Most steps between ${name(best)} and ${name(best + 1)}: ${d.hours[best]}" }) {
        val col = size.width / 24; val w = col - 3.dp.toPx(); val base = size.height - 1.dp.toPx()
        drawLine(Color(0xFF333A40), Offset(0f, base), Offset(size.width, base), 1.dp.toPx())
        d.hours.forEachIndexed { h, n -> if (n > 0) {
            val t = max(base * n / top * grow, 3.dp.toPx()); val r = CornerRadius(min(4.dp.toPx(), t / 2)); val x = col * h + (col - w) / 2
            drawPath(Path().apply { addRoundRect(RoundRect(Rect(x, base - t, x + w, base), r, r, CornerRadius.Zero, CornerRadius.Zero)) }, Blue)
        } }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp).clearAndSetSemantics { }) { for (h in 0..18 step 6) Text(name(h), Modifier.weight(1f), color = Dim, style = MaterialTheme.typography.labelMedium) }
    Quiet("Busiest ${name(best)} to ${name(best + 1)}, ${number(d.hours[best])} steps", Modifier.padding(top = 8.dp))
}

@Composable private fun StepsWeek(w: Week, i: Int, pick: (Int) -> Unit) = Panel {
    Title(R.drawable.ic_bar_chart, Blue, "Your week"); Gap(14)
    val most = max(GOAL, w.days.maxOf { it.steps }); val step = if (most <= 8000) 2000 else if (most <= 16000) 4000 else 8000; val high = (most + step - 1) / step * step
    WeekBars(w.days, i, pick, (0..high step step).map { it / high.toFloat() to if (it == 0) "0" else "${it / 1000}k" }, GOAL / high.toFloat(), true, { "${walked(it)} steps" }) { d ->
        listOfNotNull(if (walked(d) > 0) Bar(0f, walked(d) / high.toFloat(), Blue) else null, if (d.rideSteps > 0) Bar(walked(d) / high.toFloat(), d.steps / high.toFloat(), Orange) else null)
    }
    if (w.days.any { it.rideSteps > 0 }) Legend(Blue to "Walking", Orange to "On the bike", Amber to "Goal ${number(GOAL)}") else Legend(Blue to "Walking", Amber to "Goal ${number(GOAL)}")
    val full = w.days.dropLast(1)
    Fact("Average day", number(full.sumOf { walked(it) } / full.size) + " steps", "The six days before today")
    Fact("Goal reached", "${full.count { walked(it) >= GOAL }} of ${full.size} days")
}
