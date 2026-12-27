package app.mywatch

import android.animation.ValueAnimator
import android.content.Context
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.*
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

class App(val name: String, val pkg: String, val on: Boolean)

/** What the screens show. Changed only on the main thread; the pages redraw themselves when something here changes. */
object Live {
    var status by mutableStateOf("Not connected")
    var ready by mutableStateOf(false)
    var syncing by mutableStateOf(false)
    var battery by mutableIntStateOf(-1)
    // the Watch page; -1 = the watch hasn't said yet
    var note by mutableStateOf(""); var calling by mutableStateOf(false); var connectText by mutableStateOf("Connect")
    var raise by mutableIntStateOf(-1); var timeout by mutableIntStateOf(-1); var dnd by mutableIntStateOf(-1); var dndNote by mutableStateOf("")
    var smartNote by mutableStateOf(""); var smartButton by mutableStateOf(""); var smartDone by mutableStateOf(true); var apps by mutableStateOf(listOf<App>())
    var faceNote by mutableStateOf(""); var faceSent by mutableIntStateOf(-1) // percent, -1 = not sending
    var calendar by mutableStateOf(false) // just allowed
    var callNote by mutableStateOf(""); var callsAllowed by mutableStateOf(true)
    var payNote by mutableStateOf(""); var canReadTexts by mutableStateOf(true)
    internal var today by mutableStateOf<Today?>(null)
    internal var week by mutableStateOf<Week?>(null)
    internal var gym by mutableStateOf<GymData?>(null)
    internal var entered by mutableStateOf(false) // the opening has finished; its entrance plays once
}

/** Everything on the first page, worked out away from the screen so opening stays smooth. */
internal class Today(
    val steps: Int, val rideSteps: Int, val goal: Int,
    val night: Int, val nightFrom: Long, val nightTo: Long, val stages: List<Int>, val nightWords: String, val usualNight: Int,
    val heart: Int, val heartAt: Long, val rest: Int, val beats: List<Int>,
    val sport: String?, val sportLine: String, val sportAt: Long, val sportBeats: List<Int>, val trainedToday: Boolean,
    val spent: Long, val payments: Int, val left: Int?, val syncedAt: Long,
    val plan: String, val review: Review?,
)

/** The weekly review Claude wrote. */
internal class Review(val at: Long, val headline: String, val points: List<String>, val next: String)
private fun review(c: Context): Review? = runCatching {
    val o = org.json.JSONObject(Cloud.prefs(c).getString("reviewText", null) ?: return null); val p = o.getJSONArray("points")
    Review(o.getLong("at"), o.getString("headline"), (0 until p.length()).map { p.getString(it) }, o.getString("next"))
}.getOrNull()

internal val worker = Executors.newSingleThreadExecutor()
const val GOAL = 6000

fun load(a: ComponentActivity) {
    val app = a.applicationContext
    worker.execute {
        val t = runCatching { read(app) }.onFailure { android.util.Log.w("MyWatch", "today not worked out: $it") }.getOrNull()
        val g = runCatching { readGym(app) }.getOrNull()
        val v = runCatching { t?.let { readVitals(app, it.second.days) } }.onFailure { android.util.Log.w("MyWatch", "vitals not worked out: $it") }.getOrNull()
        a.runOnUiThread { if (v != null) VitalsLive.week = v; if (g != null) Live.gym = g; if (t != null) { Live.today = t.first; Live.week = t.second } }
    }
}

private fun read(c: Context): Pair<Today, Week> {
    val z = ZoneId.systemDefault(); val day = LocalDate.now(); val s = Store.get(c)
    val from = day.minusDays(15).atStartOfDay(z).toEpochSecond(); val to = System.currentTimeMillis() / 1000 + 60
    val minutes = s.minutes(from, to); val workouts = s.workouts(day.minusDays(30).atStartOfDay(z).toEpochSecond())
    val stages = s.sleep(from, to)
    val all = Body.days(day, 14, z, minutes, stages, s.rides(from), s.marks()); val days = all.takeLast(7)
    keepReady(c, all)
    Gym.place(days, workouts, z)
    val d = days.last(); val n = d.night; val midnight = day.atStartOfDay(z).toEpochSecond()
    val nights = days.mapNotNull { it.night?.asleep() }
    val latest = minutes.lastOrNull { it.hr > 0 }
    // the day in quarters of an hour; -1 where the watch recorded nothing
    val beats = (0 until 96).map { q -> minutes.filter { it.hr > 0 && it.time >= midnight + q * 900 && it.time < midnight + (q + 1) * 900 }.map { it.hr }.let { if (it.isEmpty()) -1 else it.average().roundToInt() } }
    val w = workouts.firstOrNull(); val pays = s.paymentsOn(day.toString()).filter { it.paise > 0 }
    val today = Today(
        d.steps - d.rideSteps, d.rideSteps, GOAL,
        n?.asleep() ?: -1, n?.start ?: 0, n?.end ?: 0, if (n == null) emptyList() else listOf(n.deep, n.light, n.rem, n.awake), Body.verdict(d), if (nights.size >= 3) nights.average().roundToInt() else -1,
        latest?.hr ?: -1, latest?.time ?: 0, d.restHr, beats,
        w?.let { Gym.sport(it) }, w?.let { Gym.length(it.seconds) + " · " + it.kcal + " kcal" + if (it.hr > 0) "\nAverage ${it.hr} bpm" else "" } ?: "", w?.start ?: 0, w?.beats?.map { if (it.toInt() == 0) -1 else it.toInt() and 255 } ?: emptyList(), (w?.start ?: 0) >= midnight,
        pays.sumOf { it.paise } / 100, pays.size, Cloud.leftToday(c), s.lastSync(),
        if (n == null) "" else Nudge.brief(c, all)?.body?.trim() ?: "", review(c),
    )
    return today to Week(days, days.map { blocks(it.night, stages) }, days.map { heartAsleep(it.night, minutes) }, Rides.allowed(c))
}

// ---- look

internal val Bg = Color(0xFF111416); internal val Card = Color(0xFF1C2125); internal val Raised = Color(0xFF262C31)
internal val Ink = Color(0xFFE9ECEC); internal val Dim = Color(0xFFA9B2B4); internal val Amber = Color(0xFFFFB454)
internal val Blue = Color(0xFF3987E5); internal val Teal = Color(0xFF199E70); internal val Sky = Color(0xFF6BA5EC); internal val Deep = Color(0xFF3270C6); internal val Orange = Color(0xFFD9822B); internal val Rose = Color(0xFFF0718A)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private val Rounded = FontFamily(listOf(400, 500, 600, 700).map { Font(R.font.rounded, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })

private fun style(size: Int, weight: Int, line: Int = size * 5 / 4) = TextStyle(fontFamily = Rounded, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = line.sp, fontFeatureSettings = "tnum")

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable private fun Look(content: @Composable () -> Unit) = MaterialExpressiveTheme(
    colorScheme = darkColorScheme(
        primary = Amber, onPrimary = Color(0xFF1B1407), secondaryContainer = Color(0xFF5A3B0C), onSecondaryContainer = Color(0xFFFFDDB0), primaryContainer = Color(0xFF5A3B0C), onPrimaryContainer = Color(0xFFFFDDB0),
        background = Bg, onBackground = Ink, surface = Bg, onSurface = Ink, onSurfaceVariant = Dim, surfaceContainer = Color(0xFF181C1F), surfaceContainerHigh = Card, surfaceContainerHighest = Raised, outlineVariant = Raised),
    motionScheme = MotionScheme.expressive(),
    shapes = Shapes(large = RoundedCornerShape(24.dp), medium = RoundedCornerShape(16.dp)),
    typography = Typography(displayLarge = style(60, 600), displayMedium = style(46, 600), headlineLarge = style(30, 600), headlineSmall = style(26, 600), titleLarge = style(21, 600), titleMedium = style(16, 600), bodyLarge = style(17, 400, 24), bodyMedium = style(15, 400, 21), labelLarge = style(15, 600), labelMedium = style(12, 600)),
    content = content)

/** False when the phone's animations are off or battery saver is on: everything then appears at once. */
internal fun moves() = ValueAnimator.areAnimatorsEnabled()

// ---- opening and frame

fun start(a: MainActivity) {
    a.enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
    val began = android.os.SystemClock.uptimeMillis()
    val content = a.findViewById<View>(android.R.id.content)
    // hold the opening until the figures are ready, but never for long
    content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            val ok = Live.today != null || android.os.SystemClock.uptimeMillis() - began > 900
            if (ok) content.viewTreeObserver.removeOnPreDrawListener(this)
            return ok
        }
    })
    var left = false
    a.splashScreen.setOnExitAnimationListener { v ->
        left = true
        val shown = v.iconAnimationStart?.let { Duration.between(it, Instant.now()).toMillis() } ?: 700
        val rest = if (moves()) max(0, (v.iconAnimationDuration?.toMillis() ?: 700) - shown) else 0 // let the watch finish drawing itself
        v.postDelayed({ Live.entered = true }, rest)
        v.iconView?.animate()?.scaleX(1.35f)?.scaleY(1.35f)?.alpha(0f)?.setStartDelay(rest)?.setDuration(260)?.setInterpolator(PathInterpolator(0.3f, 0f, 0.8f, 0.15f))?.start()
        v.animate().alpha(0f).setStartDelay(rest + 60).setDuration(240).withEndAction { v.remove() }.start()
    }
    content.postDelayed({ if (!left) Live.entered = true }, 1300) // opened without a splash
    a.setContent { Look { Frame(a) } }
}

private class Tab(val page: Int, val name: String, val icon: Int, val chosen: Int)
private val tabs = listOf(Tab(MainActivity.TODAY, "Today", R.drawable.ic_home, R.drawable.ic_home_on), Tab(MainActivity.SLEEP, "Sleep", R.drawable.ic_bedtime, R.drawable.ic_bedtime_on), Tab(MainActivity.ACTIVITY, "Activity", R.drawable.ic_directions_walk, R.drawable.ic_directions_walk_on), Tab(MainActivity.GYM, "Gym", R.drawable.ic_fitness_center, R.drawable.ic_fitness_center_on), Tab(MainActivity.TRENDS, "Trends", R.drawable.ic_monitoring, R.drawable.ic_monitoring_on))

@Composable private fun Frame(a: MainActivity) {
    var page by rememberSaveable { mutableIntStateOf(MainActivity.TODAY) }
    fun go(p: Int) { if (p != page) { page = p; a.opened(p) } }
    LaunchedEffect(Unit) { a.opened(page) }
    BackHandler(page != MainActivity.TODAY) { go(MainActivity.TODAY) }
    Box(Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = Bg,
        bottomBar = {
            AnimatedVisibility(page != MainActivity.WATCH, enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) {
                NavigationBar(containerColor = Color(0xFF181C1F)) {
                    for (t in tabs) NavigationBarItem(selected = page == t.page, onClick = { go(t.page) }, label = { Text(t.name) },
                        icon = { Icon(painterResource(if (page == t.page) t.chosen else t.icon), null) })
                }
            }
        },
    ) { pad ->
        AnimatedContent(page, Modifier.fillMaxSize(), label = "page", transitionSpec = {
            val watchCorner = TransformOrigin(0.88f, 0.06f) // the watch page grows out of the battery button and shrinks back into it
            when {
                targetState == MainActivity.WATCH -> (scaleIn(spring(0.85f, 380f), 0.3f, watchCorner) + fadeIn(tween(180))) togetherWith fadeOut(tween(120))
                initialState == MainActivity.WATCH -> (fadeIn(tween(220)) togetherWith (scaleOut(tween(240), 0.3f, watchCorner) + fadeOut(tween(200)))).apply { targetContentZIndex = -1f }
                else -> (fadeIn(tween(210, 80)) + scaleIn(tween(210, 80), 0.97f)) togetherWith fadeOut(tween(80))
            }
        }) { p ->
            when (p) {
                MainActivity.TODAY -> TodayPage(a, pad, ::go)
                MainActivity.SLEEP -> SleepPage(a, pad)
                MainActivity.ACTIVITY -> ActivityPage(a, pad)
                MainActivity.GYM -> GymPage(a, pad)
                MainActivity.TRENDS -> TrendsPage(a, pad)
                else -> WatchPage(a, pad) { go(MainActivity.TODAY) }
            }
        }
    }
    // a workout covers everything, bar included; its summary comes up over it
    val up = slideInVertically(spring(0.9f, 380f)) { it } + fadeIn(tween(120)); val down = slideOutVertically(tween(220)) { it } + fadeOut(tween(200))
    AnimatedVisibility(Train.summary != null, enter = up, exit = down) { var p by remember { mutableStateOf(Train.summary) }; Train.summary?.let { p = it }; p?.let { SummaryPage(a, it) } }
    AnimatedVisibility(Train.open && Train.id != 0L, enter = up, exit = down) { LivePage(a) }
    }
}

// ---- today

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun TodayPage(a: MainActivity, pad: PaddingValues, go: (Int) -> Unit) {
    val t = Live.today
    PullToRefreshBox(Live.syncing, { a.readWatch() }, Modifier.fillMaxSize().padding(top = pad.calculateTopPadding())) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = pad.calculateBottomPadding() + 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val now = LocalTime.now().hour
                Column(Modifier.weight(1f)) {
                    Text(if (now < 5) "Late night" else if (now < 12) "Good morning" else if (now < 17) "Good afternoon" else "Good evening", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                    Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)), color = Dim, style = MaterialTheme.typography.bodyMedium)
                }
                WatchChip { go(MainActivity.WATCH) }
            }
            if (t == null) return@Column
            t.review?.let { r ->
                val ui = remember { a.getSharedPreferences("ui", Context.MODE_PRIVATE) }; var away by remember { mutableLongStateOf(ui.getLong("reviewAway", 0)) }
                if (r.at != away && System.currentTimeMillis() - r.at < 7 * 86400_000L) Rise(0) { ReviewCard(r) { away = r.at; ui.edit().putLong("reviewAway", r.at).apply() } }
            }
            if (t.plan.isNotEmpty() && !t.trainedToday && LocalTime.now().hour < 21) Rise(0) { PlanCard(t.plan) { go(MainActivity.GYM) } }
            Rise(0) { StepsCard(t) { go(MainActivity.ACTIVITY) } }
            Rise(1) { SleepCard(t) { go(MainActivity.SLEEP) } }
            Rise(2) {
                Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HeartCard(a, t, Modifier.weight(1f).fillMaxHeight()) { go(MainActivity.ACTIVITY) }
                    WorkoutCard(t, Modifier.weight(1f).fillMaxHeight()) { go(MainActivity.GYM) }
                }
            }
            Rise(3) { PaymentsCard(t) { a.sortPayments() } }
            Text(if (Live.syncing) "Reading your watch…" else if (t.syncedAt == 0L) "Not read from the watch yet" else "Read from your watch ${ago(t.syncedAt)}. Pull down to read it again.", Modifier.fillMaxWidth().padding(4.dp), color = Dim, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Cards rise into place one after another, once, when the app opens. */
@Composable private fun Rise(order: Int, content: @Composable () -> Unit) {
    val p by animateFloatAsState(if (Live.entered) 1f else 0f, if (moves()) tween(420, 60 + order * 55, CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)) else snap(), label = "rise")
    Box(Modifier.graphicsLayer { alpha = p; translationY = (1 - p) * 28.dp.toPx() }) { content() }
}

@Composable private fun WatchChip(open: () -> Unit) {
    val dot by animateColorAsState(if (Live.ready) Color(0xFF4FD39A) else Color(0xFF6B7477), label = "dot")
    Surface(open, Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Watch, ${Live.status}" + if (Live.battery >= 0) ", battery ${Live.battery} percent" else "" }, shape = CircleShape, color = Card) {
        Row(Modifier.padding(horizontal = 14.dp).clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).background(dot, CircleShape))
            Icon(painterResource(R.drawable.ic_watch), null, Modifier.size(20.dp), tint = Dim)
            Text(if (Live.battery >= 0) "${Live.battery}%" else "–", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable internal fun Tile(m: Modifier = Modifier, open: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    Surface(open, m.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = Card) { Column(Modifier.padding(18.dp), content = content) }

@Composable internal fun Title(icon: Int, tint: Color, name: String, more: String = "") = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Icon(painterResource(icon), null, Modifier.size(20.dp), tint = tint)
    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (more.isNotEmpty()) Text(more, color = Dim, style = MaterialTheme.typography.bodyMedium)
}

@Composable private fun StepsCard(t: Today, open: () -> Unit) = Tile(open = open) {
    val share by animateFloatAsState(if (Live.entered) (t.steps.toFloat() / t.goal).coerceAtMost(1f) else 0f, if (moves()) spring(0.8f, 60f) else snap(), label = "ring")
    val count by animateIntAsState(if (Live.entered) t.steps else 0, if (moves()) tween(700, 120, FastOutSlowInEasing) else snap(), label = "count")
    Title(R.drawable.ic_directions_walk, Amber, headline(t))
    Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp).semantics(true) { contentDescription = "${t.steps} steps of ${t.goal}" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(212.dp)) {
            val w = 18.dp.toPx(); val box = Size(size.width - w, size.height - w); val at = Offset(w / 2, w / 2)
            drawArc(Raised, 0f, 360f, false, at, box, style = Stroke(w))
            if (share > 0.002f) drawArc(Amber, -90f, 360f * share.coerceIn(0f, 1f), false, at, box, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(Modifier.clearAndSetSemantics { }, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(number(count), style = MaterialTheme.typography.displayLarge)
            Text("of ${number(t.goal)} steps", color = Dim, style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (t.rideSteps > 0) Text("${number(t.rideSteps)} more were counted on the bike and left out", color = Dim, style = MaterialTheme.typography.bodyMedium)
}

/** One line that fits the time of day. */
private fun headline(t: Today): String = when {
    t.steps >= t.goal -> "Goal reached"
    t.trainedToday && LocalTime.now().hour >= 12 -> "Workout done. ${number(t.goal - t.steps)} steps to go"
    else -> "${number(t.goal - t.steps)} steps to go"
}

@Composable private fun SleepCard(t: Today, open: () -> Unit) = Tile(open = open) {
    Title(R.drawable.ic_bedtime, Sky, "Last night", if (t.night >= 0) "${clock(t.nightFrom)} – ${clock(t.nightTo)}" else "")
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
        Text(if (t.night < 0) "–" else Body.hm(t.night), style = MaterialTheme.typography.headlineLarge)
        if (t.night >= 0 && t.usualNight >= 0) Text("   usually ${Body.hm(t.usualNight)}", Modifier.padding(bottom = 4.dp), color = Dim, style = MaterialTheme.typography.bodyMedium)
    }
    val all = t.stages.sum()
    if (all > 0) {
        val grow by animateFloatAsState(if (Live.entered) 1f else 0f, if (moves()) tween(600, 250, FastOutSlowInEasing) else snap(), label = "stages")
        val colors = listOf(Deep, Sky, Teal, Orange); val names = listOf("Deep", "Light", "Dreaming", "Awake")
        Canvas(Modifier.fillMaxWidth().padding(top = 12.dp).height(12.dp).clip(CircleShape)) {
            val gap = 2.dp.toPx(); var x = 0f
            t.stages.forEachIndexed { i, m -> if (m > 0) { val w = size.width * m / all; if (x < size.width * grow) drawRect(colors[i], Offset(x, 0f), Size((minOf(x + w - gap, size.width * grow) - x).coerceAtLeast(0f), size.height)); x += w } }
        }
        FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            t.stages.forEachIndexed { i, m -> if (m > 0) Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(8.dp).background(colors[i], CircleShape)); Text("  ${names[i]} ${Body.hm(m)}", color = Dim, style = MaterialTheme.typography.bodyMedium) } }
        }
    }
    Text(t.nightWords, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium)
}

@Composable private fun HeartCard(a: Context, t: Today, m: Modifier, open: () -> Unit) = Tile(m, open) {
    Title(R.drawable.ic_favorite, Rose, "Heart")
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Bottom) { Text(if (t.heart < 0) "–" else "${t.heart}", style = MaterialTheme.typography.headlineLarge); Text(" bpm", Modifier.padding(bottom = 4.dp), color = Dim, style = MaterialTheme.typography.bodyMedium) }
    Line(t.beats, Rose, Modifier.padding(vertical = 10.dp))
    Text((if (t.heartAt > 0) "At ${clock(t.heartAt)}" else "No reading yet") + if (t.rest > 0) "\nResting about ${t.rest}" else "", color = Dim, style = MaterialTheme.typography.bodyMedium)
}

@Composable private fun WorkoutCard(t: Today, m: Modifier, open: () -> Unit) = Tile(m, open) {
    Title(R.drawable.ic_fitness_center, Amber, if (t.trainedToday) "Workout" else "Last workout")
    if (t.sport == null) { Text("Start one on the Gym page or on your watch.", Modifier.padding(top = 8.dp), color = Dim, style = MaterialTheme.typography.bodyMedium); return@Tile }
    Text(t.sport, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Line(t.sportBeats, Amber, Modifier.padding(vertical = 10.dp))
    Text((if (t.trainedToday) "Today" else Instant.ofEpochSecond(t.sportAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))) + ", ${clock(t.sportAt)}\n${t.sportLine}", color = Dim, style = MaterialTheme.typography.bodyMedium)
}

@Composable private fun PlanCard(words: String, open: () -> Unit) = Tile(open = open) {
    Title(R.drawable.ic_fitness_center, Amber, "Your day")
    Text(words, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge)
}

/** The weekly review: the headline first, a tap opens the rest. With close it is the first page's version, which can be put away; the Trends page always keeps it. */
@Composable internal fun ReviewCard(r: Review, close: (() -> Unit)? = null) {
    var open by rememberSaveable(r.at) { mutableStateOf(false) }
    Box {
        Tile(Modifier.semantics { stateDescription = if (open) "Open" else "Closed" }, { open = !open }) {
            Title(R.drawable.ic_schedule, Teal, if (close != null) "Your week" else "Weekly review", if (close != null) "" else if (open) "Close" else "Open")
            Text(r.headline, Modifier.padding(top = 6.dp, end = if (close != null) 32.dp else 0.dp), color = if (open) Ink else Dim, style = if (open) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium)
            AnimatedVisibility(open) {
                Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (p in r.points) Row { Box(Modifier.padding(top = 8.dp, end = 12.dp).size(6.dp).background(Teal, CircleShape)); Text(p, style = MaterialTheme.typography.bodyLarge) }
                    Text("Next week: " + r.next.replaceFirstChar { it.lowercase() }, color = Amber, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        if (close != null) IconButton(close, Modifier.align(Alignment.TopEnd).padding(4.dp).size(48.dp)) { Icon(painterResource(R.drawable.ic_add), "Put away. It stays on the Trends page", Modifier.size(24.dp).graphicsLayer { rotationZ = 45f }, tint = Dim) }
    }
}

@Composable private fun PaymentsCard(t: Today, sort: () -> Unit) = Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = Card) {
    Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Title(R.drawable.ic_payments, Teal, "Payments today")
            Text("₹${number(t.spent.toInt())}", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.headlineSmall)
            t.left?.let { Text(if (it >= 0) "₹${number(it)} left today" else "₹${number(-it)} over for today", color = if (it >= 0) Color(0xFF4FD39A) else Orange, style = MaterialTheme.typography.titleMedium) }
            Text(if (t.payments == 0) "None from your bank texts yet" else if (t.payments == 1) "1 payment" else "${t.payments} payments", color = Dim, style = MaterialTheme.typography.bodyMedium)
        }
        FilledTonalButton(sort, Modifier.heightIn(min = 48.dp)) { Text("Sort") }
    }
}

/** A small line, drawn once from left to right. Gaps stay gaps. */
@Composable internal fun Line(v: List<Int>, color: Color, m: Modifier = Modifier, height: Dp = 44.dp, grow: Float = grown(Unit, 800, 350)) {
    val known = v.filter { it > 0 }
    Canvas(m.fillMaxWidth().height(height)) {
        if (known.size < 2) return@Canvas
        val lo = known.min() - 4f; val hi = known.max() + 4f; val step = size.width / (v.size - 1)
        val path = Path(); var on = false; var gap = 0
        v.forEachIndexed { i, x ->
            if (x <= 0) { gap++; if (gap > 2) on = false; return@forEachIndexed }
            val p = Offset(i * step, size.height * (1 - (x - lo) / (hi - lo))); gap = 0
            if (on) path.lineTo(p.x, p.y) else { path.moveTo(p.x, p.y); path.lineTo(p.x + 0.1f, p.y); on = true }
        }
        drawContext.canvas.save(); drawContext.canvas.clipRect(-4f, -8f, size.width * grow + 4f, size.height + 8f)
        drawPath(path, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawContext.canvas.restore()
    }
}

internal fun number(n: Int) = String.format(Locale("en", "IN"), "%,d", n)
internal fun clock(t: Long) = Instant.ofEpochSecond(t).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)).lowercase()
internal fun ago(t: Long): String { val m = (System.currentTimeMillis() / 1000 - t) / 60; return if (m < 1) "just now" else if (m < 60) "$m min ago" else if (m < 1440) "${m / 60} h ago" else "on " + Instant.ofEpochSecond(t).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)) }
