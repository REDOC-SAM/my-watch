package app.mywatch

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Green = Color(0xFF4FD39A); private val OnGreen = Color(0xFF06281A); private val Night = Color(0xFF0B0D0E)

/** Pictures of the exercises go into res/raw, by name. Left out of this copy: they are not ours to share. */
private val PICTURES = mapOf<String, Int>()

private fun dayOf(t: Long) = Instant.ofEpochSecond(t).atZone(ZoneId.systemDefault()).toLocalDate()
private fun nice(d: LocalDate) = d.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
private fun timer(s: Long): String { val t = max(0, s); return if (t < 3600) "%d:%02d".format(Locale.ENGLISH, t / 60, t % 60) else "%d:%02d:%02d".format(Locale.ENGLISH, t / 3600, t / 60 % 60, t % 60) }
private fun lasted(p: Plan.Past) = Body.hm(max(1, ((p.end - p.start + 30) / 60).toInt()))

/** "40 kg × 8, 8, 7", or one after another when the weight changed. */
private fun setsSaid(l: List<Plan.Lift>): String = when {
    l.isEmpty() -> ""
    l[0].kind == Plan.WEIGHT && l.all { it.kg == l[0].kg } -> "${Plan.kg(l[0].kg)} kg × " + l.joinToString(", ") { "${it.reps}" }
    l[0].kind == Plan.WEIGHT -> l.joinToString(", ") { "${Plan.kg(it.kg)} × ${it.reps}" }
    else -> l.joinToString(", ") { "${it.reps}" } + if (l[0].kind == Plan.HOLD) " sec" else if (l[0].kind == Plan.WALK) " min" else " reps"
}

private val Yellow = Color(0xFFF5D547); private val Red = Color(0xFFFF6B6B)
private fun colour(level: Int, none: Color = Dim) = when (level) { Pulse.GOOD -> Green; Pulse.NEAR -> Yellow; Pulse.OFF -> Red; else -> none }
private fun level(l: Plan.Lift) = Pulse.level(l.top, l.move, l.kind, Train.age)

// ---- the page in the bottom bar

@Composable internal fun GymPage(a: MainActivity, pad: PaddingValues) {
    val today = LocalDate.now(); val gym = Live.gym; val past = gym?.past ?: emptyList(); val zone = ZoneId.systemDefault()
    val usual = Plan.due(today, past, zone); val moved = usual != null && usual != Plan.usual(today.dayOfWeek) && !Plan.trained(today, past, zone); val open = Plan.open(today, past, zone)
    var key by rememberSaveable(today.toString(), usual) { mutableStateOf(usual ?: Plan.KEYS[0]) }
    var changed by remember { mutableIntStateOf(0) }; var shown by remember { mutableStateOf<Plan.Move?>(null) }
    val day = remember(key, changed, Train.id) { Plan.day(key, Train.swaps(a)) }
    LaunchedEffect(gym) { Trend.load(a, false) } // for the line under an exercise that is stuck
    val monday = today.minusDays(today.dayOfWeek.value - 1L); val week = gym?.past?.count { dayOf(it.start) >= monday } ?: 0
    Column(Modifier.fillMaxSize().background(Bg).padding(top = pad.calculateTopPadding()).verticalScroll(rememberScrollState()).padding(bottom = pad.calculateBottomPadding() + 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.padding(top = 12.dp, start = 20.dp, end = 16.dp)) {
            Text("Gym", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
            Quiet((if (usual == null && today.dayOfWeek == DayOfWeek.SATURDAY && open.size in 1..4) "Rest day. ${Plan.name(open[0])} is still open" else if (usual == null) "Rest day. ${if (today.dayOfWeek == DayOfWeek.SUNDAY) "Tomorrow" else "Monday"} is ${Plan.name(Plan.KEYS[0])}" else "${today.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))} is ${Plan.name(usual)}" + if (moved && usual == Plan.usual(today.minusDays(1).dayOfWeek)) ", moved from yesterday" else "") + if (week > 0) " · $week done this week" else "")
        }
        if (Train.id != 0L) Running(Modifier.padding(horizontal = 16.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (k in Plan.KEYS) FilterChip(k == key, { key = k }, { Text(Plan.name(k), style = MaterialTheme.typography.labelLarge) }, Modifier.heightIn(min = 40.dp), shape = CircleShape, border = null,
                colors = FilterChipDefaults.filterChipColors(containerColor = Card, labelColor = Dim))
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (Train.id == 0L) Panel {
                Title(R.drawable.ic_fitness_center, Amber, if (key == usual) "Today" else "Workout")
                Text(day.name, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.headlineLarge)
                Quiet(day.focus); Gap(4)
                if (gym != null && gym.ease != Coach.FULL && key == usual) Text(gym.why + if (gym.ease == Coach.EASY) ". Keep it light today, or just take a walk." else ". Weights start about 10% lighter today.", Modifier.padding(vertical = 4.dp), color = Sky, style = MaterialTheme.typography.bodyLarge)
                Quiet("${day.moves.first().hi} min warm-up, ${day.moves.count { it.kind != Plan.WALK }} exercises with ${day.sets()} sets, ${day.moves.last().hi} min cool-down. About ${Body.hm(day.minutes())}.")
                Gap(16)
                Big("Start ${day.name}", Amber, Color(0xFF1B1407), R.drawable.ic_play_arrow, 68) { a.startWorkout(day) }
            }
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = Card) {
                Column(Modifier.padding(vertical = 8.dp)) { for (m in day.moves) MoveRow(m, gym?.last?.get(m.name)) { shown = m } }
            }
            HeartGuide()
            val past = gym?.past ?: emptyList()
            if (past.isNotEmpty()) Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = Card) {
                Column(Modifier.padding(vertical = 10.dp)) {
                    Box(Modifier.padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 6.dp)) { Title(R.drawable.ic_schedule, Teal, "Past workouts") }
                    for (p in past.take(12)) Row(Modifier.fillMaxWidth().clickable { Train.summary = p }.padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(Plan.name(p.plan), style = MaterialTheme.typography.titleMedium); Quiet("${nice(dayOf(p.start))}, ${p.lifts.count { it.kind != Plan.WALK }.let { if (it == 1) "1 set" else "$it sets" }}, ${lasted(p)}") }
                        Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Dim)
                    }
                }
            }
        }
    }
    shown?.let { m -> MoveSheet(m, { shown = null }) { v -> if (Train.id != 0L && Train.plan?.moves?.any { it.slot == v.slot } == true) Train.swap(v) else Train.prefer(a, v); changed++; shown = v } }
}

/** What the colours mean. */
@Composable private fun HeartGuide() = Panel {
    val big = Pulse.band("Barbell squat", Plan.WEIGHT, Train.age); val small = Pulse.band("Barbell curl", Plan.WEIGHT, Train.age)
    Title(R.drawable.ic_favorite, Rose, "Heart rate colours"); Gap(10)
    Zone(Pulse.GOOD, "Right for the exercise"); Quiet("${big.lo} to ${big.hi} for big lifts, ${small.lo} to ${small.hi} for small ones", Modifier.padding(start = 22.dp)); Gap(8)
    Zone(Pulse.NEAR, "A bit off"); Gap(8)
    Zone(Pulse.OFF, "Too low or too high")
}

/** A coloured dot with words, so the colour is never the only sign. */
@Composable private fun Zone(level: Int, words: String, m: Modifier = Modifier) = Row(m, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    val c by animateColorAsState(colour(level), label = "zone")
    Box(Modifier.size(12.dp).background(c, CircleShape)); Text(words, style = MaterialTheme.typography.titleMedium)
}

@Composable private fun Running(m: Modifier) = Surface({ Train.open = true }, m.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
    Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${Train.plan?.name ?: "Workout"} is running", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text("${timer(Train.now / 1000 - Train.id)}, ${Train.lifted} ${if (Train.lifted == 1) "set" else "sets"} done", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Text("Continue", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
        Icon(painterResource(R.drawable.ic_chevron_right), null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

/** A still picture, or the short demo it comes from when moving. */
@Composable private fun Picture(m: Plan.Move, size: Modifier, moving: Boolean = false) {
    val p = PICTURES[m.name]; val c = LocalContext.current
    if (p == null) { Box(size.background(Raised), contentAlignment = Alignment.Center) { Icon(painterResource(if (m.kind == Plan.WALK) R.drawable.ic_directions_walk else R.drawable.ic_fitness_center), null, Modifier.size(26.dp), tint = Dim) }; return }
    if (!moving) key(p) {
        val still by produceState(STILLS[p], p) { if (value == null) value = withContext(Dispatchers.IO) { BitmapFactory.decodeResource(c.resources, p, BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap() }?.also { STILLS[p] = it } }
        Box(size.background(Raised)) { still?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
    }
    else key(p) {
        AndroidView({ x -> android.widget.ImageView(x).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP } }, size.background(Raised), onRelease = { (it.drawable as? AnimatedImageDrawable)?.stop() }) { v ->
            if (v.drawable == null) runCatching { v.setImageDrawable(ImageDecoder.decodeDrawable(ImageDecoder.createSource(c.resources, p))); if (moves()) (v.drawable as? AnimatedImageDrawable)?.start() }
        }
    }
}
private val STILLS = HashMap<Int, ImageBitmap>()

@Composable private fun MoveRow(m: Plan.Move, last: List<Plan.Lift>?, done: Int = -1, on: Boolean = false, open: () -> Unit) =
    Row(Modifier.fillMaxWidth().background(if (on) Raised else Color.Transparent).clickable(onClick = open).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Picture(m, Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)))
        Column(Modifier.weight(1f)) {
            Text(m.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val k = Plan.weight(m, last)
            Quiet(if (done >= 0) (if (done >= m.sets) "Done" else if (m.kind == Plan.WALK) m.aim() else "$done of ${m.sets} sets") else m.amount() + if (k > 0) " · ${Plan.kg(k)} kg" else "")
            if (done < 0) Trend.data?.stuck?.get(m.name)?.let { Text(it.line(), color = Sky, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (done >= m.sets) Icon(painterResource(R.drawable.ic_check), "Done", tint = Green) else Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Dim)
    }

/** One exercise: how to do it, last time, and its other versions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun MoveSheet(m: Plan.Move, close: () -> Unit, pick: (Plan.Move) -> Unit) = ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true), containerColor = Card) {
    val last = Live.gym?.last?.get(m.name)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
        if (PICTURES[m.name] != null) { Picture(m, Modifier.fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(20.dp)), true); Gap(16) }
        Text(m.name, style = MaterialTheme.typography.headlineSmall); Quiet(m.amount()); Gap(10)
        Text(m.cue, style = MaterialTheme.typography.bodyLarge)
        if (m.parts.isNotEmpty()) { Gap(14); Parts(m) }
        else if (last != null) { Gap(14); Quiet("Last time"); Text(setsSaid(last), style = MaterialTheme.typography.titleMedium) }
        Plan.tip(m, last).let { if (it.isNotEmpty()) { Gap(if (last == null) 10 else 2); Quiet(it) } }
        val all = Plan.versions(m)
        if (all.size > 1) {
            Gap(18); Text("Do it another way", style = MaterialTheme.typography.titleMedium); Gap(4)
            for (v in all) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).selectable(v.name == m.name, role = Role.RadioButton) { pick(v) }.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(v.name == m.name, null, Modifier.padding(horizontal = 10.dp)); Text(v.name, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable private fun Big(text: String, back: Color, front: Color, icon: Int? = null, height: Int = 88, m: Modifier = Modifier, act: () -> Unit) {
    val h = LocalHapticFeedback.current
    Button({ h.performHapticFeedback(HapticFeedbackType.Confirm); act() }, m.fillMaxWidth().height(height.dp), shape = RoundedCornerShape((height / 2).dp), colors = ButtonDefaults.buttonColors(back, front)) {
        if (icon != null) { Icon(painterResource(icon), null, Modifier.size(if (height > 80) 34.dp else 28.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = if (height > 80) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun short(s: Int) = if (s % 60 == 0) "${s / 60} min" else if (s > 60) "${s / 60}:${"%02d".format(Locale.ENGLISH, s % 60)} min" else "$s sec"

/** What a warm-up or cool-down is made of. Both sides of a stretch share a line. */
@Composable private fun Parts(m: Plan.Move) = Column(Modifier.fillMaxWidth().background(Card, RoundedCornerShape(20.dp)).padding(horizontal = 18.dp, vertical = 8.dp)) {
    for (p in m.parts) if (!p.name.endsWith(", right")) { val two = p.name.endsWith(", left")
        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(p.name.removeSuffix(", left"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Quiet(short(p.seconds) + if (two) " each side" else "")
        }
    }
}

// ---- during the workout: full screen

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun LivePage(a: MainActivity) = Surface(Modifier.fillMaxSize(), color = Night, contentColor = Ink) {
    DisposableEffect(Unit) { a.duringWorkout(true); onDispose { a.duringWorkout(false) } }
    BackHandler { Train.open = false }
    val p = Train.plan; val m = Train.move
    if (p == null || m == null) return@Surface
    var list by remember { mutableStateOf(false) }; var ending by remember { mutableStateOf(false) }; var about by remember { mutableStateOf(false) }; var edit by remember { mutableStateOf<Plan.Lift?>(null) }
    val phase = if (Train.setFrom > 0) 1 else if (Train.finished) 3 else if (Train.restTo > 0) 2 else 0
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ Train.open = false }, Modifier.size(48.dp)) { Icon(painterResource(R.drawable.ic_keyboard_arrow_down), "Back to the app", Modifier.size(30.dp), tint = Dim) }
            Column(Modifier.weight(1f).padding(start = 4.dp)) { Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1); Quiet(timer(Train.now / 1000 - Train.id)) }
            Heart()
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics(true) { contentDescription = "${Train.lifted} of ${p.sets()} sets done" }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((i, x) in p.moves.withIndex()) {
                val share by animateFloatAsState((Train.done(x).size.toFloat() / x.sets).coerceAtMost(1f), label = "part")
                Canvas(Modifier.weight(1f).height(6.dp).clip(CircleShape)) { drawRect(if (i == Train.at) Color(0xFF5A3B0C) else Raised); if (share > 0) drawRect(if (share >= 1f) Green else Amber, size = Size(size.width * share, size.height)) }
            }
        }
        AnimatedContent(phase, Modifier.weight(1f).fillMaxWidth(), label = "phase", transitionSpec = { (fadeIn(tween(200, 60)) + scaleIn(tween(220, 60), 0.96f)) togetherWith fadeOut(tween(80)) }) { ph ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.Center, Alignment.CenterHorizontally) {
                when (ph) { 0 -> Ready(m, { about = true }) { edit = it }; 1 -> Working(m); 2 -> Resting(m) { edit = it }; else -> AllDone(p) { edit = it } }
            }
        }
        Gap(8)
        when (phase) {
            0 -> Big(if (m.parts.isNotEmpty()) "Start ${m.name.lowercase()}" else "Start set", Amber, Color(0xFF1B1407), R.drawable.ic_play_arrow) { Train.startSet() }
            1 -> if (m.parts.isNotEmpty() && Train.part < m.parts.size - 1) Big("Next part", Raised, Ink, R.drawable.ic_play_arrow) { Train.nextPart() } else Big(if (m.parts.isNotEmpty()) "${m.name} done" else "Set done", Green, OnGreen, R.drawable.ic_check) { Train.doneSet() }
            2 -> Big(if (m.parts.isNotEmpty()) "Start ${m.name.lowercase()}" else "Start set ${Train.done(m).size + 1} now", Raised, Ink, R.drawable.ic_play_arrow) { Train.startSet() }
            else -> Big("Finish workout", Green, OnGreen, R.drawable.ic_check) { Train.finish() }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            if (phase == 1) TextButton({ Train.cancelSet() }, Modifier.heightIn(min = 52.dp)) { Text("Cancel this one", color = Dim) }
            else {
                TextButton({ list = true }, Modifier.heightIn(min = 52.dp)) { Icon(painterResource(R.drawable.ic_format_list_bulleted), null, tint = Dim); Spacer(Modifier.width(10.dp)); Text("Exercises", color = Dim) }
                if (phase != 3) TextButton({ ending = true }, Modifier.heightIn(min = 52.dp)) { Text("End workout", color = Dim) }
            }
        }
    }
    if (list) ModalBottomSheet({ list = false }, sheetState = rememberModalBottomSheetState(true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
            Text("Do any one next", Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = MaterialTheme.typography.titleLarge)
            p.moves.forEachIndexed { i, x -> MoveRow(x, null, Train.done(x).size, i == Train.at) { Train.go(i); list = false } }
        }
    }
    if (about) MoveSheet(m, { about = false }) { Train.swap(it) }
    if (ending) {
        AlertDialog({ ending = false }, { TextButton({ ending = false; Train.finish() }) { Text(if (Train.sets.isEmpty()) "End it" else "End and save") } }, dismissButton = { TextButton({ ending = false }) { Text("Keep going") } },
            title = { Text("End this workout?") }, text = { Text(if (Train.sets.isEmpty()) "No sets were done, so nothing will be saved." else "${Train.lifted} of ${p.sets()} sets are done.", style = MaterialTheme.typography.bodyLarge) }, containerColor = Card)
    }
    edit?.let { EditSet(it) { edit = null } }
}

/** Live heart rate; the heart beats once with each new number. Says why when there is none. */
@Composable private fun Heart() {
    val on = Train.watch == Train.Watch.ON
    Surface({ if (!on) Train.askWatch() }, Modifier.heightIn(min = 48.dp), enabled = !on && Train.watch != Train.Watch.ASKING && Train.watch != Train.Watch.PAUSED, shape = CircleShape, color = Card) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (on) {
                val beat = remember { Animatable(1f) }
                LaunchedEffect(Train.heart) { if (moves()) { beat.snapTo(1.25f); beat.animateTo(1f, spring(0.5f, 300f)) } }
                val m = Train.move; val v = if (m != null && Train.setFrom > 0 && Train.now - Train.setFrom >= Train.AFTER * 1000) Pulse.level(Train.heart, m.name, m.kind, Train.age) else Pulse.NONE
                Icon(painterResource(R.drawable.ic_favorite), "Heart rate", Modifier.size(20.dp).graphicsLayer { scaleX = beat.value; scaleY = beat.value }, tint = colour(v, Rose))
                Text(if (Train.heart > 0) "${Train.heart}" else "–", style = MaterialTheme.typography.titleLarge)
            } else {
                Icon(painterResource(R.drawable.ic_watch), null, Modifier.size(20.dp), tint = Dim)
                Text(when (Train.watch) { Train.Watch.ASKING -> "Starting…"; Train.Watch.BUSY -> "Watch is busy"; Train.Watch.ENDED -> "Ended on watch"; Train.Watch.PAUSED -> "Paused on watch"; else -> "No watch" }, color = Dim, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private fun which(m: Plan.Move): String { val n = Train.done(m).size + 1; return if (n > m.sets) "Extra set" else "Set $n of ${m.sets}" }

@Composable private fun Ready(m: Plan.Move, about: () -> Unit, edit: (Plan.Lift) -> Unit) {
    val last = Live.gym?.last?.get(m.name); val just = Train.just
    if (just != null) { JustDone(just); Gap(14) }
    else if (PICTURES[m.name] != null) { Box(Modifier.clip(RoundedCornerShape(24.dp)).clickable(onClickLabel = "How to do it", onClick = about)) { Picture(m, Modifier.fillMaxWidth().aspectRatio(1.5f), true) }; Gap(14) }
    if (m.parts.isNotEmpty()) {
        Text(m.name, style = MaterialTheme.typography.headlineLarge); Quiet("${m.aim()}. ${m.cue}"); Gap(16); Parts(m); Gap(8)
        TextButton({ if (m.name == Plan.WARMUP) Train.skipWarmup() else Train.finish() }, Modifier.heightIn(min = 48.dp)) { Text(if (m.name == Plan.WARMUP) "Skip the warm-up" else "Skip it and finish") }
        return
    }
    Text(which(m), color = Amber, style = MaterialTheme.typography.titleMedium)
    Text(m.name, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
    Quiet(m.aim())
    if (m.kind == Plan.WEIGHT) { Gap(16); Weight() }
    Gap(14)
    if (last != null) Text("Last time: " + setsSaid(last), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    val tip = Train.tip(m); if (tip.isNotEmpty() && Train.done(m).isEmpty()) Text(tip, color = Dim, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    SetPills(m, edit)
    TextButton(about, Modifier.heightIn(min = 48.dp)) { Text("How to do it, or another way") }
}

@Composable private fun Working(m: Plan.Move) {
    if (m.parts.isNotEmpty()) {
        val i = Train.part.coerceAtMost(m.parts.size - 1); val p = m.parts[i]
        Text("${m.name}, ${i + 1} of ${m.parts.size}", color = Amber, style = MaterialTheme.typography.titleLarge)
        Text(p.name, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center); Gap(28)
        Text(timer(p.seconds - (Train.now - Train.partFrom) / 1000), style = MaterialTheme.typography.displayLarge.copy(fontSize = 104.sp, lineHeight = 112.sp)); Gap(16)
        Text(p.how, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (i < m.parts.size - 1) { Gap(20); Text("Then: ${m.parts[i + 1].name}", color = Dim, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center) }
        return
    }
    val s = (Train.now - Train.setFrom) / 1000
    Text(which(m), color = Amber, style = MaterialTheme.typography.titleLarge)
    Text(m.name, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
    Gap(28)
    Text(timer(s), style = MaterialTheme.typography.displayLarge.copy(fontSize = 104.sp, lineHeight = 112.sp), color = if (m.kind == Plan.HOLD && s >= m.lo) Green else Ink)
    Gap(16)
    if (m.kind == Plan.WEIGHT) Text("${Plan.kg(Train.kg)} kg", style = MaterialTheme.typography.headlineLarge)
    Text("Aim for ${m.aim()}", color = Dim, style = MaterialTheme.typography.titleLarge)
    val v = if (s < Train.AFTER) Pulse.NONE else Pulse.level(Train.heart, m.name, m.kind, Train.age) // every heart is still low at the start
    if (v != Pulse.NONE) { Gap(16); val b = Pulse.band(m.name, m.kind, Train.age); Zone(v, if (v == Pulse.GOOD) "Heart rate is right" else if (Train.heart < b.lo) "Heart rate still low, aim for ${b.lo}" else "Heart rate high, stay under ${b.hi}") }
    Gap(20)
    Text(m.cue, Modifier.padding(horizontal = 12.dp), color = Dim, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
}

@Composable private fun Resting(m: Plan.Move, edit: (Plan.Lift) -> Unit) {
    val just = Train.just
    if (just != null) JustDone(just)
    Gap(16)
    val left = max(0, (Train.restTo - Train.now + 999) / 1000)
    val share by animateFloatAsState((left - 1).coerceAtLeast(0) * 1000f / Train.restAll, tween(1000, easing = LinearEasing), label = "rest")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
        FilledTonalButton({ Train.rest(-15) }, Modifier.size(72.dp), contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.filledTonalButtonColors(Card, Ink)) { Text("−15", style = MaterialTheme.typography.titleMedium) }
        Box(Modifier.size(180.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = 14.dp.toPx(); val box = Size(size.width - w, size.height - w); val at = Offset(w / 2, w / 2)
                drawArc(Raised, 0f, 360f, false, at, box, style = Stroke(w)); if (share > 0.002f) drawArc(Amber, -90f, 360f * share, false, at, box, style = Stroke(w, cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) { if (left > 0 || Train.resting == null) { Text(timer(left), style = MaterialTheme.typography.displayLarge); Quiet("rest") } else { Text(if (Train.heart > 0) "${Train.heart}" else "–", style = MaterialTheme.typography.displayLarge); Quiet("still high") } }
        }
        FilledTonalButton({ Train.rest(15) }, Modifier.size(72.dp), contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.filledTonalButtonColors(Card, Ink)) { Text("+15", style = MaterialTheme.typography.titleMedium) }
    }
    Train.resting?.let { Gap(12); Quiet("Buzzes when your heart is down to ${if (left > 0) it.target else it.high}") }
    Gap(18)
    Text("Next: " + which(m).replaceFirstChar { it.lowercase() }, color = Amber, style = MaterialTheme.typography.titleMedium)
    Text(m.name, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    if (m.kind == Plan.WEIGHT) { Gap(10); Weight() }
    SetPills(m, edit)
}

@Composable private fun AllDone(p: Plan.Day, edit: (Plan.Lift) -> Unit) {
    Train.just?.let { JustDone(it) }
    Gap(24); Text("That’s all of ${p.name}", style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
    Quiet("Check the numbers, then finish."); Gap(12)
    for (m in p.moves) { val l = Train.done(m); if (l.isNotEmpty()) { Text(m.name, Modifier.fillMaxWidth().padding(top = 10.dp), style = MaterialTheme.typography.titleMedium); SetPills(m, edit, false) } }
}

/** "Set 2 done", and how many reps it was. */
@Composable private fun JustDone(l: Plan.Lift) {
    val pop = remember(l.start) { Animatable(if (moves()) 0.3f else 1f) }
    LaunchedEffect(l.start) { pop.animateTo(1f, spring(0.45f, 320f)) }
    val n = Train.sets.filter { it.slot == l.slot }.indexOfFirst { it.start == l.start } + 1
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = Color(0xFF12291F), contentColor = Ink) {
        Column(Modifier.padding(top = 16.dp, bottom = if (l.kind == Plan.WEIGHT || l.kind == Plan.BODY) 14.dp else 16.dp)) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(48.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.background(Green, CircleShape), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(32.dp), tint = OnGreen) }
                Column(Modifier.weight(1f)) {
                    Text(if (l.kind == Plan.WALK) "${l.move} done" else "Set $n done", style = MaterialTheme.typography.titleLarge)
                    Text(listOfNotNull(if (l.kind == Plan.WALK) null else l.move, if (l.kind == Plan.HOLD || l.kind == Plan.WALK) Plan.said(l) else null, if (l.top > 0) "heart up to ${l.top}" else null).joinToString(" · "), color = Color(0xFFA9C9BA), style = MaterialTheme.typography.bodyMedium)
                }
            }
            val v = level(l); val early = v > Pulse.GOOD && Train.watch == Train.Watch.ON && Train.now / 1000 - l.end < Train.AFTER // it often still climbs
            if (early) Zone(Pulse.NONE, "Heart rate still settling", Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp))
            else if (v != Pulse.NONE) { val m = Train.plan?.moves?.firstOrNull { it.slot == l.slot }; Zone(v, Pulse.advice(l, Train.sets, Train.age, m?.hi ?: 99, m?.rest() ?: 90), Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)) }
            if (l.kind == Plan.WEIGHT || l.kind == Plan.BODY) {
                Text("How many reps?", Modifier.padding(start = 16.dp, top = 12.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
                val step = with(LocalDensity.current) { 64.dp.roundToPx() }; val scroll = rememberScrollState(max(0, (l.reps - 3) * step))
                Row(Modifier.horizontalScroll(scroll).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (r in 1..max(30, l.reps + 5)) Box(Modifier.size(56.dp).clip(CircleShape).background(if (r == l.reps) Green else Color(0xFF1E3B2E)).selectable(r == l.reps, role = Role.RadioButton) { Train.change(l, l.kg, r) }, contentAlignment = Alignment.Center) {
                        Text("$r", style = MaterialTheme.typography.titleLarge, color = if (r == l.reps) OnGreen else Ink)
                    }
                }
            }
        }
    }
}

@Composable private fun Weight() {
    var typing by remember { mutableStateOf(false) }; val h = LocalHapticFeedback.current
    fun by(d: Double) { h.performHapticFeedback(HapticFeedbackType.SegmentTick); Train.kg = max(0.0, Train.kg + d) }
    Row(Modifier.fillMaxWidth().background(Card, RoundedCornerShape(40.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledIconButton({ by(-2.5) }, Modifier.size(64.dp), colors = IconButtonDefaults.filledIconButtonColors(Raised, Ink)) { Icon(painterResource(R.drawable.ic_remove), "2.5 kg less", Modifier.size(30.dp)) }
        Row(Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).clickable(onClickLabel = "Type the weight") { typing = true }.padding(vertical = 4.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Bottom) {
            Text(Plan.kg(Train.kg), style = MaterialTheme.typography.displayMedium); Text(" kg", Modifier.padding(bottom = 9.dp), color = Dim, style = MaterialTheme.typography.titleLarge)
        }
        FilledIconButton({ by(2.5) }, Modifier.size(64.dp), colors = IconButtonDefaults.filledIconButtonColors(Raised, Ink)) { Icon(painterResource(R.drawable.ic_add), "2.5 kg more", Modifier.size(30.dp)) }
    }
    if (typing) {
        var t by remember { mutableStateOf("") }
        AlertDialog({ typing = false }, { TextButton({ t.replace(',', '.').toDoubleOrNull()?.let { if (it in 0.0..500.0) Train.kg = it }; typing = false }) { Text("Set") } }, dismissButton = { TextButton({ typing = false }) { Text("Cancel") } },
            title = { Text("Weight") }, text = { Number("Kilos", t) { t = it } }, containerColor = Card)
    }
}

@Composable private fun Number(name: String, v: String, set: (String) -> Unit) = OutlinedTextField(v, { if (it.length <= 6) set(it) }, label = { Text(name) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), textStyle = MaterialTheme.typography.headlineSmall)

/** The sets of one exercise; tap a finished one to correct it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun SetPills(m: Plan.Move, edit: (Plan.Lift) -> Unit, rest: Boolean = true) {
    val l = Train.done(m); if (l.isEmpty() && rest) return
    FlowRow(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, if (rest) Alignment.CenterHorizontally else Alignment.Start), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (x in l) Surface({ edit(x) }, Modifier.heightIn(min = 48.dp), shape = CircleShape, color = Color(0xFF12291F), contentColor = Ink) {
            Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) { Icon(painterResource(R.drawable.ic_check), "Done", Modifier.size(18.dp), tint = colour(level(x), Green)); Text("  " + if (x.kind == Plan.WEIGHT) "${Plan.kg(x.kg)} × ${x.reps}" else Plan.said(x), style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable private fun EditSet(l: Plan.Lift, close: () -> Unit) {
    var kg by remember { mutableStateOf(Plan.kg(l.kg)) }; var n by remember { mutableStateOf("${l.reps}") }
    AlertDialog(close, { TextButton({ val k = kg.replace(',', '.').toDoubleOrNull(); val r = n.toIntOrNull(); if (k != null && k in 0.0..500.0 && r != null && r in 1..999) { Train.change(l, k, r); close() } }) { Text("Save") } },
        dismissButton = { TextButton({ Train.change(l, 0.0, 0); close() }) { Text("Remove this set", color = Rose) } }, title = { Text(l.move) }, containerColor = Card,
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { if (l.kind == Plan.WEIGHT) Number("Kilos", kg) { kg = it }; Number(if (l.kind == Plan.HOLD) "Seconds" else if (l.kind == Plan.WALK) "Minutes" else "Reps", n) { n = it } } })
}

// ---- after it, and when looking back

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun SummaryPage(a: MainActivity, p: Plan.Past) = Surface(Modifier.fillMaxSize(), color = Bg) {
    BackHandler { Train.summary = null }
    val strength = p.lifts.filter { it.kind != Plan.WALK }; var sure by remember { mutableStateOf(false) }
    val bests = p.lifts.filter { it.kind == Plan.WEIGHT }.groupBy { it.move }.mapNotNull { (name, l) ->
        val before = Live.gym?.past?.filter { it.start < p.start }?.maxOfOrNull { Plan.heaviest(it.lifts.filter { x -> x.move == name }) } ?: 0.0
        if (before > 0 && Plan.heaviest(l) > before) "$name: ${Plan.kg(Plan.heaviest(l))} kg, up from ${Plan.kg(before)}" else null }
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val pop = grown(p.start, 500, 100)
                Box(Modifier.size(76.dp).graphicsLayer { scaleX = 0.5f + pop / 2; scaleY = 0.5f + pop / 2; alpha = pop }.background(Green, CircleShape), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(50.dp), tint = OnGreen) }
                Gap(14); Text("${Plan.name(p.plan)} done", style = MaterialTheme.typography.headlineLarge); Quiet("${nice(dayOf(p.start))}, ${clock(p.start)} – ${clock(p.end)}")
            }
            Panel {
                Row { Figure(lasted(p), "long", Modifier.weight(1f)); Figure("${strength.size}", if (strength.size == 1) "set" else "sets", Modifier.weight(1f)) }
                val kg = Plan.lifted(p.lifts)
                if (kg > 0 || p.hr > 0) { Gap(16); Row { Figure(if (kg > 0) "${number(kg.toInt())} kg" else "–", "lifted in all", Modifier.weight(1f)); Figure(if (p.hr > 0) "${p.hr}" else "–", if (p.top > 0) "average heart rate, highest ${p.top}" else "average heart rate", Modifier.weight(1f)) } }
            }
            val seen = p.lifts.map { level(it) }.filter { it != Pulse.NONE }
            if (seen.isNotEmpty()) Panel {
                Title(R.drawable.ic_favorite, Rose, "Heart rate by set"); Gap(12)
                Row(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) { for (v in seen) Box(Modifier.weight(1f).fillMaxHeight().background(colour(v))) }
                Gap(6)
                for ((v, name) in listOf(Pulse.GOOD to "right for the exercise", Pulse.NEAR to "a bit off", Pulse.OFF to "too low or too high")) if (v in seen) Zone(v, "${seen.count { it == v }} $name", Modifier.padding(top = 6.dp))
            }
            if (bests.isNotEmpty()) Panel { Title(R.drawable.ic_monitoring, Green, "Heaviest so far"); for (b in bests) Text(b, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge) }
            Panel {
                for ((i, g) in p.lifts.groupBy { it.move }.entries.withIndex()) Column(Modifier.padding(top = if (i == 0) 0.dp else 14.dp)) {
                    Text(g.key, style = MaterialTheme.typography.titleMedium); Quiet(setsSaid(g.value))
                    if (g.value.any { it.top > 0 }) FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (x in g.value) if (x.top > 0) Row(verticalAlignment = Alignment.CenterVertically) { Icon(painterResource(R.drawable.ic_favorite), null, Modifier.size(16.dp), tint = colour(level(x))); Text(" ${x.top}", style = MaterialTheme.typography.labelLarge) }
                    }
                    for (s in g.value.filter { level(it) > Pulse.GOOD }.map { x -> val m = Plan.day(p.plan, emptyMap())?.moves?.firstOrNull { it.slot == x.slot }; Pulse.advice(x, p.lifts, Train.age, m?.hi ?: 99, m?.rest() ?: 90) }.distinct().take(2)) Quiet(s)
                }
            }
            TextButton({ if (sure) Train.drop(a, p) else sure = true }, Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)) { Text(if (sure) "Tap again to delete it for good" else "Delete this workout", color = if (sure) Rose else Dim) }
        }
        Box(Modifier.padding(16.dp)) { Big("Close", Raised, Ink, null, 64) { Train.summary = null } }
    }
}

@Composable private fun Figure(v: String, name: String, m: Modifier) = Column(m.padding(end = 8.dp)) { Text(v, style = MaterialTheme.typography.headlineSmall); Quiet(name) }
