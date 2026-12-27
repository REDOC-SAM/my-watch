package app.mywatch

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.*
import kotlinx.coroutines.launch

private fun said(d: LocalDate) = d.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
private fun rupees(n: Int) = (if (n < 0) "−₹" else "₹") + number(abs(n))
private val Grid = Color(0xFF333A40)

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun TrendsPage(a: MainActivity, pad: PaddingValues) {
    LaunchedEffect(Live.today, Live.gym) { Trend.load(a, true) }
    var month by rememberSaveable { mutableStateOf(false) }; var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val chart = remember { BringIntoViewRequester() }; val scope = rememberCoroutineScope()
    PullToRefreshBox(Live.syncing, { a.readWatch() }, Modifier.fillMaxSize().background(Bg).padding(top = pad.calculateTopPadding())) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = pad.calculateBottomPadding() + 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.padding(top = 12.dp)) {
                Text("Trends", Modifier.padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                Quiet(if (month) "The last 4 weeks" else "The last 7 days", Modifier.padding(start = 4.dp, bottom = 4.dp))
                Choices(listOf("Week", "Month"), if (month) 1 else 0) { month = it == 1 }
            }
            val d = Trend.data ?: return@Column
            if (d.stuck.isNotEmpty()) StuckCard(d.stuck.values.toList()) { picked = it; scope.launch { chart.bringIntoView() } }
            Muscles(d, month)
            Exercise(d, picked ?: usual(d), Modifier.bringIntoViewRequester(chart)) { picked = it }
            BodyWeight(a, d)
            Nights(d, month); Steps(d, month); Workouts(d, month)
            d.spent?.let { Money(it, d.today, month) }
            Live.today?.review?.let { ReviewCard(it) }
        }
    }
}

/** What to show before anything is chosen: the first exercise of the latest workout, or of the next one planned. */
private fun usual(d: TrendsData): String {
    d.past.firstOrNull()?.lifts?.firstOrNull { it.kind != Plan.WALK }?.let { return it.move }
    val key = (0L..3L).firstNotNullOf { Plan.usual(d.today.plusDays(it).dayOfWeek) }
    return Plan.day(key, d.swaps).first().name
}

// ---- gym

@Composable private fun StuckCard(l: List<Trends.Stuck>, open: (String) -> Unit) = Panel {
    Title(R.drawable.ic_fitness_center, Sky, if (l.size == 1) "One exercise is stuck" else "${l.size} exercises are stuck")
    Quiet("No more weight or reps in the last ${Trends.WORKOUTS} workouts. Lighter days don’t count.", Modifier.padding(top = 6.dp))
    for (s in l) Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(16.dp)).background(Raised).clickable(onClickLabel = "Show its progress") { open(s.move) }.padding(14.dp)) {
        Text(s.move, style = MaterialTheme.typography.titleMedium); Text(s.advice(), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable private fun Muscles(d: TrendsData, month: Boolean) = Panel {
    val z = ZoneId.systemDefault(); val weeks = remember(d) { Trends.weeks(d.past, d.today, z) }; val plan = remember(d) { Trends.planned(d.swaps) }
    val n = remember(d, month) { if (month) Trends.average(d.past, d.today, z) else Trends.sets(d.past, Trends.monday(d.today), d.today, z) }; val all = Trends.MUSCLES.size
    val none = month && weeks == 0
    Title(R.drawable.ic_fitness_center, Amber, "Sets for each muscle", if (!month) "this week" else if (weeks > 0) "a week" else "")
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Bottom) { Text(if (none) "–" else Plan.kg(n[all]), style = MaterialTheme.typography.headlineLarge); Quiet("  of ${Plan.kg(plan[all])} planned", Modifier.padding(bottom = 4.dp)) }
    Quiet(if (month) when (weeks) { 0 -> "Your average shows here after your first full week."; 1 -> "Only one finished week so far, so not an average yet."; else -> "Your average over $weeks finished weeks." }
        else if (n[all] == 0.0) "Nothing yet since Monday. The bars fill as you finish sets." else "Since Monday.")
    Gap(8)
    val grow = grown(month, 500)
    Trends.MUSCLES.forEachIndexed { i, name ->
        Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).semantics(true) { contentDescription = "$name: ${Plan.kg(n[i])} of ${Plan.kg(plan[i])} sets" }, verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.width(118.dp).clearAndSetSemantics { }, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            Canvas(Modifier.weight(1f).height(8.dp)) {
                val r = CornerRadius(size.height / 2); drawRoundRect(Raised, cornerRadius = r)
                val share = (if (plan[i] > 0) n[i] / plan[i] else if (n[i] > 0) 1.0 else 0.0).coerceAtMost(1.0).toFloat() * grow
                if (share > 0) drawRoundRect(Blue, size = Size(max(size.width * share, size.height), size.height), cornerRadius = r)
            }
            Row(Modifier.width(88.dp).clearAndSetSemantics { }, horizontalArrangement = Arrangement.End) { Text(if (none) "–" else Plan.kg(n[i]), style = MaterialTheme.typography.labelLarge); Text(" of ${Plan.kg(plan[i])}", color = Dim, style = MaterialTheme.typography.labelLarge) }
        }
    }
    Gap(6); Quiet("Planned is your own Monday to Friday plan. A second muscle that helps counts as half a set.")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun Exercise(d: TrendsData, move: String, m: Modifier, pick: (String) -> Unit) = Panel(m) {
    val z = ZoneId.systemDefault(); val l = remember(d, move) { Trends.points(move, d.past, d.easy, z) }; var list by remember { mutableStateOf(false) }
    Title(R.drawable.ic_monitoring, Blue, "Exercise progress")
    Gap(12)
    Surface({ list = true }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = Raised) {
        Row(Modifier.heightIn(min = 56.dp).padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(move, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Quiet(times(l.size)) }
            Icon(painterResource(R.drawable.ic_keyboard_arrow_down), "Choose another exercise", tint = Dim)
        }
    }
    Gap(14)
    if (l.isEmpty()) { Text("Your progress will show here", style = MaterialTheme.typography.titleMedium); Gap(2); Quiet("After the first workout: your starting weight and reps. After three: a line, and your personal bests.") }
    else if (l.size < 3) {
        for (p in l) Fact(said(p.day), Trends.said(p.lifts))
        Gap(14); Quiet(if (l.size == 1) "That is your start. The line begins after three workouts." else "One more workout and the line begins.")
    } else Progress(l, move)
    if (list) ModalBottomSheet({ list = false }, sheetState = rememberModalBottomSheetState(true), containerColor = Card) {
        val count = remember(d) { d.past.flatMap { p -> p.lifts.filter { it.kind != Plan.WALK }.map { it.move }.distinct() }.groupingBy { it }.eachCount() }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            val shown = HashSet<String>()
            for (k in Plan.KEYS) { val m = Plan.day(k, d.swaps).moves.filter { it.kind != Plan.WALK && shown.add(it.name) }.map { it.name }; if (m.isNotEmpty()) Choice(Plan.name(k), m, move, count) { pick(it); list = false } }
            val more = count.keys.filter { it !in shown }.sorted(); if (more.isNotEmpty()) Choice("Done before", more, move, count) { pick(it); list = false }
        }
    }
}

private fun times(n: Int) = if (n == 0) "Not done yet" else if (n == 1) "1 workout" else "$n workouts"

@Composable private fun Choice(title: String, moves: List<String>, now: String, count: Map<String, Int>, pick: (String) -> Unit) {
    Text(title, Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp), color = Amber, style = MaterialTheme.typography.titleMedium)
    for (m in moves) Row(Modifier.fillMaxWidth().background(if (m == now) Raised else Color.Transparent).selectable(m == now, role = Role.RadioButton) { pick(m) }.heightIn(min = 52.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(m, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis); if (count[m] != null) Quiet(times(count[m]!!), Modifier.padding(start = 12.dp))
    }
}

/** Three workouts or more: weight and reps on the same dates, one under the other, never two scales in one chart. */
@Composable private fun Progress(every: List<Trends.Point>, move: String) {
    val l = every.takeLast(20); var at by remember(move, l.size) { mutableIntStateOf(l.size - 1) }; val p = l[at.coerceIn(l.indices)]; val weight = p.kind == Plan.WEIGHT
    Text(Trends.said(p.lifts), style = MaterialTheme.typography.titleLarge); Quiet(said(p.day) + if (p.light) ", a lighter day" else "")
    Gap(12)
    val unit = if (weight) "kg" else if (p.kind == Plan.HOLD) "seconds" else "reps"
    Quiet(if (weight) "Heaviest weight, kg" else if (p.kind == Plan.HOLD) "Longest hold, seconds" else "Most reps in a set")
    Dots(l.map { Dot(it.at, it.value(), it.light) }, Blue, 132, if (weight) 10.0 else 6.0, at, !weight, "$move, from ${Plan.kg(l[0].value())} to ${Plan.kg(l.last().value())} $unit over ${l.size} workouts") { at = it }
    if (weight) { Gap(8); Quiet("Most reps at that weight"); Dots(l.map { Dot(it.at, it.reps.toDouble(), it.light) }, Orange, 84, 6.0, at, true, "Reps, from ${l[0].reps} to ${l.last().reps}") { at = it } }
    if (l.any { it.light }) { Gap(8); Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(10.dp).border(2.dp, Dim, CircleShape)); Quiet("  A lighter day, not counted as a step back") } }
    if (every.size > l.size) Quiet("The latest ${l.size} of ${every.size} workouts")
    val best = Trends.best(every); val most = Trends.most(every)
    if (weight) { Fact("Heaviest", "${Plan.kg(best.kg)} kg × ${best.reps}", "First on ${said(best.day)}"); Fact("Most reps in a set", "${most.reps} with ${Plan.kg(most.kg)} kg") }
    else Fact(if (p.kind == Plan.HOLD) "Longest" else "Most reps in a set", if (p.kind == Plan.HOLD) "${best.reps} seconds" else "${best.reps}", "First on ${said(best.day)}")
}

// ---- body weight

@Composable private fun BodyWeight(a: MainActivity, d: TrendsData) = Panel {
    val l = d.weights; var edit by remember { mutableStateOf<Trends.Kg?>(null) }; var add by remember { mutableStateOf(false) }; var all by rememberSaveable { mutableStateOf(false) }
    Title(R.drawable.ic_scale, Teal, "Body weight", if (l.isEmpty()) "" else said(l.last().day))
    if (l.isEmpty()) { Gap(6); Quiet("Once a week is enough, at the same time of day. The line begins after three entries."); Gap(12); Button({ add = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Add your weight") } }
    else {
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) { Text(Plan.kg(l.last().kg), style = MaterialTheme.typography.headlineLarge); Quiet(" kg", Modifier.padding(bottom = 4.dp)) }
            FilledTonalButton({ add = true }, Modifier.heightIn(min = 48.dp)) { Text("Add") }
        }
        val words = Trends.weightChange(l); if (words.isNotEmpty()) Quiet(words)
        if (l.size >= 3) {
            val s = l.takeLast(52); var at by remember(l.size) { mutableIntStateOf(s.size - 1) }; val p = s[at.coerceIn(s.indices)]
            Gap(12); if (at != s.size - 1) Quiet("${said(p.day)}: ${Plan.kg(p.kg)} kg")
            Dots(s.map { Dot(it.day.toEpochDay() * 86400, it.kg, false) }, Teal, 132, 4.0, at, true, "Body weight from ${Plan.kg(s[0].kg)} to ${Plan.kg(s.last().kg)} kg") { at = it }
        } else { Gap(8); Quiet(if (l.size == 1) "Two more entries and the line begins." else "One more entry and the line begins.") }
        Gap(8)
        for (k in l.reversed().take(if (all) l.size else 3)) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = "Change or delete") { edit = k }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Quiet(said(k.day), Modifier.weight(1f)); Text("${Plan.kg(k.kg)} kg", style = MaterialTheme.typography.titleMedium); Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.padding(start = 6.dp), tint = Dim)
        }
        if (l.size > 3) TextButton({ all = !all }, Modifier.heightIn(min = 48.dp)) { Text(if (all) "Show fewer" else "Show all ${l.size}") }
    }
    if (add || edit != null) WeightDialog(edit, l, d.today, { add = false; edit = null }) { day, kg ->
        val app = a.applicationContext; worker.execute { runCatching { if (kg == null) Scale.drop(app, day) else Scale.put(app, day, kg) }; a.runOnUiThread { Trend.load(app, false) } }
        add = false; edit = null
    }
}

/** kg null: delete that day. */
@Composable private fun WeightDialog(old: Trends.Kg?, l: List<Trends.Kg>, today: LocalDate, close: () -> Unit, save: (LocalDate, Double?) -> Unit) {
    var day by remember { mutableStateOf(old?.day ?: today) }; var t by remember { mutableStateOf((old ?: l.lastOrNull())?.let { Plan.kg(it.kg) } ?: "") }
    val kg = t.replace(',', '.').toDoubleOrNull(); val fits = kg != null && kg in Scale.LEAST..Scale.MOST
    fun by(x: Int) { if (kg != null) t = Plan.kg(((kg * 10).roundToInt() + x) / 10.0) }
    AlertDialog(close, { TextButton({ save(day, kg) }, enabled = fits) { Text("Save") } }, containerColor = Card, title = { Text("Body weight") },
        dismissButton = { if (old != null) TextButton({ save(old.day, null) }) { Text("Delete", color = Rose) } else TextButton(close) { Text("Cancel") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledIconButton({ by(-1) }, Modifier.size(48.dp), enabled = kg != null, colors = IconButtonDefaults.filledIconButtonColors(Raised, Ink)) { Icon(painterResource(R.drawable.ic_remove), "0.1 kg less") }
                    OutlinedTextField(t, { if (it.length <= 5) t = it }, Modifier.weight(1f), label = { Text("Kilos") }, singleLine = true, isError = t.isNotEmpty() && !fits, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center))
                    FilledIconButton({ by(1) }, Modifier.size(48.dp), enabled = kg != null, colors = IconButtonDefaults.filledIconButtonColors(Raised, Ink)) { Icon(painterResource(R.drawable.ic_add), "0.1 kg more") }
                }
                if (old != null) Quiet(said(old.day)) else Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ day = day.minusDays(1) }, Modifier.size(48.dp)) { Icon(painterResource(R.drawable.ic_chevron_right), "A day earlier", Modifier.graphicsLayer { rotationZ = 180f }, tint = Dim) }
                    Text(if (day == today) "Today" else said(day), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                    IconButton({ day = day.plusDays(1) }, Modifier.size(48.dp), enabled = day < today) { if (day < today) Icon(painterResource(R.drawable.ic_chevron_right), "A day later", tint = Dim) }
                }
                if (old == null) l.firstOrNull { it.day == day }?.let { Quiet("Replaces ${Plan.kg(it.kg)} kg on that day") }
            }
        })
}

// ---- sleep, steps, workouts, spending

@Composable private fun Nights(d: TrendsData, month: Boolean) = Panel {
    val s = remember(d, month) { Trends.span({ d.days[it]?.night?.asleep() ?: -1 }, d.today, month, false) }
    Title(R.drawable.ic_bedtime, Sky, "Sleep")
    Head(if (s.average < 0) "–" else Body.hm(s.average), " a night", s.average >= 0)
    Quiet(if (s.average < 0) "Wear the watch for three nights and your average shows here." else Trends.change(s.average, s.before, 10, month) { Body.hm(it) })
    val high = max(9 * 60, ((s.slots.maxOf { it.value } + 179) / 180) * 180)
    if (s.days() > 0) Bars(s, high, (0..high step 180).map { it to if (it == 0) "0" else "${it / 60} h" }, 420, "7 hours") { Body.hm(it) + if (month) " a night" else "" }
    if (s.average >= 0) Quiet("Average of ${s.days()} nights, naps not included. ${s.atLeast(420)} had 7 hours or more.", Modifier.padding(top = 8.dp))
}

@Composable private fun Steps(d: TrendsData, month: Boolean) = Panel {
    val s = remember(d, month) { Trends.span({ x -> d.days[x]?.let { it.steps - it.rideSteps }?.takeIf { it > 0 } ?: -1 }, d.today, month, true) }
    Title(R.drawable.ic_directions_walk, Amber, "Steps")
    Head(if (s.average < 0) "–" else number(s.average), " a day", s.average >= 0)
    Quiet(if (s.average < 0) "Wear the watch for three days and your average shows here." else Trends.change(s.average, s.before, max(100, s.before / 33), month) { number(it) })
    val (high, step) = Trends.bars(s.slots.maxOf { it.value }, 8000).let { it[0] to it[1] }
    if (s.slots.any { it.value > 0 }) Bars(s, high, (0..high step step).map { it to short(it) }, GOAL, "Goal ${number(GOAL)}") { number(it) + if (month) " a day" else " steps" }
    if (s.average >= 0) Quiet("Average of ${s.days()} full days, today not included. Goal reached on ${s.atLeast(GOAL)}.", Modifier.padding(top = 8.dp))
}

@Composable private fun Workouts(d: TrendsData, month: Boolean) = Panel {
    val s = remember(d, month) { Trends.trained(d.trained, d.since, d.today, month) }; val plan = Trends.week().size * if (month) s.slots.count { it.value >= 0 }.coerceAtLeast(1) else 1 // weeks from before the first recording were not missed
    Title(R.drawable.ic_fitness_center, Amber, "Workouts")
    Head("${s.sum}", (if (s.sum == 1) " day" else " days") + " of $plan planned", true)
    if (s.before >= 0) Quiet(Trends.change(s.sum, s.before, 0, month) { if (it == 1) "1 day" else "$it days" })
    if (month) Bars(s, 7, listOf(0 to "0", 5 to "5", 7 to "7"), Trends.week().size, "Planned, ${Trends.week().size} a week") { if (it == 1) "1 day" else "$it days" }
    else Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        for (x in s.slots) Column(Modifier.weight(1f).semantics(true) { contentDescription = said(x.to) + if (x.value > 0) ", trained" else ", no workout" }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(36.dp).then(if (x.value > 0) Modifier.background(Amber, CircleShape) else Modifier.border(3.dp, Raised, CircleShape)), contentAlignment = Alignment.Center) { if (x.value > 0) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(22.dp), tint = Color(0xFF1B1407)) }
            Text(x.to.format(DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)), Modifier.clearAndSetSemantics { }, color = if (x.to == d.today) Ink else Dim, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable private fun Money(m: Spent, today: LocalDate, month: Boolean) = Panel {
    val s = remember(m, month) { Trends.span({ m.all[it]?.coerceAtLeast(0) ?: -1 }, today, month, true) }
    val from = s.slots.first().from; val sum = m.all.filterKeys { it >= from }.values.sum(); val usual = m.usual.filterKeys { it >= from }.values.sum()
    Title(R.drawable.ic_payments, Teal, "Spending")
    Head(if (s.average < 0) "–" else rupees(s.average), " a day", s.average >= 0)
    Quiet(Trends.change(s.average, s.before, max(20, s.before / 20), month) { rupees(it) })
    val (high, step) = Trends.bars(s.slots.maxOf { it.value }, 400).let { it[0] to it[1] }
    if (s.slots.any { it.value > 0 }) Bars(s, high, (0..high step step).map { it to if (it == 0) "0" else "₹" + short(it) }, -1, "") { rupees(it) + if (month) " a day" else "" }
    Fact("In all", rupees(sum), "${rupees(usual)} of it on food, travel and dates"); Gap(10)
    if (m.unsorted > 0) { Text(if (m.unsorted == 1) "1 payment isn’t sorted yet, so it is missing here." else "${m.unsorted} payments aren’t sorted yet, so they are missing here.", color = Orange, style = MaterialTheme.typography.bodyMedium); Gap(4) }
    Quiet("From your sorted tracker. Savings, moves between your own accounts and EMIs are left out.")
}

private fun short(n: Int) = if (n < 1000) "$n" else Plan.kg(n / 1000.0) + "k"

@Composable private fun Head(v: String, unit: String, known: Boolean) = Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Bottom) { Text(v, style = MaterialTheme.typography.headlineLarge); if (known) Quiet(unit, Modifier.padding(bottom = 4.dp)) }

// ---- the two charts

/** A bar per day, or per seven days; tap one to read it. goal: a dashed line, below zero = none. A missing day stays empty. */
@Composable private fun Bars(s: Trends.Span, high: Int, ticks: List<Pair<Int, String>>, goal: Int, goalName: String, say: (Int) -> String) {
    var at by remember(s) { mutableIntStateOf(s.slots.size - 1) }; val x = s.slots[at]
    val day = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
    fun name(b: Trends.Slot) = if (s.month) Trends.range(b.from, b.to) else said(b.to)
    fun value(b: Trends.Slot) = if (b.value < 0) (if (b.n > 0) "too few days" else "nothing recorded") else say(b.value)
    val grow = grown(s, 500); val m = rememberTextMeasurer(); val small = MaterialTheme.typography.labelMedium.copy(color = Dim)
    val names = remember(ticks) { ticks.map { m.measure(it.second, small) } }; val wide = with(LocalDensity.current) { names.maxOf { it.size.width }.toDp() + 8.dp }
    Text(name(x) + ": " + value(x), Modifier.padding(top = 14.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
    Box(Modifier.fillMaxWidth().height(164.dp)) {
        Canvas(Modifier.fillMaxSize().padding(bottom = 32.dp, top = 8.dp)) {
            val left = wide.toPx(); val col = (size.width - left) / s.slots.size; val w = min(if (s.month) 32.dp.toPx() else 20.dp.toPx(), col * 0.5f)
            drawRoundRect(Raised, Offset(left + col * at + 2.dp.toPx(), -8.dp.toPx()), Size(col - 4.dp.toPx(), size.height + 38.dp.toPx()), CornerRadius(14.dp.toPx()))
            ticks.forEachIndexed { i, t -> val y = size.height * (1 - t.first / high.toFloat()); drawLine(Grid, Offset(left, y), Offset(size.width, y), 1.dp.toPx()); drawText(names[i], topLeft = Offset(0f, y - names[i].size.height / 2f)) }
            s.slots.forEachIndexed { i, b -> if (b.value > 0) {
                val h = max(size.height * b.value / high * grow, 3.dp.toPx()); val r = CornerRadius(min(5.dp.toPx(), h / 2)); val l = left + col * (i + 0.5f) - w / 2
                drawPath(Path().apply { addRoundRect(RoundRect(Rect(l, size.height - h, l + w, size.height), r, r, CornerRadius.Zero, CornerRadius.Zero)) }, Blue, alpha = if (i == at) 1f else 0.62f)
            } }
            if (goal > 0) { val y = size.height * (1 - goal / high.toFloat()); drawLine(Amber, Offset(left, y), Offset(size.width, y), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()))) }
        }
        Row(Modifier.fillMaxSize().padding(start = wide)) {
            s.slots.forEachIndexed { i, b -> Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp)).selectable(i == at, role = Role.Tab) { at = i }.semantics { contentDescription = name(b) + ", " + value(b) }, contentAlignment = Alignment.BottomCenter) {
                Text(if (s.month) Trends.nice(b.from) else b.to.format(day), Modifier.padding(bottom = 8.dp).clearAndSetSemantics { }, color = if (i == at) Ink else Dim, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            } }
        }
    }
    if (goal > 0) Legend(Amber to goalName)
}

private class Dot(val at: Long, val v: Double, val hollow: Boolean)

/** A line through three or more days, spaced by date; tap near a dot to choose it. span: the least the height covers, so small changes look small. dates: name the first and last day underneath. */
@Composable private fun Dots(l: List<Dot>, color: Color, height: Int, span: Double, at: Int, dates: Boolean, spoken: String, pick: (Int) -> Unit) {
    val axis = remember(l.minOf { it.v }, l.maxOf { it.v }, span) { Trends.axis(l.minOf { it.v }, l.maxOf { it.v }, span) }
    val m = rememberTextMeasurer(); val small = MaterialTheme.typography.labelMedium.copy(color = Dim); val grow = grown(l.size to l.first().at, 600)
    val ticks = generateSequence(axis[0]) { it + axis[2] }.takeWhile { it <= axis[1] + 0.001 }.toList(); val names = ticks.map { m.measure(Plan.kg(it), small) }
    val left = with(LocalDensity.current) { m.measure("888.8", small).size.width + 10.dp.toPx() }; val edge = with(LocalDensity.current) { 9.dp.toPx() }
    val points by rememberUpdatedState(l); val choose by rememberUpdatedState(pick)
    fun x(l: List<Dot>, i: Int, w: Float) = left + edge + (w - left - 2 * edge) * (l[i].at - l[0].at) / max(1L, l.last().at - l[0].at)
    Canvas(Modifier.fillMaxWidth().padding(top = 6.dp).height(height.dp).semantics { contentDescription = spoken }.pointerInput(left) { detectTapGestures { p -> choose(points.indices.minBy { abs(x(points, it, size.width.toFloat()) - p.x) }) } }) {
        val top = 8.dp.toPx(); val tall = size.height - 2 * top; fun y(v: Double) = top + tall * (1 - (v - axis[0]) / (axis[1] - axis[0])).toFloat()
        ticks.forEachIndexed { i, t -> drawLine(Grid, Offset(left, y(t)), Offset(size.width, y(t)), 1.dp.toPx()); drawText(names[i], topLeft = Offset(0f, y(t) - names[i].size.height / 2f)) }
        val sel = at.coerceIn(l.indices); drawLine(Color(0xFF5A646A), Offset(x(l, sel, size.width), 0f), Offset(x(l, sel, size.width), size.height), 1.dp.toPx())
        drawContext.canvas.save(); drawContext.canvas.clipRect(0f, -8f, left + (size.width - left) * grow, size.height + 8f)
        val path = Path(); l.forEachIndexed { i, d -> if (i == 0) path.moveTo(x(l, i, size.width), y(d.v)) else path.lineTo(x(l, i, size.width), y(d.v)) }
        drawPath(path, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        l.forEachIndexed { i, d -> val r = (if (i == sel) 6 else 4).dp.toPx(); val c = Offset(x(l, i, size.width), y(d.v)); drawCircle(Card, r + 2.dp.toPx(), c); if (d.hollow) drawCircle(color, r - 1.dp.toPx(), c, style = Stroke(2.dp.toPx())) else drawCircle(color, r, c) }
        drawContext.canvas.restore()
    }
    if (dates) Row(Modifier.fillMaxWidth().padding(start = with(LocalDensity.current) { left.toDp() }, top = 2.dp).clearAndSetSemantics { }) {
        fun day(d: Dot) = Trends.nice(Instant.ofEpochSecond(d.at).atZone(if (d.at % 86400 == 0L) ZoneOffset.UTC else ZoneId.systemDefault()).toLocalDate())
        Text(day(l[0]), Modifier.weight(1f), color = Dim, style = MaterialTheme.typography.labelMedium); Text(day(l.last()), color = Dim, style = MaterialTheme.typography.labelMedium)
    }
}
